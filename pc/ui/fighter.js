import * as THREE from 'three';
import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js';
import { surgePose } from './surge.js';
import { finishShot } from './knockout.js';
import { trackBody, trackArm } from './body-rig.js';
import { poseLegs, resetLegs } from './body-legs.js';
import { mimic, relaxFace } from './mimic.js';

// Metres, +Z towards the player. Directions and target labels are player-relative.
// The simulation owns all contacts, timers and decisions. A pose only moves the
// displayed model, markers and attachment points of the effects.
const { sin, cos, exp, sqrt, PI, max, min, abs } = Math;
const { clamp, lerp, smoothstep: ease } = THREE.MathUtils;
const V = (x, y, z) => new THREE.Vector3(x, y, z);
const Q = (pitch, yaw, bank) => new THREE.Quaternion().setFromEuler(new THREE.Euler(pitch, yaw, bank, 'YXZ'));
const wave = (t, a, b, c) => ease(t, a, b) * (1 - ease(t, b, c));
const arc = t => 4 * t * (1 - t);
const damp = (dt, speed) => 1 - exp(-dt * speed);
const front = V(0, 0, 1), down = V(0, -1, 0);
const tags = ['L', 'R'];
const zones = ['BELLY', 'LEFT', 'RIGHT', 'HEAD', 'CHEST'];
// Rounded rest sockets from FrogProfiles. Most variants share the pear-shaped body.
const pear = [[0,.777,.423],[-.253,.796,.322],[.253,.796,.322],[0,1.382,.271],[0,1.043,.249]];
const profiles = {
  2: [[0,.777,.432],[-.253,.796,.358],[.253,.796,.358],[0,1.382,.241],[0,1.043,.368]],
  3: [[0,.777,.356],[-.238,.749,.290],[.219,.749,.278],[0,1.321,.226],[0,1.043,.294]],
  4: [[0,.493,.522],[-.32,.489,.388],[.32,.489,.389],[0,.992,.401],[0,.686,.501]],
  8: [pear[0],pear[1],pear[2],[0,1.489,.214],pear[4]],
};
const suits = [5,7,9,11,14,15,16,17,18,19,20];
const loader = new GLTFLoader();
const load = async path => (await loader.loadAsync('../assets/' + path + '.glb')).scene;

function dispose(root) {
  const resources = new Set();
  root.traverse(node => {
    if (!node.isMesh) return;
    resources.add(node.geometry);
    if (node.skeleton) resources.add(node.skeleton);
    for (const material of [node.material].flat()) {
      resources.add(material);
      for (const value of Object.values(material)) if (value?.isTexture) resources.add(value);
    }
  });
  for (const res of resources) {
    res.dispose();
    if (res.isTexture) res.image?.close?.();
  }
}

async function loadRig(k, boss, kit) {
  const base = boss ? 'frog/trail/' + boss.toLowerCase() : 'frog/' + k;
  const parts = { body: base };
  if (boss) parts.hair = base + '-hair';
  if (boss === 'RIFT') parts.extra = base + '-arms';
  if (boss === 'ECHO') parts.rika = 'frog/trail/rika';
  if (boss === 'ORBIT') Object.assign(parts, {
    core: base + '-core', eye: 'arena/surge_eye', glare: 'arena/surge_glare',
    legs: 'arena/orbit_stand', fallen: 'arena/orbit_fallen'
  });
  if (kit) parts.plate = 'arena/' + kit;
  const rig = { root: new THREE.Group(), k, boss, nodes: {}, soft: [], arms: [], eyes: [], rikaSide: 1 };
  await Promise.all(Object.entries(parts).map(async ([key, path]) => {
    rig[key] = await load(path);
  }));
  const { root, body, nodes } = rig;
  root.add(body);
  for (const key of ['rika','legs','fallen']) if (rig[key]) root.add(rig[key]);
  for (const key of ['hair','core','extra','plate','glare']) if (rig[key]) body.add(rig[key]);
  root.traverse(node => {
    if (node.name) nodes[node.name] = node;
    if (node.morphTargetInfluences?.length === 6) rig.soft.push(node);
    if (node.isSkinnedMesh) node.frustumCulled = false;
    if (node.isMesh) node.castShadow = true;
  });
  for (const tag of tags) {
    const d = tag === 'L' ? -1 : 1;
    let eye = nodes['Eye' + tag];
    if (rig.eye) {
      eye.visible = false;
      const pupil = tag === 'L' ? rig.eye : rig.eye.clone();
      pupil.position.copy(eye.position);
      body.add(pupil);
      eye = pupil;
    }
    rig.eyes.push({ d, eye, home: eye.position.clone() });
    const upper = nodes['Bicep' + tag];
    if (!upper) continue; // Egg and spiral attack with their whole body.
    const soft = nodes['Soft' + tag], hip = nodes['Hip' + tag];
    const options = ['Fist','Palm','Heart','Peace','Pinch','Flick','Index']
      .map(p => nodes[p + tag]).filter(Boolean);
    const rest = options.find(n => n.scale.x > .1) || options[0];
    for (const n of options) { n.visible = n === rest; n.scale.setScalar(1); }
    const arm = {
      tag, d, upper, soft, hip, options, rest, wrist: nodes['Wrist' + tag],
      origin: upper.position.clone(), home: rest.position.clone(), crook: soft.position.clone(),
      turn: rest.quaternion.clone(), hipY: hip.position.y, axis: V(d,0,0),
      hand: rest.position.clone(), elbow: soft.position.clone(), rotation: rest.quaternion.clone(),
      lotus: nodes['Lotus' + tag],
    };
    if (rig.extra) arm.extraHand = V(.66*d,.63,.38);
    rig.arms.push(arm);
  }
  rig.lip = nodes.Smile.position.clone();
  rig.jaw = nodes.Laugh.position.clone();
  if (rig.glare) rig.glare.position.copy(rig.eyes[0].home).lerp(rig.eyes[1].home,.5);
  if (nodes.Halo) rig.haloY = nodes.Halo.position.y;
  return rig;
}

function kitState(rig, s) {
  if (!rig.plate) return;
  rig.plate.visible = s.armor > 0 && !s.armorExposed;
  if (!rig.plate.visible) return;
  const level = s.armor === s.maxArmor ? 0 : s.armor*2 > s.maxArmor ? 1 : 2;
  const { ScarA, ScarB, PlateA, PlateB } = rig.nodes;
  if (ScarA) ScarA.visible = level >= 1;
  if (ScarB) ScarB.visible = level >= 2;
  if (PlateA) PlateA.visible = level === 0;
  if (PlateB) PlateB.visible = level < 2;
}

