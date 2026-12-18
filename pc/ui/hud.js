// HUD state is read-only. Input, clocks, and hit resolution live in the simulation.
const parts = {HEAD:'脸颊', CHEST:'胸口', BELLY:'肚皮', LEFT:'左侧腹', RIGHT:'右侧腹'}
const moves = {JAB:'直拳', CROSS:'直拳', HOOK:'勾拳', UPPER:'上勾拳', CHARGE:'蓄力拳', DOUBLE:'双拳', RAPID:'快拳'}
const guards = {LEFT:'Q 左防', RIGHT:'E 右防', FRONT:'Q + E 双防', BOTH:'Q + E 双防', EITHER:'Q 或 E 格挡'}
const dodges = {DUCK:'S 下闪', LEAN:'A 或 D 侧闪'}
const lessons = [
  '瞄准奶蛙，点击左键或右键',
  '按住鼠标 0.3 秒，蓄满后松开',
  '等来拳，按住 Q 左防',
  '等横扫，按住 S 下闪',
  '等直拳，按住 A 或 D 侧闪',
  '点击脸颊金圈，打出暴击',
  '长按后松开，重击肚皮'
]
const surgeMoves = {
  LEFT:'A 左闪', RIGHT:'D 右闪', DUCK:'S 下闪',
  BLOCK_LEFT:'只按 Q 左防', BLOCK_RIGHT:'只按 E 右防', BLOCK_BOTH:'Q + E 双防'
}
const surgePrep = {
  RIFT:'看方向，按 A、S、D 闪避',
  ORBIT:'单防只按一键，双防按 Q + E',
  ECHO:'瞄准对手，12 秒内打满 40 拳'
}
const meter = value => Math.min(1, Math.max(0, value || 0))
const ticks = value => (Math.ceil(Math.max(0, value) * 10) / 10).toFixed(1) + ' 秒'
const hp = value => Math.ceil(Math.max(0, value))
function clock(s) {
  if (s.phase === 'INTRO') return String(Math.max(1, Math.ceil(s.intro - s.phaseTime)))
  if (s.phase === 'IMPACT') return 'KO'
  if (s.phase === 'VICTORY') return s.won ? '胜' : '负'
  if (s.phase === 'FIGHT' && (s.training || s.teaching)) return '∞'
  if (s.overtime) return '加时'
  const n = hp(s.phase === 'BARRAGE' ? s.barrageLeft : s.phase === 'FINISH' ? s.finishLeft : s.time)
  return Math.floor(n / 60) + ':' + String(n % 60).padStart(2, '0')
}

function punch(type, left) {
  const hand = left == null ? '鼠标' : left ? '左键' : '右键'
  if (type === 'HOOK') return '长按' + hand + '松开 · 勾拳'
  if (type === 'UPPER') return 'W + 长按' + hand + ' · 上勾拳'
  if (type === 'CHARGE') return '按住' + hand + ' 0.3 秒松开'
  return '点击' + hand + ' · 直拳'
}

function bossPrompt(b) {
  const count = b.successes + ' / ' + b.beats
  if (b.depleted || b.settling) {
    const verdict = b.depleted ? '失守' : b.passed ? '全数化解' : '未能完全化解'
    return [b.title + '   ' + count, verdict, b.passed ? 'mint' : 'red']
  }
  if (b.retreating || b.releaseAge < 0) {
    const lead = b.retreating ? '准备' : ticks(-b.releaseAge)
    return [b.title + '   ·   ' + lead, surgePrep[b.kind], 'gold', b.charge]
  }
  if (b.kind === 'ECHO') {
    return ['对波   ' + count + '   ·   ' + ticks(b.span - b.releaseAge),
      '瞄准对手，快速连点', 'mint', 1 - b.progress]
  }
  const action = surgeMoves[b.prompt] || '准备接招'
  return [b.title + '   ' + (b.index + 1) + ' / ' + b.beats + (b.ready ? '   ·   保持' : ''),
    action, b.ready ? 'mint' : 'gold', 1 - b.beatProgress]
}

