import * as THREE from 'three'
import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js'

function el(parent, type, cls='', text='') {
  const node=document.createElement(type)
  node.className=cls
  if(text) node.textContent=text
  parent.append(node)
  return node
}
const bossForm={rift:6,orbit:10,echo:8}

const paths={
  play:'M6 3L21 12 6 21Z',pause:'M5 3H10V21H5ZM14 3H19V21H14Z',go:'M6 5L13 12 6 19M13 5L20 12 13 19',
  lock:'M5 10H19V21H5ZM8 10V7a4 4 0 018 0v3M12 14v3',
  gear:'M5 14Q2 10 4 6Q5 3 10 3H14Q18 4 17 9L16 11Q21 7 21 12L18 16H6ZM6 17H18V21H6Z',
  stats:'M8 4H16V9Q16 15 12 15T8 9ZM8 6H3Q3 12 9 12M16 6H21Q21 12 15 12M12 15V20M8 21H16',
  help:'M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0M9 9a3 3 0 1 1 4 2.8q-1 .5-1 2M12 17v.1',
  settings:'M3 6H7M11 6H21M3 18H7M11 18H21M3 12H13M17 12H21M7 4V8H11V4ZM13 10V14H17V10ZM7 16V20H11V16Z',
  mirror:'M3 7H7L9 4H15L17 7H21V20H3ZM16 13a4 4 0 1 1-8 0 4 4 0 1 1 8 0',
  fullscreen:'M3 9V3H9M15 3H21V9M21 15V21H15M9 21H3V15',quit:'M12 2V12M6 5a9 9 0 1 0 12 0',
  home:'M2 11L12 3 22 11M5 9V21H10V15H14V21H19V9',retry:'M3 3V9H9M4 8a9 9 0 1 1 0 8',
  select:'M3 3H10V10H3ZM14 3H21V10H14ZM3 14H10V21H3ZM14 14H21V21H14Z',
  back:'M10 5L3 12 10 19M3 12H21',mouse:'M5 9a7 7 0 0 1 14 0v6a7 7 0 0 1-14 0ZM12 6V10',
  target:'M20 12a8 8 0 1 1-16 0 8 8 0 1 1 16 0M2 12H7M17 12H22M12 2V7M12 17V22M12 12v.1'
}
function glyph(parent,id){
  const ns='http://www.w3.org/2000/svg',svg=document.createElementNS(ns,'svg')
  svg.setAttribute('viewBox','0 0 24 24')
  svg.setAttribute('aria-hidden','true')
  const path=document.createElementNS(ns,'path')
  path.setAttribute('d',paths[id] || paths.back)
  if(id==='play'||id==='pause')path.setAttribute('fill','currentColor')
  svg.append(path)
  parent.append(svg)
}

