// Keep the arena loop streamed. Short hits and timed boss stems are decoded
// once, with independent volume controls for voices/effects and music.
const raw = '../assets/raw/'
const menuSounds = {
  click: ['tick', .49, 1.12], back: ['arp', .32, .86],
  hover: ['tick', .16, 1.5], start: ['chime', .43, .92],
  punch: ['air', .31, 1.13], charge: ['ring_power_full', .48]
}
const musicGain = { keys: .117, family: .29, rain: .148, sifeng: .18, pulse: .29 }
const bossClips = {
  RIFT: ['nq_rift_dialogue', 'nq_rift_score', 'nq_rift_finale'],
  ORBIT: ['nq_orbit_dialogue'],
  ECHO: ['nq_echo_dialogue', 'nq_echo_aizo']
}
const surgeTones = 'gong draw shear orbit join wave duet ray guard reply miss break rupture'.split(' ')
const clamp = n => Math.max(0, Math.min(1, n))
const side = hands => hands === 1 ? -1 : hands === 2 ? 1 : 0
const trackFor = level => level === 22 ? 'pulse' : level === 21 ? 'sifeng'
  : level === 20 || level === 19 ? 'rain' : level > 0 ? 'family' : 'keys'

export class Sound {
  constructor() {
    this.ctx = new AudioContext({ latencyHint: 'interactive' })
    const limiter = this.ctx.createDynamicsCompressor()
    limiter.threshold.value = -10
    limiter.ratio.value = 6
    limiter.knee.value = 8
    limiter.connect(this.ctx.destination)
    this.effects = this.ctx.createGain()
    this.score = this.ctx.createGain()
    this.effects.connect(limiter)
    this.score.connect(limiter)
    this.clips = new Map()
    this.stems = new Map()
    this.active = new Set()
    this.previous = {}
    this.sequence = this.spoken = 0
    this.loop = new Audio()
    this.loop.loop = true
    this.loop.volume = 0
    const unlock = () => {
      if (this.ctx.state === 'suspended') this.ctx.resume().catch(() => {})
      if (this.loop.paused && this.loop.volume > 0 && !this.paused) this.startLoop()
    }
    window.addEventListener('pointerdown', unlock)
    window.addEventListener('keydown', unlock)
    const common = 'tick arp chime air ring_power_full bell hit boom block ring_perfect ring_critical'
    for (const name of common.split(' ')) this.load(name)
  }

  load(name) {
    if (!this.clips.has(name)) {
      const clip = fetch(raw + name + '.wav').then(response => {
        if (!response.ok) throw new Error(response.statusText)
        return response.arrayBuffer()
      }).then(data => this.ctx.decodeAudioData(data)).catch(error => {
        console.warn('音效载入失败', name, error.message)
        return null
      })
      this.clips.set(name, clip)
    }
    return this.clips.get(name)
  }

  startLoop() {
    this.loop.play().catch(() => {}) // Autoplay may wait for the first mouse or keyboard event.
  }

  background(track, volume, paused) {
    const changed = this.track !== track
    if (changed) {
      this.track = track
      this.loop.src = raw + 'arena_' + track + '.ogg'
    }
    const next = volume * musicGain[track]
    const muted = this.loop.volume === 0
    if (this.loop.volume !== next) this.loop.volume = next
    if (paused || next === 0) {
      if (!this.loop.paused) this.loop.pause()
    } else if (changed || muted || this.paused) this.startLoop()
    this.paused = paused
  }

  play(name) {
    const args = menuSounds[name]
    if (args) this.fx(...args)
  }

  fx(name, gain = .64, speed = 1, pan = 0, voice = false) {
    if (this.volume === 0 || this.ctx.state !== 'running') return
    const sequence = this.sequence
    const when = this.ctx.currentTime
    const spoken = voice && ++this.spoken
    this.load(name).then(buffer => {
      // A decoding delay, a pause, or a new warning invalidates the old cue.
      if (!buffer || this.sequence !== sequence || this.ctx.currentTime - when > .18) return
      if (voice && spoken !== this.spoken) return
      const source = this.ctx.createBufferSource()
      source.buffer = buffer
      source.playbackRate.value = speed
      const level = this.ctx.createGain()
      level.gain.value = gain
      source.connect(level)
      if (pan) {
        const balance = this.ctx.createStereoPanner()
        balance.pan.value = pan
        level.connect(balance).connect(this.effects)
      } else level.connect(this.effects)
      if (voice) {
        this.voice?.stop()
        this.voice = source
      }
      this.active.add(source)
      source.onended = () => {
        this.active.delete(source)
        if (source === this.voice) this.voice = null
      }
      source.start()
    })
  }