function defense(s) {
  const remain = 1 - s.threat
  const beat = s.violetBeat > 0 ? '   ' + s.violetBeat + '/3' : s.windmillBeat >= 0 ? '   ' + (s.windmillBeat + 1) + '/4' : ''
  const title = s.rescue ? '绝境救援' : (s.move || '来拳') + beat
  if (s.readRing === 'HIT') {
    return [s.readCorrection || title, '点击' + (parts[s.readPart] || '') + '红圈', 'red', remain]
  }
  const slip = dodges[s.dodge]
  const green = s.guardingNow || s.slippingNow
  const prep = green ? '保持到落拳' : s.qte <= s.perfectWindow ? '完美时机' : ''
  if (s.readRing === 'EVADE') {
    return ['黄圈   ·   ' + (prep || title), '按住 ' + slip, green ? 'mint' : 'gold', remain]
  }
  const guard = guards[s.guard] || 'Q + E 双防'
  const text = s.teaching && s.lesson >= 3 ? slip : guard + (slip && !s.rescue ? '   或   ' + slip : '')
  const detail = prep || (s.armored ? s.armorHint : s.rescue ? '挡住即可回血' : '')
  return [title + (detail ? '   ·   ' + detail : ''), text, green ? 'mint' : 'gold', remain]
}

function pursuit(s) {
  const n = s.followHits + ' / ' + s.followGoal
  const left = s.followLeft / s.followDuration
  if (s.rushComplete) return ['破韧追打   ' + n, '连打成功', 'gold']
  if (!s.followReady) {
    if (s.follow === 'RUSH') return ['破韧追打   ·   金圈预告', '变红后 4 秒打满 6 拳', 'gold', s.rushProgress]
    return ['破韧追打', s.follow === 'TARGET' ? '准备瞄准移动靶' : '准备按顺序出拳', 'gold']
  }
  const label = ticks(s.followLeft)
  if (s.follow === 'SEQUENCE') return ['跟拳   ' + n + '   ·   ' + label, punch(s.nextPunch, s.nextLeft), 'mint', left]
  if (s.follow === 'TARGET') return ['追靶   ·   ' + label, '蓄满 0.3 秒，瞄准移动靶松开', 'gold', left]
  return ['连打   ' + n + '   ·   ' + label, '连点' + (parts[s.ring] || '') + '红圈', 'red', s.ringTimeFraction]
}

