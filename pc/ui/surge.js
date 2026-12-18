import * as THREE from 'three';
import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js';

// All curves are sampled from BossSurge.age. They stop with the fight and do
// not replay effects on a dropped frame, a pause or a window focus change.
const { sin, cos, PI, max, min } = Math;
const clamp = x => min(1, max(0, x));
const ease = (t, a, b) => {
  const u = clamp((t - a) / (b - a));
  return u * u * (3 - 2 * u);
};
const pulse = (t, a, b, c, d) => ease(t, a, b) * (1 - ease(t, c, d));
const v = (x, y, z) => new THREE.Vector3(x, y, z);
const add = (p, x, y, z) => v(x + p.x, y + p.y, z + p.z);
const mix = (from, to, t) => v().lerpVectors(from, to, t);
const forward = v(0, 0, 1);
const up = v(0, 1, 0);
const tilt = .098; // Plane used to cut both halves of the supplied shrine.
const roll = angle => new THREE.Quaternion().setFromAxisAngle(forward, angle);

export function surgeAim(s) {
  const a = s.surge;
  if (!a) return .91;
  const start = a.retreating ? ease(a.retreatAge, 0, .86) : 1;
  const rise = a.kind === 'RIFT' ? ease(a.age, 6.78, 10.15) : 0;
  return .91 + (.17 * start + .55 * rise) * (1 - ease(a.outro, .20, 1));
}

// Shared with the actor. The altar, fingers and character use the same
// transition into the wider framing needed for a fixed desktop camera.
export function surgePose(s) {
  const a = s.surge;
  if (!a) return v(0, 0, 0);
  const t = a.age;
  const step = a.retreating ? ease(a.retreatAge, .14, .68) : 1;
  const k = 1 - ease(a.outro, .21, 1);
  const side = a.kind === 'ORBIT' ? -1 : 1;
  const pos = v(side * .225 * step, 0, -.46 * step);
  if (a.kind === 'RIFT') {
    pos.lerp(v(0, 0, -2.22), ease(t, 5.94, 8.97));
    pos.y = 1.48 * ease(t, 6.78, 10.15);
    const leap = ease(a.finaleAge, 1.985, 2.36);
    pos.add(v(-1.14 * leap, .48 * sin(PI * leap) + .11 * leap, .10 * leap));
  } else if (a.kind === 'ORBIT') {
    pos.lerp(v(0, 0, -1.33), ease(t, .89, 3.23));
    pos.z -= .415 * ease(t, 12.75, 14.07);
    pos.y = (.157 + .018 * sin(t * 2.38)) * ease(t, 1.8, 4);
  } else {
    pos.lerp(v(.88, 0, -2.13), ease(t, 1.61, 2.5));
  }
  // A lost defence cuts to the caster after the shockwave has cleared.
  if (a.failed && a.kind !== 'RIFT') {
    pos.lerp(v(.04, -.22, .85), pulse(a.finaleAge, .575, .83, 1.53, 2.05));
  }
  return pos.multiplyScalar(k);
}

const sets = {
  RIFT: 'night cut seal altar storm pale gates ash gather streaks cleave fault rubble ink sever_l sever_r altar_l altar_r night_l night_r',
  ORBIT: 'void glacier ink azure scarlet tide flame blue red splash junction purple arcs iris halo lens nova implosion orbit_embers',
  ECHO: 'abyss deck debris beam counter seed wake bloom clash shards rupture pressure backwash overload echo_embers'
};
const casts = {
  RIFT: ['cast_cross', 'cast_slice', 'cast_lattice'],
  ORBIT: ['cast_pull', 'cast_push', 'cast_violet'],
  ECHO: ['cast_echo']
};

