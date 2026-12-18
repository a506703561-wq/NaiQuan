import * as THREE from 'three';
import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js';
import { BoxingArm } from './boxing-arm.js';
import { surgeAim } from './surge.js';
import { KnockoutFx, followShot } from './knockout.js';

const V = THREE.Vector3;
const { clamp, damp, smoothstep } = THREE.MathUtils;
const loader = new GLTFLoader();
const load = name => loader.loadAsync('../assets/arena/' + name + '.glb').then(gltf => gltf.scene);
const gloves = ['pearl', 'dawn', 'red', 'aqua', 'violet', 'gold', 'coin', 'jade'];
const venues = [1, 6, 10, 25];
const galleries = [[0, 2, 3], [4, 5, 7], [8, 9, 11], [12, 13, 14], [15, 16, 17], [18, 19, 20], [21, 22, 23]];
const tau = Math.PI * 2;

function venueFor(s, bout) {
    if (bout && s.domain) return 23;
    if (bout && s.aura > 0) return 24;
    if (bout && ['INTRO', 'BARRAGE', 'FINISH', 'IMPACT'].includes(s.phase)
        && s.level >= 0 && s.level <= 22) return s.level;
    if (venues[s.scene - 1]) return venues[s.scene - 1];
    const n = bout ? s.level : 1;
    return n >= 19 && n <= 21 ? 25 : n >= 13 ? 10 : n >= 7 ? 6 : 1;
}

// A sheet can contain three different panoramas. Only display one of them.
async function loadVenue(id) {
    const sheet = id === 25 ? 'shinjuku' : id === 24 ? 'dawn'
        : venues.includes(id) ? 'venue' + (venues.indexOf(id) + 1)
        : 'gallery' + galleries.findIndex(row => row.includes(id));
    const [hall, props] = await Promise.all([load(sheet), load('decor' + id)]);
    for (const layer of hall.children)
        if (/^Stage\d+$/.test(layer.name)) layer.visible = layer.name === 'Stage' + id;
    hall.add(props);
    hall.traverse(node => {
        if (!node.isMesh) return;
        // The source paintings are self-illuminated. Leave room for the fighter's key light.
        node.material.color.setScalar(id === 24 ? .86 : .65);
        if (node.material.map) node.material.map.anisotropy = 4;
    });
    if (id === 6 || id === 17) {
        const rain = await load('rain');
        hall.userData.rain = [rain, rain.clone(), rain.clone()];
        hall.add(...hall.userData.rain);
    }
    if (id === 25) {
        const pieces = Array.from({ length: 47 }, (_, i) => props.getObjectByName('Decor25_' + i));
        hall.userData.broken = pieces.slice(27, 31);
        for (const stone of pieces.slice(39)) if (stone) stone.visible = false;
    }
    if (id === 24) hall.userData.sun = hall.getObjectByName('SunDisc');
    return hall;
}

// Release both WebGL storage and decoded panorama bitmaps when leaving older venues.
function discard(group) {
    const assets = new Set();
    group.removeFromParent();
    group.traverse(node => {
        if (!node.isMesh) return;
        assets.add(node.geometry);
        assets.add(node.material);
        if (node.material.map) assets.add(node.material.map);
    });
    for (const asset of assets) {
        asset.dispose();
        asset.image?.close?.();
    }
}

async function boxingRing() {
    const [rail, post] = await Promise.all([load('ropes'), load('corner')]);
    const ring = new THREE.Group();
    const radius = 2.65;
    for (let i = 0; i < 4; i++) {
        const edge = new THREE.Group();
        const rope = rail.clone();
        rope.scale.x = radius;
        rope.position.z = -radius;
        const corner = post.clone();
        corner.position.set(-radius, 0, -radius);
        edge.add(rope, corner);
        edge.rotation.y = i * Math.PI / 2;
        ring.add(edge);
    }
    ring.position.z = .66;
    return ring;
}