// [eyebrow, instruction, colour, optional fraction remaining]. One action owns
// the prompt. In particular a passive combo never covers a timed defense.
export function fightPrompt(s) {
  if (s.resuming) return ['准备继续', ticks(s.resumeLeft), 'gold']
  if (s.phase === 'INTRO') return ['按 Enter 跳过入场', s.name + ' 登场', 'gold']
  if (s.practiceWait > 0) {
    return [s.practicePassed ? '已掌握' : '准备重试', s.practice?.split('\n')[1] || '练习结束', s.practicePassed ? 'mint' : 'gold']
  }
  if (s.phase === 'VICTORY' || s.phase === 'RESULT') return [
    [s.resultReason, '按 Enter 跳过'].filter(Boolean).join('   ·   '), s.teaching ? '教学完成' : s.won ? '胜利' : '惜败', s.won ? 'gold' : 'red']
  if (s.phase === 'IMPACT') return ['终结一拳', '击倒', 'gold']
  if (s.demo) return ['招式示范   ·   按 Enter 跳过', s.practice?.split('\n')[1] || '准备练习', 'mint']
  if (s.phase === 'BARRAGE') {
    if (s.barrageRising) return ['空中连打', '红圈亮起后快速连点', 'gold', s.barrageRise]
    return ['终结连打   × ' + s.barrageHits, '连点' + (parts[s.ring] || '') + '红圈', 'red', s.ringTimeFraction]
  }
  if (s.phase === 'FINISH') return ['终结一拳   ·   ' + ticks(s.finishLeft),
    Math.max(s.holdL, s.holdR) >= .3 ? '松开鼠标，终结对手' : '长按鼠标 0.3 秒后松开', 'gold', s.finishLeft / 10]
  if (s.surge) return bossPrompt(s.surge)
  if (s.canSkip) return ['按 Enter 跳过   ·   稍后自动重试', lessons[s.lesson], 'gold']
  if (s.stun > 0) return ['眩晕   ' + s.shakes + ' / 6   ·   ' + ticks(s.stun), '交替按 A 和 D 挣脱', 'red', s.shakes / 6]
  if (s.stiff > 0) return [s.ultimateCharging ? '终极攻击蓄力' : '耐力耗尽', '松开防守，等待 ' + ticks(s.stiff), 'red']
  if (s.breach > 0) return ['破域   6 / 6   ·   ' + ticks(s.breach), '长按松开，重拳破域', 'gold', s.openingFraction]
  if (s.follow !== 'NONE') return pursuit(s)
  if (s.qte > 0) {
    const prompt = defense(s)
    if (s.domain) prompt[0] = '破域 ' + s.domainEnergy + '/6   ·   ' + prompt[0]
    return prompt
  }
  if (s.teaching) return ['入门   ' + (s.lesson + 1) + ' / ' + s.lessonCount + '   ·   ' + ticks(s.lessonRemaining),
    lessons[s.lesson] || '完成', 'mint', s.lessonRemaining / 7]
  if (s.counter > 0 && s.opening) {
    const action = s.counterPunch && s.breakGate === 'NONE' ? punch(s.counterPunch) : '点击' + parts[s.opening] + '金圈'
    return ['反击   ·   ' + parts[s.opening] + '   ·   ' + ticks(s.counter), action, 'gold', s.openingFraction]
  }
  if (s.flight > 0) return ['击飞', '等待回场，留意反扑', 'gold']
  if (s.taunting && s.opening) return ['打断嘲讽', '点击' + parts[s.opening] + '金圈', 'gold', s.openingFraction]
  if (s.transforming) return ['变形中', s.level === 22 ? '抢先出拳' : '等待变形结束', 'gold', s.transformProgress]
  if (s.domain) return ['破域   ' + s.domainEnergy + ' / 6', s.readRings ? '打红圈或完美闪避攒点' : '格挡、打断或完美闪避攒点', 'gold']
  if (s.overtime) return ['加时', '先打中空当的一方获胜', 'red']
  if (s.canDash) return ['追击机会', '点击鼠标，直拳追上', 'mint']
  if (s.drill === 'GUARD') return ['绕过护架', '瞄准肚皮，点击鼠标', 'mint']
  if (s.drill === 'READ') return ['红黄攻防', '松开按键，等下一拍', 'gold']
  if (s.nextPunch && (s.comboStep > 0 || s.drill === 'FREE')) return [
    s.comboAim ? parts[s.comboAim] + '命中加成' : '推荐连招', punch(s.nextPunch, s.nextLeft), 'mint', s.comboStep ? s.comboRemaining : undefined]
  if (s.aura > 0) return ['拳域   ·   ' + ticks(s.aura), s.realmReady ? '蓄力击中空当，触发破晓拳' : '每拳都算重拳', 'gold', s.aura / 5]
  if (s.canUnleash) return ['能量已满', '按空格开启拳域', 'gold']
  if (s.weakPhaseTarget) return ['对手虚弱', '抢攻' + parts[s.weakPhaseTarget], 'gold']
  if (s.rallyTip) return ['观察对手', s.rallyTip, 'mint']
  if (s.guardPart) return ['对手护住' + parts[s.guardPart], '改打' + (s.guardPart === 'BELLY' ? '脸颊' : '肚皮'), 'mint']
  if (s.armor > 0) return ['护甲   × ' + s.armor, '长按松开，重击' + (parts[s.armorPart] || '') + '破甲', 'gold']
  if (s.boss && s.echoRead) return ['拳路被识破', '换手或换拳型', 'red']
  if (s.weak) return ['弱点   ·   ' + parts[s.weak], '瞄准菱形，长按松开打重拳', 'gold']
  return ['寻找空当', '瞄准奶蛙，点击出拳', 'mint']
}