// The PC version always has an opaque virtual sky behind the cut. The sun
// and the star field are fixed to that sky, independent of the two shells.
function eclipse() {
  const mat = new THREE.ShaderMaterial({
    side: THREE.BackSide,
    depthWrite: false,
    vertexShader: `
      varying vec3 direction;
      void main(){
        direction = position;
        gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.);
      }`,
    fragmentShader: `
      varying vec3 direction;
      void main(){
        vec3 d = normalize(direction);
        vec2 p = d.xy - vec2(.0, .17);
        float r = length(p);
        float edge = abs(r - .118);
        float disc = smoothstep(.115, .119, r);
        float rays = 1. + .19 * sin(47. * atan(p.y, p.x) + 5. * r);
        vec3 night = vec3(.005,.009,.039) + vec3(.08,.15,.33) * exp(-5. * abs(p.y+.19));
        vec2 cell = d.xy * 173.;
        float hash = fract(sin(dot(floor(cell), vec2(17.15, 37.89))) * 4956.8);
        float stars = step(.971,hash) * (1. - smoothstep(.0,.18,length(fract(cell)-.5)));
        vec3 horizon = night + vec3(.74,.81,1.) * stars;
        vec3 corona = vec3(.97,.125,.04) * exp(-edge * 17.) * rays;
        vec3 rim = vec3(2.,1.16,.83) * exp(-edge * 337.);
        gl_FragColor = vec4(mix(vec3(.004,.001,.008), horizon + corona, disc) + rim, 1.);
        #include <colorspace_fragment>
      }`
  });
  const obj = new THREE.Mesh(new THREE.SphereGeometry(11, 36, 20), mat);
  obj.renderOrder = -20;
  return obj;
}

export class SurgeFx {
  constructor(scene, camera) {
    this.camera = camera;
    this.root = new THREE.Group();
    this.root.name = 'NaiQuan / Boss techniques';
    scene.add(this.root);
    this.loader = new GLTFLoader();
    this.pool = new Map();
    this.sky = eclipse();
    this.sky.visible = false;
    this.root.add(this.sky);
    this.muzzle = null;
    this.lastBoss = null;
  }

  // Cache the models across bouts. Copy only Object3D transforms for effects
  // such as the storm that need multiple simultaneous instances of a mesh.
  load(name) {
    let batch = this.pool.get(name);
    if (batch) return batch;
    batch = { used: 0, nodes: [] };
    this.pool.set(name, batch);
    this.loader.load('../assets/arena/' + name + '.glb', gltf => {
      const model = gltf.scene;
      model.visible = false;
      model.traverse(node => {
        if (!node.isMesh) return;
        const mat = node.material;
        mat.toneMapped = false;
        mat.fog = false;
        if (name === 'surge_night') mat.transparent = false;
        if (mat.transparent) {
          mat.depthWrite = false;
          mat.forceSinglePass = true;
          node.renderOrder = name.startsWith('surge_sever_') ? 2 : 1;
        }
      });
      this.root.add(model);
      batch.nodes.push(model);
    }, undefined, error => console.warn('Effect unavailable', name, error));
    return batch;
  }

  put(name, pos, x, y = x, z = x, angle = 0, pitch = 0) {
    if (!(min(x, y, z) > .001)) return;
    const batch = this.load(name);
    if (!batch.nodes.length) return;
    if (batch.used === batch.nodes.length) {
      const clone = batch.nodes[0].clone();
      batch.nodes.push(clone);
      this.root.add(clone);
    }
    const node = batch.nodes[batch.used++];
    node.visible = true;
    node.position.copy(pos);
    node.scale.set(x, y, z);
    node.rotation.set(pitch, 0, angle, 'ZXY');
    return node;
  }

  disc(name, pos, r, angle = 0, pitch = 0) {
    return this.put('surge_' + name, pos, r, r, r, angle, pitch);
  }

  update(s, dt, time) {
    for (const batch of this.pool.values()) {
      for (let i = 0; i < batch.used; i++) batch.nodes[i].visible = false;
      batch.used = 0;
    }
    this.sky.visible = false;
    if (!['PLAY', 'PAUSE'].includes(s.page)) return;
    const a = s.surge;
    const boss = a?.kind || s.boss;
    if (boss !== this.lastBoss || this.training !== s.training) {
      this.lastBoss = boss;
      this.training = s.training;
      if (sets[boss]) {
        for (const name of casts[boss]) this.load(name);
        if (!s.training) for (const name of sets[boss].split(' ')) this.load('surge_' + name);
      }
    }
    if (!a || a.retreating) {
      this.muzzle = null;
      if (!a) this.volley(s);
      return;
    }
    const pos = surgePose(s);
    if (a.kind === 'RIFT') this.shrine(a, pos);
    if (a.kind === 'ORBIT') this.orbit(a, pos, s.orbitTip);
    if (a.kind === 'ECHO') this.echo(a, pos, s.indexTip, s.rikaPalm);
  }

