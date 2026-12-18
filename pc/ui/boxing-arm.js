import * as THREE from 'three'

const {clamp, lerp} = THREE.MathUtils
const V = THREE.Vector3
const UP = new V(0,1,0), FORWARD = new V(0,0,-1)
const BACK = new V(0,0,1)
// All eight GLBs share these landmarks, in metres in their own wrist frame.
const KNUCKLE = new V(0,0,-.1425)
const CUFF = new V(0,-.011,.134)
const ALIGN = new THREE.Quaternion().setFromUnitVectors(
  KNUCKLE.clone().sub(CUFF).normalize(), FORWARD)
const GLOVE = .94
const UPPER = .49, FORE = .318
const DISTAL = FORE + GLOVE * KNUCKLE.distanceTo(CUFF)

function sleeve(profile, material) {
  return new THREE.Mesh(new THREE.LatheGeometry(
    profile.map(([y,r])=>new THREE.Vector2(r,y)),32),material)
}

// The shoulder, elbow and wrist live in the camera's coordinate frame. The
// contact point projects onto the real opponent regardless of their depth.
// The arm itself keeps its segment lengths throughout the punch.
export class BoxingArm {
  constructor(side, root, fist) {
    this.side=side
    this.fist=fist
    fist.scale.setScalar(GLOVE)
    const fabric=new THREE.MeshStandardMaterial({color:0x182342,roughness:.77})
    const band=new THREE.MeshStandardMaterial({color:0x0b1021,roughness:.55})
    const trim=new THREE.MeshBasicMaterial({color:side<0 ? 0x48bcff : 0xff5149})
    this.bicep=sleeve([[-.06,.06],[.055,.067],[.17,.078],[.28,.077],
      [.38,.07],[.46,.064],[UPPER,.061]],fabric)
    this.elbowPad=new THREE.Mesh(new THREE.SphereGeometry(.062,24,16),fabric)
    this.forearm=sleeve([[-.008,.06],[.025,.064],[.076,.067],[.108,.067],
      [.165,.063],[.23,.056],[.27,.052],[FORE+.024,.05]],fabric)
    this.forearm.add(sleeve([[.252,.054],[.256,.056],[.282,.055],[.302,.054],[.345,.053]],band),
      sleeve([[.257,.0565],[.27,.0565],[.272,.056]],trim))
    root.add(this.bicep,this.elbowPad,this.forearm)
    this.elbow=new V()
    this.shoulder=new V()
    this.knuckle=new V()
    this.wrist=new V()
    this.axis=new V()
    this.pole=new V()
    this.ray=new V()
    this.point=new V()
    this.temp=new V()
    this.roll=new THREE.Quaternion()
  }

  pose(aim, reach, arc, hook, upper, width, guard, pull, recoil, wave, taunt) {
    const side=this.side
    const shoulder=this.shoulder, tip=this.knuckle
    const turning=hook||upper
    shoulder.set(side*lerp(.31, hook ? .315 : upper ? .225 : .34,reach),
      lerp(-.175,hook ? -.105 : upper ? -.206 : -.245,reach),
      lerp(-.037,turning ? -.157 : -.093,reach))

    // Idle and guard positions are knuckle targets too. Never rotate a bare
    // fist first and then try to stretch the wrist across the resulting gap.
    tip.set(side*(lerp(width-.022,.133,guard)+.035*pull+.007*wave+.043*taunt),
      -.083+.157*guard+.009*wave-.032*pull+.05*taunt,
      -.746+.126*guard+.056*pull+.035*recoil)
    if(reach>0){
      const distance=hook ? .785 : upper ? .83 : UPPER+DISTAL-.004
      const ray=this.ray.copy(aim).normalize()
      const along=ray.dot(shoulder)
      const depth=along+Math.sqrt(Math.max(0,distance*distance-shoulder.lengthSq()+along*along))
      tip.lerp(ray.multiplyScalar(depth),reach)
      // Lead a hook with the elbow. Dip below the target for an uppercut.
      if(hook){tip.x+=side*.155*arc; tip.y+=.039*arc}
      if(upper){tip.y-=.129*arc; tip.x-=side*.044*arc}
    }

    // Solve the elbow on the intersection of two spheres. The bend guide
    // travels outward and up for hooks, stays low for an uppercut, and
    // tucks under a straight punch. It is mirrored for the opposite hand.
    const arm=this.axis.subVectors(tip,shoulder)
    const d=clamp(arm.length(),Math.abs(DISTAL-UPPER)+.002,DISTAL+UPPER-.002)
    arm.normalize()
    tip.copy(shoulder).addScaledVector(arm,d)
    const along=(UPPER*UPPER-DISTAL*DISTAL+d*d)/(2*d)
    const spread=Math.sqrt(Math.max(0,UPPER*UPPER-along*along))
    const pole=this.pole.set(
      side*lerp(.22,hook ? 1 : upper ? .14 : .38,reach),
      lerp(-1,hook ? -.11 : -1,reach),0)
    pole.addScaledVector(arm,-pole.dot(arm)).normalize()
    const elbow=this.elbow.copy(shoulder).addScaledVector(arm,along).addScaledVector(pole,spread)
    this.elbowPad.position.copy(elbow)
    this.bicep.position.copy(shoulder)
    this.bicep.quaternion.setFromUnitVectors(UP,this.temp.subVectors(elbow,shoulder).normalize())

    const line=this.temp.subVectors(tip,elbow).normalize()
    this.forearm.position.copy(elbow)
    this.forearm.quaternion.setFromUnitVectors(UP,line)
    this.wrist.copy(elbow).addScaledVector(line,FORE)
    // Pronation is a twist around the forearm axis. It cannot bend the wrist.
    const twist=-side*lerp(1.25+.15*guard,upper ? 2.66 : hook ? .23 : .15,reach)
    this.roll.setFromAxisAngle(BACK,twist)
    this.fist.quaternion.setFromUnitVectors(FORWARD,line).multiply(this.roll).multiply(ALIGN)
    this.fist.position.copy(tip).sub(this.point.copy(KNUCKLE).multiplyScalar(GLOVE).applyQuaternion(this.fist.quaternion))
  }
}
