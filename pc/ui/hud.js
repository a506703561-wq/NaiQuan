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
  if (type === 'UPPER') return 'W + 长按' + hand + '，松开打上勾拳'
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
    return [s.readCorrection || title + '   ·   左右键任选', '点击' + (parts[s.readPart] || '') + '红圈', 'red', remain]
  }
  const slip = dodges[s.dodge]
  const green = s.guardingNow || s.slippingNow
  const prep = green ? '保持到落拳' : s.qte <= s.perfectWindow ? '完美时机' : ''
  if (s.readRing === 'EVADE') {
    return ['黄圈   ·   ' + (prep || title), '按住 ' + slip, green ? 'mint' : 'gold', remain]
  }
  const guard = guards[s.guard] || 'Q + E 双防'
  const text = '按住 ' + (s.teaching && s.lesson >= 3 && slip ? slip
    : guard + (slip && !s.rescue ? '   或   ' + slip.replace('A 或 D', 'A / D') : ''))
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
    Math.max(s.holdL, s.holdR) >= .3 ? '松开鼠标，终结对手' : '长按左键或右键 0.3 秒后松开', 'gold', s.finishLeft / 10]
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
  if (s.canDash) return ['追击机会', '瞄准奶蛙，点按直拳追上', 'mint']
  if (s.drill === 'GUARD') return ['绕过护架', '瞄准肚皮，点击鼠标', 'mint']
  if (s.drill === 'READ') return ['红黄攻防', '松开按键，等下一拍', 'gold']
  if (s.nextPunch && (s.comboStep > 0 || s.drill === 'FREE')) return [
    s.comboAim ? parts[s.comboAim] + '命中加成' : '推荐连招', punch(s.nextPunch, s.nextLeft), 'mint', s.comboStep ? s.comboRemaining : undefined]
  if (s.aura > 0) return ['拳域   ·   ' + ticks(s.aura), s.realmReady ? '瞄准空当，长按松开打破晓拳' : '快速点按，每拳都算重拳', 'gold', s.aura / 5]
  if (s.canUnleash) return ['能量已满', '按空格开启拳域', 'gold']
  if (s.weakPhaseTarget) return ['对手虚弱', '抢攻' + parts[s.weakPhaseTarget], 'gold']
  if (s.rallyTip) return ['观察对手', s.rallyTip, 'mint']
  if (s.guardPart) return ['对手护住' + parts[s.guardPart], '改打' + (s.guardPart === 'BELLY' ? '脸颊' : '肚皮'), 'mint']
  if (s.armor > 0) return ['护甲   × ' + s.armor, '长按松开，重击' + (parts[s.armorPart] || '') + '破甲', 'gold']
  if (s.boss && s.echoRead) return ['拳路被识破', '换手或换拳型', 'red']
  if (s.weak) return ['弱点   ·   ' + parts[s.weak], '瞄准菱形，长按松开打重拳', 'gold']
  return ['寻找空当', '瞄准奶蛙，点击左键或右键', 'mint']
}

function vitals(id, a, b) {
  const sub = (k, label) => '<div class="nq-sub"><em>' + label + '</em><span><i data-h="' + id + k +
    '"></i></span><strong data-h="' + id + k + 'n"></strong></div>'
  return '<section class="nq-side nq-' + id + '" data-h="' + id + '">' +
    '<div class="nq-team"><b data-h="' + id + 'name"></b><span data-h="' + id +
    'score"></span><strong data-h="' + id + 'hp"></strong></div>' +
    '<div class="nq-life"><span data-h="' + id + 'loss"></span><i data-h="' + id + 'life"></i></div><div class="nq-stats">' +
    sub('a', a) + sub('b', b) + '</div></section>'
}

function instruction(id, prefix) {
  return '<div class="nq-' + id + ' nq-prompt" data-h="' + id + '"><div class="nq-ink">' +
    '<i class="nq-badge" data-h="' + prefix + 'badge" aria-hidden="true"></i>' +
    '<b data-h="' + prefix + 'caption"></b><strong data-h="' + prefix + 'instruction"></strong>' +
    '<div class="nq-track" data-h="' + prefix + 'track"><i data-h="' + prefix + 'fill"></i>' +
    '<span data-h="' + prefix + 'perfect"></span></div></div></div>'
}

