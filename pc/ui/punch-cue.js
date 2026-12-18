// One instruction for the side, bottom and reticle. Swipes fire on movement.
// Only SEQUENCE and the alternating three-hook chain really require a specific hand.
const partName={HEAD:'脸颊',CHEST:'胸口',BELLY:'肚皮',LEFT:'左侧腹',RIGHT:'右侧腹'}
const kinds={HOOK:'勾拳',UPPER:'上勾拳',CHARGE:'重拳',CROSS:'直拳',JAB:'直拳',RAPID:'连打'}
const word={L:'左键',R:'右键'}
export function punchCue(s,caption,move,{left,strict=false,target,goal,remaining,tone='mint',needAim=true}={}){
  const l=s.holdL||0,r=s.holdR||0
  const pressed=l||r ? (r>l?'R':'L') : ''
  const required=left===false?'R':'L'
  const hand=strict?required:pressed||required
  const hold=hand==='L'?l:r
  const upper=move==='UPPER'
  const limit = move==='CHARGE' ? .30 : 0
  const swipe=upper?'up':move==='HOOK'?(hand==='L'?'right':'left'):''
  const either=!strict && !pressed && !swipe
  const key=either?'左/右键':word[hand]
  const guide=upper?'上划':hand==='L'?'右划':'左划'
  const title=swipe?key[0]+(upper?'上勾拳':'勾拳'):kinds[move] || '直拳'
  // A free straight may land anywhere on the opponent. Show one open
  // body part until the crosshair acquires a valid one. A required ring
  // always takes priority, even while the pointer is over a different part.
  const straight=move==='JAB'||move==='CROSS'
  const suggested=straight && needAim && !target
    ? s.comboAim || (s.guardPart==='CHEST' ? 'BELLY' : 'CHEST') : null
  const aim=target ? partName[target] : '瞄准奶蛙'
  const valid=!needAim || s.aim==null || (target ? s.aim===target : !!s.aim)
  const detail=goal || (target?'瞄准'+aim:title)
  const fill=limit?Math.min(1,hold/limit):0
  let action,stage,sub=detail
  if(strict && pressed && hand!==pressed && !hold){
    stage='cancel';action='换'+key;sub='按 F 取消当前拳'
  } else if(swipe){
    stage=hold?'draw':'hold'
    action=key+guide
    sub=title+' · 免瞄准'
  } else if(!limit){
    stage='tap'
    action=(move==='RAPID'?'连点':'点按')+key
    if(hold>0){
      if(valid){stage='release';action='松开'+key+'！'}
      else {stage='aim';action='按住'+key;sub=aim}
    }
  } else if(!hold){
    stage='hold';action=key+'蓄力'
    sub=(goal||title)+' · 0.3 秒'
  } else if(hold<limit){
    stage='charging';action='按住'+key;sub='蓄力中 · 别松开'
  } else if(!valid){
    stage='aim';action='按住'+key;sub='蓄满 · '+(goal==='移动靶心'?'对准靶心':target?'对准'+aim:aim)
  } else {
    stage='release';action='松开'+key+'！'
    sub=goal||title
  }
  return [caption,action,stage==='release'?'gold':tone,remaining,
    {hand,key,stage,sub,fill,limit,move,swipe,either,suggested,target:swipe?null:target}]
}

export function displayPunch(card,el,move,action,cue){
  if(!cue){
    if(card.hasAttribute('data-mouse')){
      delete card.dataset.mouse
      delete card.dataset.strike
      delete card.dataset.swipe
      card.classList.remove('nq-charging')
      el.hidden=true
      move.replaceChildren()
    }
    return
  }
  const {hand,key,stage,sub,fill,limit}=cue
  const mouse=cue.either?'either':hand
  if(card.dataset.mouse!==mouse)card.dataset.mouse=mouse
  if(card.dataset.strike!==stage)card.dataset.strike=stage
  if(card.dataset.swipe!==cue.swipe)card.dataset.swipe=cue.swipe
  if(el.textContent!==sub)el.textContent=sub
  if(el.hidden)el.hidden=false
  card.classList.toggle('nq-charging',!!limit)
  if(limit && card.style.getPropertyValue('--nq-power')!==String(fill))card.style.setProperty('--nq-power',String(fill))
  if(move.textContent!==action){
    const at=action.indexOf(key)
    if(at===-1)move.textContent=action
    else{
      const token=document.createElement('em')
      if(cue.either){
        const left=document.createElement('span'), right=document.createElement('span')
        left.textContent='左';right.textContent='右'
        token.append(left,'/',right,'键')
      } else token.textContent=key
      move.replaceChildren(action.slice(0,at),token,action.slice(at+key.length))
    }
  }
}
