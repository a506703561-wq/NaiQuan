// Roster portraits are stills of the same rigs shown in the live 3D preview.
// Preserve the supplied order of available opponents and all save-based locks.
const sections={
  '剧情模式':['route','story','挑战关卡'],
  '自由对战':['versus','free','选择对手'],
  '自由陪练':['practice','gym','开始陪练'],
  '战绩图鉴':['records','star','重温关卡'],
  '奶蛙图鉴':['archive','star','开始陪练']
}

function portrait(it){
  if(it.id==='secret'||it.id.endsWith('_22'))return 'awake'
  return it.art?.split('/').at(-1)?.split('.')[0] || '1'
}

function shortName(it){
  return it.label.replace(/^\d{2}\s+/,'')
}

function award(it){
  return it.desc?.match(/^[★☆]{3}/)?.[0] || ''
}

function splitRows(items,mode) {
  const lengths=mode==='route'?[4,4,4]:mode==='records'?[4,5,4]:[5,6,5]
  let i=0
  return lengths.map(n=>items.slice(i,i+=n)).filter(row=>row.length)
}

export function showRoster(menu,s,root,el,glyph){
  const m=s.menu,[mode,mark,verb]=sections[m.title]
  root.classList.add('rosterPage')
  const section=el(root,'section','rq-board rq-'+mode)
  const poster=el(section,'div','rq-poster')
  const top=el(poster,'header','rq-header')
  const title=el(top,'h1')
  el(title,'i','guideArt '+mark)
  el(title,'b','',m.title)
  el(top,'div','rq-sub',m.subtitle)

  if(m.back){
    const back=el(section,'button','rq-back')
    glyph(back,'back')
    el(back,'b','','返回')
    el(back,'kbd','','Esc')
    back.onclick=()=>menu.action(m.back)
  }

  const live=el(section,'aside','rq-current')
  live.setAttribute('aria-live','polite')
  const name=el(live,'h2')
  const info=el(live,'div','rq-copy')
  const pick=el(live,'button','rq-pick')
  let selected
  function inspect(b,it,tool){
    if(selected===b)return
    selected?.classList.remove('rq-selected')
    selected=b
    b.classList.add('rq-selected')
    const locked=!it.enabled
    live.classList.toggle('rq-locked',locked)
    name.textContent=it.label
    info.textContent=it.desc || ''
    pick.disabled=locked
    pick.replaceChildren()
    glyph(pick,locked?'lock':'play')
    el(pick,'strong','',locked?'尚未解锁':tool?it.label:verb)
    pick.onclick=()=>b.click()
    if(!matchMedia('(prefers-reduced-motion:reduce)').matches){
      name.animate([{opacity:.45,transform:'translateX(-.55em) skew(-8deg)'},{opacity:1,transform:'skew(-8deg)'}],{duration:155})
    }
  }
  // When a locked portrait is inspected, Enter must never start the previously
  // highlighted fight. The disabled item remains ineligible for every action.
  const candidates=[]
  function add(parent,it,tool=false){
    const b=menu.button(parent,it,tool?'rq-link':'rq-fighter')
    b.setAttribute('aria-label',it.label)
    b.addEventListener('pointerenter',()=>{
      if(!it.enabled){
        menu.index=menu.cards.indexOf(b)
        if(document.activeElement?.matches('#menu button'))document.activeElement.blur()
      }
      inspect(b,it,tool)
    })
    b.addEventListener('focus',()=>inspect(b,it,tool))
    candidates.push({b,it,tool})
    return b
  }
  const isTool=it=>!it.art || (mode==='route'&&it.id==='secret')
  const people=m.items.filter(it=>!isTool(it))
  const tools=m.items.filter(isTool)
  const field=el(poster,'div','rq-field')
  const rows=splitRows(people,mode)
  for(const [row,entries] of rows.entries()){
    const line=el(field,'div','rq-line')
    for(const [i,it] of entries.entries()){
      const b=add(line,it)
      b.style.setProperty('--rq-i',row*4+i)
      if(it.accent==='red')b.classList.add('rq-boss')
      const charm=el(b,'span','rq-medal')
      const face=el(charm,'img','rq-face')
      face.alt=''
      face.src='art/roster-'+portrait(it)+'.png'
      face.draggable=false
      el(charm,'strong','rq-label',shortName(it))
      if(mode==='route'){
        const n=it.label.match(/^\d+/)?.[0]
        if(n)el(b,'i','rq-number',n)
      }
      if(!it.enabled){
        const lock=el(b,'i','rq-lock')
        glyph(lock,'lock')
      }
      const stars=award(it)
      if(stars){
        const band=el(b,'div','rq-stars')
        for(const star of stars)el(band,'i',star==='★'?'rq-got':'','★')
      }
    }
  }
  if(tools.length){
    const more=el(poster,'div','rq-more')
    for(const it of tools){
      const b=add(more,it,true)
      const icon=({secret:'star',story:'story',gallery:'star',endless:'free',chaos:'gym'})[it.id]
      if(icon)el(b,'i','guideArt '+icon)
      else glyph(b,'mirror')
      el(b,'strong','',it.label)
      if(it.id==='secret'||it.id==='story'&&mode==='records'){
        el(b,'small','',it.desc)
      }
      glyph(b,it.enabled?'go':'lock')
    }
  }
  const foot=el(poster,'footer','rq-footer')
  if(m.detail)el(foot,'span','',m.detail)
  else if(mode==='versus'&&!people.some(it=>it.enabled))el(foot,'span','','在剧情中获胜，就能在这里挑战该对手。')
  else el(foot,'span','',mode==='archive'?'移到头像上查看招式与弱点，点击进入陪练':'移到头像上预览，点击选择对手')
  const keys=el(section,'div','rq-keys')
  if(s.warning)keys.textContent=s.warning
  else {
    glyph(keys,'mouse')
    el(keys,'span','','点击选择')
    el(keys,'span','rq-sep','/')
    el(keys,'span','','方向键选择')
    el(keys,'kbd','','Enter')
    el(keys,'span','','确认')
  }

  const first=candidates.find(({it})=>it.enabled && it.accent==='gold' && mode==='route')
    ||candidates.find(({it,tool})=>it.enabled&&!tool)||candidates.find(({it})=>it.enabled)||candidates[0]
  if(first){
    menu.index=menu.cards.indexOf(first.b)
    menu.art=menu.defaultArt=first.it.art || ''
    inspect(first.b,first.it,first.tool)
  }
}