// Superpose damped pressure waves so that rapid alternating hits never cancel a
// new indentation. Morph indices follow Centre, West, East, Cheek, Chest, Sway.
function impact(waves, dt, s) {
  const shape = [0,0,0,0,0,0], first = [0,0,0,0,0];
  let press = 0, pitch = 0, tilt = 0, shift = 0, kick = 0, shock = 0, lift = 0;
  for (let i=waves.length-1; i>=0; i--) {
    const w = waves[i], t = w.age, a = w.power, j = w.zone;
    w.age += dt * w.rate;
    if (t > 1.3) { waves.splice(i,1); continue; }
    const hit = 1.5*a*exp(-8.5*t)*sin(25*t);
    const lag = max(0,t-.05), ripple = 1.04*a*exp(-7.9*lag)*sin(31*lag);
    const swell = 1.32*a*exp(-5.5*lag)*sin(18*lag);
    shape[j] += hit;
    if (t < .126) first[j] = max(first[j],.78*hit);
    if (j !== 0) shape[0] -= .228*ripple;
    if (j !== 4) shape[4] -= .172*ripple;
    shape[5] += swell * (j===3 ? -.52 : j===4 ? -.89 : 1);
    press += hit * (w.upper ? -.045 : w.hook ? .069 : .112);
    pitch -= hit * (w.upper ? .168 : w.hook ? .042 : .128);
    tilt += (hit+.18*swell)*w.sign;
    shift += hit*w.sign*(w.hook ? .038 : .011);
    kick += hit;
    shock = max(shock,hit);
    if (w.upper) lift += hit*.155;
  }
  for (let i=0; i<6; i++) {
    if (first[i]) shape[i] = max(first[i],shape[i]);
    shape[i] = clamp(shape[i],-.58,1.07) * (s.armor && i<5 ? .43 : 1);
  }
  return { shape, press:clamp(press,-.094,.192), pitch:clamp(pitch,-.19,.15),
    tilt:clamp(tilt,-.9,.9), shift:clamp(shift,-.04,.04), lift, shock, kick:clamp(kick,-.63,1.12) };
}

function expression(rig, a) {
  const { t, s, hit, breath, dazed, wind, drive, laugh, intro, p, seat, air, wobble } = a;
  const { k, nodes, glare } = rig;
  const dent = hit.shape[3], upset = s.mood === 'ANGRY', tired = s.mood === 'WEAK';
  const shock = max(hit.shock,.56*air), giggle = laugh ? sin(t*24) : 0;
  const focus = upset || s.surge ? .8 : .57*wind + .40*drive;
  const blink = max(wave((t+.24*k)%4.31,0,.071,.14), seat*.98, laugh ? .83+.11*giggle : 0,
    s.phase === 'IMPACT' ? 1 : 0);
  const wink = a.mirror?.pose==='wink' ? 1 : intro && (k===5 || k===9) ? wave(p,.6,.67,.74) : 0;
  if (glare) glare.visible = !!s.surge;
  for (const { d, eye, home } of rig.eyes) {
    eye.visible = !glare?.visible;
    const close = max(blink, d*wink), size = (glare ? .071 : 1)*(1+(.43+.178*d)*shock);
    eye.scale.set(size,size*max(.058,(1-close)*(1-.52*focus)),size);
    eye.position.copy(home);
    eye.position.x -= .009*focus*d;
    eye.position.y += .021*shock-.013*focus + (dazed ? .012*sin(t*11.4)*d : 0);
    eye.position.z += .045*shock-.025*dent;
    if (a.mirror) {
      eye.position.x += .011*a.mirror.x;
      eye.position.y -= .009*a.mirror.y;
    }
    eye.rotation.z = d*(.35*shock+.14*close+.36*focus-(tired ? .27 : 0));
  }
  const defeated = s.won && (s.phase==='VICTORY' || s.phase==='RESULT');
  const jaw = a.mirror?.pose==='wink' ? .43 : defeated ? 0 : laugh ? .84+.15*giggle : dazed ? .44 : s.surge ? .25+.17*sin(s.surge.age*19)
    : intro && k===7 ? wave(p,.51,.64,.79) : max(0,shock*1.38-.18,.33*air,.34*drive);
  const angry = defeated || (upset || s.surge?.kind==='ORBIT' && s.surge.age>11.68) && !dazed && !laugh;
  const { Smile, Laugh, Halo, WingL, WingR } = nodes;
  Smile.visible = jaw < .245 || angry;
  Laugh.visible = !Smile.visible;
  Smile.position.copy(rig.lip).z += -.089*dent+.005*focus;
  Smile.rotation.z = angry ? PI : wobble*.18;
  Smile.scale.set(1+jaw*.19, tired ? 3.2+breath*1.1 : angry ? 1.83 : 1+jaw*1.48, angry ? .65 : 1);
  Laugh.position.copy(rig.jaw).z += .007-.066*dent;
  Laugh.scale.set(.917+.105*jaw,.806+.214*jaw,1);
  if (Halo) {
    const flap = .157*sin(t*3.92) + (intro ? .42*sin(23*p) : 0);
    const fold = .19 + (a.guarding ? 1.19 : 0);
    Halo.position.y = rig.haloY+.025*breath;
    Halo.rotation.x = .159+.041*breath;
    WingL.rotation.set(0,fold,-flap,'YXZ');
    WingR.rotation.set(0,-fold,flap,'YXZ');
  }
}

// Landing time as a fraction of each entrance, then launch height in metres.
const entrances = [[.46,.115],[.466,.30],[.431,.382],[.538,.423],[.492,.355],
  [.408,.125],[.525,.197],[.487,.261],[.612,.355],[.376,.148],[.614,.317],[.824,.326],[.464,.079]];

// A self-contained puppet mode, independent of fight contacts and timers.
// Body tracking, keyboard poses and each arm use separate input channels.
function mirrorActing(rig, s, dt, t) {
  const m = s.mirror, keys = s.keys || '';
  const a = rig.mirror || { x:0, y:0, lean:0, duck:0, dance:0 };
  const alpha = damp(dt,17);
  a.pose = m.pose;
  const track = a.tracking = trackBody(a.tracking,m.body,dt);
  const head = track?.head;
  mimic(rig,head,dt);
  a.x = lerp(a.x,clamp(head?.x ?? (track ? 0 : m.x ?? 0),-1,1),alpha);
  a.y = lerp(a.y,clamp(head?.y ?? (track ? 0 : m.y ?? 0),-1,1),alpha);
  a.lean = lerp(a.lean,Number(keys.includes('D'))-Number(keys.includes('A')),alpha);
  a.duck = lerp(a.duck,Number(keys.includes('S')),alpha);
  a.dance = lerp(a.dance,a.pose==='dance' ? 1 : 0,alpha);
  a.left = wave(m.left ?? 99,0,.105,.34);
  a.right = wave(m.right ?? 99,0,.105,.34);
  a.guardL = keys.includes('Q');
  a.guardR = keys.includes('E');
  a.cover = Number(a.guardL || a.guardR);
  a.swing = a.dance*sin(t*5.8);
  return a;
}

