import {dragDirection} from './gesture.js'
import * as THREE from 'three'
import { Fighter } from './fighter.js'
import { Stage } from './stage.js'
import { SurgeFx } from './surge.js'
import { Sound } from './sound.js'
import { Hud } from './hud.js'
import { Menu } from './menu.js'
import { Mirror } from './mirror.js'
import { Sight } from './aim.js'

const get=id=>document.getElementById(id)
let current, busy=false, fatal=false, nextAction='', prev=0, time=0, lastTick=0
const keys=new Set(), tapped=new Set(), held=new Map(), queue=[]
function fail(error){
  if(fatal)return
  fatal=true
  console.error(error)
  get('boot').hidden=false
  get('boot').querySelector('b').textContent='游戏未能正常运行\n'+String(error?.message || error)
}
window.addEventListener('error',e=>fail(e.error||e.message))
window.addEventListener('unhandledrejection',e=>fail(e.reason))
const renderer=new THREE.WebGLRenderer({canvas:get('world'),antialias:true,powerPreference:'high-performance'})
const scene=new THREE.Scene(),camera=new THREE.PerspectiveCamera(50,1,.03,180)
const stage=new Stage(scene,camera,renderer), fighter=new Fighter(scene), fx=new SurgeFx(scene,camera)
const sound=new Sound(),hud=new Hud(get('hud'),camera),menu=new Menu(get('menu'),scene,action,sound)
const sight=new Sight(get('aim'),camera)
let inMirror=false
const mirror=new Mirror(get('world'),()=>{
  inMirror=false
  mirror.close()
  get('world').style.pointerEvents=''
  reset()
  menu.show(current)
  sound.play('back')
})
const playing=()=>current?.page==='PLAY'
function resize(){
  camera.aspect=innerWidth/innerHeight
  camera.updateProjectionMatrix()
  renderer.setPixelRatio(Math.min(devicePixelRatio,1.6,2304/innerWidth))
  renderer.setSize(innerWidth,innerHeight,false)
  sight.resize()
}
resize()
window.addEventListener('resize',resize)
function reset(){
  held.clear(); keys.clear(); tapped.clear();queue.length=0
}
function accept(result,clicked=false){
  const was=playing(),changed=current?.page!==result.page || result.fightId!==current?.fightId
  if(changed) {
    reset()
    if(!was && result.page==='PLAY') {
      lastTick=performance.now()
      if(current?.page!=='PAUSE')sound.play('start')
    }
  }
  if(result.page==='HOME')day=new Date().toDateString()
  current=result
  if(changed||clicked){
    menu.show(current)
    get('hud').hidden=get('aim').hidden=!playing()
    document.body.classList.toggle('play',playing())
    document.title='奶拳  ·  '+(result.testProfile?'全解锁测试版':'NAIQUAN')
  }
}
async function request(line,clicked=false){
  busy=true
  try {
    const result=await window.ring.send(line)
    if(result)accept(result,clicked)
  }
  catch(error){fail(error)}
  finally{
    busy=false
    if(nextAction) {const id=nextAction;nextAction='';action(id)}
  }
}
let day='', midnight, lastClick=0
function checkDate(){
  clearTimeout(midnight)
  const now=new Date()
  if(!busy && !inMirror && current?.page==='HOME' && day!==now.toDateString())request('s',true)
  midnight=setTimeout(checkDate,new Date(now.getFullYear(),now.getMonth(),now.getDate()+1).getTime()-now.getTime()+200)
}
window.addEventListener('focus',checkDate)
checkDate()
function action(id){
  if(!id||fatal||inMirror)return
  if(id==='mirror' && current.mirrorUnlocked && !playing()){
    reset();inMirror=true
    get('menu').hidden=true
    get('world').style.pointerEvents='auto'
    menu.art=''
    mirror.open()
    return
  }
  if(id==='quit'||id==='fullscreen'){window.ring.window(id);return}
  if(busy){if(playing() && !nextAction)nextAction=id;return}
  if(!playing() && id!=='back' && performance.now()-lastClick<(/_(equip|upgrade|forfeit)$/.test(id)?340:145))return
  lastClick=performance.now()
  if(id!=='pause')sound.play(id==='back'?'back':'click')
  reset()
  request('a\t'+id,true)
}
window.addEventListener('keydown',e=>{
  if(inMirror || !current || e.altKey || e.ctrlKey || e.metaKey)return
  if(e.code==='F11'){if(!e.repeat)action('fullscreen')}
  else if(e.code==='Escape'){
    if(!e.repeat)action(current.menu?.back || 'back')
  }else if(!playing()){
    if(!menu.key(e))return
  }else if(e.code==='Enter'||e.code==='NumpadEnter'){
    if(!e.repeat)action('skip')
  }else if(e.code==='KeyF'){
    held.clear()
  }else{
    const k=e.code==='Space'?' ':e.code.replace(/^Key/,'')
    if(k.length!==1 || !'ASDQET '.includes(k))return
    if(!e.repeat){keys.add(k);tapped.add(k)}
  }
  e.preventDefault()
})
window.addEventListener('keyup',e=>keys.delete(e.code==='Space'?' ':e.code.replace(/^Key/,'')))
window.addEventListener('blur',()=>{
  reset()
  if(playing())action('pause')
})
window.addEventListener('contextmenu',e=>e.preventDefault())
window.addEventListener('mousemove',e=>{
  sight.point(e)
  if(playing())for(const hand of held.keys())strike(hand,false)
})
window.addEventListener('mousedown',e=>{
  if(!playing() || (e.button!==0 && e.button!==2))return
  e.preventDefault()
  sight.point(e)
  held.set(e.button===0?'L':'R',{time:performance.now(),x:e.clientX,y:e.clientY})
})
window.addEventListener('mouseup',e=>{
  if(!playing() || (e.button!==0 && e.button!==2))return
  sight.point(e)
  // A very short flick may consist of just down and up in one frame.
  strike(e.button===0?'L':'R',true)
})
function strike(hand,released){
  const start=held.get(hand)
  if(!start)return
  const left=hand==='L'
  const {x,y}=deltaOf(start)
  const swipe=dragDirection(left,x,y)
  if(!swipe && !released)return
  // Consume once on the first qualifying movement. Continuing to move,
  // returning to the starting point and releasing cannot add a second hit.
  held.delete(hand)
  const type=swipe || (left?'JAB':'CROSS')
  const part=swipe?'':sight.find()
  const ms=Math.max(0,performance.now()-start.time)
  if(queue.length<8)queue.push({left,type,part,heavy:ms>=300,raw:[hand,ms,-y,part,x].join(':')})
  sound.play('punch')
}
function deltaOf(start){
  if(!start)return null
  return {x:(sight.x-start.x)*1080/innerHeight, y:(sight.y-start.y)*1080/innerHeight}
}
function hold(hand,now){
  const p=held.get(hand)
  if(!p)return 0
  const age=(now-p.time)/1000
  if(age>=.3 && !p.charged){sound.play('charge');p.charged=true}
  return Math.max(0,age)
}
function frame(now){
  if(fatal)return
  requestAnimationFrame(frame)
  if(!current)return
  // Limit idle menu work. Game time advances only when a fight accepts input.
  if(!playing() && !inMirror && now-prev<31)return
  const dt=current.page==='PAUSE'?0:Math.max(0,Math.min(.08,(now-prev)/1000))
  time+=dt;prev=now
  const dragL=deltaOf(held.get('L')),dragR=deltaOf(held.get('R'))
  const s={...current,dragL,dragR,keys:[...new Set([...keys,...tapped,...held.keys()])].join(''),
    holdL:hold('L',now),holdR:hold('R',now),punches:[],aim:''}
  if(inMirror){
    Object.assign(s,{page:'MIRROR',menu:null,foe:1,boss:null})
    mirror.update(s,dt,time)
  }
  menu.model(s,dt)
  fighter.update(s,dt,time)
  const live=playing() && !busy && fighter.current && !nextAction
  if(live){
    s.punches=queue.splice(0)
    // Resolve when dispatching, after any preceding tick (including a moving
    // ring change) has finished. The JVM independently validates each swipe.
    for(const p of s.punches)if(p.type==='HOOK'||p.type==='UPPER')p.part=s.swipeTarget
  }
  stage.update(s,dt,time)
  camera.updateMatrixWorld()
  fx.update(s,dt,time)
  if(playing()){
    sight.project(s)
    s.aim=sight.find()
    sight.draw(s)
    if(live){
      const delta=Math.min(.10,Math.max(.0001,(now-lastTick)/1000))
      lastTick=now
      tapped.clear()
      request(['t',delta,s.keys,s.aim,...s.punches.map(p=>p.raw)].join('\t'))
    }
  }
  hud.update(s,dt,time)
  sound.update(s,dt,time)
  current.tones=[]
  renderer.render(scene,camera)
  if(inMirror)mirror.afterRender()
  if(fighter.current && !get('boot').hidden)get('boot').hidden=true
  if(!fighter.current && fighter.failed.size && fighter.pending.size===0)fail('无法载入对手模型，请完整解压压缩包。')
  if(location.search==='?check')window.checkState={...current,inMirror,ready:!!fighter.current,points:sight.nodes,aim:s.aim,held:s.keys,frame:now}
}
request('s')
requestAnimationFrame(frame)
