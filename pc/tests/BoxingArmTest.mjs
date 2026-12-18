// node tests/BoxingArmTest.mjs  (no DOM, GPU or player profile)
import assert from 'node:assert/strict'
import { Group, Vector3 } from 'three'
import { BoxingArm } from '../ui/boxing-arm.js'

const arms = [-1, 1].map(side => new BoxingArm(side, new Group(), new Group()))
const handPoint = (arm,y,z) => new Vector3(0,y,z).multiply(arm.fist.scale)
  .applyQuaternion(arm.fist.quaternion).add(arm.fist.position)
const near = (a,b) => assert.ok(Math.abs(a-b) < 1e-6, a+' != '+b)
const reflect = p => new Vector3(-p.x,p.y,p.z)
let samples=0
for(const width of [.2,.31,.354]){
  for(const [x,y] of [[0,.22],[0,.05],[0,-.11],[.135,-.09],[-.135,-.09]]){
    for(const type of ['JAB','HOOK','UPPER']){
      for(let i=0; i<=40; ++i){
        const reach = i<=20 ? i/20 : (40-i)/20
        const arc = Math.sin(reach*Math.PI)*(i<=20 ? 1 : .32)
        for(const arm of arms){
          const aim = new Vector3(arm.side*x,y,-1)
          arm.pose(aim,reach,arc,type==='HOOK',type==='UPPER',width,1-reach,0,0,.42,0)
          near(arm.shoulder.distanceTo(arm.elbow),.49)
          near(arm.elbow.distanceTo(arm.wrist),.318)
          near(handPoint(arm,-.011,.134).distanceTo(arm.wrist),0)
          const tip = handPoint(arm,0,-.1425)
          near(tip.distanceTo(arm.knuckle),0)
          near(tip.clone().sub(arm.wrist).normalize().dot(arm.wrist.clone().sub(arm.elbow).normalize()),1)
          if(reach===1){
            near(tip.normalize().distanceTo(aim.normalize()),0)
            if(type==='HOOK') assert.ok(arm.side*(arm.elbow.x-arm.wrist.x)>.19)
            if(type==='UPPER') assert.ok(arm.wrist.y-arm.elbow.y>.16)
          }
          samples++
        }
        for(const joint of ['shoulder','elbow','wrist','knuckle']){
          near(reflect(arms[0][joint]).distanceTo(arms[1][joint]),0)
        }
      }
    }
  }
}
console.log('BoxingArm OK · '+samples+' poses')