function mirrorHand(a,d,h,turn) {
  const m = a.mirror, t = a.t;
  const punch = d<0 ? m.left : m.right;
  if (punch>0) {
    h.set(.29*d,1.12,.39).lerp(V(.19*d+.15*m.x,1.25-.16*m.y,.82),punch);
    turn.copy(Q(.12*m.y,0,-d*(.31+punch)));
    return 'Fist';
  }
  if (d<0 ? m.guardL : m.guardR) {
    h.set(.126*d,1.319+.013*a.breath,.411);
    turn.copy(Q(0,0,.38*d));
    return 'Fist';
  }
  if (m.pose==='wave' && d<0) {
    h.set(d*(.57+.115*sin(9*t)),1.31+.028*cos(9*t),.245);
    turn.copy(Q(0,0,-d*.69*sin(9*t)));
    return 'Palm';
  }
  if (m.pose==='dance') {
    h.set(d*(.632+.098*cos(5.8*t)),1.08+.352*d*m.swing,.235);
    turn.copy(Q(0,0,-d*(.66+.86*d*m.swing)));
    return 'Palm';
  }
  if (m.pose==='laugh') {
    h.set(d*.20,.70+.03*sin(24*t),.433);
    turn.copy(Q(0,-d*2.61,-d*1.69));
    return 'Palm';
  }
  h.set(.375*d,.833+.022*sin(t*3+d),.325);
  turn.copy(Q(0,0,-.28*d));
  return 'Fist';
}