function actionBadge(s) {
  if (s.phase === 'INTRO' || s.resuming || s.phase === 'VICTORY' && !s.won) return 'frog'
  if (s.phase === 'VICTORY' || s.phase === 'IMPACT' || s.rushComplete || s.practicePassed) return 'cup'
  if (s.phase === 'FINISH' || s.follow === 'TARGET') return 'charge'
  if (s.surge) return ({RIFT:'dodge', ORBIT:'block', ECHO:'punch'})[s.surge.kind] || 'target'
  if (s.readRing === 'HIT' || s.phase === 'BARRAGE' || s.follow === 'RUSH') return 'target'
  if (s.readRing === 'EVADE' || s.stun > 0 || s.teaching && [3,4].includes(s.lesson)) return 'dodge'
  if (s.qte > 0 || s.teaching && s.lesson === 2) return 'block'
  if (s.nextPunch && (s.comboStep > 0 || s.drill === 'FREE' || s.follow === 'SEQUENCE'))
    return s.nextPunch === 'UPPER' || s.nextPunch === 'CHARGE' ? 'charge' : 'punch'
  if (s.counter > 0 || s.taunting || s.weak || s.teaching && s.lesson === 5) return 'target'
  if (s.armor > 0 || s.teaching && [1,6].includes(s.lesson) || s.canUnleash || s.aura > 0) return 'charge'
  return 'punch'
}

const plate = vitals('you', '耐力', '能量') + vitals('foe', '破韧', '怒气') +
  '<div class="nq-clock" data-h="clock"></div>' +
  '<div class="nq-shield nq-l" data-h="left">Q</div><div class="nq-shield nq-r" data-h="right">E</div>' +
  '<div class="nq-evade" data-h="evade"></div>' +
  '<div class="nq-keys"><i class="nq-badge" data-icon="keyboard"></i><div><kbd>A</kbd> 左闪　<kbd>S</kbd> 下闪　<kbd>D</kbd> 右闪</div>' +
  '<div><kbd>Q</kbd> 左防　<kbd>E</kbd> 右防　<kbd>T</kbd> 挑衅</div>' +
  '<div><kbd data-key=" ">空格</kbd> 拳域　 <kbd>Esc</kbd> 暂停</div></div>' +
  '<div class="nq-mousepad"><i class="nq-badge" data-icon="mouse"></i><div class="nq-note"><div class="nq-goals" data-h="note"></div>' +
  '<div class="nq-mouse"><kbd data-key="L">左键</kbd> / <kbd data-key="R">右键</kbd> 点击直拳</div>' +
  '<div>长按松开勾拳　加 <kbd>W</kbd> 或上划出上勾拳</div></div></div>' +
  instruction('tip', '') + instruction('call', 'side') +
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
function vitality(el, team, next, prev) {
  const loss = el[team + 'loss']
  if (prev == null || next !== prev) {
    loss.classList.toggle('drain', next < prev)
    fill(loss, next)
    fill(el[team + 'life'], next)
  }
}
function punchIn(node, scale = 1.13) {
  if (!node.animate || matchMedia('(prefers-reduced-motion: reduce)').matches) return
  node.animate([{scale: String(scale)}, {scale:'1'}], {duration:175, easing:'ease-out'})
}
const textWidth = t => String(t || '').replace(/\s+/g,' ').replace(/[\x00-\x7f]{1,2}/g,'x').length