  speak(name, pan = 0) {
    this.fx(name, .8, 1.03, pan, true)
  }

  silence() {
    this.sequence++
    for (const sound of this.active) sound.stop()
    this.active.clear()
    for (const stem of this.stems.values()) stem.source?.stop()
    this.stems.clear()
  }

  // Resume each stem at its exact boss-clock offset. A long render stall
  // can leave the sound card ahead of the simulation, so correct large drift.
  stem(name, age, volume, music = false, pan = 0) {
    if (age < 0) return
    let stem = this.stems.get(name)
    if (!stem) {
      stem = {}
      this.stems.set(name, stem)
      this.load(name).then(buffer => { stem.buffer = buffer })
    }
    if (!stem.buffer || age >= stem.buffer.duration) return
    const now = this.ctx.currentTime
    if (!stem.source || Math.abs(now - stem.origin - age) > .15) {
      stem.source?.stop()
      stem.source = this.ctx.createBufferSource()
      stem.source.buffer = stem.buffer
      stem.gain = this.ctx.createGain()
      stem.pan = this.ctx.createStereoPanner()
      stem.source.connect(stem.gain).connect(stem.pan).connect(music ? this.score : this.effects)
      stem.origin = now - age
      stem.source.start(0, age)
    }
    stem.gain.gain.value = volume
    stem.pan.pan.value = pan
  }

  surge(s) {
    const c = s.surge
    if (!c || c.retreating) return 1
    // The Kotlin SurgeScore owns all beat, blade, and answer times.
    if (this.lastAge !== c.age) {
      this.lastAge = c.age
      const presence = c.kind !== 'ECHO' ? 1 : c.age < 2 ? .09 : c.age < 3.7 ? .3 : .51
      for (const [tone, gain, rate, pan] of s.tones || [])
        this.fx('nq_surge_' + tone, gain * presence, rate, pan)
    }
    if (c.kind === 'RIFT') {
      this.stem('nq_rift_dialogue', c.age, .84)
      this.stem('nq_rift_score', c.age - 7, .84, true)
      this.stem('nq_rift_finale', c.finaleAge, .92)
      const voice = this.volume ? clamp(c.age / .13) * .94 : 0
      return (1 - voice) * (1 - clamp((c.age - 7) / .95)) + clamp((c.age - 23) / 1.55)
    }
    if (c.kind === 'ORBIT') {
      const pan = Math.max(-.65, Math.min(.65, (s.side || 0) * .75))
      this.stem('nq_orbit_dialogue', c.age, .81, false, pan)
      return this.volume ? 1 - .89 * clamp(Math.min(c.age / .12, 1 - c.releaseAge / .72)) : 1
    }
    const mix = clamp(Math.min(c.age / .11, (1 - c.outro) / .44))
    this.stem('nq_echo_dialogue', c.age, .5)
    this.stem('nq_echo_aizo', c.age, .54 * mix, true)
    return 1 - mix
  }

  warning(s) {
    if (s.readRing === 'HIT' && s.readPart) {
      this.fx('tick', .7, 1.53)
      this.speak('nq_hint_battle_hit_' + s.readPart.toLowerCase())
    } else if (s.readRing === 'EVADE') {
      const duck = s.dodge === 'DUCK'
      this.fx('air', .65, duck ? .77 : 1.37)
      this.speak(duck ? 'nq_hint_battle_duck' : 'nq_hint_battle_lean')
    } else if (s.guard && s.guard !== 'NONE') {
      const pan = s.guard === 'LEFT' ? -.44 : s.guard === 'RIGHT' ? .44 : 0
      this.fx('air', .62, 1, pan)
      if (s.guard === 'BOTH') this.speak('nq_hint_battle_both')
      else if (s.guard !== 'EITHER')
        this.speak(pan < 0 ? 'alarm_left' : pan > 0 ? 'alarm_right' : 'alarm_both', pan)
    } else this.fx('ring_warning', .46)
  }

  contact(s) {
    const pan = s.hitType === 'DOUBLE' ? 0 : s.punchLeft ? -.16 : .16
    const pitch = .97 + Math.random() * .06
    if (s.phase === 'IMPACT') return this.fx('ring_finish', .83)
    if (s.hitBlocked) return this.fx('block', .74, .87 * pitch, pan)
    if (s.hitArmor) this.fx(s.armor ? 'ring_plate' : 'ring_shatter', .68, pitch, pan)
    const hit = s.hitCritical ? 'ring_critical' : s.hitPower >= 2 ? 'boom' : 'hit'
    this.fx(hit, s.hitArmor || s.hitNova ? .46 : .76, pitch, pan)
    if (s.hitNova) this.fx('ring_nova', .71)
  }

