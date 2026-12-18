// Each landmark is backed by the original menu action. A preview never changes the run.
const key = it => it.id.split('_').at(-1)
const kinds = {对战:0,精英:1,据点:1,首领:2,补给:3,铁匠铺:4,休整:5,商店:6,奇遇:7}
const numbered = it => Number(key(it).match(/\d+$/)?.[0])
function stops(it){
  return it.desc.split(/\s{2,}\/\s{2,}/).map(part=>{
    const [,mark,type,name] = /^([✓→]?)\s*(\S+)\s*(.*)$/.exec(part)
    return {mark,type,name}
  })
}
export function showRoute(menu,s,root,el,glyph){
  const m=s.menu
  const lanes=m.items.filter(it=>/^lane\d+$/.test(key(it)))
  const chart=m.items.some(it=>key(it)==='floor0')
  const items=m.items.filter(it=>/^(rank|floor)\d+$/.test(key(it)))
  const nav=m.items.filter(it=>!/\d+$/.test(key(it)))
  const box=el(root,'section','nqAtlas '+(lanes.length?'atlasLanes':chart?'atlasChart':'atlasRanks'))
  const icon=(parent,i)=>{
    const art=el(parent,'i','rtArt')
    // Atlas cell edges follow the hand-painted silhouettes.
    const [x,y,size]=[[12,0,405],[421,0,401],[844,0,400],[6,404,405],
      [417,399,410],[844,397,410],[0,807,430],[410,808,415],[817,809,435]][i]
    art.style.backgroundSize=(125400/size)+'%'
    art.style.backgroundPosition=(100*x/(1254-size))+'% '+(100*y/(1254-size))+'%'
    if(i===7)art.style.clipPath='polygon(7% 0,95% 0,95% 45%,99% 88%,97% 100%,0 100%,0 69%,11% 22%)'
    return art
  }
  const header=el(box,'header','rtHead')
  const banner=el(header,'div','rtTitle')
  icon(banner,8)
  el(banner,'h1','',m.title)
  el(header,'b','rtResources',m.subtitle)
  const back=el(header,'button','rtBack')
  glyph(back,'back')
  el(back,'b','','返回')
  el(back,'kbd','','Esc')
  back.onclick=()=>menu.action(m.back)
  const guide=el(box,'div','rtGuide',m.detail)
  if(m.detail.length>55)guide.classList.add('rtLong')
  const board=el(box,'div','rtBoard')
  if(lanes.length){
    for(const it of lanes){
      const [type,name]=it.label.split(' · ')
      const [hint,after]=it.desc.split(' · 随后可选 ')
      const button=menu.button(board,it,'rtLane')
      const symbol=el(button,'div','rtSymbol')
      icon(symbol,kinds[type]??8)
      const notice=el(button,'div','rtNotice')
      const strip=el(notice,'div','rtRibbon')
      el(strip,'span','',type)
      el(strip,'b','',name)
      el(notice,'strong','',hint)
      if(after)el(notice,'small','','下一层可去　'+after)
      el(notice,'em','',type==='首领'?'挑战首领  ›':'前往  ›')
    }
  }else{
    const cols=chart?5:4
    const rows=items.length/cols
    const road=el(board,'div','rtRoad')
    const side=el(board,'aside','rtAside')
    const xy=i=>{
      const row=Math.floor(i/cols), col=row%2?cols-1-i%cols:i%cols
      return [(col+.5)*100/cols, (row+.5)*100/rows+Math.sin(i*2)*2.6]
    }
    const ns='http://www.w3.org/2000/svg'
    const svg=document.createElementNS(ns,'svg')
    svg.setAttribute('viewBox','0 0 100 100')
    svg.setAttribute('preserveAspectRatio','none')
    const path=document.createElementNS(ns,'path')
    path.setAttribute('d',items.map((_,i)=>{
      const [x,y]=xy(i)
      if(!i)return 'M'+x+' '+y
      const [a,b]=xy(i-1)
      return 'Q'+((x+a)/2+(x===a?(x>50?14:-14):0))+' '+((b+y)/2+(x===a?0:5*Math.sin(i)))+' '+x+' '+y
    }).join(' '))
    svg.append(path)
    road.append(svg)
    let previous
    const preview=(it,button)=>{
      if(previous===button)return
      previous?.classList.remove('current')
      previous=button
      button.classList.add('current')
      side.replaceChildren()
      const [title,status]=it.label.split(' · ')
      const n=numbered(it)
      if(chart){
        el(side,'small','rtSeal','第 '+(Math.floor(n/5)+1)+' 章')
        el(side,'h2','','第 '+title+(it.accent==='gold'?' · 当前':''))
        const list=el(side,'div','rtStops')
        const route=stops(it)
        route.forEach(({mark,type,name},i)=>{
          const step=el(list,'div','rtStop')
          icon(step,kinds[type]??8)
          const text=el(step,'div')
          el(text,'small','',(route.length===1?'守关':['左路','中路','右路'][i])+' · '+type+(mark==='✓'?' · 已走':mark?' · 可选':''))
          el(text,'b','',name)
        })
      }else{
        icon(side,n<4?0:n<12?1:2)
        el(side,'h2','',title)
        el(side,'b','rtStatus',status)
        const [stats,rule]=it.desc.split(' · ')
        el(side,'strong','',rule)
        el(side,'span','',stats)
      }
      const launch=el(side,'button','rtGo',it.enabled?(chart?'查看本层':'选择行装')+'  ›':'未解锁')
      launch.disabled=!it.enabled
      launch.onclick=()=>button.click()
    }
    let selected
    for(const it of items){
      const n=numbered(it)
      const [x,y]=xy(n)
      const status=it.label.split(' · ')[1]
      const button=menu.button(road,it,'rtNode')
      button.style.left=x+'%'
      button.style.top=y+'%'
      button.title=it.label+'\n'+it.desc
      button.setAttribute('aria-label',it.label)
      const token=el(button,'div','rtToken')
      token.dataset.tone=it.accent==='gold'?'red':it.enabled?'jade':'iron'
      el(token,'b','',String(n+(chart?1:0)))
      const caption=el(button,'span','rtCaption')
      if(!it.enabled)glyph(caption,'lock')
      if(!it.enabled)el(caption,'span','','未解锁')
      else if(chart && !it.accent && status!=='已过'){
        for(const {type} of stops(it))icon(caption,kinds[type]??8)
      }else el(caption,'span','',status)
      if(it.accent==='gold'){
        button.classList.add('here')
        selected=button
      }
      const show=()=>preview(it,button)
      button.addEventListener('pointerenter',show)
      button.addEventListener('focus',show)
      button.preview=show
    }
    ;(selected||road.querySelector('button'))?.preview()
  }
  const foot=el(box,'footer','rtFoot')
  if(chart){
    el(foot,'b','','图标显示每层地点，点击层数查看详情')
    el(foot,'button','rtReturn','返回选路  ›').onclick=back.onclick
  }
  if(!lanes.length&&!chart)el(foot,'b','','悬停查看难度效果，点击徽章选择行装')
  for(const it of nav){
    const button=menu.button(foot,it,'rtTool '+key(it))
    if(key(it)==='chart')icon(button,8)
    else glyph(button,({soul:'gear',bag:'select',home:'home',abandon:'quit'})[key(it)])
    const label=el(button,'div')
    el(label,'b','',it.label)
    if(it.desc)el(label,'small','',it.desc)
  }
}
