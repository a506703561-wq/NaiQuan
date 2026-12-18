// node tests/BodyRigTest.mjs
import assert from 'node:assert/strict';
import { Quaternion, Vector3 } from 'three';
import { trackBody, trackArm } from '../ui/body-rig.js';

function pose() {
  const world = Array.from({length:33},()=>({x:0,y:0,z:0,visibility:1}));
  const put = (i,x,y,z=0) => Object.assign(world[i],{x,y,z});
  put(0,0,-.66,-.13);
  for (const i of [0,1]) {
    const d = i ? -1 : 1;
    put(7+i,d*.08,-.67);
    put(11+i,d*.18,-.48);
    put(13+i,d*.24,-.22);
    put(15+i,d*.25,.01,-.03);
    put(19+i,d*.25,.07,-.03);
    put(23+i,d*.12,0);
    put(25+i,d*.14,.4);
    put(27+i,d*.15,.8);
    put(31+i,d*.15,.84,-.13);
  }
  return {world,points:world.map(({x,y})=>({x:.5+x*.32,y:.45+y*.48,visibility:1}))};
}
function hand(a,d){
  const h=new Vector3(), b=h.clone(), q=new Quaternion();
  const rig={body:{quaternion:new Quaternion()},mirror:{tracking:a,pose:'idle'}};
  trackArm(rig,{d,origin:new Vector3(d*.271,1,0)},h,b,q);
  assert.ok(Number.isFinite(h.x+b.y+q.w));
  return h;
}
const sample=pose();
const initial=trackBody(null,sample,1);
assert.ok(hand(initial,-1).x<-.38 && hand(initial,1).x>.38);
assert.equal(initial.squat,0);
sample.world[13].y=-.74; sample.world[15].y=-.98;
sample.world[25].y=.07; sample.world[25].z=-.36; sample.world[27].y=.4;
const raised=trackBody(null,sample,1);
assert.ok(hand(raised,-1).y>1.5 && hand(raised,1).y<.6);
assert.ok(raised.left.lift>.7 && raised.right.lift===0 && raised.squat<.01);
sample.world[26].y=.07; sample.world[26].z=-.36; sample.world[28].y=.4;
assert.ok(trackBody(null,sample,1).squat>.8);
sample.points[15].visibility=.03;
const hidden=trackBody(raised,sample,1);
assert.ok(hidden.left.strength<.01 && hidden.right.strength>.99);
assert.equal(trackBody(hidden,null,1),null);
sample.world[0].x=.07;
sample.points[23].x+=.1; sample.points[24].x+=.1;
assert.ok(trackBody(null,sample,1).head.x<-.2);
sample.center=structuredClone(sample);
const calibrated=trackBody(null,sample,1);
assert.equal(calibrated.x,0);
assert.ok(Math.abs(calibrated.head.x)<1e-5);
assert.equal(trackBody(null,{points:[],world:[]},1),null);
console.log('Body rig OK: mirror, raised arm, single step, squat, occlusion, reset and calibration');

const seated=pose();
for (const p of seated.points.slice(23)) p.y=1.4;
seated.world[23].z=-8;
seated.world[13].y=-.76;
seated.world[15].y=-.95;
const partial = trackBody(null,seated,1);
assert.ok(partial.head && partial.left.strength>.95 && partial.left.weight===0);
assert.ok(hand(partial,-1).y>1.45 && partial.pitch===0 && partial.squat===0);
