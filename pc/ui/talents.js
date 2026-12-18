// Every interaction still targets the simulation-provided action token. The
// three branches are arranged by gameplay lineage, independent of menu order.
function forks(node, active) {
  const ns='http://www.w3.org/2000/svg'
  const svg=document.createElementNS(ns,'svg')
  svg.setAttribute('class','stFork')
  svg.setAttribute('viewBox','0 0 300 100')
  svg.setAttribute('preserveAspectRatio','none')
  svg.setAttribute('aria-hidden','true')
  for(const side of [0,1]){
    const path=document.createElementNS(ns,'path')
    path.setAttribute('d','M150 1 C150 46 75 14 75 90')
    if(side)path.setAttribute('transform','translate(300 0) scale(-1 1)')
    if(side===active)path.setAttribute('class','stLit')
    svg.append(path)
  }
  node.append(svg)
}

export function showTalents(menu,s,root,el,glyph){
  root.classList.add('soulTree')
  const m=s.menu
  const entries=new Map(m.items.map(it=>[it.id.replace(/^exp_\d+_/,''),it]))
  const active=m.items.find(it=>it.accent==='green'&&/_perk\d+$/.test(it.id))
  const wrap=el(root,'section','stHall')
  const header=el(wrap,'header','stHead')
  el(header,'h1','',m.title)
  const status=el(header,'div','stStatus')
  el(status,'span','',s.gloveName)
  el(status,'span','','专长')
  const equipped=el(status,'strong','',active?active.label.split(' · ')[0]:'未启用')
  equipped.setAttribute('role','status')
  const purse=el(header,'div','stPurse')
  el(purse,'i')
  el(purse,'span','','蛙魂')
  el(purse,'b','',String(s.souls))
  const back=el(header,'button','stBack')
  glyph(back,'back')
  el(back,'span','','返回')
  el(back,'kbd','','Esc')
  back.onclick=()=>menu.action(m.back)
  const tree=el(wrap,'div','stTree')
  const tracks=[]
  for(let i=0;i<3;i++){
    const branch=entries.get('branch'+i)
    const perks=[entries.get('perk'+(2*i+1)),entries.get('perk'+(2*i+2))]
    const [name,rank]=branch.label.split(' · ')
    const [boost,cost]=branch.desc.split(' · ')
    const col=el(tree,'section','stTrack stTrack'+i+(!branch.enabled?' stMax':''))
    col.setAttribute('aria-label',name)
    tracks.push({col,perks})
    const b=menu.button(col,branch,'stHero')
    b.setAttribute('aria-label',branch.label+'，'+branch.desc)
    el(b,'i','stPortrait')
    const title=el(b,'span','stRibbon')
    el(title,'b','',name)
    const progress=el(title,'span','stRank')
    const level=parseInt(rank,10)
    for(let n=0;n<3;n++)el(progress,'i',n<level?'stFilled':'')
    el(title,'span','stCount',rank)
    const info=el(b,'span','stSkill')
    el(info,'strong','',boost)
    const fee=el(info,'span','stCost',branch.enabled?cost.replace('升级消耗','升级需'):cost)
    if(branch.enabled)glyph(fee,'go')
    forks(col,perks.indexOf(active))
    el(col,'i','stGem')
  }
  for(const {col,perks} of tracks){
    const leaves=el(col,'div','stPair')
    for(const [j,it] of perks.entries()){
      const chosen=it===active
      const [label,state]=it.label.split(' · ')
      const b=menu.button(leaves,it,'stLeaf'+(chosen?' stChosen':''))
      b.setAttribute('aria-label',it.label+'，'+it.desc)
      b.setAttribute('aria-pressed',String(chosen))
      const art=el(b,'i','stArt')
      if(j===1)art.classList.add('stBottom')
      if(!it.enabled){
        const lock=el(art,'i','stPin')
        glyph(lock,'lock')
      }else if(chosen)el(art,'i','stPin','✓')
      el(b,'strong','',label)
      el(b,'span','stEffect',it.desc)
      el(b,'span','stPick',chosen?'已启用 · 卸下':state)
    }
  }
  const foot=el(wrap,'footer','stFoot')
  glyph(foot,'mouse')
  el(foot,'span','',m.detail)
  const keys=el(foot,'span','stKeys')
  el(keys,'kbd','','← ↑ ↓ →')
  el(keys,'span','','选择')
  el(keys,'kbd','','Enter')
  el(keys,'span','','确认')
}