// One tiny analytic falloff map shared by lights, contact shadows and strike flashes.
function softMap() {
    const n = 64, pixels = new Uint8Array(n * n * 4);
    for (let i = 0; i < n * n; i++) {
        const x = (i % n + .5) / n * 2 - 1, y = (Math.floor(i / n) + .5) / n * 2 - 1;
        const t = Math.max(0, 1 - x*x - y*y);
        pixels.set([255, 255, 255, t ** 3 * 255], i * 4);
    }
    const map = new THREE.DataTexture(pixels, n, n);
    map.magFilter = map.minFilter = THREE.LinearFilter;
    map.needsUpdate = true;
    return map;
}

function floorLight(parent, map, width, depth, color, opacity, additive) {
    const plane = new THREE.Mesh(new THREE.PlaneGeometry(width, depth),
        new THREE.MeshBasicMaterial({ map, color, opacity, transparent: true, depthWrite: false,
            blending: additive ? THREE.AdditiveBlending : THREE.NormalBlending }));
    plane.rotation.x = -Math.PI / 2;
    plane.position.y = additive ? .006 : .009;
    plane.renderOrder = additive ? -2 : -1;
    parent.add(plane);
    return plane;
}

function glow(parent, map, color) {
    const lamp = new THREE.Sprite(new THREE.SpriteMaterial({
        map, color, blending: THREE.AdditiveBlending, transparent: true, depthWrite: false
    }));
    lamp.visible = false;
    parent.add(lamp);
    return lamp;
}

function motes(map) {
    const geometry = new THREE.BufferGeometry();
    const points = new Float32Array(380 * 3);
    for (let i = 0; i < points.length; i += 3) {
        points[i] = (Math.random() - .5) * 13;
        points[i+1] = Math.random() * 5;
        points[i+2] = -1.1 - Math.random() * 5;
    }
    geometry.setAttribute('position', new THREE.BufferAttribute(points, 3));
    return new THREE.Points(geometry, new THREE.PointsMaterial({
        color: 0xffcb69, size: .049, map, opacity: .78,
        transparent: true, depthWrite: false, blending: THREE.AdditiveBlending
    }));
}

class Sparks {
    constructor(scene, map) {
        this.flash = glow(scene, map, 0xffd768);
        this.life = 0;
        this.pool = Array.from({ length: 96 }, () => ({ pos: new V(), vel: new V(), life: 0 }));
        this.index = 0;
        this.cursor = new THREE.Object3D();
        this.tint = new THREE.Color();
        this.chips = new THREE.InstancedMesh(new THREE.OctahedronGeometry(1, 0),
            new THREE.MeshBasicMaterial({ transparent: true, depthWrite: false, blending: THREE.AdditiveBlending }),
            this.pool.length);
        this.chips.frustumCulled = false;
        this.chips.instanceMatrix.setUsage(THREE.DynamicDrawUsage);
        this.chips.count = 0;
        scene.add(this.chips);
    }

    burst(pos, color, power) {
        this.flash.position.copy(pos);
        this.flash.position.z += .075;
        this.flash.material.color.set(color);
        this.flash.scale.setScalar(.48 * power);
        this.flash.visible = true;
        this.life = .125;
        for (let i = 0; i < 16 * power; i++) {
            const fleck = this.pool[this.index++ % this.pool.length];
            const angle = i * 2.4 + Math.random() * .5;
            const speed = (.85 + Math.random() * 1.95) * power;
            fleck.vel.set(Math.cos(angle) * speed, Math.sin(angle) * speed, .26 + Math.random() * 1.1);
            fleck.pos.copy(this.flash.position).addScaledVector(fleck.vel, .032);
            fleck.life = .16 + Math.random() * .23;
            fleck.radius = (.0035 + Math.random() * .005) * power;
            fleck.color = i % 3 === 0 ? 0xfff9e6 : color;
        }
    }