function vitals(id, a, b) {
  const sub = (k, label) => '<div class="nq-sub"><em>' + label + '</em><span><i data-h="' + id + k +
    '"></i></span><strong data-h="' + id + k + 'n"></strong></div>'
  return '<section class="nq-side nq-' + id + '">' +
    '<div class="nq-team"><b data-h="' + id + 'name"></b><span data-h="' + id +
    'score"></span><strong data-h="' + id + 'hp"></strong></div>' +
    '<div class="nq-life"><i data-h="' + id + 'life"></i></div><div class="nq-stats">' +
    sub('a', a) + sub('b', b) + '</div></section>'
}

const plate = vitals('you', '耐力', '能量') + vitals('foe', '破韧', '怒气') +
  '<div class="nq-clock" data-h="clock"></div>' +
  '<div class="nq-shield nq-l" data-h="left">Q</div><div class="nq-shield nq-r" data-h="right">E</div>' +
  '<div class="nq-evade" data-h="evade"></div>' +
  '<div class="nq-keys"><div><kbd>A</kbd><kbd>S</kbd><kbd>D</kbd> 闪避　<kbd>Q</kbd><kbd>E</kbd> 格挡</div>' +
  '<div><kbd>空格</kbd> 拳域　<kbd>T</kbd> 挑衅　<kbd>Esc</kbd> 暂停</div></div>' +
  '<div class="nq-note" data-h="note"></div>' +
  '<div class="nq-tip" data-h="tip"><b data-h="caption"></b><strong data-h="instruction"></strong>' +
  '<div class="nq-track" data-h="track"><i data-h="fill"></i><span data-h="perfect"></span></div></div>' +
  '<div class="nq-tag" data-h="tag"></div><div class="nq-effect" data-h="effect"></div>' +
  '<div class="nq-kanji" data-h="chant" lang="ja"></div>' +
  '<div class="nq-pop" data-h="pop"></div><div class="nq-flash" data-h="flash"></div>'

function set(el, value) {
  const text = String(value ?? '')
  if (el.textContent !== text) el.textContent = text
}
function fill(el, n) {
  const value = 'scaleX(' + meter(n).toFixed(4) + ')'
  if (el.style.transform !== value) el.style.transform = value
}
function health(hpNow, cap, shield) {
  return hp(hpNow) + ' / ' + hp(cap) + (shield > 0 ? '　盾 ' + hp(shield) : '')
}
function feedback(s) {
  if (s.readFeedback && (s.readFeedback.includes('精准') || s.readFeedback.includes('完美'))) return s.readFeedback
  if (s.cue === 'MISS') return s.teaching ? '再试一次' : '未命中'
  if (s.cue === 'LESSON') return '完成'
  if (s.cue === 'HURT') return '受击'
  if (s.cue === 'DODGE' || s.cue === 'PERFECT') return s.flash || '闪避'
  if (s.cue === 'BLOCK') return s.flash || '格挡'
  if (s.cue === 'COMBO') return s.combo
  if (s.cue === 'ARMOR' || s.cue === 'LAUNCH' || s.cue === 'BURST') return s.flash
  if (s.cue === 'BREAK') return '破韧'
  if (['HIT','HEAVY','CRIT'].includes(s.cue)) {
    const type = s.hitNova ? '破晓拳' : moves[s.hitMotion] || moves[s.hitType] || '命中'
    return (s.hitCritical ? '暴击  ' : '') + (s.punchLeft ? '左' : '右') + type
  }
  return ''
}

export class Hud {
  constructor(root, camera) {
    this.camera = camera
    const panel = document.createElement('div')
    panel.className = 'nq-hud'
    panel.hidden = true
    panel.innerHTML = plate
    root.append(panel)
    this.panel = panel
    this.el = Object.fromEntries([...panel.querySelectorAll('[data-h]')].map(node => [node.dataset.h, node]))
    this.keys = [...panel.querySelectorAll('kbd')]
    this.last = {}
    this.lastDigits = null
  }

