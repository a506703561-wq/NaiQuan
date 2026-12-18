// Each glove is a real menu action, so a preview never changes the player's loadout.
const key=it=>it.id.replace(/^exp_\d+_/,'')
const slot=it=>Number(key(it).slice(-1))
const variants=['pearl','dawn','red','aqua','violet','gold','coin','jade']
function stamp(el,parent,i){
  const art=el(parent,'i','lk-art')
  art.style.backgroundPosition=(i%4*100/3)+'% '+(i>3?100:0)+'%'
}
export function showLocker(menu,s,root,el,glyph){
  root.classList.add('locker')
  const m=s.menu
  const gloves=m.items.filter(it=>/^glove\d$/.test(key(it)))
  const worn=gloves.find(it=>it.art===m.art)
  const shop=m.title==='拳套商店'
  const base=el(root,'section','lk-room')
  const header=el(base,'header','lk-head')
  el(header,'i','guideArt gear')
  el(header,'h1','',m.title)
  const wallet=el(header,'div','lk-cash')
  el(wallet,'i','badge coin')
  el(wallet,'b','',String(s.souls))
  el(wallet,'span','','蛙魂')
  const back=el(root,'button','lk-back')
  glyph(back,'back')
  el(back,'span','','返回')
  el(back,'kbd','','Esc')
  back.onclick=()=>menu.action(m.back)
  const detail=el(base,'article','lk-details')
  const previewName=el(detail,'strong')
  const desc=el(detail,'p')
  const show=it=>{
    const [title,state]=it.label.split(' · ')
    previewName.textContent=title
    desc.textContent=it.desc
    if(state)el(previewName,'small','',state)
    for(const b of base.querySelectorAll('.lk-item')){
      b.classList.toggle('lk-active',b.dataset.id===it.id)
    }
    clearTimeout(menu.timer)
    menu.art=it.art
  }
  if(gloves.length){
    const shelf=el(base,'div','lk-shelf')
    const guide=el(shelf,'div','lk-instruction')
    glyph(guide,'mouse')
    el(guide,'span','',shop?'移入预览，点击查看购买或解锁条件':'点击拳套查看详情或换装')
    el(guide,'b','','已拥有 '+gloves.filter(it=>/已拥有|已装备/.test(it.label)).length+' / '+gloves.length)
    const tray=el(shelf,'div','lk-tray')
    for(const it of gloves){
      const b=menu.button(tray,it,'lk-item')
      const [name,status]=it.label.split(' · ')
      b.setAttribute('aria-label',it.label+'。'+it.desc)
      const owned=status==='已拥有', equipped=status==='已装备', price=/^\d+ 蛙魂$/.test(status)
      b.classList.add(equipped?'lk-current':owned?'lk-owned':price?'lk-price':'lk-locked')
      const figure=el(b,'span','lk-seal')
      stamp(el,figure,slot(it))
      if(equipped)el(figure,'small','','已装备')
      el(b,'b','',name)
      const meta=el(b,'span','lk-state')
      if(!owned && !equipped && !price)glyph(meta,'lock')
      if(price)el(meta,'i','badge coin')
      el(meta,'span','',equipped?'使用中':owned?'已拥有':price?status:'待解锁')
      b.addEventListener('pointerenter',()=>show(it))
      b.addEventListener('focus',()=>show(it))
    }
    show(worn || gloves[0])
    const tools=el(shelf,'footer','lk-foot')
    for(const it of m.items.filter(it=>!gloves.includes(it))){
      const b=menu.button(tools,it,'lk-action lk-side')
      el(b,'i',key(it)==='sign'?'badge':'badge coin')
      el(b,'span','',it.label)
      b.title=it.desc
    }
    if(shop)el(tools,'p','','购买后自动装备。拳套能力从下一局远征生效。')
    const check=el(detail,'button','lk-action lk-primary')
    el(check,'span','','查看详情')
    glyph(check,'go')
    check.onclick=()=>base.querySelector('.lk-active')?.click()
    check.addEventListener('focus',()=>clearTimeout(menu.timer))
  }else{
    base.classList.add('lk-confirm')
    const offer=m.items.find(it=>key(it)==='equip')
    const book=el(base,'section','lk-offer')
    const hero=el(book,'div','lk-offerArt')
    stamp(el,hero,Math.max(0,variants.findIndex(v=>m.art==='arena/glove'+v+'1.glb')))
    const copy=el(book,'div','lk-offerCopy')
    el(copy,'small','','远征能力')
    el(copy,'p','',m.detail)
    el(book,'p','lk-bill',offer?.desc || '')
    const row=el(book,'div','lk-row')
    for(const it of m.items){
      const b=menu.button(row,it,'lk-action '+(it===offer?'lk-primary':'lk-side'))
      glyph(b,it===offer?(it.enabled?'gear':'lock'):'back')
      el(b,'span','',it.label)
    }
    previewName.textContent=m.title
    desc.textContent='当前装备　'+s.gloveName
  }
}