    update(dt) {
        this.life -= dt;
        this.flash.visible = this.life > 0;
        this.flash.material.opacity = Math.max(0, this.life * 9);
        const chips = this.chips, p = this.cursor;
        let n = 0;
        for (let i = 0; i < this.pool.length; i++) {
            const f = this.pool[i];
            if (f.life <= 0 || (f.life -= dt) <= 0) continue;
            f.vel.multiplyScalar(Math.exp(-4.2 * dt));
            f.vel.y -= 3.3 * dt;
            f.pos.addScaledVector(f.vel, dt);
            p.position.copy(f.pos);
            p.rotation.z = Math.atan2(f.vel.y, f.vel.x);
            const r = f.radius * Math.min(1, f.life * 6);
            p.scale.set(r * (1 + f.vel.length() * 3.1), r, r);
            p.updateMatrix();
            chips.setMatrixAt(n, p.matrix);
            chips.setColorAt(n++, this.tint.setHex(f.color));
        }
        chips.count = n;
        if (n) {
            chips.instanceMatrix.needsUpdate = chips.instanceColor.needsUpdate = true;
        }
    }

    clear() {
        this.flash.visible = false;
        this.life = this.chips.count = 0;
        for (const f of this.pool) f.life = 0;
    }
}

// All glove animation is camera-local. The world-space hit point gets sampled once
// on input so a retreat, hit reaction or dodge never drags the fist off course.
class Hand {
    constructor(side, holder, map) {
        this.side = side;
        this.root = new THREE.Group();
        this.fist = new THREE.Group();
        this.root.add(this.fist);
        holder.add(this.root);
        this.arm = new BoxingArm(side, this.root, this.fist);
        this.heat = glow(this.root, map, 0xffac22);
        this.chargeArc = new THREE.Mesh(new THREE.TorusGeometry(.082, .004, 6, 48),
            new THREE.MeshBasicMaterial({ color: 0xffca44 }));
        this.chargeArc.position.set(0, -.011, .094);
        this.fist.add(this.chargeArc);
        this.color = '';
        this.aim = new V();
        this.wrist = this.arm.wrist;
        this.elbow = this.arm.elbow;
        this.anchor = this.arm.shoulder;
        this.delta = new V();
        this.reset();
    }

    reset() {
        this.age = this.reach = this.guard = this.pull = this.block = 0;
        this.strike = null;
        this.root.visible = false;
    }

    async finish(color) {
        this.color = color;
        try {
            const model = await load('glove' + color + (-this.side));
            if (this.color !== color) return discard(model);
            if (this.model) discard(this.model);
            this.model = model;
            this.fist.add(model);
        } catch (error) {
            console.error('Glove:', color, error);
        }
    }

