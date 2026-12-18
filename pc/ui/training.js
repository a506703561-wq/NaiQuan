// Each label and action still comes from the current JVM menu.
const moves=['lesson','spar','drill_READ','drill_HEAVY','drill_GUARD','drill_RUSH',
  'drill_SPRING','drill_CHAIN','drill_PRESS','drill_SHAKE','drill_ARMOR','drill_TARGET',
  'drill_ESCAPE','drill_BREACH','drill_FINISH']
const shortcuts={
  READ:'红圈打 · 黄圈闪', HEAVY:'原地按满 0.3 秒', GUARD:'绕过防守打肚皮', RUSH:'4 秒打 6 拳',
  SPRING:'直拳接上勾', CHAIN:'看箭头换手', PRESS:'上勾接勾拳', SHAKE:'左右交替勾拳',
  ARMOR:'重拳或完美防守',TARGET:'蓄力瞄准移动靶',ESCAPE:'交替点 A 和 D',BREACH:'攒满 6 点出重拳',FINISH:'亮金松开'
}
function icon(el,parent,id){
  const n=id==='radio'?15:id==='gym'?1:id==='rings'?4:Math.max(0,moves.indexOf(id))
  const art=el(parent,'i','mt-sticker')
  const x=[.45,33.08,66.23,99.3][n%4]
  const y=[.54,33.06,66.1,99.04][Math.floor(n/4)]
  art.style.backgroundPosition=x+'% '+y+'%'
  // Keep the blue hook pointing right and the red hook pointing left.
  if(id==='drill_CHAIN')art.style.scale='-1 1'
  art.ariaHidden='true'
  return art
}

function gestures(parent,el){
  const rail=el(parent,'section','mt-gestures')
  el(rail,'b','mt-charge','免瞄准 · 划一下就出拳')
  const map=el(rail,'div','mt-gesture-map')
  for(const [hand,name] of [['L','左'],['R','右']]){
    const side=el(map,'div','mt-gesture mt-'+hand)
    el(side,'b','mt-upper',name+'上勾')
    el(side,'i','mt-arc mt-up')
    el(side,'i','mt-mouse')
    el(side,'b','mt-side-key',name+'键')
    el(side,'i','mt-arc mt-across')
    el(side,'b','mt-hook',name+'勾拳')
  }
  el(rail,'span','mt-power','直拳瞄准点按  ·  原地长按 0.3 秒重拳')
}

export function showTraining(menu,s,root,el,glyph){
  const m=s.menu, settings=m.title==='游戏设置', help=m.title==='玩法说明'
  const sheet=el(root,'section','mt-book'+(settings?' mt-settings':help?' mt-help':' mt-gym'))
  const left=el(sheet,'aside','mt-feature')
  el(left,'h1','',m.title)
  const hero=el(left,'div','mt-hero')
  const title=el(left,'b','mt-label')
  const caption=el(left,'div','mt-desc')
  const right=el(sheet,'section','mt-sheet')
  const header=el(right,'header')
  el(header,'b','',settings?'对战与显示':help?'操作指南':'拳法训练手册')
  if(!settings && !help)el(header,'span','',m.subtitle.split('·')[0].trim())
  const back=el(header,'button','mt-back')
  glyph(back,'back')
  el(back,'span','','返回')
  el(back,'kbd','','Esc')
  back.onclick=()=>menu.action(m.back)

  const map=new Map(m.items.map(it=>[it.id,it]))
  const list=menu.list=el(right,'div','mt-list list')
  if(settings){
    icon(el,hero,'radio')
    title.textContent='随心调节'
    caption.textContent=m.detail || s.warning || m.subtitle
    for(const id of ['rings','focus','arena','fullscreen']){
      const it=map.get(id),b=menu.button(list,it,'mt-option')
      el(b,'b','',id==='rings'?'攻防规则':it.label)
      if(id==='rings')el(b,'span','mt-value',it.label)
      el(b,'span','mt-optval',id==='fullscreen'?'F11　窗口 / 全屏':it.desc)
      glyph(b,id==='fullscreen'?'fullscreen':'go')
    }
    el(list,'b','mt-audio','声音')
    for(const id of ['volume','music']){
      const name=id==='volume'?'音效':'音乐'
      const line=el(list,'div','mt-level'),n=Math.round(s[id]*10)
      el(line,'b','',name)
      const adjust=dir=>{
        const b=menu.button(line,map.get(id+'_'+dir),'mt-knob')
        b.textContent=dir<0?'−':'＋'
        b.ariaLabel=(dir<0?'降低':'提高')+name
      }
      adjust(-1)
      const meter=el(line,'div','mt-meter')
      for(let i=0;i<10;i++)el(meter,'i',i<n?'on':'')
      adjust(1)
      el(line,'b','mt-percent',n*10+'%')
    }
    const end=el(right,'footer')
    el(end,'span','','点击项目切换　·　点 − / ＋ 调节音量')
    const quit=menu.button(end,map.get('quit'),'mt-quit')
    glyph(quit,'quit')
    el(quit,'span','','退出游戏')
    return
  }

  gestures(left,el)
  let selected
  const feature=(it,b)=>{
    if(b===selected)return
    selected?.classList.remove('mt-on')
    selected=b
    b.classList.add('mt-on')
    hero.replaceChildren()
    icon(el,hero,it.id)
    title.textContent=it.label
    caption.textContent=it.desc
  }
  const quick=el(list,'div','mt-quick')
  const book=el(list,'div','mt-drills')
  let n=0
  for(const source of m.items){
    const it={...source,desc:source.desc.replaceAll('摆拳','勾拳')}
    if(!help && it.id==='drill_HEAVY')it.desc='左键向右划、右键向左划，划一下就出拳。'
    const first=['lesson','spar','gym'].includes(it.id)
    const b=menu.button(first?quick:book,it,first?'mt-start':'mt-move')
    if(!first&&!help)el(b,'span','mt-num',String(++n).padStart(2,'0'))
    icon(el,b,it.id)
    el(b,'b','',it.label)
    if(!first)el(b,'span','mt-hint',help?it.desc:shortcuts[it.id.slice(6)]||it.desc)
    if(help&&!first)el(b,'strong','mt-practice',it.id==='rings'?'切换':'练习')
    if(first)glyph(b,'go')
    b.addEventListener('pointerenter',()=>feature(it,b))
    b.addEventListener('focus',()=>feature(it,b))
    if(!selected)feature(it,b)
  }
  if(help){
    const bottom=el(right,'footer')
    el(bottom,'span','',m.subtitle)
    el(bottom,'span','',m.detail)
  }else{
    el(book,'span','mt-total','点击招式直接练习')
    el(right,'footer','',m.subtitle.split('·').slice(1).join('·').trim())
  }
}