function showPrompt(el, id, prefix, info, perfect, animated, counted) {
  const [caption, action, tone, fraction] = info
  const card = el[id], head = el[prefix + 'caption'], move = el[prefix + 'instruction']
  const track = el[prefix + 'track'], zone = el[prefix + 'perfect']
  if (head.textContent !== caption) {
    set(head, caption)
    card.classList.toggle('wide', textWidth(caption) > 12)
  }
  if (move.textContent !== action) {
    const wrap = id === 'call' && textWidth(action) > 9
    const cut = wrap && action?.match(/，|   (?=或   )/)
    if (cut) {
      const at = cut.index + cut[0].length
      move.replaceChildren(action.slice(0,at), document.createElement('br'), action.slice(at))
    } else set(move, action)
    card.classList.toggle('long', wrap || (id === 'tip' && action?.length > 15))
  }
  if (card.dataset.tone !== tone) card.dataset.tone = tone
  if (track.hidden !== (fraction == null)) track.hidden = fraction == null
  if (!track.hidden) {
    fill(el[prefix + 'fill'], fraction)
    if (zone.hidden !== !perfect) zone.hidden = !perfect
    if (perfect) zone.style.width = perfect * 100 + '%'
  }
  if (animated) punchIn(move, 1.08)
  if (counted) punchIn(head)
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

  score(s, fresh) {
    const e = this.el
    set(e.clock, clock(s))
    e.clock.classList.toggle('urgent', s.time <= 10 && !s.training && !s.overtime && s.phase === 'FIGHT')
    set(e.youname, '玩家')
    set(e.foename, s.name || '奶蛙')
    set(e.youscore, s.score + ' 分')
    set(e.foescore, s.enemyScore + ' 分')
    set(e.youhp, health(s.hp, s.maxHp, s.shield))
    set(e.foehp, health(s.enemyHp, s.maxEnemyHp, s.foeShield))
    vitality(e, 'you', s.hp / s.maxHp, fresh ? null : this.last.you)
    vitality(e, 'foe', s.enemyHp / s.maxEnemyHp, fresh ? null : this.last.foe)
    e.youb.classList.toggle('charged', !!s.canUnleash)
    e.youb.classList.toggle('active', s.aura > 0)
    e.you.classList.toggle('active', s.aura > 0)
    fill(e.youa, s.stamina / 100)
    fill(e.youb, s.energy / 100)
    fill(e.foea, s.breakValue / 100)
    fill(e.foeb, s.rage)
    set(e.youan, Math.floor(s.stamina))
    set(e.youbn, s.energy)
    set(e.foean, Math.floor(s.breakValue))
    set(e.foebn, Math.floor(100 * s.rage))
    for (const key of this.keys) {
      const k = key.dataset.key || key.textContent
      key.classList.toggle('held', k !== 'Esc' && (s.keys || '').includes(k))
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
    }
    set(e.note, notes.join('\n'))
  }

  // Use the same logical pixels as the aim canvas. A side switch needs a
  // clear advantage. Fade it in place so the card never sweeps over the ring.
  placeCall(s, dt) {
    const card = this.el.call
    const w = innerWidth, h = innerHeight, u = Math.max(9, Math.min(28, w*.0112, h*.02))
    const {nodes, focus, x:mx, y:my} = s.sight
    const [cx, cy] = nodes.CHEST
    const [tx, ty] = focus || nodes.CHEST
    const half = 7.6*u, edge = half + .024*w, gap = 6.8*u
    const y = Math.max(h*.368, Math.min(h*.55, cy*.24 + ty*.76))
    const left = Math.max(edge, Math.min(nodes.LEFT[0], nodes.HEAD[0], cx, tx) - gap - half)
    const right = Math.min(w-edge, Math.max(nodes.RIGHT[0], nodes.HEAD[0], cx, tx) + gap + half)
    const prev = this.call
    const space = (x, side) => {
      const cursor = Math.abs(mx-x) < half+u*2 && Math.abs(my-y) < 5.2*u
      const busy = cursor || (side === 1 && !!s.surge?.chant)
      const room = side > 0 ? w-cx : cx
      return room + (prev?.side === side ? w*.14 : 0) - (busy ? w*.6 : 0)
    }
    let side = space(left, -1) > space(right, 1) ? -1 : 1
    if (left+half+gap > Math.min(cx,tx) && right-half-gap >= Math.max(cx,tx)) side = 1
    if (right-half-gap < Math.max(cx,tx) && left+half+gap <= Math.min(cx,tx)) side = -1
    const x = Math.max(edge, Math.min(w-edge, side === 1 ? right : left))
    const flip = !prev || prev.side !== side
    const a = flip || w !== prev.w || h !== prev.h ? 1 : 1 - Math.exp(-dt * 14)
    const px = Math.round(x + ((prev?.x ?? x) - x) * (1-a))
    const py = Math.round(y + ((prev?.y ?? y) - y) * (1-a))
    if (flip) {
      card.dataset.side = side === 1 ? 'right' : 'left'
      if (prev && card.animate && !matchMedia('(prefers-reduced-motion: reduce)').matches)
        card.firstElementChild.animate([{opacity:.3, scale:'.93'},{opacity:1, scale:'1'}], {duration:125, easing:'ease-out'})
    }
    if (flip || px !== prev.x || py !== prev.y)
      card.style.transform = 'translate3d('+px+'px,'+py+'px,0) translate(round(-50%,1px),round(-50%,1px))'
    this.call = {x:px, y:py, side, w, h}
  }

  prompt(s, dt) {
    const info = fightPrompt(s)
    const [, action, tone] = info
    const e = this.el
    const icon = actionBadge(s)
    const dir = icon !== 'dodge' ? '' : s.surge?.prompt || (s.dodge === 'DUCK' ? 'DUCK' : '')
    if (e.badge.dataset.dir !== dir) e.badge.dataset.dir = e.sidebadge.dataset.dir = dir
    if (e.badge.dataset.icon !== icon) {
      e.badge.dataset.icon = e.sidebadge.dataset.icon = icon
      punchIn(e.badge, 1.23)
      punchIn(e.sidebadge, 1.23)
    }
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
    const perfect = s.qte && !(s.stiff > 0 || s.stun > 0 || s.surge) ? meter(s.perfectWindow / s.window) : 0
    const key = tone + String(action).replace(/[\d.]+/g, '')
    const counted = s.followHits > this.last.followHits || s.barrageHits > this.last.barrageHits
    e.tip.classList.toggle('nq-timed', s.qte > 0 || !!s.surge?.prompt)
    showPrompt(e, 'tip', '', info, perfect, key !== this.promptKey, counted)
    const hide = !s.sight?.nodes.CHEST || s.resuming || s.demo || !!s.practiceWait ||
      (s.phase !== 'FIGHT' && s.phase !== 'BARRAGE' && s.phase !== 'FINISH')
    if (e.call.hidden !== !!hide) e.call.hidden = !!hide
    if (!e.call.hidden) {
      showPrompt(e, 'call', 'side', info, perfect, key !== this.promptKey, counted)
      this.placeCall(s, dt)
    } else {
      this.call = null
    }
    this.promptKey = key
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
      const sign = this.call ? -this.call.side : x < .49 ? -1 : 1
      const node = document.createElement('b')
      node.className = 'nq-digit' + (critical ? ' crit' : '') + (!damage ? ' absorbed' : '')
      const cx = (s.sight?.nodes.CHEST?.[0] ?? x * innerWidth) / innerWidth
      const edge = sign < 0 ? Math.min(x,cx) : Math.max(x,cx)
      node.style.left = Math.max(8, Math.min(92, edge * 100 + sign * (9 + index * 3))) + '%'
      node.style.top = Math.min(77, Math.max(32, y * 100 - index * 6)) + '%'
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
        this.call = null
        this.tagTime = this.effectTime = this.flashTime = 0
      }
    }
    if (!visible) return
    this.panel.classList.toggle('impact', s.phase === 'IMPACT')
    const old = this.last
    const fresh = s.fightId !== old.fightId
    if (fresh) {
      this.call = null
      e.pop.replaceChildren()
      this.tagTime = this.effectTime = this.flashTime = 0
    }
    this.score(s, fresh)
    this.prompt(s, dt)
    this.damage(s)
    const chant = s.surge?.chant || ''
    set(e.chant, chant)
    if (chant) {
      const [x, y] = this.project(s, 'HEAD', .47, .13)
      e.chant.style.left = Math.min(89, Math.max(77, x * 100)) + '%'
      e.chant.style.top = Math.min(46, Math.max(19, y * 100 - 3)) + '%'
    }
    if (!fresh && s.cueId !== old.cueId) {
      const label = feedback(s)
      if (label) {
        this.tagTime = .64
        set(e.tag, label)
        punchIn(e.tag, 1.25)
      }
    }
    if (!fresh && s.effectId !== old.effectId && s.effect) {
      this.effectTime = 1.15
      set(e.effect, s.effect)
      punchIn(e.effect, 1.2)
    }
    if (!fresh && s.playerHurtId !== old.playerHurtId) this.flashTime = .31
    this.flashTime = Math.max(0, this.flashTime - dt)
    this.tagTime = Math.max(0, this.tagTime - dt)
    this.effectTime = Math.max(0, this.effectTime - dt)
    e.flash.style.opacity = meter(this.flashTime / .31)
    e.tag.style.opacity = s.surge ? 0 : meter(this.tagTime / .19)
    e.effect.style.opacity = meter(this.effectTime / .25)
    this.last = {fightId:s.fightId, cueId:s.cueId, effectId:s.effectId, playerHurtId:s.playerHurtId,
      you:s.hp/s.maxHp, foe:s.enemyHp/s.maxEnemyHp, followHits:s.followHits, barrageHits:s.barrageHits}
  }
}