function poseBody(rig, s, dt, t, hit) {
  const { k, body, core } = rig;
  if (!s.mirror && rig.mirror) releaseMirror(rig);
  const mirror = rig.mirror = s.mirror ? mirrorActing(rig,s,dt,t) : null;
  const intro = s.phase==='INTRO', victory = s.phase==='VICTORY' || s.phase==='RESULT';
  const knockout = s.phase==='IMPACT';
  const cast = s.surge, clock = s.phaseTime || 0;
  const attack = !cast && !s.rikaAssist && s.qte>0 && s.guard!=='NONE';
  const guarding = !attack && !!(s.guarding || s.transforming);
  const swing = s.windmillBeat >= 0 && s.windmillBeat < 4 && attack;
  const sign = (swing ? s.windmillBeat%2===0 : s.guard==='LEFT') ? -1 : 1;
  const p = intro ? clamp(clock/(s.intro || 5),0,1) : attack ? s.hugProgress || s.threat || 0 : 0;
  const wind = attack ? wave(p,0,.47,.86) : 0, drive = attack ? ease(p,.54,.98) : 0;
  const dazed = !!(s.enemyDazed || s.counter>0 || s.follow && s.follow!=='NONE' ||
    s.phase==='BARRAGE' || s.phase==='FINISH' || victory && s.won || knockout);
  const laugh = mirror?.pose==='laugh' || victory && !s.won || s.taunting && s.tauntPart==='BELLY';
  const breath = sin(2.57*t+k*.32), wobble = dazed ? sin(t*5.8) : 0;
  const step = sin(11*t)*min(1,abs(s.distance||0)*4+abs(s.side||0)*3);
  const weight = attack || guarding ? .41 : 1;
  const pos = surgePose(s);
  let pitch = .016*breath+hit.pitch*weight+.088*drive;
  let yaw = -.034*cos(1.54*t)+sign*(wind*.31-drive*.27);
  let roll = -.14*hit.tilt*weight+.13*wobble+.036*step;
  let press = -.011*breath+hit.press*weight+.043*wobble+.094*wind;
  let seat=0, air=0, lift=0;
  if (mirror) {
    const m = mirror, thrust = max(m.left,m.right);
    const squat = k>=2 && k<=4;
    const tracked = m.tracking;
    const torso = 1 - (tracked?.weight || 0);
    pitch += .22*m.y*torso + .13*m.duck + .071*thrust - (laugh ? .123 : 0);
    yaw += .39*m.x*torso + .19*(m.left-m.right) + .085*m.swing;
    roll -= .177*m.lean+.109*m.swing+.027*m.x*torso;
    press += .182*m.duck + .04*m.cover + .034*m.dance*cos(11.6*t) + (laugh ? .035*sin(24*t) : 0);
    pos.x += .129*m.lean + .054*m.swing;
    pos.y += .032*m.dance*(1-cos(11.6*t));
    pos.z += (squat ? .32 : .09)*thrust;
    if (squat) roll += .24*(m.left-m.right);
    if (tracked) {
      const w = tracked.weight, crouch = w*tracked.squat;
      yaw += w*tracked.yaw;
      pitch += w*tracked.pitch*(squat ? .5 : .78);
      roll += w*tracked.roll*(squat ? .55 : .86);
      pos.x += w*tracked.x;
      pos.y -= (k===4 ? .036 : squat ? 0 : .1)*crouch;
      press += (squat ? .17 : .06)*crouch;
      // Egg and coil have no limb meshes. Transfer reach into a body bob.
      if (k===2 || k===3) {
        const l=tracked.left, r=tracked.right;
        const rise = arm => max(0,arm.upper.y+arm.fore.y)*.5*arm.strength;
        pos.y += .08*max(rise(l),rise(r));
        roll += .18*(rise(l)-rise(r));
        pos.z += .16*max(0,l.fore.z*l.strength,r.fore.z*r.strength);
      }
    }
  } else if (intro) {
    const [land,height] = s.level===22 ? [.587,.43] : entrances[s.level===0 ? 0 : s.level===21 ? 11 : k];
    const seconds = clock - land*(s.intro || 5), duration = sqrt(8*height/9.81);
    const flight = clamp(1 + seconds/duration,0,1);
    const dir = s.introVariant===1 ? -1 : 1;
    air = arc(flight);
    pos.y += air*height;
    pos.z -= .18*(1-ease(p,0,.28))+.52*(1-ease(p,land-.19,land+.015))+.16*(1-ease(p,land,.94));
    press += .115*wave(seconds,-duration-.47,-duration-.115,-duration) - .072*air
      +.149*wave(seconds,0,.09,.28)-.042*wave(seconds,.11,.26,.47);
    pitch += .125*wave(seconds,0,.09,.28)-.11*air;
    if (s.level===21) {
      const twin = 1-ease(p,.435,.50);
      const fusion = wave(p,.489,.634,.791);
      const side = k===10 ? 1 : -1;
      pos.x += side*(.53+.13*(1-ease(p,.174,.435)))*twin;
      if (k===10) pos.z -= .129*twin;
      pos.y += .213*fusion;
      yaw += side*.81*(1-ease(p,.174,.435))+.245*wave(p,.551,.669,.77);
      press -= .086*fusion;
    } else if (k===1 && !s.boss && s.level!==0) {
      seat = 1-ease(p,.135,.252);
      pos.y -= .102*seat;
      yaw += dir*(.51*wave(p,.23,.329,.46)-.26*wave(p,.55,.734,.869));
    } else if (k===2) {
      roll += dir*(.32*wave(p,.06,.23,.33)-2*PI*ease(flight,0,1));
      pos.x += dir*(-.26*wave(p,0,.31,.45)+.21*wave(p,.38,.48,.61));
      pos.y += .158*arc(clamp((seconds-.154)/.36,0,1))+.057*arc(clamp((seconds-.636)/.215,0,1));
    } else if (k===3) {
      const coil = wave(seconds,-duration-1,-duration-.16,-duration+.1);
      yaw += dir*(-1.32*coil+2*PI*ease(flight,0,1));
      press += .206*coil-.105*air;
    } else if (k===4) {
      pos.x += dir*.28*(1-ease(p,.29,.49));
      yaw -= dir*.53*(1-ease(p,.168,land));
      roll += dir*.24*air;
    } else if (k===7) {
      yaw += PI*(1-ease(p,.075,.408));
      pitch -= .262*wave(p,.507,.641,.793);
    } else if (k===8) {
      pos.y = .36*(1-ease(p,.344,land))+.12*(wave(p,.14,.23,.328)+wave(p,.34,.462,.574));
      roll += .103*dir*(1-ease(p,.451,land));
    } else {
      roll += .12*sin(12*p)*dir*(1-ease(p,.55,.9));
      yaw += .44*dir*wave(p,.06,.28,.49);
    }
  } else if (cast) {
    const c = cast.age;
    if (cast.retreating) {
      const bounce = wave(cast.retreatAge,.15,.4,.68);
      pos.y += .058*bounce;
      press += .085*wave(cast.retreatAge,.58,.68,.83);
    } else if (cast.kind==='RIFT') {
      const cock = wave(cast.finaleAge,.09,1.28,1.69), cut = wave(cast.finaleAge,1.42,1.7,2.83);
      pitch += .18*ease(c,6.8,10.15)-.21*cock+.143*cut;
      yaw += -.27*cock+.205*cut;
    } else if (cast.kind==='ORBIT') {
      yaw += .47*wave(c,0,1.4,3.45)+.37*ease(c,10.79,12.21);
      pitch += .27*wave(c,6.31,7.33,9.58)+.16*ease(c,10.79,12.21);
      roll += .11*wave(c,6.31,7.33,9.58);
    } else {
      yaw += .14*ease(c,.04,.45)-.127*ease(c,2.24,2.60);
      pitch += .12*wave(c,1.65,2.31,2.6)+.061*ease(c,2.24,2.60);
      roll -= .078*wave(c,.04,.45,2.32);
      pos.z -= .066*wave(c,2.49,2.68,2.98);
    }
  } else if (s.knockout) {
    const shot = s.knockout;
    pos.set(shot.x, shot.y, shot.z);
    // The same centre-of-mass pivot as a body shot, even on the short form.
    pitch -= shot.pitch;
    roll += shot.roll;
    press += shot.press;
  } else if (knockout) {
    const fly = ease(clock,.1,.96);
    pos.y += .47*arc(fly);
    pos.z -= 1.32*fly;
    roll += 2*PI*fly;
  } else if (s.phase==='VICTORY' && s.ko && s.won && !s.training && !s.boss &&
      (s.page==='PLAY' || s.page==='PAUSE') && clock<.72) {
    // Return to the original dazed stance over RingWorld's 0.72 s recovery.
    // Leave boss defeat scenes free to stage their own actors and props.
    const drop = min(1,clock/.46), bounce = clamp((clock-.46)/.24,0,1);
    const travel = 1-ease(clock,.19,.72);
    pos.y += 2.55*(1-drop*drop)+.164*arc(bounce);
    pos.z -= 1.39*travel;
    roll += (s.punchLeft ? 1 : -1)*1.13*(1-ease(clock,.07,.46));
    pitch -= .24*travel;
    press += .225*wave(clock,.397,.46,.55)-.055*wave(clock,.46,.565,.71);
  } else {
    pos.x += (s.side || 0)+hit.shift*weight;
    pos.z += -(s.distance || 0) + .125*drive-.071*hit.kick*weight;
    pos.y += abs(step)*.024;
    if (s.flight>0) {
      const fly = sin(PI*s.flight);
      pos.y += .34*fly;
      pos.z -= 1.6*fly;
      roll += .37*fly*sign;
    }
    if (s.phase==='BARRAGE') {
      pos.y += .19*(s.barrageRise || 1);
      pos.z -= .13;
    }
    if (guarding) {
      press += .032;
      pitch += s.guardPart==='HEAD' ? -.042 : .09;
      yaw += s.guardPart==='LEFT' ? -.24 : s.guardPart==='RIGHT' ? .24 : 0;
    }
    if (s.moodVisible && s.mood==='ANGRY') { pitch += .08; press += .032+.014*sin(t*12); }
    if (s.moodVisible && s.mood==='WEAK') { pitch += .10; press += .065+.027*breath; }
    if (laugh) { pitch -= .172+.032*sin(t*24); press += .039*sin(t*24); }
    if (k===2) roll += sign*(wind*.39-drive*.72);
    if (k===3) { yaw += 1.8*wind; press += .20*wind-.17*drive; }
    if (k===4) pitch += .14*wind-.19*drive;
    if (k===9) roll += .056;
    if (k>=2 && k<=4) pos.z += .32*drive;
    if (s.hugProgress) pos.z += .32*drive;
    if (s.transforming) {
      const u = s.transformProgress;
      yaw += 2*PI*ease(u,0,1);
      pos.y += .107*arc(u);
      press += .13*sin(u*2*PI);
    }
  }
  if (core) {
    const open = s.split && attack ? ease(p,.025,.26)*(1-ease(p,.725,.966)) : 0;
    lift = rig.lift = lerp(rig.lift || 0,.314*open,damp(dt,24));
    core.visible = lift > .018;
    core.scale.setScalar(lift/.314);
    core.position.set(0,.872-lift*.5,.06);
    core.rotation.set(.11*sin(6*t),-4*t,0);
    if (rig.plate) rig.plate.position.y = ['HEAD','CHEST'].includes(s.armorPart) ? 0 : -lift;
  }
  // Squash about the centre of mass with constant volume. Orbit's upper shell
  // can separate but the feet and the lower target sockets stay grounded.
  const sy = clamp(1-press,.54,1.30), sx = 1/sqrt(sy), pivot = (k===4 ? .534 : .782)*sy;
  // Contract both rivals around their centres during the final approach.
  const gather = intro && s.level===21 && clock<7.5 ? 1-.96*ease(p,.426,.499) : 1;
  body.scale.set(sx,sy,sx).multiplyScalar(gather);
  body.rotation.set(pitch,yaw,roll,'YXZ');
  body.position.copy(pos).add(V(0,pivot,0)).sub(V(0,(pivot-lift*sy)*gather,0).applyQuaternion(body.quaternion));
  return { s, t, dt, hit, p, sign, intro, seat, air, swing, lift, wind, drive, attack, guarding, mirror,
    breath, wobble, dazed, laugh, step, pos };
}