  score(s) {
    const e = this.el
    set(e.clock, clock(s))
    e.clock.classList.toggle('urgent', s.time <= 10 && !s.training && !s.overtime && s.phase === 'FIGHT')
    set(e.youname, '玩家')
    set(e.foename, s.name || '奶蛙')
    set(e.youscore, s.score + ' 分')
    set(e.foescore, s.enemyScore + ' 分')
    set(e.youhp, health(s.hp, s.maxHp, s.shield))
    set(e.foehp, health(s.enemyHp, s.maxEnemyHp, s.foeShield))
    fill(e.youlife, s.hp / s.maxHp)
    fill(e.foelife, s.enemyHp / s.maxEnemyHp)
    fill(e.youa, s.stamina / 100)
    fill(e.youb, s.energy / 100)
    fill(e.foea, s.breakValue / 100)
    fill(e.foeb, s.rage)
    set(e.youan, Math.floor(s.stamina))
    set(e.youbn, s.energy)
    set(e.foean, Math.floor(s.breakValue))
    set(e.foebn, Math.floor(100 * s.rage))
    for (const key of this.keys) {
      const k = key.textContent
      key.classList.toggle('held', k !== 'Esc' && (s.keys || '').includes(k === '空格' ? ' ' : k))
    }
    const notes = []
    if (s.practice) notes.push(s.demo || s.practiceWait > 0 ? s.practice.split('\n')[0] : s.practice)
    if (s.campaign && s.goals) notes.push(...s.goals)
    if (s.floor) notes.push('远征  ·  第 ' + s.floor + ' 层' + (s.master ? '  ·  限时击倒' : ''))
    if (s.surge) notes.push('已化解  ' + s.surge.successes + ' / ' + s.surge.beats)
    else if (s.boss) {
      const extra = s.boss === 'RIFT' ? '  ·  裂痕 ' + s.cracks + '/3' : s.echoRead ? '  ·  拳路已被识破' : ''
      notes.push('首领  ·  第 ' + s.bossPhase + ' 阶段' + extra)
    }
    if (!notes.length) {
      if (s.moodVisible && s.mood !== 'NORMAL') notes.push(s.mood === 'ANGRY' ? '对手发怒  ·  小心连攻' : '对手虚弱  ·  趁机反攻')
      if (s.armor > 0) notes.push((parts[s.armorPart] || '') + '护甲  × ' + s.armor)
      if (!notes.length) notes.push('点击直拳　长按松开勾拳\n按住 W 或上划出上勾拳')
    }
    set(e.note, notes.join('\n'))
  }

  prompt(s) {
    const [caption, action, tone, fraction] = fightPrompt(s)
    const e = this.el
    const surgeCue = s.surge?.prompt
    const active = !s.resuming && !s.demo && !s.practiceWait && s.phase === 'FIGHT' && !s.stun && !s.stiff
    const classic = active && !s.readRing && !s.surge && s.qte > 0 && !(s.teaching && s.lesson >= 3)
    const block = classic ? s.guard : active && surgeCue?.startsWith('BLOCK_') ? surgeCue.slice(6) : null
    const both = block === 'BOTH' || block === 'FRONT' || block === 'EITHER'
    e.left.hidden = !both && block !== 'LEFT'
    e.right.hidden = !both && block !== 'RIGHT'
    const match = classic ? s.guardingNow : s.surge?.ready
    e.left.classList.toggle('ready', !!match && s.keys?.includes('Q'))
    e.right.classList.toggle('ready', !!match && s.keys?.includes('E'))
    e.evade.hidden = !(active && surgeCue && s.surge.kind === 'RIFT')
    if (!e.evade.hidden) {
      if (e.evade.dataset.dir !== surgeCue) e.evade.dataset.dir = surgeCue
      set(e.evade, surgeCue === 'LEFT' ? '← A' : surgeCue === 'RIGHT' ? 'D →' : 'S ↓')
      e.evade.classList.toggle('ready', !!match)
    }
    set(e.caption, caption)
    set(e.instruction, action)
    if (e.tip.dataset.tone !== tone) e.tip.dataset.tone = tone
    e.tip.classList.toggle('live', s.qte > 0 || !!s.surge?.prompt)
    e.tip.classList.toggle('long', action?.length > 15)
    e.track.hidden = fraction == null
    if (fraction != null) {
      fill(e.fill, fraction)
      e.perfect.hidden = !s.qte || s.stiff > 0 || s.stun > 0 || !!s.surge
      if (!e.perfect.hidden) e.perfect.style.width = meter(s.perfectWindow / s.window) * 100 + '%'
    }
  }