    update(s, camera, dt, t, blocked, sparks) {
        const side = this.side, left = side < 0, keys = s.keys || '';
        const fist = this.fist;
        const color = gloves.includes(s.gloveColor) ? s.gloveColor : gloves[s.glove] || 'pearl';
        if (color !== this.color) this.finish(color);
        this.root.visible = !!this.model && !['INTRO', 'VICTORY', 'RESULT'].includes(s.phase);
        if (!this.root.visible) return;
        const taunting = keys.includes('T') && !(s.stun > 0 || s.stiff > 0 || s.resuming);
        const hold = taunting ? 0 : (left ? s.holdL : s.holdR) || 0;
        const punches = keys.includes('T') || s.stun > 0 || s.stiff > 0 || s.resuming ? [] : s.punches || [];
        const guard = !taunting && keys.includes(left ? 'Q' : 'E') &&
            !keys.includes(left ? 'L' : 'R') && !punches.some(p => p.left === left);
        this.guard = damp(this.guard, Number(guard), 25, dt);
        this.pull = damp(this.pull, smoothstep(hold, .045, .3), 20, dt);
        if (blocked && (s.playerBlockHands & (left ? 1 : 2))) this.block = 1;
        else this.block = Math.max(0, this.block - dt * 5);
        for (const p of punches) {
            if (p.left !== left) continue;
            this.strike = p;
            this.age = 0;
            const mark = s.targets?.[p.part];
            if (mark) {
                this.aim.copy(mark).applyMatrix4(camera.matrixWorldInverse);
                if (this.aim.z >= -.1) this.aim.set(side * .28, -.015, -1.27);
            } else {
                this.aim.set(side * .28, -.015, -1.27);
            }
        }
        const pose = this.strike;
        const hook = pose?.type === 'HOOK', upper = pose?.type === 'UPPER';
        const land = hook || upper ? .094 : .069;
        const recover = land + (pose?.heavy ? .043 : .032);
        const duration = recover + (hook || upper ? .162 : .126);
        // A slow frame must still show contact once before the hand withdraws.
        if (pose) this.age = this.age < land ? Math.min(recover, this.age + dt) : this.age + dt;
        const u = pose ? Math.min(1, this.age / duration) : 1;
        const reach = this.reach = pose ? smoothstep(this.age, 0, land) *
            (1 - smoothstep(this.age, recover, duration)) : 0;
        const arc = Math.sin(Math.PI * reach) * (this.age < recover ? 1 : .32);
        const g = this.guard, pull = this.pull, recoil = this.block;
        const wave = Math.sin(t * 3.8 + side * .7);
        const taunt = taunting ? Math.sin(t * 15 + side) : 0;
        const width = clamp(camera.aspect, 1.1, 2.05) * .174;
        this.arm.pose(this.aim, reach, arc, hook, upper, width, g, pull, recoil, wave, taunt);
        if (recoil === 1) {
            sparks.burst(this.delta.copy(fist.position).applyMatrix4(camera.matrixWorld),
                s.playerBlockPerfect ? 0xffda4a : 0x68eaff, .49);
        }
        const charged = hold >= .3 || (pose?.heavy && u < .45);
        this.chargeArc.visible = charged || g > .45 || pull > .05;
        this.chargeArc.material.color.setHex(g > .45 ? (left ? 0x47baff : 0xff5149) : charged ? 0xffde49 : 0xff944f);
        this.chargeArc.geometry.setDrawRange(0, (g > .45 || charged ? 48 : Math.ceil(pull * 48)) * 36);
        this.heat.visible = this.chargeArc.visible || recoil > 0;
        this.heat.position.copy(fist.position);
        this.heat.scale.setScalar(.44 + .022 * Math.sin(t * 29));
        this.heat.material.color.copy(this.chargeArc.material.color);
        this.heat.material.opacity = .5 * recoil + (charged ? .82 : Math.max(.24 * g, .48 * pull));
        if (u === 1) this.strike = null;
    }
}

export class Stage {
    constructor(scene, camera, renderer) {
        this.camera = camera;
        camera.near = .03;
        camera.far = Math.max(camera.far, 165);
        renderer.outputColorSpace = THREE.SRGBColorSpace;
        scene.background = new THREE.Color(0x120f21);
        this.world = new THREE.Group();
        this.foreground = new THREE.Group();
        scene.add(this.world, this.foreground);
        this.wanted = -1;
        this.cache = new Map();
        this.now = this.lean = this.duck = this.bump = this.kick = this.bodyView = 0;
        this.look = new V();
        const key = new THREE.DirectionalLight(0xffefd8, 2.04);
        key.position.set(-3.5, 5, 4);
        this.rim = new THREE.DirectionalLight(0xffcc74, 3.15);
        this.rim.position.set(3, 3.5, -4);
        scene.add(key, this.rim, new THREE.HemisphereLight(0xf7fcff, 0xd0b2b9, 1.65));
        const map = softMap();
        this.dust = motes(map);
        this.world.add(this.dust);
        this.wash = floorLight(this.world, map, 5.9, 5.9, 0xffc786, .22, true);
        this.shadow = floorLight(this.world, map, 1.62, 1.14, 0x0a0315, .82, false);
        this.footShadows = [0, 1].map(() => floorLight(this.world, map, .61, .66, 0x090315, .85, false));
        this.sparks = new Sparks(scene, map);
        this.knockout = new KnockoutFx(scene);
        this.hands = [-1, 1].map(side => new Hand(side, this.foreground, map));
        boxingRing().then(ring => {
            this.ring = ring;
            this.world.add(ring);
        }).catch(error => console.error('Ring:', error));
        this.venue(1);
    }

