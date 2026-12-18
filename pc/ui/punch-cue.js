import {motion,dragDirection} from './gesture.js'
// One instruction for the side, bottom and reticle. Timings match PcControls.release.
// Only SEQUENCE and the alternating three-hook chain really require a specific hand.
const partName={HEAD:'脸颊',CHEST:'胸口',BELLY:'肚皮',LEFT:'左侧腹',RIGHT:'右侧腹'}
const kinds={HOOK:'勾拳',UPPER:'上勾拳',CHARGE:'重拳',CROSS:'直拳',JAB:'直拳',RAPID:'连打'}
const word={L:'左键',R:'右键'}
export function punchCue(s,caption,move,{left,strict=false,target,goal,remaining,tone='mint',needAim=true,straight=false}={}){
  const l=s.holdL||0,r=s.holdR||0
  const pressed=l||r ? (r>l?'R':'L') : ''
  const required=left===false?'R':'L'
  const hand=strict?required:pressed||required
  const hold=hand==='L'?l:r
  const key=word[hand]
  const upper=move==='UPPER'
  const limit = move==='CHARGE' ? .30 : upper||move==='HOOK' ? .18 : 0
  const swipe=upper?'up':move==='HOOK'?(hand==='L'?'right':'left'):''
  const {x=0,y=0}=s['drag'+hand]||{}
  const actual=motion(hand==='L',hold*1000,x,y)
  const direction=dragDirection(hand==='L',x,y)
  const guide=upper?'向上拖':hand==='L'?'向右拖':'向左拖'
  const title=swipe?key[0]+(upper?'上勾拳':'勾拳'):kinds[move] || '直拳'
  const aim=target ? partName[target] : '瞄准奶蛙'
  // A gesture is graded by the button, travel and time, never the cursor.
  // Also handle a swipe used to charge, break armor or interrupt a red ring.
  const auto=actual==='HOOK'||actual==='UPPER'
  const valid=!!swipe || auto || !needAim || s.aim==null || (target ? s.aim===target : !!s.aim)
  const detail=goal || (target?'瞄准'+aim:title)
  const fill=limit?Math.min(1,hold/limit):0
  let action,stage,sub=detail
  if(strict && pressed && hand!==pressed && !hold){
    stage='cancel';action='换'+key;sub='按 F 取消当前拳'
  } else if(!limit){
    stage='tap'
    action=(move==='RAPID'?'连点':'点按')+key
    if(hold>=.18){
      if(straight && (actual==='HOOK'||actual==='UPPER')){stage='cancel';action='点按'+key;sub='按 F 取消后轻点'}
      else if(valid){stage='release';action='松开'+key+'！'}
      else {stage='aim';action='按住'+key;sub=aim}
    }
  } else if(!hold){
    stage='hold';action=swipe?'长按'+key:key+'蓄力'
    sub=swipe?title+' · '+guide:(goal||title)+' · 0.3 秒'
  } else if(swipe && direction!==move){
    stage='draw';action=guide;sub=key+'别松 · '+title
  } else if(hold<limit){
    stage='charging';action='按住'+key;sub='蓄力中 · 别松开'
  } else if(!valid){
    stage='aim';action='按住'+key;sub='蓄满 · '+(goal==='移动靶心'?'对准靶心':target?'对准'+aim:aim)
  } else {
    stage='release';action='松开'+key+'！'
    sub=goal||title
  }
  if(stage==='release' && auto)sub=key[0]+kinds[actual]+' · 自动瞄准'
  return [caption,action,stage==='release'?'gold':tone,remaining,{hand,key,stage,sub,fill,limit,move,swipe,auto}]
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
  if(card.dataset.mouse!==hand)card.dataset.mouse=hand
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
      token.textContent=key
      move.replaceChildren(action.slice(0,at),token,action.slice(at+key.length))
    }
  }
}