  volley(s) {
    if (!(s.qte > 0 && s.window > 0) || s.rikaAssist || s.rageAttack || s.ropeAttack) return;
    const boss = casts[s.boss];
    const p = 1 - s.qte / s.window;
    const u = (p - .055) / (s.readRing ? .685 : .825);
    if (u <= 0 || u >= 1 || (boss && s.castIndex == null)) return;
    if (!boss && (s.foe < 1 || s.foe > 12 || s.training)) return;
    const name = boss ? boss[min(s.castIndex, boss.length - 1)] : 'strike_' + s.foe;
    const chest = s.targets?.CHEST || v(0, 1, 0);
    const small = !boss && (s.foe === 2 || s.foe === 3);
    const spin = (s.boss === 'ORBIT' ? [5.7, -3.8, 7.6][s.castIndex] : -.78) * u;
    const radius = (boss ? .21 : .15) * Math.sqrt(sin(PI * u));
    for (const side of [-1, 1]) {
      if (s.guard !== 'BOTH' && s.guard !== (side < 0 ? 'LEFT' : 'RIGHT')) continue;
      const at = add(chest, side * (small ? .38 : .59 - .095 * u),
        small ? -.21 : .06 + .12 * sin(PI * u), .07 + .44 * u);
      const mesh = this.put(name, at, radius, radius, radius, spin * side);
      if (mesh && side < 0) mesh.rotateY(PI - .2);
    }
  }

  shrine(a, pos) {
    const t = a.age, end = a.finaleAge, hit = end - 1.90;
    const rise = ease(t, 6.78, 10.15);
    const fade = 1 - ease(a.outro, .21, 1);
    const roof = hit > .085 ? v(0, 1.48, -2.22).multiplyScalar(fade) : pos;
    const hands = add(roof, 0, 1.09, .56);
    const opening = ease(hit, .085, a.failed ? .88 : .69);
    this.sky.position.set(0, 1.25, 2.25);
    this.sky.visible = true;
    if (opening > 0) {
      this.split(roof, opening);
      return;
    }
    this.disc('night', v(0, 1.25, 1.81), 1);
    const gates = pulse(t, 5.39, 5.95, 8.68, 10.39);
    this.put('surge_gates', add(roof, 0, .48, -1.71), .38 + 2.3 * ease(t, 5.54, 7.89), 4.1 * gates, 1);
    const blood = ease(t, 9.62, 10.85);
    const shadow = 1 - ease(t, .55, 2.85);
    const swirl = shadow + blood * (1 - ease(end, .1, 1.35));
    this.disc('storm', add(roof, 0, .48, -1.56), swirl, -t * .134);
    const w = ease(t, 6.78, 8.53);
    this.put(t < 10.38 ? 'surge_pale' : 'surge_altar', roof, w, .26 * w + .74 * rise, w);
    const flare = pulse(t, 1.03, 1.64, 2.69, 3.56) + pulse(t, 4.92, 5.56, 6.86, 7.26);
    this.put('surge_cut', hands, .882 * flare, .172 * flare, .172 * flare, .019);
    const smoke = (shadow + ease(t, 9.18, 10.55)) * (1 - ease(end, .07, 1.27));
    this.put('surge_ash', add(roof, 0, .96, .43), 1.8 * smoke, 1.47 * smoke, .78 * smoke, t * .47);
    this.disc('seal', add(roof, 0, .86, -.47), 1.18 * blood * (1 - ease(end, .32, 1.52)), t * .43);
    this.disc('seal', add(roof, 0, .019, 0), blood, -t * .57, -PI / 2);
    if (t < 10.76) return;
    if (end < .21) this.storm(a, hands);
    if (end < 0) return;

    // Last stroke is cinematic. The ten timed responses have already ended.
    const focus = add(roof, .11, 1.12, .59);
    const draw = ease(end, .09, 1.30);
    const fire = end - 1.55;
    if (fire < 0) {
      const life = pulse(end, .04, .37, 1.31, 1.51);
      const radius = (1.79 - .99 * draw) * life;
      this.disc('gather', focus, radius, -end * (.71 + draw));
      this.disc('gather', add(focus, 0, .02, .12), radius * .63, 1.84 * end);
      this.put('surge_cut', focus, 2.97 * draw, .17 + .12 * draw, .29, PI / 2 - tilt);
      this.put('surge_cut', focus, 1.38 * life, .22 * life, .22);
      return;
    }
    const path = ease(fire, 0, .35);
    const travel = mix(focus, v(0, 1.25, 1.56), path);
    const intensity = 1 - ease(hit, .055, .193);
    this.put('surge_cleave', travel, (.046 + .31 * path) * intensity, 2.57 + 1.08 * path, .41, -tilt);
    this.disc('gather', travel, (.75 + .69 * path) * intensity, .17 - fire * .24);
    if (hit > -.067) this.disc('ink', v(0, 1.25, 1.85), 1);
    const reach = 3.94 * path;
    this.put('surge_fault', v(0, .01, roof.z + reach), 2.03 * path, 1, reach + .81);
    const h = sin(PI * ease(fire, .07, 1.24));
    this.put('surge_rubble', v(0, .67 * h, roof.z + reach), .85 + 1.43 * path, .04 + 1.93 * h, reach + .71);
  }

