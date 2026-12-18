import { punchCue, displayPunch } from './punch-cue.js'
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
  BLOCK_LEFT:'只按住 Q 左防', BLOCK_RIGHT:'只按住 E 右防', BLOCK_BOTH:'同时按住 Q + E'
}
const surgePrep = {
  RIFT:'看方向，按 A、S、D 闪避',
  ORBIT:'蓝盾按 Q，红盾按 E，双盾一起按',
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


// Preview the first real guard, without advancing the simulation's scoring clock.
function orbitCue(b) {
  if (b?.kind !== 'ORBIT' || b.depleted || b.settling || b.retreating) return null
  if (b.releaseAge >= 0) return b.prompt
  if (b.releaseAge < -1.2 || b.guardSide == null) return null
  return b.guardSide < 0 ? 'BLOCK_LEFT' : b.guardSide > 0 ? 'BLOCK_RIGHT' : 'BLOCK_BOTH'
}

function bossPrompt(b,s) {
  const count = b.successes + ' / ' + b.beats
  if (b.depleted || b.settling) {
    const result = {ORBIT:'防住', RIFT:'闪过', ECHO:'命中'}[b.kind]
    return [b.title + (b.passed ? '   ·   全数化解' : ''), result + ' ' + count, b.passed ? 'mint' : 'red']
  }
  if (b.retreating || b.releaseAge < 0) {
    const lead = b.retreating ? '准备' : ticks(-b.releaseAge)
    const preview = orbitCue(b)
    if (preview) return ['第一击   ·   ' + lead, surgeMoves[preview], 'gold']
    return [b.title + '   ·   ' + lead, surgePrep[b.kind], 'gold', b.charge]
  }
  if (b.kind === 'ECHO') {
    return punchCue(s,'对波 ' + count + ' · ' + ticks(b.span-b.releaseAge),'RAPID',
      {goal:'瞄准光束中心',remaining:1-b.progress})
  }
  let action = surgeMoves[b.prompt] || '准备接招'
  if (b.prompt === 'BLOCK_LEFT' && s.keys?.includes('E')) action = '松开 E，只按住 Q'
  if (b.prompt === 'BLOCK_RIGHT' && s.keys?.includes('Q')) action = '松开 Q，只按住 E'
  return [b.title + '   ' + (b.index + 1) + ' / ' + b.beats + (b.ready ? '   ·   保持' : ''),
    action, b.ready ? 'mint' : 'gold', 1 - b.beatProgress]
}

function defense(s) {
  const remain = 1 - s.threat
  const beat = s.violetBeat > 0 ? '   ' + s.violetBeat + '/3' : s.windmillBeat >= 0 ? '   ' + (s.windmillBeat + 1) + '/4' : ''
  const title = s.rescue ? '绝境救援' : (s.move || '来拳') + beat
  if (s.readRing === 'HIT') {
    return punchCue(s,s.readCorrection || title,'JAB',
      {target:s.readPart,goal:(parts[s.readPart] || '')+'红圈',tone:'red',remaining:remain})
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
  if (s.follow === 'SEQUENCE') return punchCue(s,'跟拳 '+n+' · '+label,s.nextPunch,
    {left:s.nextLeft,strict:true,remaining:left})
  if (s.follow === 'TARGET') return punchCue(s,'追靶 · '+label,'CHARGE',
    {target:s.ring,goal:'移动靶心',tone:'gold',remaining:left})
  return punchCue(s,'连打 '+n+' · '+label,'RAPID',
    {goal:(parts[s.ring] || '')+'红圈',target:s.ring,tone:'red',remaining:s.ringTimeFraction})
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
    return punchCue(s,'空中连打 × '+s.barrageHits,'RAPID',
      {goal:(parts[s.ring] || '')+'红圈',target:s.ring,tone:'red',remaining:s.ringTimeFraction})
  }
  if (s.phase === 'FINISH') return punchCue(s,'终结拳 · '+ticks(s.finishLeft),'CHARGE',
    {goal:'终结一拳',needAim:false,tone:'gold',remaining:s.finishLeft/10})
  if (s.surge) return bossPrompt(s.surge,s)
  if (s.canSkip) return ['按 Enter 跳过   ·   稍后自动重试', lessons[s.lesson], 'gold']
  if (s.stun > 0) return ['眩晕   ' + s.shakes + ' / 6   ·   ' + ticks(s.stun), '交替按 A 和 D 挣脱', 'red', s.shakes / 6]
  if (s.stiff > 0) return [s.ultimateCharging ? '终极攻击蓄力' : '耐力耗尽', '松开防守，等待 ' + ticks(s.stiff), 'red']
  if (s.breach > 0) return punchCue(s,'破域 · '+ticks(s.breach),'CHARGE',{goal:'重拳破域',tone:'gold',remaining:s.openingFraction})
  if (s.follow !== 'NONE') return pursuit(s)
  if (s.qte > 0) {
    const prompt = defense(s)
    if (s.domain) prompt[0] = '破域 ' + s.domainEnergy + '/6   ·   ' + prompt[0]
    return prompt
  }
  if (s.teaching) {
    const caption='教学 '+(s.lesson+1)+'/'+s.lessonCount+' · '+ticks(s.lessonRemaining)
    const remaining=s.lessonRemaining/7
    if(s.lesson===0)return punchCue(s,caption,'JAB',{goal:'瞄准奶蛙',remaining})
    if(s.lesson===1)return punchCue(s,caption,'CHARGE',{goal:'重拳',remaining})
    if(s.lesson===5)return punchCue(s,caption,'JAB',{goal:'脸颊金圈',target:'HEAD',tone:'gold',remaining})
    if(s.lesson===6)return punchCue(s,caption,'CHARGE',{goal:'重击肚皮',target:'BELLY',remaining})
    return [caption,lessons[s.lesson] || '完成','mint',remaining]
  }
  if (s.counter > 0 && s.opening) {
    const type=s.counterPunch && s.breakGate==='NONE'?s.counterPunch:'JAB'
    return punchCue(s,parts[s.opening]+'金圈 · '+ticks(s.counter),type,
      {target:s.opening,goal:type==='JAB'?'反击':moves[type],tone:'gold',remaining:s.openingFraction})
  }
  if (s.flight > 0) return ['击飞', '等待回场，留意反扑', 'gold']
  if (s.taunting && s.opening) return punchCue(s,'打断嘲讽','JAB',{target:s.opening,goal:parts[s.opening]+'金圈',tone:'gold',remaining:s.openingFraction})
  if (s.transforming) return s.level===22? punchCue(s,'变形中','JAB',{goal:'抢先出拳',remaining:s.transformProgress})
    : ['变形中','等待变形结束','gold',s.transformProgress]
  if (s.domain) return ['破域   ' + s.domainEnergy + ' / 6', s.readRings ? '打红圈或完美闪避攒点' : '格挡、打断或完美闪避攒点', 'gold']
  if (s.overtime) return punchCue(s,'加时','JAB',{goal:'抢先打中空当',tone:'red'})
  if (s.canDash) return punchCue(s,'追击机会','JAB',{goal:'直拳追上'})
  if (s.drill === 'GUARD') return punchCue(s,'绕过护架','JAB',{target:'BELLY'})
  if (s.drill === 'READ') return ['红黄攻防', '松开按键，等下一拍', 'gold']
  if (s.nextPunch && (s.comboStep > 0 || s.drill === 'FREE')) {
    const strict=s.comboStep>0 && s.comboTrack===2
    return punchCue(s,s.comboAim ? parts[s.comboAim]+'命中加成' : '推荐连招',s.nextPunch,
      {left:s.nextLeft,strict,remaining:s.comboStep?s.comboRemaining:undefined})
  }
  if (s.drill==='FREE' && s.practice?.startsWith('重拳练习'))
    return punchCue(s,'重拳练习','CHARGE',{goal:'重拳'})
  if (s.aura > 0) return punchCue(s,'拳域 · '+ticks(s.aura),s.realmReady?'CHARGE':'RAPID',
    {goal:s.realmReady?'破晓拳':'快速重击',tone:'gold',remaining:s.aura/5})
  if (s.canUnleash) return ['能量已满', '按空格开启拳域', 'gold']
  if (s.weakPhaseTarget) return punchCue(s,'对手虚弱','RAPID',{target:s.weakPhaseTarget,tone:'gold'})
  if (s.rallyTip && !s.guardPart && !s.rallyTip.includes('直拳')) return ['观察对手',s.rallyTip,'mint']
  if (s.guardPart) return punchCue(s,'对手护住'+parts[s.guardPart],'JAB',{target:s.guardPart==='BELLY'?'HEAD':'BELLY'})
  if (s.rallyTip) return punchCue(s,'对手后撤','JAB',{goal:'直拳截停'})
  if (s.armor > 0) return punchCue(s,'护甲 × '+s.armor,'CHARGE',{goal:(parts[s.armorPart]||'')+'破甲',target:s.armorPart,tone:'gold'})
  if (s.boss && s.echoRead) return punchCue(s,'拳路被识破','JAB',{goal:'换手反击',left:!s.punchLeft,tone:'red'})
  if (s.weak) return punchCue(s,'弱点 · '+parts[s.weak],'CHARGE',{goal:'重击菱形',target:s.weak,tone:'gold'})
  return punchCue(s,'寻找空当','JAB',{goal:'瞄准奶蛙'})
}

function vitals(id, a, b) {
  const sub = (k, label) => '<div class="nq-sub"><em>' + label + '</em><span><i data-h="' + id + k +
    '"></i></span><strong data-h="' + id + k + 'n"></strong></div>'
  return '<section class="nq-side nq-' + id + '" data-h="' + id + '">' +
    '<i class="nq-medal" data-h="' + id + 'medal" aria-hidden="true"></i><div class="nq-board">' +
    '<div class="nq-team"><b data-h="' + id + 'name"></b><span data-h="' + id +
    'score"></span><strong data-h="' + id + 'hp"></strong></div>' +
    '<div class="nq-life"><span data-h="' + id + 'loss"></span><i data-h="' + id + 'life"></i></div><div class="nq-stats">' +
    sub('a', a) + sub('b', b) + '</div></div></section>'
}

function instruction(id, prefix) {
  return '<div class="nq-' + id + ' nq-prompt" data-h="' + id + '"><div class="nq-ink">' +
    '<i class="nq-badge" data-h="' + prefix + 'badge" aria-hidden="true"></i>' +
    '<b data-h="' + prefix + 'caption"></b><strong data-h="' + prefix + 'instruction"></strong>' +
    '<span class="nq-punch-sub" hidden data-h="' + prefix + 'sub"></span>' +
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

function shield(side, key) {
  return '<div class="nq-shield nq-' + side[0] + '" data-h="' + side + '" hidden>' +
    '<strong>' + key + '</strong><b data-h="' + side + 'label"></b>' +
    '<span><i data-h="' + side + 'time"></i></span></div>'
}

const plate = vitals('you', '耐力', '能量') + vitals('foe', '破韧', '怒气') +
  '<div class="nq-clock" data-h="clock"></div>' +
  shield('left', 'Q') + shield('right', 'E') +
  '<div class="nq-evade" data-h="evade"></div>' +
  '<div class="nq-keys"><i class="nq-badge" data-icon="keyboard"></i><div><kbd data-key="A">A</kbd> 左闪　<kbd>S</kbd> 下闪　<kbd data-key="D">D</kbd> 右闪</div>' +
  '<div><kbd data-key="Q">Q</kbd> 左防　<kbd data-key="E">E</kbd> 右防　<kbd>T</kbd> 挑衅</div>' +
  '<div><kbd data-key=" ">空格</kbd> 拳域　 <kbd>Esc</kbd> 暂停</div></div>' +
  '<div class="nq-mousepad"><i class="nq-badge" data-icon="mouse"></i><div class="nq-note"><div class="nq-goals" data-h="note"></div>' +
  '<div class="nq-mouse"><kbd data-key="L">左键</kbd> / <kbd data-key="R">右键</kbd> 点按直拳 · 长按蓄力</div>' +
  '<div class="nq-swipe-keys"><span><i></i><u></u>左勾</span><span><i></i><u></u>右勾</span>' +
  '<span><i></i><i></i><u></u>上勾</span></div><div>免瞄准，划一下出拳　<kbd>F</kbd> 取消</div></div></div>' +
  instruction('tip', '') + instruction('call', 'side') +
  '<div class="nq-pointer" data-h="pointer" aria-hidden="true" hidden><i></i><b data-h="gesture"></b></div>' +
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
    const hurt = prev != null && next < prev
    el[team].classList.toggle('nq-danger', next > 0 && next <= .2)
    if (hurt) {
      punchIn(el[team + 'medal'], 1.09)
      punchIn(el[team + 'hp'], 1.1)
    }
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
  displayPunch(card,el[prefix+'sub'],move,action,info[4])
  if (!info[4] && move.textContent !== action) {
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

  // Keep the button and its painted motion trail together. Moving the group
  // across the reticle must never mirror the hand or the required gesture.
  placePointer(s, cue) {
    const {pointer,gesture} = this.el
    if (pointer.hidden !== !cue) pointer.hidden = !cue
    if (!cue) return
    const {x,y,ring} = s.sight
    const {hand,stage,swipe,move,either,suggested} = cue
    const target = cue.target || (suggested && (s.aim || suggested))
    const dir = stage === 'cancel' ? '' : swipe
    const mouse = either ? 'either' : hand
    if (pointer.dataset.mouse !== mouse) pointer.dataset.mouse = mouse
    if (pointer.dataset.swipe !== dir) pointer.dataset.swipe = dir
    if (pointer.dataset.strike !== stage) pointer.dataset.strike = stage
    const verb = stage === 'cancel' ? '换键' : stage === 'release' ? '松开出拳' :
      stage === 'aim' || (stage === 'tap' && target && s.aim !== target) ? '瞄准' :
      stage === 'tap' ? (move === 'RAPID' ? '连点' : '点按') : '蓄力'
    const part = stage === 'tap' || stage === 'aim' ? parts[target] || '' : ''
    const label = dir ? '' : verb + part
    set(gesture, label)
    const w = innerWidth, h = innerHeight, u = Math.max(9, Math.min(28, w*.0112, h*.02))
    const width = (label.length>2 ? 6 : dir && dir !== 'up' ? 6.85 : 3.6)*u
    const height = (dir === 'up' ? 6.85 : dir ? 3.6 : 4.7)*u
    const gap = 1.48*u, pad = .6*u
    // Keep the complete arrow between the score belts and lower controls.
    // Reserve less space in unusually short windows so the cue stays visible.
    const upperEdge = Math.min(h*.2, h*.018 + 7.7*u)
    const lowerEdge = Math.min(h*.22, 10.7*u)
    const top = Math.max(upperEdge, Math.min(h-height-lowerEdge, y-height+1.8*u + (dir ? 0 : 1.1*u)))
    const candidate = side => {
      let edge = x + gap*side
      if (ring && Math.abs(y-ring.y) < ring.outer+height && Math.abs(x-ring.x) < ring.outer+width+gap)
        edge = side*Math.max(side*edge, side*ring.x + ring.outer + pad)
      const left = side === 1 ? edge : edge-width
      const overlaps = this.call && Math.abs(left+width/2-this.call.x) < 7.6*u+width/2 &&
        Math.abs(top+height/2-this.call.y) < 4.8*u+height/2
      const cost = Math.abs(x-edge) + (left<pad || left+width>w-pad ? w : 0) + (overlaps ? 10*u : 0)
      return {left,cost}
    }
    const prefer = dir === 'left' || (dir !== 'right' && hand === 'R') ? -1 : 1
    const a = candidate(prefer), b = candidate(-prefer)
    const left = Math.max(pad, Math.min(w-width-pad, a.cost <= b.cost+u ? a.left : b.left))
    const position = 'translate3d('+Math.round(left + (label.length>2 ? 1.2*u : 0))+'px,'+Math.round(top)+'px,0)'
    if (pointer.style.transform !== position) pointer.style.transform = position
  }

  // Both modes use the same pair of shields. Each shield has its own clock
  // and held state, so switching from a double to a single is unambiguous.
  showGuard(s, block) {
    if (!block && !this.block) return
    const b = s.surge
    const preview = b?.releaseAge < 0
    const both = block === 'BOTH' || block === 'FRONT'
    const either = block === 'EITHER'
    const beat = b ? (preview ? 'preview' : b.index) : s.move
    const remaining = b ? 1 - b.beatProgress : 1 - s.threat
    const update = (id, key, other, single) => {
      const shield = this.el[id]
      const show = single || both || either
      if (shield.hidden !== !show) shield.hidden = !show
      if (!show) return
      const down = s.keys?.includes(key)
      const wrong = b && single && s.keys?.includes(other)
      const ready = !wrong && down && (preview || both || (b ? b.ready : s.guardingNow))
      const label = wrong ? '松开 ' + other : ready ? '保持' : both ? '一起按' :
        either ? '任选一键' : preview ? '准备' : b ? '只按此键' : '按住'
      set(this.el[id + 'label'], label)
      shield.classList.toggle('ready', !!ready)
      fill(this.el[id + 'time'], remaining)
      if (beat !== this.guardBeat || block !== this.block) punchIn(shield, 1.2)
    }
    update('left', 'Q', 'E', block === 'LEFT')
    update('right', 'E', 'Q', block === 'RIGHT')
    this.guardBeat = beat
    this.block = block
  }

  prompt(s, dt) {
    const info = s.punchPrompt || fightPrompt(s)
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
    const surgeCue = s.surge?.kind === 'ORBIT' ? orbitCue(s.surge) : s.surge?.prompt
    const active = !s.resuming && !s.demo && !s.practiceWait && s.phase === 'FIGHT'
    const classic = active && !s.readRing && !s.surge && !s.stun && !s.stiff && s.qte > 0 && !(s.teaching && s.lesson >= 3)
    const block = classic ? s.guard : active && surgeCue?.startsWith('BLOCK_') ? surgeCue.slice(6) : null
    this.showGuard(s, block)
    e.evade.hidden = !(active && surgeCue && s.surge.kind === 'RIFT')
    if (!e.evade.hidden) {
      if (e.evade.dataset.dir !== surgeCue) e.evade.dataset.dir = surgeCue
      set(e.evade, surgeCue === 'LEFT' ? '← A' : surgeCue === 'RIGHT' ? 'D →' : 'S ↓')
      e.evade.classList.toggle('ready', !!s.surge.ready)
    }
    const perfect = s.qte && !(s.stiff > 0 || s.stun > 0 || s.surge) ? meter(s.perfectWindow / s.window) : 0
    const key = tone + String(action).replace(/[\d.]+/g, '')
    const counted = s.followHits > this.last.followHits || s.barrageHits > this.last.barrageHits
    e.tip.classList.toggle('nq-timed', s.qte > 0 || !!s.surge?.prompt)
    showPrompt(e, 'tip', '', info, perfect, key !== this.promptKey, counted)
    const result = active && (s.surge?.depleted || s.surge?.settling)
    if (e.tip.hidden !== !!result) e.tip.hidden = !!result
    e.call.classList.toggle('nq-result', !!result)
    const hide = !e.left.hidden || !e.right.hidden || (!result && !s.sight?.nodes.CHEST) || s.resuming || s.demo || !!s.practiceWait ||
      (s.phase !== 'FIGHT' && s.phase !== 'BARRAGE' && s.phase !== 'FINISH')
    if (e.call.hidden !== !!hide) e.call.hidden = !!hide
    if (!e.call.hidden) {
      showPrompt(e, 'call', 'side', info, perfect, key !== this.promptKey, counted)
      if (result) {
        this.call = null
        e.call.style.transform = 'translate(-50%, -50%)'
      } else this.placeCall(s, dt)
    } else {
      this.call = null
    }
    this.placePointer(s, hide || block || !e.evade.hidden ? null : info[4])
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