    // Keep the previous arena visible until the next one has completely loaded.
    // A late request must never replace the stage of a newer fight.
    async venue(id) {
        this.wanted = id;
        const entry = this.cache.get(id) || loadVenue(id);
        this.cache.delete(id);
        this.cache.set(id, entry);
        try {
            const next = await entry;
            if (this.wanted !== id || this.cache.get(id) !== entry) return;
            this.hall?.removeFromParent();
            this.hall = next;
            this.world.add(next);
            while (this.cache.size > 3) {
                const oldest = this.cache.keys().next().value;
                this.cache.get(oldest).then(discard, () => {});
                this.cache.delete(oldest);
            }
        } catch (error) {
            console.error('Venue:', id, error);
            if (this.cache.get(id) === entry) this.cache.delete(id);
        }
    }

    aimCamera(s, bout, dt) {
        const c = this.camera;
        const keys = bout ? s.keys || '' : '';
        const taunting = keys.includes('T') && !(s.stun > 0 || s.stiff > 0 || s.resuming);
        const duck = !taunting && keys.includes('S');
        const lean = taunting || duck ? 0 : Number(keys.includes('D')) - Number(keys.includes('A'));
        this.lean = damp(this.lean, lean, 18, dt);
        this.duck = damp(this.duck, Number(duck), 19, dt);
        this.bump *= Math.exp(-16 * dt);
        this.kick *= Math.exp(-21 * dt);
        const bob = Math.sin(this.now * 2.5);
        const inner = s.page === 'MENU' || s.page === 'RESULT';
        // Keep the extra headroom during short tracking losses, so the
        // camera never pumps while a wrist or ankle leaves the frame.
        this.bodyView = s.mirror ? damp(this.bodyView, s.mirror.capturing ? 1 : 0, 8, dt) : 0;
        const offset = bout || s.mirror ? 0 : inner ? .60 : .44;
        // Off-axis framing keeps the hero frontal beside both widths of menu.
        const low = s.foe === 4 && !s.boss;
        const wide = s.boss || s.foe === 8 || s.foe === 12;
        const fov = s.knockout ? s.knockout.fov : bout ? 50 : wide ? 51 : 46;
        const film = -offset * c.getFilmWidth() * c.aspect * Math.tan(fov * Math.PI / 360);
        if (c.fov !== fov || c.filmOffset !== film || c.aspect !== this.aspect) {
            c.fov = fov;
            c.filmOffset = film;
            c.updateProjectionMatrix();
            this.aspect = c.aspect;
        }
        if (s.knockout) {
            followShot(c, s.knockout);
        } else if (bout) {
            c.position.set(.24 * this.lean, 1.25 - .25 * this.duck + .004 * bob,
                2.25 + .085 * this.bump - .036 * this.kick);
            const y = s.surge ? surgeAim(s) : low ? .615 : .91;
            this.look.set(.055 * this.lean, y - .055 * this.duck + .054 * this.bump, 0);
            c.lookAt(this.look);
            c.rotateZ(-.073 * this.lean + .014 * this.bump * Math.sin(this.now * 66));
        } else {
            const back = Math.max(1, (wide ? 1.65 : 1.42) / c.aspect) * (inner ? 1.30 : s.mirror ? 1.23 + this.bodyView * .16 : 1);
            const drift = 1 - this.bodyView;
            c.position.set(.16 * Math.sin(this.now * .42) * drift, 1.04 + .018 * bob * drift, 2.22 * back);
            const height = (low ? .55 : wide ? .846 : .792) - (s.mirror ? .1 : 0);
            c.lookAt(0, height + .15 * this.bodyView, 0);
        }
        c.updateMatrixWorld(true);
        this.foreground.position.copy(c.position);
        this.foreground.quaternion.copy(c.quaternion);
        if (s.knockout) this.foreground.translateY(-.51 * smoothstep(s.knockout.t, .21, .43));
    }

