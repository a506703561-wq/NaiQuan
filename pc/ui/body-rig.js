import {Vector3, Quaternion, MathUtils} from 'three';

const {clamp, damp, lerp, smoothstep} = MathUtils;
const {atan2, hypot, abs, min, max} = Math;
const V = (...args) => new Vector3(...args);
const up = V(0,1,0);
const unit = value => clamp(value,-1,1);

// The input is a raw, unmirrored Pose Landmarker result. In a mirror the
// person's left hand appears at screen left. Camera depth decreases towards
// the lens while the character's +Z points towards the viewer.
function confidence(sample, ...indices) {
  let score = 1;
  for (const i of indices) {
    const p = sample?.points?.[i], w = sample?.world?.[i];
    if (!p || !w || !Number.isFinite(p.x+p.y+w.x+w.y+w.z)) return 0;
    if (p.x < -.02 || p.x > 1.02 || p.y < -.02 || p.y > 1.02) return 0;
    score = min(score,p.visibility ?? 1,w.visibility ?? 1);
  }
  return smoothstep(score,.26,.66);
}
function world(sample, i) {
  const p = sample.world[i];
  return V(-p.x,-p.y,-p.z);
}
function mid(sample, i) {
  return world(sample,i).lerp(world(sample,i+1),.5);
}
function torso(sample, hips) {
  // The camera may only see the upper body. Use the shoulder line instead
  // of allowing inferred, off-screen hips to rotate or drag the puppet.
  const spine = hips && mid(sample,11).sub(mid(sample,23));
  const first = hips ? 23 : 11;
  const shoulders = world(sample,12).sub(world(sample,11));
  return {
    x:(sample.points[first].x+sample.points[first+1].x)*.5,
    pitch:hips ? atan2(spine.z,max(.1,spine.y)) : 0,
    roll:hips ? -atan2(spine.x,max(.1,spine.y)) : atan2(shoulders.y,max(.1,shoulders.x)),
    yaw:atan2(-shoulders.z,max(.1,shoulders.x))
  };
}
function head(sample) {
  const nose = world(sample,0).sub(mid(sample,7));
  const ears = world(sample,8).sub(world(sample,7));
  return {
    yaw:atan2(nose.x,max(.04,nose.z)),
    pitch:-atan2(nose.y,max(.04,hypot(nose.x,nose.z))),
    roll:-atan2(ears.y,max(.05,ears.x))
  };
}
function side() {
  return {weight:0,arm:0,lift:0,thigh:V(0,-1,0),shin:V(0,-1,0),foot:V(0,0,1),
    upper:V(0,-1,0),fore:V(0,-1,0),palm:V(0,-1,0)};
}