// Rotate a baked bone along the requested segment and stretch only its local
// length axis. The two-link solver keeps the hand and elbow silhouettes stable.
const axis = V(), dir = V(), pole = V();
function segment(node, from, to, local, length, index) {
  axis.subVectors(to,from);
  const size = max(.001,axis.length());
  node.position.copy(from);
  node.quaternion.setFromUnitVectors(local,axis.divideScalar(size));
  node.scale.setComponent(index,size/length);
}
function hinge(elbow, start, end, d, len, len2=len) {
  dir.subVectors(end,start);
  const r = max(.001,dir.length()), m = (r*r+len*len-len2*len2)/(2*r);
  dir.divideScalar(r);
  pole.set(d,-1,-.35);
  pole.addScaledVector(dir,-pole.dot(dir)).normalize();
  elbow.copy(start).addScaledVector(dir,m).addScaledVector(pole,sqrt(max(.0025,len*len-m*m)));
}

function castHand(cast, d, hand) {
  const t = cast.age, lead = d<0;
  if (cast.retreating) {
    hand.set(.27*d,1.13,.38);
    return ['Fist',Q(0,0,-.36*d)];
  }
  if (cast.kind==='RIFT') {
    const pray = ease(t,.21,1.42)*(1-ease(t,6.86,8.16));
    const rise = ease(t,6.8,10.15), join = ease(t,10.15,10.50);
    const cock = ease(cast.finaleAge,.09,1.28)-ease(cast.finaleAge,1.42,1.69);
    const cut = wave(cast.finaleAge,1.42,1.69,2.83);
    hand.set(d*(.408+.31*rise-.628*join-.318*pray+(lead ? .27*cock+.043*cut : .531*cock+.47*cut)),
      .938+.237*rise-.181*join+.056*pray+(lead ? .54*cock-.165*cut : -.22*cock-.3*cut),
      .403-.209*rise+.244*join+.035*pray+(lead ? -.27*cock+.259*cut : -.26*cock-.46*cut));
    return ['Palm',Q(.09-.17*rise+.54*join+.37*pray-.65*cock+1.04*cut,
      d*(-.37+.49*rise-1.595*join-1.105*pray+.4*cock+.34*cut),d*(-.24-.51*rise+.78*join+.27*pray-.45*cock))];
  }
  if (cast.kind==='ORBIT') {
    const keys = [ease(t,.04,.51),ease(t,1.41,3.45),ease(t,4.7,5.65),ease(t,6.31,7.33),
      ease(t,8.67,9.58),ease(t,12.20,12.57),ease(t,12.80,13.20)];
    const key = (...v) => v.reduce((n,x,i) => i ? lerp(n,x,keys[i-1]) : x,0);
    hand.set(d*(lead ? key(.39,.47,.754,.091,.046,.409,.467,.445) : key(.39,.39,.754,.091,.026,.427,.411)),
      lead ? key(.86,1.235,1.13,1.033,.756,1.087,1.12,1.235) : key(.86,.78,1.13,1.033,.965,.7,.68),
      lead ? key(.36,.302,.206,.465,.565,.407,.646,.612) : key(.36,.27,.206,.465,.508,-.252,-.309));
    const rot = lead ? Q(key(0,-.28,-.73,.18,2.74,-.14,.095,-.14),
      key(0,-.74,.81,1.39,.16,.17,.19,.17)-.355*ease(t,10.79,12.21),key(0,.42,.69,-.07,.025,.04,-.21,.04))
      : Q(key(0,-.18,-.73,.18,.08,-.38,-.51),key(0,.32,-.81,-1.39,-.24,.66,.72),key(0,-.9,-.69,.07,1.48,-1.34,-1.63));
    return [lead ? t<9.31 ? 'Palm' : t>=12.43 && t<13 ? 'Flick' : 'Pinch' : t<9.14 ? 'Palm' : 'Fist',rot];
  }
  const raise = ease(t,.04,.45), load = wave(t,1.65,2.31,2.6), launch = ease(t,2.24,2.6);
  if (lead) {
    hand.set(-.532+.173*raise-.032*load+.088*launch, .812+.191*raise+.163*load+.077*launch,
      .244+.197*raise-.102*load+.128*launch);
    return ['Index',Q(-.12*load+1.644*launch,-.14*raise-.32*launch,.078*raise*(1-launch))];
  }
  hand.set(.394+.151*raise+.041*launch,.855-.109*raise-.059*launch,.361-.189*raise-.291*launch);
  return ['Palm',Q(-.63*raise+.26*launch,.34*raise+.52*launch,-1.22*raise-.56*launch)];
}

