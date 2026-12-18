import * as THREE from 'three';

const { clamp, smoothstep: ease } = THREE.MathUtils;

// IMPACT already reserves 0.3 s for contact and 1.8 s for the flight in Fight.
// Sample its clock directly. A pause, a skipped frame or a rematch cannot leave
// a camera animation running after the fight has moved on.
export function finishShot(s) {
    if (s.phase !== 'IMPACT' || !s.ko || !s.won || s.training ||
        (s.page !== 'PLAY' && s.page !== 'PAUSE')) return null;
    const t = s.phaseTime;
    const u = clamp((t - .30) / 1.8, 0, 1);
    const side = s.punchLeft ? 1 : -1;
    const power = clamp((s.finisherPower || 1) - 1, 0, 1.6);
    const gain = power / (.48 + power);
    // Slow motion at launch, then restore normal speed. Position and rotation
    // share one physical clock. Foreshortening comes entirely from the camera.
    const seconds = 1.8 * u * (.38 + .62 * u);
    const depth = (18 + 8 * gain + (s.allRings ? 7 : 0)) * seconds;
    const y = seconds * (12.9 + 3 * gain + (s.allRings ? 2 : 0) - 4.905 * seconds);
    const x = side * depth * .132;
    const z = -depth;
    const pivot = s.foe === 4 ? .534 : .782;
    return {
        t, x, y, z, pivot, side, sky: t >= .435,
        roll: side * (s.allRings ? 7.2 : 5.5) * seconds,
        pitch: .22 * ease(t, 0, .1) + (s.allRings ? 3.6 : 2.4) * seconds,
        press: .105 * ease(t, 0, .06) - .2 * ease(t, .29, .40) + .095 * ease(t, .40, .62),
        fov: 50 - 4 * ease(t, .02, .26) + 10 * ease(t, .30, .53) - 21 * ease(t, .53, 1.93)
    };
}

export function followShot(c, shot) {
    const { t, x, y, z, side, pivot } = shot;
    const recoil = ease(t, 0, .05) * (1 - ease(t, .05, .29));
    c.position.set(0, 1.25 + .028 * recoil, 2.25 + .09 * recoil + .26 * ease(t, .31, .58));
    // Leave some lead at the top of the frame while the camera pitches up.
    const lead = .12 * (1 - ease(t, .29, .45)) + z * .065;
    c.lookAt(x * .69, pivot + y + lead, z);
    c.rotateZ(side * (.019 * recoil + .044 * Math.sin(Math.PI * ease(t, .30, .84))));
}

// A virtual sky behind the real rig. The arena is taken out of the render
// before the fighter crosses the back rope. No wall, dome or foreground glove
// can cut across the silhouette. All overlays share its projected mass centre.
const vertexShader = `
    varying vec2 uvScreen;
    void main() {
        uvScreen = uv;
        gl_Position = vec4(position.xy, 1., 1.);
    }`;
const common = `
    varying vec2 uvScreen;
    uniform vec2 focus;
    uniform float clock, aspect, bonus, fade;
    float hash(float x) { return fract(sin(x * 31.5) * 317.14); }
`;
const sky = common + `
    uniform float altitude, zoom;
    // Overlapping banks of rounded, rim-lit clouds at different distances.
    float clouds(vec2 p) {
        float x = floor(p.x);
        float edge = 10.;
        for (int i=-1; i<=1; ++i) {
            float k = x + float(i);
            vec2 d = p - vec2(k + .5, hash(k) * .63);
            edge = min(edge, length(d) - (.59 + hash(k+9.) * .25));
        }
        return min(edge,p.y-.34);
    }
    void main() {
        vec2 p = (uvScreen-.5) * vec2(aspect,1.) * zoom;
        p.y += altitude;
        float horizon = smoothstep(-.24, .87, p.y);
        vec3 col = mix(vec3(1.,.90,.68),vec3(.19,.76,.99),smoothstep(-.28,.21,p.y));
        col = mix(col, vec3(.07,.22,.66), horizon*horizon);
        float bank = p.y - .27 * p.x * p.x;
        float far = clouds(vec2(p.x*6.+.33*clock,bank*9.+.48));
        float near = clouds(vec2(p.x*3.-1.2-.19*clock,bank*5.+1.3));
        col = mix(col,vec3(.99,.97,.86),1.-smoothstep(-.02,.015,far));
        col = mix(col,vec3(.73,.86,1.),1.-smoothstep(-.18,-.13,far));
        col = mix(col,vec3(1.,.91,.75),1.-smoothstep(-.015,.01,near));
        col = mix(col,vec3(.55,.74,.97),1.-smoothstep(-.14,-.11,near));
        vec2 q = (uvScreen-focus)*vec2(aspect,1.);
        col += vec3(.75,.46,.13)*exp(-24.*dot(q,q));
        gl_FragColor = vec4(col,1.);
    }`;