  combat(s, p) {
    if (s.hitId > (p.hitId || 0)) this.contact(s)
    if (s.playerHurtId > (p.playerHurtId || 0)) {
      this.fx('hit', .7, .76, .38 * side(s.playerHurtHands))
      this.fx('bass', .48, .93)
    }
    if (s.playerBlockId > (p.playerBlockId || 0))
      this.fx(s.playerBlockPerfect ? 'ring_perfect' : 'block', .77, 1, .29 * side(s.playerBlockHands))
    if (s.shakes > (p.shakes || 0) && s.shakes <= 6)
      this.fx(s.shakes === 6 ? 'ring_shake_done' : 'ring_shake_step', .6,
        [.794, .891, 1, 1.189, 1.335, 1.587][s.shakes - 1])
    if (s.qte > 0 && (s.readId !== p.readId || !p.qte ||
        (s.cueId !== p.cueId && s.cue === 'WARNING'))) this.warning(s)
    else if (s.counter > 0 && !p.counter && s.opening)
      this.speak('nq_hint_battle_counter_' + s.opening.toLowerCase())
    else if (s.energy >= 100 && p.energy < 100) this.speak('nq_hint_battle_unleash')
    if (s.cueId === p.cueId) return
    switch (s.cue) {
      case 'BELL': this.fx('bell', .74); break
      case 'PERFECT_TIME': if (s.readRing !== 'HIT') this.fx('chime', .45, 1.35); break
      case 'DODGE':
        this.fx('air', .72, 1.15)
        if (s.lastPerfect) this.fx('arp', .46, 1.4)
        break
      case 'STUN': this.fx('boom', .6, .77); break
      case 'BREAK': this.fx('crack', .7); break
      case 'CLASH': this.fx('ring_perfect', .89, .78); break
      case 'TAUNT': case 'ROPE': this.fx('boing', .64); break
      case 'LAUNCH': this.fx('ring_takeoff', .74); break
      case 'SHIFT': this.fx('boom', .71, .79); break
      case 'RING': this.fx('chime', .34, 1.18 + .06 * (s.followHits || 0)); break
      case 'COMBO': case 'LESSON': this.fx('chime', .45, 1.09); break
      case 'BURST': this.fx('ring_gold_launch', .73); break
      case 'DOMAIN': this.fx('crack', .76, .71); this.speak('vo_skill'); break
      case 'RESCUE': this.fx('bass', .68); break
      case 'KO': this.fx('crack', .71, .87); break
      case 'WIN': this.fx('win', .8); this.fx('ring_stands', .42); break
      case 'LOSS': this.fx('loss', .76); break
    }
  }

  update(s, dt, time) {
    this.volume = clamp(s.volume ?? .8)
    const music = clamp(s.music ?? .7)
    if (this.effects.gain.value !== this.volume) this.effects.gain.value = this.volume
    if (this.score.gain.value !== music) this.score.gain.value = music
    const playing = s.page === 'PLAY'
    const paused = s.page === 'PAUSE' || !!(playing && (s.paused || s.resuming))
    const cast = playing && s.surge?.kind
    if (this.playing !== playing || this.paused !== paused || this.cast !== cast) {
      this.silence()
      this.lastAge = null
    }
    if (playing && !this.playing && bossClips[s.boss]) {
      for (const name of bossClips[s.boss]) this.load(name)
      for (const name of surgeTones) this.load('nq_surge_' + name)
    }
    let backing = 1
    if (playing && !paused) {
      if (cast) backing = this.surge(s)
      else this.combat(s, this.previous)
    }
    const track = playing && !s.training ? trackFor(s.level)
      : paused ? this.track || 'keys' : 'keys'
    this.background(track, music * backing, paused)
    this.cast = cast
    this.playing = playing
    // The renderer reuses state objects between frames. Snapshot only IDs and edges.
    if (playing) this.previous = {
      hitId: s.hitId, playerHurtId: s.playerHurtId, playerBlockId: s.playerBlockId,
      readId: s.readId, shakes: s.shakes, cueId: s.cueId, qte: s.qte,
      counter: s.counter, energy: s.energy
    }
    else if (!paused) this.previous = {}
  }
}