  // Freeze damage labels at contact in screen space. Reusing a simulation
  // snapshot for several render frames must not retrigger a hit or cue.
  project(s, part, x = 0, y = 0) {
    const position = s.targets?.[part]
    if (!position || !this.camera) return [.5, .47]
    const p = position.clone()
    p.x += x
    p.y += y
    p.project(this.camera)
    return [meter(.5 + p.x / 2), meter(.5 - p.y / 2)]
  }

  damage(s) {
    if (!s.digits?.length || this.lastDigits === s.digits) return
    this.lastDigits = s.digits
    let index = 0
    for (const [part, damage, shield, critical, practice] of s.digits) {
      const [x,y] = this.project(s, part)
      const sign = x < .49 ? -1 : 1
      const node = document.createElement('b')
      node.className = 'nq-digit' + (critical ? ' crit' : '') + (!damage ? ' absorbed' : '')
      node.style.left = (meter(x + sign * (.075 + index * .025)) * 100) + '%'
      node.style.top = Math.min(77, Math.max(24, y * 100 - index * 6)) + '%'
      node.textContent = (damage ? (practice ? '' : '−') + damage : '') + (shield ? ' 盾−' + shield : '')
      node.onanimationend = () => node.remove()
      this.el.pop.append(node)
      index++
    }
  }

  update(s, dt, time) {
    const e = this.el
    const visible = s.page === 'PLAY' && !!s.phase
    if (this.panel.hidden === visible) {
      this.panel.hidden = !visible
      if (!visible) {
        e.pop.replaceChildren()
        this.tagTime = this.effectTime = this.flashTime = 0
      }
    }
    if (!visible) return
    const old = this.last
    const fresh = s.fightId !== old.fightId
    if (fresh) {
      e.pop.replaceChildren()
      this.tagTime = this.effectTime = this.flashTime = 0
    }
    this.score(s)
    this.prompt(s)
    this.damage(s)
    const chant = s.surge?.chant || ''
    set(e.chant, chant)
    if (chant) {
      const [x, y] = this.project(s, 'HEAD', .47, .13)
      e.chant.style.left = Math.min(89, x * 100) + '%'
      e.chant.style.top = Math.max(19, y * 100 - 3) + '%'
    }
    if (!fresh && s.cueId !== old.cueId) {
      const label = feedback(s)
      if (label) {
        this.tagTime = .64
        set(e.tag, label)
      }
    }
    if (!fresh && s.effectId !== old.effectId && s.effect) {
      this.effectTime = 1.15
      set(e.effect, s.effect)
    }
    if (!fresh && s.playerHurtId !== old.playerHurtId) this.flashTime = .31
    this.flashTime = Math.max(0, this.flashTime - dt)
    this.tagTime = Math.max(0, this.tagTime - dt)
    this.effectTime = Math.max(0, this.effectTime - dt)
    e.flash.style.opacity = meter(this.flashTime / .31)
    e.tag.style.opacity = s.surge ? 0 : meter(this.tagTime / .19)
    e.effect.style.opacity = meter(this.effectTime / .25)
    this.last = {fightId:s.fightId, cueId:s.cueId, effectId:s.effectId, playerHurtId:s.playerHurtId}
  }
}