  // The pre-cut sky, crack rim and altar swing on a single inclined axis.
  // Keep the eclipse exposed as the two halves leave the frame.
  split(roof, opening) {
    const hinge = this.sky.position;
    for (const side of [-1, 1]) {
      const suffix = side < 0 ? '_l' : '_r';
      const edge = roll(-tilt).multiply(new THREE.Quaternion().setFromAxisAngle(up, -side * 1.15 * opening));
      const frame = edge.clone().multiply(roll(tilt));
      const sky = v(0, 0, -.44).applyQuaternion(frame).add(hinge);
      const landing = roof.clone().sub(hinge).applyQuaternion(frame).add(hinge);
      this.disc('night' + suffix, sky, 1)?.quaternion.copy(frame);
      this.disc('sever' + suffix, sky, 1)?.quaternion.copy(edge);
      this.disc('altar' + suffix, landing, 1)?.quaternion.copy(frame);
    }
  }

  storm(a, hands) {
    const latest = Math.floor((a.age - 10.76) / .083);
    const cuts = [.61, 1.02, .36, .92, .52, .81];
    const eye = this.camera.position;
    // Cosmetic blade density is independent of the ten scored prompts.
    for (let n = max(0, latest - 5); n <= latest; n++) {
      const start = 10.76 + n * .083;
      if (start >= 20.85) continue;
      const age = a.age - start;
      const side = n % 2 ? 1 : -1;
      const angle = side * (cuts[(n * 5 + Math.floor(n / 4)) % 6] + .35 * sin(n * 1.78));
      const rear = add(hands, side * (.74 + .58 * sin(n * 2.21)), .15 + .67 * cos(n * 1.49), -1.09);
      this.put('surge_streaks', rear, 3.53, 1.96 * pulse(age, 0, .038, .14, .4), 1, -angle + .64);
      if (age >= .211) continue;
      const run = ease(age, 0, .145);
      const edge = pulse(age, 0, .033, .14, .211);
      const lane = side * (.21 + .1 * cos(n * 1.13));
      const target = add(eye, -sin(angle) * lane, .055 + cos(angle) * lane, -.91);
      const p = mix(hands, target, run);
      p.x += side * .113;
      this.put('surge_streaks', p, .51 + 2.77 * run, .84 * edge, .81, angle + .064 * (1 - run));
      if (n % 3 === 0) this.put('surge_cut', add(p, 0, .064 * side, -.015), .48 + 2.6 * run, edge * .33, .3, angle);
    }
  }