function poseArm(rig, arm, a) {
  const { k, nodes } = rig;
  const { s, dt, t, intro, attack, sign, p, seat, swing, guarding, hit, air, wind, drive,
    breath, step, wobble, dazed, laugh } = a;
  const { tag, d, home, crook, origin, upper, soft, wrist, hip, lotus, hand, elbow, rotation } = arm;
  const lead = sign===d || s.guard==='BOTH';
  const h = home.clone(), b = crook.clone(), turn = arm.turn.clone();
  const sway = sin(t*3.1+d), rest = !intro && !attack && !guarding;
  let shape = null, autoBend = true;
  h.y += .015*breath;
  h.z += .014*sway;
  b.x += .009*d*breath;
  b.y += .012*breath;
  if (lotus) {
    lotus.visible = seat>.49;
    lotus.scale.setScalar(1);
  }
  hip.position.y = arm.hipY-a.lift;
  hip.scale.setScalar(lotus?.visible ? .05 : 1);
  hip.rotation.x = -.44*air+.13*step*d;
  hip.rotation.z = .25*air*d;
  if (a.mirror && k!==4) {
    shape = mirrorHand(a,d,h,turn);
  } else if (s.surge) {
    const [name, q] = castHand(s.surge,d,h);
    shape = name;
    turn.copy(q);
  } else if (k===4) {
    // Keep this form on all fours. The torso, not a detached fist, lunges.
    h.add(V(-.046*step,.085*wind+.275*air,.103*step*d+.094*drive+.119*air));
    b.add(V(.06*d*wind,.08*wind+.111*air,.04*step*d+.083*air));
    autoBend = false;
  } else if (seat>.49 || laugh) {
    h.set(d*(laugh ? .231 : .138),.649+.029*sin(24*t),laugh ? .363 : .421);
    turn.copy(Q(0,-d*2.64,-d*1.79));
    shape = 'Palm';
  } else if (s.hugProgress>0) {
    const gather = ease(p,.62,1);
    h.set(d*(.876+.058*ease(p,0,.41)-.776*gather),1.09+.101*ease(p,0,.41)-.037*gather,.126+.525*gather);
    turn.copy(Q(0,-d*(.149+1.38*gather),-d*1.344));
    shape = 'Palm';
  } else if (guarding) {
    const high = s.guardPart==='HEAD' ? 1.338 : s.guardPart==='CHEST' ? 1.072 : .82;
    const tx = s.guardPart==='LEFT' ? -.113 : s.guardPart==='RIGHT' ? .113 : 0;
    h.set(d*.098+tx,high+.008*breath,high<1 ? .552 : .425);
    b.set(d*.354+tx*.33,high-.204,high<1 ? .364 : .294);
    turn.copy(Q(0,0,.381*d));
    shape = 'Fist';
    autoBend = false;
  } else if (attack) {
    if (lead) {
      const dip = swing && s.windmillBeat===2, smash = swing && s.windmillBeat===3;
      const sweep = s.dodge==='DUCK' || swing && !dip && !smash;
      const load = dip ? V(.42*d,.651,.341) : smash ? V(.39*d,1.668,.11) :
        V((sweep ? .79 : .448)*d,1.128,.13);
      const reach = arc(drive), x = s.guard==='FRONT' ? .20*d : .35*d;
      h.lerp(load,ease(p,0,.43)).lerp(V(x,1.22,.808),drive);
      h.x += d*(sweep ? .165 : .025)*reach;
      h.y += reach*(dip ? -.134 : smash ? .121 : .061);
      h.z += reach*(sweep ? .151 : .053);
      turn.copy(Q(reach*(dip ? -.64 : smash ? .61 : .08),0,-d*(.379+1.05*drive)));
      shape = k===6 || k===12 ? 'Palm' : 'Fist';
    } else {
      h.set(d*.245,1.276,.346).lerp(V(d*.596,.968,.098),drive);
      turn.copy(Q(0,0,-d*.36));
      shape = 'Fist';
    }
  } else if (dazed || s.flight>0 || hit.shock>.1) {
    const flail = s.flight>0 ? .74+.17*sin(t*17) : dazed ? .52+.16*wobble : .77*hit.shock;
    h.lerp(V(d*.773,1.198+d*.088*wobble+hit.lift,-.089),flail);
    turn.copy(Q(0,0,-d*flail));
    shape = 'Palm';
  } else if (intro && s.level===21 && p>.5 && p<.78) {
    const close = ease(p,.55,.69);
    h.set(d*(.703-.612*close),1.133-.099*close,.321+.131*close);
    turn.copy(Q(.11,-d*1.46*close,-d*.45*(1-close)));
    shape = 'Palm';
  } else if (s.taunting || intro && (k===1 || k===6 || k===10 || k===11) && p<.54) {
    const seal = k===1 && !s.boss;
    h.set(d*(seal ? .092 : .205-.094*breath),1.014+.077*breath,.47);
    turn.copy(Q(.21,-1.54*d,-.19*d));
    shape = 'Palm';
  } else if (intro && k===5 && p<.4) {
    h.set(d*(.67+.121*cos(p*17)),1.14+.31*d*sin(p*17),.198);
    turn.copy(Q(0,0,-d*.72));
    shape = 'Palm';
  } else if ((intro && p<.83 && (k===9 || k===1) || s.page==='HOME' && t%8<1.6) && d<0) {
    h.set(d*(.56+.116*sin(9*t)),1.326+.027*cos(9*t),.242);
    turn.copy(Q(0,0,-d*.58*sin(9*t)));
    shape = 'Palm';
  } else if (s.moodVisible && s.mood==='ANGRY') {
    h.set(d*.219,1.12+.023*sin(12*t),.397);
    turn.copy(Q(0,0,-d*.41));
    shape = 'Fist';
  } else if (s.moodVisible && s.mood==='WEAK') {
    h.set(d*.496,.662-.043*breath,.148);
    turn.copy(Q(0,d*.71,-d*2.69));
    shape = 'Palm';
  } else {
    autoBend = false;
    if (k===5 && (s.opening || s.weak || s.armorPart)==='CHEST') {
      h.set(.108*d,.788+.009*breath,.534+.006*breath);
      autoBend = true;
    }
    if (rest && k===1 && !s.boss && s.page==='PLAY') {
      h.set(d*.283,1.128+.021*sway,.377);
      turn.copy(Q(0,0,-d*.36));
      shape = 'Fist';
      autoBend = true;
    }
  }
  if (h.z>.24 && h.y>.54 && h.y<1.129 && abs(h.x)<.348) {
    h.z = max(h.z,.51-.78*max(h.y-.79,0)-.93*h.x*h.x);
  }
  if (autoBend) hinge(b,origin,h,d,.325);
  if (a.mirror?.tracking) shape = trackArm(rig,arm,h,b,turn) || shape;
  const alpha = damp(dt,attack || a.mirror ? 74 : 25);
  hand.lerp(h,alpha);
  if ((k===7 || k===10 || k===11) && abs(hand.z)<.34)
    hand.x = d*max(abs(hand.x),.557-.3*(hand.z/.38)**2);
  elbow.lerp(b,alpha);
  rotation.slerp(turn,alpha);
  segment(upper,origin,elbow,arm.axis,.31,0);
  segment(wrist,elbow,hand,arm.axis,.31,0);
  soft.position.copy(elbow);
  axis.subVectors(elbow,origin).normalize().add(dir.subVectors(hand,elbow).normalize()).normalize();
  soft.quaternion.setFromUnitVectors(arm.axis,axis);
  const shown = nodes[shape+tag] || arm.rest;
  for (const mesh of arm.options) mesh.visible = mesh===shown;
  shown.position.copy(hand);
  shown.quaternion.copy(rotation);
  if (rig.extra) {
    const up = nodes['RiftUpper'+tag], fore = nodes['RiftLower'+tag];
    h.set(d*(.664+.014*sway),.629-.038*d+.021*breath,.381);
    if (s.surge) {
      const wide = ease(s.surge.age,6.78,10.15), flare = ease(s.surge.age,10.15,10.67);
      h.set(d*(.49+.285*wide+.097*flare),.622-.15*wide+.16*flare+.03*sway,.407-.24*wide+.067*flare);
    } else if (attack && lead) {
      h.lerp(V(d*.84,.66,.18),wind).lerp(V(.20*d,.815,.66),drive);
    } else if (dazed) h.set(.54*d,.285+.024*sway,.293);
    arm.extraHand.lerp(h,alpha);
    hinge(b,up.position,arm.extraHand,d,.34);
    segment(up,up.position,b,front,.34,2);
    segment(fore,b,arm.extraHand,front,.34,2);
  }
}

