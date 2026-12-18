// node tests/BodyCaptureTest.mjs. No physical camera, native window or disk I/O.
import assert from 'node:assert/strict'
import { BodyCapture, framing } from '../ui/body.js'

const points = Array.from({length:33},(_,i)=>({x:.5,y:(i+1)/35,z:0,visibility:.98}))
const world = points.map(p=>({...p,y:p.y-.65}))
const cropped = points.map((p,i)=>i<23?p:{...p,y:1.2})
assert.equal(framing(points,world),'tracking')
assert.equal(framing(cropped,world),'partial')
assert.equal(framing(points.slice(0,29),world),'searching')
assert.equal(framing(points,world.with(11,{...world[11],x:NaN})),'searching')
assert.equal(framing(points.with(11,{...points[11],visibility:.1}),world),'searching')
assert.equal(framing(points.with(15,{...points[15],visibility:.1}),world),'tracking')
assert.equal(framing(points.with(27,{...points[27],y:1.2}),world),'partial')

const cameraEvents=[]
let stops=0, jobs=0, worker, release
const track = Object.assign(new EventTarget(),{readyState:'live',stop(){ stops++ }})
const stream={getTracks:()=>[track],getVideoTracks:()=>[track]}
const video={
  videoWidth:960,videoHeight:720,readyState:4,
  play:async()=>{},pause(){},
  requestVideoFrameCallback(fn){ this.frame=fn; return 5 },
  cancelVideoFrameCallback(id){ assert.equal(id,5); this.frame=null }
}
globalThis.window=Object.assign(new EventTarget(),{ring:{camera:async on=>{cameraEvents.push(on);return on}}})
globalThis.document=Object.assign(new EventTarget(),{createElement:()=>video})
globalThis.createImageBitmap=async()=>({close(){}})
globalThis.Worker=class {
  constructor(){worker=this}
  postMessage(){jobs++}
  terminate(){this.ended=true}
  send(data){this.onmessage({data})}
}
const mediaDevices={getUserMedia:options=>{
  assert.equal(options.audio,false)
  return new Promise(resolve=>{release=()=>resolve(stream)})
}}
Object.defineProperty(globalThis,'navigator',{value:{mediaDevices},configurable:true})
const cap=new BodyCapture(()=>{})
async function open(){
  const pending=cap.start()
  await Promise.resolve()
  release()
  await pending
  worker.send({type:'ready'})
  assert.equal(cap.state,'searching')
}
const pending=cap.start()
await Promise.resolve()
cap.stop()
release()
await pending
assert.equal(stops,1)
assert.equal(cap.state,'off')
await open()
await video.frame(100)
await video.frame(150)
assert.equal(jobs,1,'queue only one frame')
worker.send({type:'sample',points:cropped,world})
assert.equal(cap.state,'partial')
assert.ok(!cap.calibrate())
await video.frame(200)
assert.equal(jobs,2)
worker.send({type:'sample',points,world})
assert.equal(cap.state,'tracking')
assert.equal(cap.sample().aspect,4/3)
assert.ok(cap.calibrate())
assert.equal(cap.sample().center.world,world)
cap.session.lastPose-=1000
worker.send({type:'sample'})
assert.equal(cap.sample(),null)
assert.equal(cap.state,'searching')
document.hidden=true
document.dispatchEvent(new Event('visibilitychange'))
assert.ok(worker.ended && !video.frame && !cap.active)
assert.equal(stops,2)
document.hidden=false
const old=worker
await open()
old.send({type:'sample',points,world})
assert.equal(cap.sample(),null)
track.dispatchEvent(new Event('ended'))
assert.equal(cap.state,'error')
assert.equal(stops,3)
assert.deepEqual(cameraEvents,[true,false,true,false,true,false])
console.log('BodyCapture OK · framing, late permission, backpressure, calibration, loss and disconnect')