  converge(t, pos, meet) {
    const u = t - 7.33;
    if (t < 1.22 || u > 1.94) return;
    const bank = pulse(u, -1.32, -.49, -.37, .26);
    const angle = .73 * bank;
    const close = ease(u, -.76, .026);
    const crush = pulse(u, -.048, .17, .21, .56);
    const sink = ease(u, .30, .99);
    const apart = (.90 + .094 * bank - .63 * close - .104 * crush) * (1 - sink);
    const center = mix(add(pos, 0, 1.275 + .034 * sin(3.1 * t), .42), meet, ease(u, -.94, -.04));
    for (const side of [-1, 1]) {
      const blue = side === 1;
      const age = t - (blue ? 1.22 : 2.46);
      const life = ease(age, 0, .56) * (1 - sink);
      if (life < .005) continue;
      const palm = add(pos, .43 * side, 1.16, .37);
      const parked = add(center, apart * cos(angle) * side, apart * sin(angle) * side, .104 * bank * side);
      const p = mix(palm, parked, ease(age, .07, 1.05));
      const outer = (.143 + .377 * ease(age, .028, 1.24) - .159 * close + .071 * crush)
        * life * (1 + .034 * sin(5.75 * t + side));
      const spin = age * (blue ? -1.31 : 1.59);
      this.put(blue ? 'surge_azure' : 'surge_scarlet', p, outer * (1 - .43 * crush),
        outer * (1 + .26 * crush), outer * (1 + .19 * crush), spin * (1 - .86 * crush) + angle, .264 * sin(age * 2.7));
      this.disc(blue ? 'tide' : 'flame', p, outer * 2.48 * (1 - ease(u, -.24, .10)),
        angle + .073 * sin(3.74 * t + side), .124 * sin(age * 3.21));
      this.disc(blue ? 'blue' : 'red', p, outer * (1 - ease(age, .024, .67)), spin);
    }
    if (u < -.12) return;
    const rim = pulse(u, -.09, .21, .45, .99);
    const span = (1.04 + .32 * ease(u, .14, .79)) * rim;
    this.put('surge_splash', meet, span * (.84 + .38 * u), span, span, angle, .62 * u);
    this.disc('lens', add(meet, 0, 0, .17), .81 * pulse(u, -.086, .07, .12, .38));
    const swirl = pulse(u, -.10, .37, .85, 1.71);
    this.disc('junction', add(meet, 0, 0, .17 * swirl), (.765 + .035 * sin(23 * u)) * swirl, 2.91 * u);
  }

  orbit(a, pos, finger) {
    const t = a.age, fuse = t - 7.33, fire = t - 12.75;
    this.disc('void', v(0, 1.23, -.62), 1);
    if (t >= 12.04 && t < 12.89) this.disc('ink', v(0, 1.25, 1.88), 1);
    else this.disc('glacier', v(0, -.006, -.62), 1);
    const meet = add(pos, 0, 1.226 - .205 * ease(t, 6.32, 7.33), .621);
    this.converge(t, pos, meet);
    if (fuse < -.21) return;
    const toTip = ease(t, 8.66, 9.55);
    const center = mix(meet, finger || add(pos, -.13, 1.12, .86), toTip);
    const ignition = pulse(fuse, -.033, .28, 4.34, 4.70);
    const glint = ease(t, 9.15, 9.61) * ignition;
    const blink = .5 + .5 * cos(11.9 * t);
    if (fire < 0) {
      this.muzzle = null;
      const core = t < 12.03 ? (.142 - .111 * toTip + .008 * blink) * ignition : .017 + .004 * blink;
      this.disc('purple', center, core, -t * 4.3);
      this.disc('arcs', center, (.352 - .265 * toTip) * ignition, t * .93);
      this.disc('halo', center, 1.58 * core, t * .56, .28 * sin(5 * t));
      this.disc('lens', center, t < 12.03 ? glint * (.414 + .128 * blink) : .073 + .012 * blink, .041 * sin(t * 3.98));
      for (const k of [0, .5]) {
        const phase = (max(t - 9.08, 0) / 1.14 + k) % 1;
        this.disc('iris', center, (.163 + 1.04 * phase) * glint, t * (k ? -.29 : .43), .077 * sin(t));
      }
      return;
    }
    // Store the launch point once. Recoil must not pull the shot backwards.
    if (!this.muzzle) this.muzzle = center.clone();
    const ward = v(0, 1.05, 1.07);
    if (fire < .66) {
      const flash = (1 - ease(fire, .048, .43)) * (.091 + .909 * ease(fire, 0, .165));
      this.disc('nova', this.muzzle, .622 * flash, .41);
      this.disc('lens', this.muzzle, .981 * flash);
      this.disc('iris', this.muzzle, (.22 + .67 * ease(fire, 0, .44)) * flash, t * .42);
    }
    if (a.releaseAge < 0) {
      const u = clamp(fire / .75);
      const orb = mix(this.muzzle, ward, u * (.56 + .44 * u));
      const r = .024 + .235 * ease(u, 0, .52);
      this.disc('purple', orb, r, 8.1 * t);
      this.disc('arcs', orb, r * 1.7, -t * 2.3);
      this.disc('iris', orb, r * 1.43, t * 3.3);
      return;
    }
    if (a.failed && a.finaleAge >= .51) return this.rupture(a, ward);
    const fade = a.failed ? (1 + .29 * ease(a.finaleAge, 0, .23)) * (1 - ease(a.finaleAge, .24, .51))
      : 1 - ease(a.outro, .10, .84);
    const u = a.beatProgress;
    const beat = sin(PI * u);
    const recoil = a.resolved > 0 ? 1 - ease(a.answerAge, .012, .28) : 0;
    const r = (.259 - .047 * beat + .019 * recoil) * fade;
    this.disc('purple', ward, r, 8.1 * t);
    this.disc('arcs', ward, r * 1.7, -t * 2.3);
    this.disc('iris', ward, r * (1.43 + .48 * beat), t * 3.3, .32 * sin(5 * a.releaseAge));
    this.disc('halo', ward, (.29 + .047 * beat) * fade, 2.75 * t, .67 * cos(3.8 * t));
    this.disc('nova', ward, .43 * (1 - ease(a.releaseAge, .032, .46)), .216);
    if (!a.settling) {
      const side = a.guardSide;
      const toHand = add(ward, .307 * side, side ? -.038 : -.19, .021);
      const at = mix(ward, toHand, .56 * ease(u, 0, .96));
      this.disc('halo', at, (.214 + .32 * u) * pulse(u, 0, .21, .91, 1), t * 2.21, -.28 * side);
    }
    if (a.resolved > 0 && a.answerAge < .65) {
      const phase = a.answerAge / .65;
      const out = 1 - ease(phase, .12, .98);
      this.disc('lens', ward, .24 * (1 - ease(phase, .01, .27)), 2.398 * a.resolved);
      this.disc('iris', ward, (.31 + .52 * Math.sqrt(phase)) * out, 2.398 * a.resolved);
      if (a.lastSuccess) this.disc('halo', ward, (.30 + .34 * phase) * out, 2.398 * a.resolved, .18);
    }
  }