function companion(rig, a) {
  const { rika, nodes } = rig;
  const { s, t, dt, pos, breath } = a;
  rika.visible = !a.dazed && !s.flight && !s.rescue && !s.domain;
  if (!rika.visible) return;
  const cast = s.surge, firing = cast ? ease(cast.age,2.24,2.60) : 0;
  if (s.rikaAssist) rig.rikaSide = s.guard==='LEFT' ? -1 : 1;
  const side = rig.rikaSide;
  const reach = s.rikaAssist ? ease(s.threat,.42,.95) : 0;
  const wind = s.rikaAssist ? wave(s.threat,.18,.45,.70) : 0;
  const x = rig.rikaX = lerp(rig.rikaX ?? side,side,damp(dt,15));
  rika.scale.setScalar(.767);
  rika.position.copy(pos).add(V(x*(.75+.09*firing),1.17+.027*breath+.09*firing,-.5-.30*(1-x*x)+.20*reach+.22*firing));
  rika.rotation.set(.029*breath+.12*reach,-x*(.377+.15*reach-.18*firing),-.042*x*sin(1.42*t),'YXZ');
  nodes.RikaHead.rotation.set(-.076+.031*breath+.114*reach,.087*x,0);
  nodes.RikaJaw.position.copy(nodes.RikaHead.position).add(V(0,.056,.071).applyQuaternion(nodes.RikaHead.quaternion));
  nodes.RikaJaw.rotation.set(-.13+.034*breath+.12*wind+.24*reach+.25*firing,.087*x,0);
  nodes.RikaTail.rotation.set(0,.207*sin(1.29*t),.103*sin(1.78*t)-.087*x);
  for (const tag of tags) {
    const d = tag==='L' ? -1 : 1, lead = d===side;
    const up = nodes['RikaUpper'+tag], fore = nodes['RikaFore'+tag], hand = nodes['RikaHand'+tag];
    const h = V(d*.461,-.473+.029*sin(2.17*t+d),.265), b = V();
    if (lead) h.lerp(V(d*.59,.272,.476),wind).lerp(V(d*.20,.062,.681),reach);
    if (cast) h.lerp(lead ? V(d*.84,-.142,-.207) : V(d*.475,-.018,.758),ease(cast.age,0,.47));
    hinge(b,up.position,h,d,.373,.424);
    segment(up,up.position,b,down,.373,1);
    segment(fore,b,h,down,.424,1);
    hand.position.copy(h);
    hand.rotation.set(-.13-.79*reach-1.5*wind-1.1*firing,.067*d,.118*d*breath);
    if (cast && !lead || s.rikaAssist && lead) s.rikaPalm = hand.localToWorld(V(0,-.095,.031));
  }
}

function orbitDefeat(rig, s) {
  const active = s.phase==='VICTORY' && s.won && !s.training && s.phaseTime>=.72;
  rig.legs.visible = rig.fallen.visible = active;
  rig.body.visible = !active;
  if (!active) return;
  const u = clamp((s.phaseTime-.82)/.7,0,1), drift = ease(u,0,1);
  const bounce = .039*sin(PI*clamp((s.phaseTime-1.52)/.19,0,1));
  rig.legs.position.z = .065;
  rig.fallen.position.set(.815*drift,.879+.146*u-.755*u*u+bounce,.065-.41*drift);
  rig.fallen.rotation.set(-.5*PI*ease(u,0,.926)+bounce*1.4,-1.47*ease(u,0,.758),0,'YXZ');
}

function sockets(targets, k, body, shape, lift, armor) {
  const profile = profiles[k] || pear;
  for (let i=0; i<zones.length; ++i) {
    const part = zones[i], point = targets[part].fromArray(profile[i]);
    point.z -= shape[i]*dentDepth[i];
    if (i<3) point.y += shape[5]*.063-lift;
    if (part===armor) point.z += .023;
    if (body) point.applyMatrix4(body.matrixWorld);
  }
}

function conjunction(rig, s) {
  if (s.phase!=='INTRO' || s.level!==21 || rig.k===10) {
    if (rig.flare) rig.flare.visible = false;
    return;
  }
  if (!rig.flare) {
    const material = new THREE.ShaderMaterial({
      blending: THREE.AdditiveBlending, transparent: true, depthWrite: false,
      uniforms: { pulse: {value:0} },
      vertexShader: `varying vec2 point;
        void main(){ point=2.*uv-1.; gl_Position=projectionMatrix*modelViewMatrix*vec4(position,1.); }`,
      fragmentShader: `varying vec2 point;
        uniform float pulse;
        void main(){
          float r=length(point);
          float ray=exp(-36.*abs(point.y)-3.*abs(point.x));
          float halo=exp(-9.*r*r);
          float edge=exp(-70.*abs(r-.52));
          vec3 light=vec3(.74,.31,1.)*(halo+.59*edge)+vec3(1.,.83,1.)*(ray+halo*halo);
          gl_FragColor=vec4(light,pulse*(1.-smoothstep(.78,1.,r)));
        }`
    });
    rig.flare = new THREE.Mesh(new THREE.PlaneGeometry(1,1),material);
    rig.root.add(rig.flare);
  }
  const phase = s.phaseTime-(s.phaseTime<10 ? 7.5 : 11.67);
  rig.flare.visible = phase>-.62 && phase<.72;
  rig.flare.material.uniforms.pulse.value = wave(phase,-.62,0,.72);
  rig.flare.position.set(0,.858,.44);
  rig.flare.scale.setScalar(.21+2.26*ease(phase,-.62,.72));
}

