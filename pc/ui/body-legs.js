import { Bone, Matrix4, MathUtils, Quaternion, Skeleton, Vector3 } from 'three';

const { clamp, smoothstep, lerp } = MathUtils;
const up = new Vector3(0,1,0);

// These GLBs only have one Hip bone per leg. Split its existing weights
// between three new joints in the original bind space. Never touch arm or
// morph attributes. The rear legs on the quadruped are part of Spine.
function bindLegs(rig) {
  const mesh = rig.nodes.Torso, source = mesh.skeleton;
  const { position, skinIndex, skinWeight } = mesh.geometry.attributes;
  const indices = skinIndex.array.slice(), weights = skinWeight.array.slice();
  const bones = source.bones.slice(), inverses = source.boneInverses.slice();
  const back = rig.k===4, wide = [1,6,10,11].includes(rig.k);
  const legs = rig.arms.map(({d,tag,hip}) => {
    const start = back ? new Vector3(.42*d,.353,-.27) : hip.position.clone();
    const knee = back ? new Vector3(.54*d,.185,-.163) :
      new Vector3((wide ? .428 : .272)*d,.218,wide ? .09 : .057);
    const ankle = back ? new Vector3(.55*d,.075,-.135) :
      new Vector3((wide ? .478 : .296)*d,.088,wide ? .11 : .102);
    const index = bones.length;
    function joint(name, origin) {
      const bone = new Bone();
      bone.name = 'Mirror'+name+tag;
      bone.position.copy(origin);
      rig.nodes.Spine.add(bone);
      bones.push(bone);
      inverses.push(new Matrix4().makeTranslation(-origin.x,-origin.y,-origin.z));
      return bone;
    }
    return {
      source:source.bones.indexOf(hip), d, start, knee, ankle, index,
      upper:joint('Thigh',start), lower:joint('Knee',knee), foot:joint('Ankle',ankle),
      thighAxis:knee.clone().sub(start).normalize(),
      calfAxis:ankle.clone().sub(knee).normalize(),
      goal:new Vector3(), bend:new Vector3(), axis:new Vector3(), offset:new Vector3(),
    };
  });
  for (let i=0; i<position.count; i++) {
    const y = position.getY(i);
    if (y>.42) continue;
    const x = position.getX(i);
    const leg = legs[x<0 ? 0 : 1], j = i*4;
    let w = 0;
    if (back) {
      if (indices[j]!==0 || weights[j]<.999) continue;
      w = smoothstep(Math.abs(x),.31,.435)*smoothstep(-position.getZ(i),-.19,-.095)*
        (1-smoothstep(y,.132,.363));
    } else {
      for (let slot=j; slot<j+4; slot++) {
        if (indices[slot]===leg.source) w += weights[slot];
      }
      // Rigid toes ensure that the sole stays flat when the hip turns.
      if (w>.4) w = lerp(w,1,1-smoothstep(y,.085,.155));
    }
    if (!w) continue;
    const low = 1-smoothstep(y,leg.knee.y-.076,leg.knee.y+.076);
    const toe = 1-smoothstep(y,leg.ankle.y-.036,leg.ankle.y+.045);
    skinIndex.setXYZW(i,0,leg.index,leg.index+1,leg.index+2);
    skinWeight.setXYZW(i,1-w,w*(1-low),w*low*(1-toe),w*low*toe);
  }
  skinIndex.needsUpdate = skinWeight.needsUpdate = true;
  mesh.skeleton = new Skeleton(bones,inverses);
  return { mesh, source, legs, indices, weights, back, pivot:new Vector3(), inverse:new Matrix4(),
    world:new Matrix4(), rotation:new Quaternion(), yaw:new Quaternion() };
}

export function resetLegs(rig) {
  const state = rig.legRig;
  if (!state) return;
  const { mesh, source, legs, indices, weights } = state;
  const { skinIndex, skinWeight } = mesh.geometry.attributes;
  skinIndex.array.set(indices);
  skinWeight.array.set(weights);
  skinIndex.needsUpdate = skinWeight.needsUpdate = true;
  mesh.skeleton.dispose();
  mesh.skeleton = source;
  for (const leg of legs) {
    for (const bone of [leg.upper,leg.lower,leg.foot]) bone.removeFromParent();
  }
  rig.legRig = null;
}

export function poseLegs(rig, tracking) {
  if (!tracking || !tracking.weight || !rig.arms.length) return resetLegs(rig);
  const state = rig.legRig ??= bindLegs(rig);
  const { body } = rig;
  const { legs, back, pivot, inverse, world, rotation, yaw } = state;
  // Ground plane is y=0 in the fighter's parent space. Invert squash,
  // tilt and lean when bringing planted ankle targets back to the mesh.
  world.compose(body.position,body.quaternion,body.scale);
  inverse.copy(world).invert();
  rotation.copy(body.quaternion).invert();
  yaw.setFromAxisAngle(up,body.rotation.y);
  pivot.set(0,back ? .36 : .4,0).applyMatrix4(world);
  const stride = back ? .075 : .165;
  for (const leg of legs) {
    const { d, start, knee, ankle, upper, lower, foot, goal, bend, axis, offset } = leg;
    const sample = d<0 ? tracking.left : tracking.right;
    const confidence = sample?.weight || 0;
    const lift = confidence * (sample?.lift || 0);
    const ground = tracking.weight;
    goal.copy(ankle).applyQuaternion(yaw).add(pivot);
    // The short frog shin folds behind its round thigh when the heel is
    // raised. Keep the toe visible just outside the knee in that pose.
    const tuck = lift*clamp(-(sample?.shin.z || 0),0,1);
    goal.x += d*tuck*(back ? .038 : .10);
    goal.y = ankle.y*body.scale.y + lift*(back ? .145 : .302) - tuck*(back ? .018 : .079);
    if (confidence) {
      const { thigh, shin } = sample;
      goal.x += (thigh.x+shin.x)*stride*confidence;
      goal.z += (thigh.z+shin.z)*stride*confidence;
    }
    goal.applyMatrix4(inverse);
    // After limiting crossover, re-project along local Y to keep the same
    // world height. The torso may lean several degrees during a high kick.
    const x = d*Math.max(back ? .432 : .18,d*goal.x);
    goal.y -= (x-goal.x)*world.elements[1]/world.elements[5];
    goal.x = x;
    goal.lerp(ankle,1-ground);
    // Preserve the authored knee offset relative to the hip-ankle line.
    // The measured difference between thigh and shin drives knee bend.
    bend.copy(knee).addScaledVector(offset.subVectors(goal,ankle),.53);
    if (confidence) {
      offset.subVectors(sample.thigh,sample.shin).applyQuaternion(rotation);
      bend.x += offset.x*stride*.44*confidence;
      bend.z += offset.z*stride*.57*confidence;
      bend.y += offset.y*stride*.52*confidence;
    }
    bend.z += tracking.squat*(back ? .03 : .056)*ground;
    bend.x = d*Math.max(d*start.x,d*bend.x);
    upper.quaternion.setFromUnitVectors(leg.thighAxis,axis.subVectors(bend,start).normalize());
    lower.position.copy(bend);
    lower.quaternion.setFromUnitVectors(leg.calfAxis,axis.subVectors(goal,bend).normalize());
    foot.position.copy(goal);
    foot.quaternion.identity().slerp(rotation,ground);
    if (confidence && sample.foot) {
      // Keep the toes on the floor until that foot leaves the ground.
      foot.rotateY(clamp(sample.foot.x,-.8,.8)*.55*confidence);
      foot.rotateX(-clamp(sample.foot.y,-.9,.9)*.7*lift);
    }
  }
}