  rupture(a, pos) {
    const u = a.finaleAge - .51;
    if (u < 0 || u >= .86) return;
    const violet = a.kind === 'ORBIT';
    const sweep = 1 - (1 - u / .86) ** 2;
    const spin = (violet ? 1 : -1) * (.08 + .43 * sweep);
    const flat = 1 - ease(u, .193, .432);
    const radius = .21 + 1.07 * ease(u, 0, .241);
    this.put(violet ? 'surge_implosion' : 'surge_overload', pos, radius, radius * flat, radius * flat, spin * flat);
    if (u > .093) this.disc(violet ? 'orbit_embers' : 'echo_embers', add(pos, 0, 0, .19 * sweep), .08 + 1.90 * sweep, -spin);
    if (u < .41) this.disc(violet ? 'halo' : 'wake', pos, .13 + 4.1 * u, spin * 2, .12);
  }

  beam(from, to, r, spin, phase, counter) {
    const direction = to.clone().sub(from);
    const len = direction.length();
    if (len < .014 || r < .002) return;
    const axis = new THREE.Quaternion().setFromUnitVectors(forward, direction.normalize());
    const core = this.put(counter ? 'surge_counter' : 'surge_beam', mix(from, to, .5), r, r, len);
    core?.quaternion.copy(axis).multiply(roll(spin));
    for (let i = 0; i < (len > 1.28 ? 3 : 2); i++) {
      const u = (phase + i / 3) % 1;
      const width = min(r * (1.21 + .79 * u), len * .82) * pulse(u, 0, .16, .79, 1);
      if (width < r * .64) continue;
      this.disc(counter ? 'backwash' : 'pressure', mix(from, to, u), width)
        ?.quaternion.copy(axis).multiply(roll(spin * .52 + i * 2.4));
    }
  }