export class Menu {
  constructor(root,scene,action,sound) {
    this.root=root
    this.scene=scene
    this.action=action
    this.sound=sound
    this.loader=new GLTFLoader()
    this.cache=new Map()
    this.loading=new Set()
    this.preview=new THREE.Group()
    scene.add(this.preview)
  }
  highlight(art='') {
    clearTimeout(this.timer)
    this.timer=setTimeout(()=>{ this.art=art || this.defaultArt },100)
  }
  model(s,dt) {
    this.preview.visible=false
    if(!s.menu || s.fightId || !this.art) return
    const match=this.art.match(/^frog\/(?:trail\/)?(\w+)\.glb$/)
    if(match) {
      const token=match[1]
      if(+token || bossForm[token]) {
        s.foe=+token || bossForm[token]
        s.boss=bossForm[token]? token.toUpperCase() : null
      }
      return
    }
    if(!/^arena\/[\w-]+\.glb$/.test(this.art))return
    s.hideFighter=true
    const file=this.art
    const model=this.cache.get(file)
    if(model) {
      if(this.preview.children[0]!==model){
        this.preview.clear()
        this.preview.add(model)
      }
      this.preview.visible=true
      this.preview.position.set(0,.94,0)
      if(this.previewFile!==file){this.previewFile=file;this.preview.rotation.y=-1.45}
      this.preview.rotation.y+=dt*.46
    } else if(!this.loading.has(file)) {
      this.loading.add(file)
      this.loader.loadAsync('../assets/'+file).then(({scene})=>{
        const box=new THREE.Box3().setFromObject(scene)
        const extent=box.getSize(new THREE.Vector3())
        const center=box.getCenter(new THREE.Vector3())
        const scale=1.03/Math.max(.01,extent.x,extent.y,extent.z)
        scene.position.sub(center).multiplyScalar(scale)
        scene.scale.multiplyScalar(scale)
        this.cache.set(file,scene)
      }).catch(()=>{if(this.art===file)this.art=''})
    }
  }
  button(parent,it,cls){
    const b=el(parent,'button',cls)
    b.disabled=it.enabled===false
    b.dataset.id=it.id
    if(it.desc)b.setAttribute('aria-description',it.desc)
    b.onclick=()=>this.action(it.id)
    const index=this.cards.length
    this.cards.push(b)
    b.onfocus=b.onpointerenter=()=>{
      this.highlight(it.art)
      if(b.disabled || this.index===index)return
      this.index=index
      this.sound.play('hover')
      if(document.activeElement!==b && document.activeElement?.matches('#menu button')) document.activeElement.blur()
    }
    return b
  }
  home(s,root){
    const items=new Map(s.menu.items.map(it=>[it.id,it]))
    const shelf=el(root,'section','shelf')
    const logo=el(shelf,'img','brand')
    logo.src='../assets/ink_marquee.png'
    logo.alt='奶拳'
    const list=el(shelf,'div','modes')
    const free=items.get('free')
    const newPlayer=free.desc.includes(' 0/')
    for(const [i,id] of ['story','free','gym','trail'].entries()){
      const it=items.get(id), b=this.button(list,it,'mode card')
      b.style.setProperty('--order',i)
      const art=el(b,'i','modeArt')
      art.style.backgroundPosition=(i%2*100)+'% '+(i>1?100:0)+'%'
      const copy=el(b,'span','modeCopy')
      el(copy,'b','label',it.label)
      const hint=newPlayer && id==='free'?'在剧情里打赢谁，就解锁谁':it.desc
      el(copy,'span','desc',hint)
      glyph(b,it.enabled?'go':'lock')
    }
    if(items.has('lesson')){
      const guide=this.button(shelf,items.get('lesson'),'lessonLink')
      el(guide,'i','guideArt')
      el(guide,'b','','新手教学')
      el(guide,'span','',newPlayer?'跟着提示打出第一拳':'重温基础操作')
      glyph(guide,'go')
    }
    const wallet=el(root,'div','wallet')
    el(wallet,'i','coin badge')
    el(wallet,'span','','蛙魂')
    el(wallet,'strong','',String(s.souls))
    const dock=el(root,'aside','dock')
    for(const [i,id] of ['daily','upgrade','shop'].entries()){
      const it=items.get(id), b=this.button(dock,it,'service')
      b.style.setProperty('--order',i)
      b.title=it.desc
      const art=el(b,'i','badge')
      art.style.backgroundPosition=(i*50)+'% 50%'
      el(b,'b','',it.label)
      if(id==='daily'){
        if(it.enabled)el(b,'i','notify')
        el(b,'span','',it.enabled?'领 +'+s.dailyReward+' 蛙魂':s.checkedIn?'今日已签 ✓':'核对日期')
      }else el(b,'span','',it.desc.split(' · ')[0])
    }
    const bar=el(root,'footer','bar')
    for(const id of ['gear','stats','help','settings',...(s.mirrorUnlocked?['mirror']:[]),'fullscreen','quit']){
      const entry=items.get(id) || {id,label:({mirror:'奶镜',fullscreen:'切换全屏',quit:'退出'})[id]}
      const b=this.button(bar,entry,'tool')
      glyph(b,id)
      el(b,'span','',entry.label)
      if(id==='fullscreen')el(b,'kbd','','F11')
      if(entry.desc)b.title=entry.desc
    }
    el(bar,'span','edition',(s.testProfile?'全解锁测试版':'PC')+'  1.8.4')
    if(s.warning)el(root,'div','warning',s.warning)
    else if(this.wasHome && !this.checked && s.checkedIn){
      const toast=el(root,'div','earned')
      toast.setAttribute('role','status')
      el(toast,'i','badge coin')
      el(toast,'b','','签到成功  +'+s.dailyReward+' 蛙魂')
      el(toast,'span','','连续 '+s.signStreak+' 天')
      this.sound.play('charge')
      setTimeout(()=>toast.remove(),2600)
    }
  }
  pause(s,root){
    const m=s.menu, box=el(root,'section','break')
    const head=el(box,'header','breakHero')
    const title=el(head,'h1')
    glyph(title,'pause')
    el(title,'span','',m.title)
    el(head,'div','',m.subtitle)
    const body=el(box,'div','breakBody')
    const live=el(body,'div','pauseCue')
    const tag=el(live,'b')
    el(tag,'i','guideArt gong')
    el(tag,'span','','当前提示')
    el(live,'strong','',m.detail.split('\n')[0])
    if(s.goals?.length){
      const score=el(body,'div','objectives')
      for(const goal of s.goals)el(score,'span',goal.includes('★')?'won':'',goal)
    }
    const shortcuts=el(body,'div','shortcuts')
    for(const [keys,hint] of [['A S D','左 / 下 / 右闪'],['Q E','左 / 右防'],['','点按直拳 · 长按勾拳'],['W','+ 长按上勾']]){
      const group=el(shortcuts,'span')
      if(keys)for(const k of keys.split(' '))el(group,'kbd','',k)
      else glyph(group,'mouse')
      el(group,'span','',hint)
    }
    const actions=el(body,'div','breakActions')
    for(const it of m.items){
      const b=this.button(actions,it,'card breakBtn '+(it.accent||''))
      glyph(b,it.id==='resume'?'play':it.id)
      el(b,'b','',it.label)
      if(it.id==='resume')el(b,'kbd','','Esc')
      else if(it.desc)el(b,'small','',it.desc)
    }
  }
  panel(s,root,top){
    const m=s.menu
    const dense=m.columns===2 && m.items.length>=12 && !m.items.some(it=>it.desc.length>44)
    const panel=el(root,'section','panel'+(dense?' wide':'')+(s.page==='RESULT'?' result':''))
    const head=el(panel,'header','head')
    const symbol=({'剧情模式':'story','自由对战':'free','自由陪练':'gym','训练场':'gym','战绩图鉴':'star','奶蛙图鉴':'star','玩法说明':'mouse','游戏设置':'mouse'})[m.title]
      || (m.art?.startsWith('arena/') || m.title.includes('拳套')?'gear':/天赋|升级|专长/.test(m.title)?'upgrade':
        s.page==='RESULT'?'star':m.items.some(it=>it.id==='fight')?'gong':'trail')
    el(head,'i','guideArt '+symbol)
    el(head,'h1','',m.title)
    if(m.back){
      const back=el(head,'button','nav')
      glyph(back,'back')
      el(back,'span','','返回')
      el(back,'kbd','','Esc')
      back.onclick=()=>this.action(m.back)
    }
    if(m.subtitle) el(panel,'div','sub',m.subtitle)
    if(s.firstBout){
      const group=el(panel,'div','guideSteps')
      const tips=[
        ['aim','瞄准出拳','移动鼠标，点左键出左拳，点右键出右拳'],
        s.firstRings?['dodge','看圈攻防','红圈点按出拳，黄圈按提示左闪 A、下闪 S、右闪 D']:
          ['shield','看盾防守','按住 Q 防左，E 防右，双盾同时按住 Q 和 E'],
        s.firstArmor?['force','先破护甲','瞄准肚皮，按住鼠标键，蓄满后松开']:
          ['charge','打出组合技','先点肚皮，再按住 W 和鼠标键，松开鼠标出上勾拳']
      ]
      for(const [icon,label,text] of tips){
        const row=el(group,'div','guideStep')
        el(row,'i','stamp '+icon)
        el(row,'b','',label)
        el(row,'span','',text)
      }
      el(panel,'div','firstGoals',m.detail.split('\n').at(-1))
    }else if(m.detail) {
      const detail=el(panel,'div','detail',m.detail)
      if(detail.scrollHeight>detail.clientHeight)detail.tabIndex=0
    }
    const list=this.list=el(panel,'div','list')
    list.style.setProperty('--cols',m.columns)
    const help=m.title==='玩法说明'
    const talents=m.items.some(it=>it.id.endsWith('_branch0'))
    if(talents)panel.classList.add('talents')
    for(const it of m.items){
      const b=this.button(list,it,'card entry '+(it.accent||''))
      const key=it.id.replace(/^exp_\d+_/,'')
      if(!it.enabled && !/^(exp_|volume_|music_)/.test(it.id))glyph(b,'lock')
      if(help){
        const art={lesson:'mouse',gym:'cup',rings:'shield',drill_READ:'aim',drill_HEAVY:'force',drill_SPRING:'charge',drill_ESCAPE:'dodge',drill_FINISH:'frog'}
        if(art[key])el(b,'i','stamp '+art[key])
      }
      if(talents && /^perk\d$/.test(key)){
        // Keep both specializations underneath the branch that unlocks them.
        const i=Number(key.slice(-1))-1
        b.style.order=String(3+(i%2)*3+Math.floor(i/2))
        if(!it.enabled)glyph(b,'lock')
      }
      if(/^glove\d$/.test(key)){
        const i=Number(key.slice(-1))
        const mitt=el(b,'i','stamp mitt')
        mitt.style.backgroundPosition=(i%4*100/3)+'% '+(i>3?100:0)+'%'
      }else if(/^branch\d$/.test(key)){
        el(b,'i','stamp '+['force','shield','rich'][key.slice(-1)])
      }else if(key==='tree'||key==='sign'){
        el(b,'i','stamp '+(key==='tree'?'rich':'check'))
      }
      el(b,'span','label',it.label)
      if(it.desc)el(b,'span','desc',it.desc)
      if(help && /^(drill_|lesson)/.test(it.id))el(b,'small','try','练习 ›')
      if(it.id==='fight')glyph(b,'play')
    }
    list.onpointerleave=()=>this.highlight()
    const hint=el(panel,'div','hint')
    if(s.warning)hint.textContent=s.warning
    else{
      glyph(hint,'mouse')
      el(hint,'span','',help?'点击招式，直接练习':m.items.some(it=>it.art)?'移入预览，点击选择':'点击选择')
      el(hint,'span','scrollHint','滚轮查看更多 ↓')
      el(hint,'span','alt','方向键选择   /   Enter 确认')
    }
    const mark=()=>panel.classList.toggle('more',list.scrollHeight-list.clientHeight-list.scrollTop>3)
    this.resizeObserver=new ResizeObserver(mark)
    this.resizeObserver.observe(list)
    list.onscroll=mark
    list.scrollTop=top
    mark()
  }
  show(s){
    const m=s.menu, root=this.root
    clearTimeout(this.timer)
    this.resizeObserver?.disconnect()
    this.art=this.defaultArt=m?.art || ''
    root.hidden=!m
    this.cards=[]
    this.index=-1
    const same=!!m && m.title===this.title
    const oldTop=same ? this.list?.scrollTop || 0 : 0
    const focus=same && document.activeElement?.matches('#menu button:focus-visible')?document.activeElement.dataset.id:null
    this.title=m?.title
    this.list=null
    root.replaceChildren()
    const home=s.page==='HOME', pause=s.page==='PAUSE'
    root.className=(home?'home':pause?'paused':'inner')+(same?' refresh':'')
    if(home)this.home(s,root)
    else if(pause)this.pause(s,root)
    else if(m)this.panel(s,root,oldTop)
    this.checked=s.checkedIn
    this.wasHome=home
    if(focus)this.cards.find(b=>!b.disabled&&b.dataset.id===focus)?.focus({preventScroll:true})
  }
  key(e) {
    if(e.key==='Enter'){
      if(!e.repeat){
        const selected=document.activeElement
        if(selected?.matches('button'))selected.click()
        else (this.cards[this.index] || this.cards.find(b=>!b.disabled))?.click()
      }
      return true
    }
    const step={ArrowUp:[0,-1],ArrowDown:[0,1],ArrowLeft:[-1,0],ArrowRight:[1,0]}[e.key]
    if(!step)return false
    const enabled=this.cards.filter(b=>!b.disabled)
    let target=enabled[0]
    const from=this.cards[this.index]
    if(from){
      const [dx,dy]=step, a=from.getBoundingClientRect()
      let best=Infinity
      target=from
      for(const b of enabled){
        const rect=b.getBoundingClientRect()
        const x=(rect.left+rect.right-a.left-a.right)/2,y=(rect.top+rect.bottom-a.top-a.bottom)/2
        const forward=dx*x+dy*y
        if(forward<3)continue
        const cost=forward+Math.abs(dy*x-dx*y)*1.85
        if(cost<best){best=cost;target=b}
      }
    }
    target?.focus({preventScroll:true})
    target?.scrollIntoView({block:'nearest'})
    return true
  }
}