    update(s, dt, time) {
        const bout = s.page === 'PAUSE' || s.page === 'PLAY';
        const paused = s.page === 'PAUSE';
        dt = paused ? 0 : clamp(dt, 0, .08);
        this.now += dt;
        const t = this.now;
        const id = venueFor(s, bout);
        if (this.wanted !== id) this.venue(id);
        this.world.visible = !s.displayRoom && !s.knockout?.sky && (!s.surge || s.surge.retreating || !bout);
        if (this.ring) this.ring.visible = id !== 23 && id !== 24 && id !== 25;
        this.dust.visible = id !== 6 && id !== 17;
        this.dust.position.set(.23 * Math.sin(t * .66), .24 * Math.sin(t * .53), 0);
        this.dust.rotation.y = .11 * Math.sin(t * .31);
        const env = this.hall?.userData;
        if (env?.sun) env.sun.rotation.z = t * .32;
        if (env?.rain) env.rain.forEach((rain, i) => { rain.position.y = i * 3.73 - (t * 4.07 % 3.73); });
        if (env?.broken) {
            const damage = bout && s.maxEnemyHp > 0 ? 1 - s.enemyHp / s.maxEnemyHp : 0;
            env.broken.forEach((node, i) => { if (node) node.visible = damage > [.09, .32, .56, .80][i]; });
        }
        const center = s.targets?.BELLY;
        this.shadow.position.set(center?.x || 0, .009, (center?.z || .25) - .25);
        const feet = s.mirror?.feet;
        this.shadow.material.opacity = s.hideFighter ? 0 : s.flight > 0 ? .23 : feet ? .64 : .85;
        // Project each ankle onto the floor. A lifted foot casts a broader,
        // much lighter shadow than a planted foot, even when crossing legs.
        for (const [index, shadow] of this.footShadows.entries()) {
            const ankle = feet?.[index];
            shadow.visible = !!ankle && !s.hideFighter;
            if (!shadow.visible) continue;
            const lift = smoothstep(ankle.y, .093, .34);
            shadow.position.set(ankle.x, .01, ankle.z + .05);
            shadow.material.opacity = .88 - .78 * lift;
            shadow.scale.setScalar(1 + .55 * lift);
        }
        this.rim.color.setHex(s.surge?.kind === 'RIFT' ? 0xff6555 : s.surge || id === 23 ? 0xcb82ff
            : id === 6 ? 0x76eaff : 0xffce85);
        this.wash.material.color.copy(this.rim.color);
        const changed = this.fightId !== s.fightId;
        if (!bout || !this.playing || changed) {
            this.hit = s.hitId;
            this.hurt = s.playerHurtId;
            this.blocked = s.playerBlockId;
        }
        if (this.playing && (!bout || changed)) {
            this.lean = this.duck = this.bump = this.kick = 0;
            for (const hand of this.hands) hand.reset();
            this.sparks.clear();
        }
        this.fightId = s.fightId;
        this.playing = bout;
        const hit = s.hitId > this.hit, block = s.playerBlockId > this.blocked;
        if (s.playerHurtId > this.hurt) this.bump = 1;
        if (hit) {
            this.kick = s.hitPower > 1 ? 1 : .45;
            const point = s.targets?.[s.hitPart] || center;
            if (point) this.sparks.burst(point,
                s.hitBlocked ? 0x9adbff : s.hitArmor ? 0x9efbff : s.hitCritical ? 0xff6230 : 0xffc644,
                s.hitCritical ? 1.55 : s.hitPower > 1 ? 1.25 : .84);
        }
        this.hit = s.hitId;
        this.hurt = s.playerHurtId;
        this.blocked = s.playerBlockId;
        this.aimCamera(s, bout, dt);
        this.knockout.update(s, this.camera);
        this.foreground.visible = bout && !s.knockout?.sky;
        if (bout && !paused) {
            for (const hand of this.hands) hand.update(s, this.camera, dt, t, block, this.sparks);
            this.sparks.update(dt);
        }
    }
}