const dentDepth = [.188,.112,.112,.075,.145];
function releaseMirror(rig) {
  relaxFace(rig);
  resetLegs(rig);
  rig.mirror = null;
}

function animate(rig, s, dt, time, hit) {
  const pose = poseBody(rig,s,dt,time,hit);
  kitState(rig,s);
  expression(rig,pose);
  for (const mesh of rig.soft) for (let i=0; i<6; i++) mesh.morphTargetInfluences[i] = hit.shape[i];
  for (const arm of rig.arms) poseArm(rig,arm,pose);
  if (pose.mirror && rig.arms.length) {
    poseLegs(rig,pose.mirror.tracking);
    if (rig.legRig) {
      const feet = rig.legRig.feet ??= [V(),V()];
      rig.legRig.legs.forEach((leg,i) => leg.foot.getWorldPosition(feet[i]));
      s.mirror.feet = feet;
    } else s.mirror.feet = null;
  }
  if (rig.rika) companion(rig,pose);
  if (rig.fallen) orbitDefeat(rig,s);
  conjunction(rig,s);
  return pose;
}

export class Fighter {
  constructor(scene) {
    this.scene = scene;
    this.cache = new Map();
    this.pending = new Set();
    this.failed = new Set();
    this.waves = [];
    this.clock = 0;
    this.targets = Object.fromEntries(zones.map(name => [name,V()]));
  }

  // Retain a few recent rigs for rematches and transformations. Asynchronous
  // completion never changes the live opponent until the next snapshot.
  request(k, boss, kit) {
    const key = [k,boss,kit].join('/');
    if (this.cache.has(key)) {
      const found = this.cache.get(key);
      this.cache.delete(key);
      this.cache.set(key,found);
      return found;
    }
    if (!this.pending.has(key) && !this.failed.has(key)) {
      this.pending.add(key);
      loadRig(k,boss,kit).then(rig => {
        this.cache.set(key,rig);
        if (this.cache.size > 4) {
          for (const [id,old] of this.cache) {
            if (old===this.current || old===this.twin || old===rig) continue;
            this.cache.delete(id);
            dispose(old.root);
            break;
          }
        }
      }).catch(error => {
        this.failed.add(key);
        console.error('Failed to load fighter',key,error);
      }).finally(() => this.pending.delete(key));
    }
    return this.cache.get(key);
  }

  update(s, dt, time) {
    s.knockout = finishShot(s);
    const boss = ['ECHO','RIFT','ORBIT'].includes(s.boss) ? s.boss : null;
    const merge = s.phase==='INTRO' && s.level===21 && !boss;
    const fused = merge && s.phaseTime>=7.5 && s.phaseTime<11.67;
    const k = fused ? 11 : s.foe>=1 && s.foe<=12 ? Number(s.foe) : 1;
    const kit = s.maxArmor && suits.includes(s.level) ? 'kit'+s.level+(s.altArmor ? 'alt' : '') : '';
    const rig = this.request(k,boss,kit);
    const twin = merge && s.phaseTime<7.5 ? this.request(10,null,'') : null;
    if (merge && s.phaseTime>5 && s.phaseTime<7.5) this.request(11,null,'');
    if (s.transforming && s.switchTo>=1 && s.switchTo<=12) this.request(s.switchTo,null,'');
    if (this.twin!==twin) {
      this.twin?.root.removeFromParent();
      if (twin) this.scene.add(twin.root);
      this.twin = twin;
    }
    s.targets = this.targets;
    s.indexTip = s.orbitTip = s.rikaPalm = null;
    const halted = s.page==='PAUSE' || s.resuming || s.breach>0;
    dt = halted ? 0 : clamp(dt,0,.1);
    this.clock += dt;
    if (this.current !== rig || this.fight !== s.fightId) {
      if (this.current) {
        if (this.current.mirror) releaseMirror(this.current);
        this.scene.remove(this.current.root);
      }
      if (rig) this.scene.add(rig.root);
      this.current = rig;
      this.fight = s.fightId;
      this.lastHit = s.hitId;
      this.waves.length = 0;
      if (rig) {
        rig.rikaX = rig.rikaSide = 1;
        rig.lift = 0;
      }
      dt = 1;
    }
    if (!rig) {
      sockets(this.targets,k,null,[0,0,0,0,0,0],0,null);
      return;
    }
    rig.root.visible = !s.hideFighter;
    if (s.hitId !== this.lastHit) {
      this.lastHit = s.hitId;
      if (s.hitId) {
        const type = s.hitMotion || s.hitType;
        const hook = type==='HOOK', upper = type==='UPPER', heavy = s.hitType==='CHARGE' || s.hitCritical;
        this.waves.push({
          age:.024, zone:max(0,zones.indexOf(s.hitPart)), hook, upper,
          power:s.hitBlocked ? .19 : heavy ? 1 : clamp((s.hitPower || 1)*.35,.51,1),
          rate:heavy ? .81 : type==='JAB' ? 1.22 : 1, sign:(s.punchLeft ? -1 : 1)*(hook ? -.96 : .57)
        });
      }
    }
    const hit = impact(this.waves,dt,s);
    const a = animate(rig,s,dt,this.clock,hit);
    if (twin) {
      twin.root.visible = !s.hideFighter;
      animate(twin,s,dt,this.clock,hit);
    }
    rig.body.updateWorldMatrix(true,false);
    sockets(this.targets,k,rig.body,hit.shape,a.lift,rig.plate?.visible ? s.armorPart : null);
    if (s.surge && rig.arms.length) {
      const left = rig.arms[0];
      const tip = point => rig.body.localToWorld(point.applyQuaternion(left.rotation).add(left.hand));
      if (boss==='ECHO') s.indexTip = tip(V(.063,.143,.011));
      if (boss==='ORBIT') s.orbitTip = tip(rig.nodes.FlickL.visible ? V(.015,.087,.125) : V(.018,.126,.051));
    }
  }
}
