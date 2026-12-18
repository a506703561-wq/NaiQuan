import * as THREE from 'three';

// All twelve original models have the head sculpted into the torso. Bend
// only the upper body, tapering the effect to zero at the shoulders. The
// facial attachments and crown use the same rigid transform as the cheek.
function bindFace(rig) {
  const { Torso, Smile, Laugh, EyeL, EyeR, Halo } = rig.nodes;
  const head = new THREE.Group();
  head.matrixAutoUpdate = false;
  Smile.parent.add(head);
  head.add(Smile, Laugh, EyeL, EyeR);
  if (Halo) head.add(Halo);

  const origin = new THREE.Vector3(0,rig.lip.y-.13,rig.lip.z-.19);
  const start = rig.lip.y - (rig.k === 4 ? .32 : .38);
  const material = Torso.material;
  const bent = Torso.material = material.clone();
  bent.onBeforeCompile = shader => {
    shader.uniforms.headPose = {value:head.matrix};
    shader.uniforms.headRange = {value:new THREE.Vector2(start,origin.y)};
    shader.vertexShader = 'uniform mat4 headPose; uniform vec2 headRange;\n' + shader.vertexShader
      .replace('#include <beginnormal_vertex>', `
        #include <beginnormal_vertex>
        float headWeight = smoothstep(headRange.x, headRange.y, position.y);
        #ifdef USE_SKINNING
          // Bone zero is Spine. A raised hand must not move with the face.
          headWeight *= dot(skinWeight, 1.0-step(vec4(0.5),skinIndex));
        #endif
        objectNormal = mix(objectNormal, mat3(headPose)*objectNormal, headWeight);`)
      .replace('#include <begin_vertex>', `
        #include <begin_vertex>
        transformed = mix(transformed, (headPose*vec4(transformed,1.0)).xyz, headWeight);`);
  };
  return {
    head, origin, material, bent, offset:new THREE.Vector3(), rotation:new THREE.Euler(),
    weight:0,x:0,y:0,roll:0,
  };
}

export function relaxFace(rig) {
  const f = rig.faceRig;
  if (!f) return;
  rig.nodes.Torso.material = f.material;
  f.bent.dispose();
  f.head.parent.add(...f.head.children);
  f.head.removeFromParent();
  rig.faceRig = null;
}

const axes = ['x','y','roll'];
const { clamp, damp } = THREE.MathUtils;

// Use head orientation from the nose and ears. Missing data fades gently
// while blinking and expressions continue on the normal animation clock.
export function mimic(rig, sample, dt) {
  if (!sample && !rig.faceRig) return null;
  const f = rig.faceRig ??= bindFace(rig);
  f.weight = damp(f.weight, sample ? 1 : 0, 18, dt);
  if (!sample && f.weight < .005) {
    relaxFace(rig);
    return null;
  }
  for (const key of axes) {
    f[key] = damp(f[key], clamp(sample?.[key] || 0,-1,1), 21, dt);
  }

  // The egg, coil and quadruped have much shorter necks.
  const bend = rig.k>=2 && rig.k<=4 ? .62 : 1;
  f.rotation.set(f.y*.28*bend,f.x*.47*bend,-f.roll*.36*bend,'YXZ');
  f.head.matrix.makeRotationFromEuler(f.rotation);
  f.offset.copy(f.origin).applyMatrix4(f.head.matrix).negate().add(f.origin);
  f.head.matrix.setPosition(f.offset);
  f.head.matrixWorldNeedsUpdate = true;
  return f;
}