const flash = common + `
    void main() {
        vec2 q = (uvScreen-focus)*vec2(aspect,1.);
        float r = length(q);
        float a = atan(q.y,q.x)*23.;
        float seed = hash(floor(a));
        float phase = fract(seed + clock*(1.1+seed));
        float ray = 1.-smoothstep(.01,.14,abs(fract(a)-.5));
        float streak = ray*smoothstep(.11,.44,r)*(1.-smoothstep(.04,.29,abs(r-.85*phase)));
        float ring = abs(r - (clock-.29)*2.7);
        float blast = exp(-84.*ring) + .45*exp(-20.*ring);
        float impact = (1.-smoothstep(.04,.25,clock))*exp(-10.*r);
        float speed = smoothstep(.26,.38,clock)*(1.-smoothstep(1.51,1.94,clock));
        float highlight = smoothstep(1.71,1.87,clock)*(1.-smoothstep(1.87,2.1,clock));
        vec2 star = abs(mat2(.97,.24,-.24,.97)*q);
        float glint = highlight * (exp(-235.*min(star.x,star.y)-15.*r)*2.4 + exp(-46.*r));
        float gold = impact + blast + streak*speed*(.87+.38*bonus);
        // Keep the silhouette visible through the short arena-to-sky flare.
        float flare = (clock < .57) ? fade*mix(.28,.94,smoothstep(.11,.25,r)) : fade;
        float light = gold+glint+flare;
        vec3 tint = mix(vec3(1.,.70,.19),vec3(1.,.98,.83),min(1.,light*.6+glint+fade));
        gl_FragColor = vec4(tint,clamp(light,0.,1.));
    }`;

export class KnockoutFx {
    constructor(scene) {
        this.center = new THREE.Vector3();
        this.uniforms = {
            clock: {value:0}, aspect: {value:1}, bonus: {value:0}, fade: {value:0},
            focus: {value:new THREE.Vector2()}, altitude: {value:0}, zoom: {value:1}
        };
        const plane = new THREE.PlaneGeometry(2,2);
        const layer = (fragmentShader, transparent) => {
            const mesh = new THREE.Mesh(plane,new THREE.ShaderMaterial({
                vertexShader, fragmentShader, uniforms:this.uniforms,
                transparent, depthWrite:false, depthTest:false
            }));
            mesh.visible = mesh.frustumCulled = false;
            mesh.renderOrder = transparent ? 999 : -999;
            scene.add(mesh);
            return mesh;
        };
        this.sky = layer(sky,false);
        this.flash = layer(flash,true);
    }

    update(s, camera) {
        const shot = s.knockout;
        const returning = (s.page === 'PLAY' || s.page === 'PAUSE') && s.ko && s.won &&
            !s.training && s.phase === 'VICTORY' && s.phaseTime < .23;
        this.sky.visible = !!shot?.sky;
        this.flash.visible = !!shot || returning;
        if (!this.flash.visible) return;
        const u = this.uniforms;
        u.aspect.value = camera.aspect;
        if (!shot) {
            u.clock.value = 2.1;
            u.fade.value = 1 - ease(s.phaseTime,0,.23);
            return;
        }
        const { t, x, y, z, pivot } = shot;
        const p = this.center.set(x,y+pivot,z).project(camera);
        u.focus.value.set(.5+p.x*.5,.5+p.y*.5);
        u.clock.value = t;
        u.bonus.value = Number(!!s.allRings);
        u.altitude.value = camera.matrixWorld.elements[9] * -.76;
        u.zoom.value = 2 * Math.tan(camera.fov * Math.PI / 360);
        u.fade.value = 1 - ease(Math.abs(t-.435),.004,.074) + ease(t,2,2.1);
    }
}