  echo(a, pos, finger, partner) {
    const t = a.age, fire = a.releaseAge;
    const load = ease(t, 1.65, 2.22);
    const aim = ease(t, 2.24, 2.60);
    const squeeze = pulse(t, 2.08, 2.48, 2.565, 2.68);
    const blast = pulse(fire, -.034, .064, .067, .36);
    const recoil = max(1 - ease(a.answerAge, 0, .23), .54 * (1 - ease(a.echoImpactAge, 0, .095)));
    const fade = a.failed ? 1 - ease(a.finaleAge, .375, .51) : 1 - ease(a.outro, .085, .65);
    this.disc('abyss', v(0, 1.23, -.62), 1);
    this.disc('deck', v(0, -.006, -.62), 1);
    const debris = this.disc('debris', v(0, -.006 + .077 * sin(t * 1.71) + .087 * blast, -.62), 1);
    if (debris) debris.rotation.y = .159 * sin(.43 * t);
    const impact = v(0, 1.09, 1.17);
    if (a.failed && a.finaleAge >= .51) return this.rupture(a, impact);

    const kindle = ease(t, .16, .47);
    const swell = pulse(t, 1.63, 2.018, 2.042, 2.39);
    const speed = t * 3 + load * 2.4 + squeeze * 1.12;
    const muzzle = finger || add(pos, -.30, 1.06, .76);
    const from = add(muzzle, 0, (.084 + .009 * sin(7 * t) + .049 * swell) * (1 - aim), .051 * sin(PI * aim));
    const feed = pulse(t, 1.48, 1.96, 2.582, 2.92);
    if (partner && feed > .01) {
      this.disc('seed', partner, .08 * feed, speed);
      for (let i = 0; i < 3; i++) {
        const u = (t * 1.53 + i / 3) % 1;
        const arc = sin(PI * u);
        this.disc('seed', add(mix(partner, from, u), .05 * arc, .225 * arc, -.09 * arc), .038 * arc * feed, speed + u);
      }
    }
    const size = .074 + .007 * sin(t * 8) * (1 - load) + .081 * load + .087 * swell - .098 * squeeze
      + .087 * blast - .049 * ease(fire, .09, .4);
    this.disc('seed', from, size * kindle * fade, -speed * 1.8);
    this.disc('wake', from, (.117 + .125 * load + .101 * swell - .17 * squeeze - .122 * ease(fire, .09, .40))
      * kindle * fade, speed, .49 * sin(t * 3));
    if (fire < 0) {
      this.disc('wake', from, (.326 - .231 * squeeze) * load, -speed * .58, .98);
      this.disc('bloom', from, (.142 + .032 * sin(5.71 * t) + .094 * load + .195 * swell) * kindle * (1 - squeeze), -.87 * t);
      return;
    }

    // Do not push the beam on a raw click. The counter advances only when
    // BossSurge has accepted the contact under its four-hit burst rule.
    const end = v(-.48, .88, 1.34);
    const entering = a.successes > 0 ? 1 : ease(fire, 0, .19);
    const hits = a.successes - (a.lastSuccess ? 1 - ease(a.answerAge, 0, .115) : 0);
    const back = clamp(hits / a.beats);
    const overrun = a.failed ? ease(a.finaleAge, 0, .44) : 0;
    const clash = mix(mix(from, end, entering * .75 * (1 - back)), impact, overrun);
    const phase = fire / .609;
    const accent = pulse(fire, .499, .609, .609, .889);
    const beat = .5 + .5 * cos(2 * PI * phase);
    const force = max(accent, recoil, .29 * beat);
    this.beam(from, clash, (.251 + .067 * blast + .029 * beat - .054 * back + .034 * accent) * fade, -4.1 * t, phase, false);
    const counter = (a.successes > 0 ? 1 : ease(fire, .15, .23)) * (1 - overrun);
    this.beam(end, clash, (.177 + .068 * back + .047 * force + .023 * accent) * fade * counter, 4.6 * t, phase + .41, true);
    this.disc('seed', clash, (.132 + .054 * force + .034 * blast) * fade, -t * 6.1);
    this.disc('bloom', from, (.213 + .181 * blast + .039 * beat) * fade, t * 1.8);
    this.disc('clash', clash, (.309 + .118 * force + .058 * accent) * counter * fade, .28 + .23 * sin(6.3 * t), .33 * sin(4.2 * t));
    this.disc('shards', clash, (.405 + .181 * force + .083 * accent) * counter * fade, -1.8 * t, .23);
    const rupture = pulse(a.outro, .015, .29, .39, .92);
    const flare = max(.56 * accent, .445 * recoil, .91 * rupture);
    this.disc('rupture', clash, flare, .07 * sin(t * 8) - .24 * rupture, .085 * sin(t * 9));
    this.disc('wake', clash, .82 * rupture, 2.4 * rupture, .18);
    if (a.settling) {
      const u = ease(a.outro, .06, .83);
      this.disc('wake', mix(clash, a.failed ? from : end, u * .48), .42 * sin(u * PI), t * 3, .44);
    } else if (a.lastSuccess && a.answerAge < .25) {
      this.disc('wake', clash, .39 * sin(PI * a.answerAge / .25), t * 4, .43);
    }
  }
}