// Filter directions, not endpoints. This preserves the length of each link.
// If an ankle or wrist leaves the view, only that limb fades to its rest pose.
function direction(out, sample, a, b, dt) {
  const v = world(sample,b).sub(world(sample,a));
  if (v.lengthSq()<.0003) return;
  v.normalize();
  const speed = lerp(14,36,smoothstep(v.distanceToSquared(out),.004,.34));
  out.lerp(v,1-Math.exp(-speed*dt)).normalize();
}
function limb(l, sample, i, weight, dt) {
  const arms = confidence(sample,11+i,13+i,15+i);
  const legs = confidence(sample,23+i,25+i,27+i);
  l.arm = damp(l.arm,arms,18,dt);
  l.weight = damp(l.weight,legs,16,dt);
  if (arms) {
    direction(l.upper,sample,11+i,13+i,dt);
    direction(l.fore,sample,13+i,15+i,dt);
    if (confidence(sample,19+i)>.4) direction(l.palm,sample,15+i,19+i,dt);
    else l.palm.copy(l.fore);
  }
  if (legs) {
    direction(l.thigh,sample,23+i,25+i,dt);
    direction(l.shin,sample,25+i,27+i,dt);
    if (confidence(sample,31+i)>.4) direction(l.foot,sample,27+i,31+i,dt);
    const height = sample.world[28-i].y-sample.world[27+i].y;
    l.lift = damp(l.lift,confidence(sample,28-i) ? smoothstep(height,.045,.51) : 0,21,dt);
  }
  l.strength = l.arm*weight;
}
export function trackBody(previous, sample, dt) {
  const active = confidence(sample,11,12);
  if (!previous && !active) return null;
  const a = previous || {left:side(),right:side(),weight:0,x:0,squat:0,roll:0,yaw:0,pitch:0};
  a.weight = damp(a.weight,active,16,dt);
  if (!active && a.weight < .005) return null;
  const s = active ? sample : null;
  limb(a.left,s,0,a.weight,dt);
  limb(a.right,s,1,a.weight,dt);
  a.head = null;
  if (!s) return a;
  const c = s.center;
  const hips = confidence(s,23,24)>.25 && (!c || confidence(c,23,24)>.25);
  const base = confidence(c,11,12) ? torso(c,hips) : {x:.5,yaw:0,roll:0,pitch:0};
  const body = torso(s,hips);
  const span = abs(s.points[11].x-s.points[12].x);
  a.x = damp(a.x,clamp(.36*(base.x-body.x)/max(.14,span),-.38,.38),14,dt);
  a.yaw = damp(a.yaw,clamp(body.yaw-base.yaw,-.82,.82),16,dt);
  a.roll = damp(a.roll,clamp(body.roll-base.roll,-.5,.5),17,dt);
  a.pitch = damp(a.pitch,clamp(body.pitch-base.pitch,-.33,.55),15,dt);
  // Both knees must bend for a squat. A single raised leg is a step.
  const knee = l => smoothstep(1-l.thigh.dot(l.shin),.07,1.15)*l.weight;
  a.squat = damp(a.squat,min(knee(a.left),knee(a.right)),18,dt);
  if (confidence(s,0,7,8)>.08) {
    const h = head(s);
    const neutral = confidence(c,0,7,8) ? head(c) : {yaw:0,pitch:.08,roll:0};
    a.head = {x:unit((h.yaw-neutral.yaw-a.yaw)/.67),
      y:unit((h.pitch-neutral.pitch-a.pitch)/.54),
      roll:unit((h.roll-neutral.roll+a.roll)/.55)};
  }
  return a;
}

// Retarget relative to the torso. The pear has much wider hips than the
// tracker skeleton, so hanging elbows stay outside the flank and crossed
// forearms move in front of the belly instead of cutting through it.
export function trackArm(rig, arm, h, b, turn) {
  const m = rig.mirror, t = m.tracking;
  if (!t || m.pose==='dance') return null;
  const d = arm.d, l = d<0 ? t.left : t.right;
  const busy = d<0 ? m.guardL || m.left>0 || m.pose==='wave' : m.guardR || m.right>0;
  const w = l.strength;
  if (busy || w<.005) return null;
  const inverse = rig.body.quaternion.clone().invert();
  const upper = l.upper.clone().applyQuaternion(inverse);
  const fore = l.fore.clone().applyQuaternion(inverse);
  const elbow = arm.origin.clone().addScaledVector(upper,.31);
  const hand = elbow.clone().addScaledVector(fore,.31);
  const quad = rig.k===4;
  if (quad) {
    // Place the forepaws on the floor until the corresponding arm rises.
    const rise = smoothstep((upper.y+fore.y)*.5,-.82,.25);
    hand.lerpVectors(arm.home,V(d*.48+hand.x*.32,.6+hand.y*.52,.55+hand.z*.3),rise);
    elbow.lerpVectors(arm.crook,V(d*.66,hand.y*.5+.27,.32),rise);
  } else {
    const clear = .47-.14*smoothstep(elbow.y,.85,1.27);
    if (elbow.z<.36) elbow.x = d*max(d*elbow.x,clear-.72*elbow.z**2);
    const radius = .52-.15*smoothstep(hand.y,.86,1.21);
    // Map hand separation in front of the body across the frog's broader
    // shoulders. Hands meeting above the head shouldn't splay to the sides.
    if (hand.z>.24 && hand.y>.82) {
      const width = smoothstep(hand.z,.24,.47);
      hand.x = lerp(hand.x,hand.x-d*.1,width);
    }
    const span = hand.x*d;
    if (span < radius && (span<.17 || hand.z>.21)) {
      hand.z = max(hand.z,radius-.97*hand.x**2);
      elbow.z = max(elbow.z,hand.z*.54);
    } else if (hand.z<.34) hand.x = d*max(span,radius-.92*hand.z**2);
  }
  const palm = l.palm.clone().lerp(l.fore,.44).normalize().applyQuaternion(inverse);
  const q = new Quaternion().setFromUnitVectors(up,palm);
  h.lerp(hand,w);
  b.lerp(elbow,w);
  turn.slerp(q,w);
  return w>.45 && !quad && fore.z<.77 ? 'Palm' : 'Fist';
}
