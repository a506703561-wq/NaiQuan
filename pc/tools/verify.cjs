// Self-test the actual packaged window, with disposable storage and no gameplay overrides.
const fs = require('node:fs')
const path = require('node:path')
const assert = require('node:assert/strict')
const sleep = ms => new Promise(resolve=>setTimeout(resolve,ms))
module.exports = async (win, data) => {
  const web=win.webContents
  web.setAudioMuted(true)
  // Let the compositor present frames without displaying or focusing the test window.
  win.setSkipTaskbar(true)
  win.setOpacity(0)
  win.showInactive()
  if(process.argv.includes('--small'))win.setContentSize(880,550)
  const log=[], errors=[]
  const output=path.join(data,'checks')
  fs.mkdirSync(output,{recursive:true})
  console.log('NQ_CHECK '+output)
  web.on('console-message',(_evt,level,text)=>{
    if(level>=2) console.log(text.slice(0,1024))
    if(level===3 && !text.includes('INFO: Created TensorFlow Lite XNNPACK delegate for CPU.')) errors.push(text.slice(0,240))
  })
  const read=expression=>web.executeJavaScript(expression)
  async function wait(condition,limit=12000) {
    const deadline=Date.now()+limit
    while(Date.now()<deadline) {
      if(errors.length)throw new Error(errors[0])
      if(await read('Boolean(window.checkState && ('+condition+'))'))return
      await sleep(60)
    }
    throw new Error('Timed out '+condition+' '+await read('JSON.stringify([window.checkState?.page, window.checkState?.phase,document.body.innerText.slice(0,400)])'))
  }
  async function capture(name){
    await read('new Promise(resolve=>{let n=5;const tick=()=>{if(--n===0)resolve(true);else requestAnimationFrame(tick)};requestAnimationFrame(tick)})')
    await sleep(100)
    const img=await web.capturePage(undefined,{stayHidden:true})
    assert(!img.isEmpty(),name)
    fs.writeFileSync(path.join(output,name+'.png'),img.toPNG())
    log.push(name)
  }
  async function click(id){
    await sleep(175)
    const result=await read("(()=>{const b=document.querySelector('[data-id=\""+id+"\"]');if(!b||b.disabled)return false;b.click();return true})()")
    assert(result,'No button '+id)
  }
  async function key(key,down=true) {
    const code=key.length===1?'Key'+key:key
    await read('window.dispatchEvent(new KeyboardEvent('+JSON.stringify(down?'keydown':'keyup')+',{key:'+JSON.stringify(key)+',code:'+JSON.stringify(code)+',bubbles:true}))')
  }
  async function tap(k){await key(k);await key(k,false)}
  async function stroke(button,part,expected,dx=0,dy=0){
    const [x,y]=part ? await read('checkState.points['+JSON.stringify(part)+']')
      : await read('[innerWidth*.085,innerHeight*.63]')
    const send=(type,px,py)=>read('window.dispatchEvent(new MouseEvent("'+type+'",'+
      JSON.stringify({clientX:px,clientY:py,button,bubbles:true})+'))')
    const before=await read('checkState.hitId')
    await send('mousedown',x,y)
    if(!part){
      // Flick in empty space, without waiting for a charge or a button-up.
      await send('mousemove',x+dx,y+dy)
      await wait('checkState.aim==="" && checkState.hitId==='+ (before+1) +
        ' && checkState.hitMotion==='+JSON.stringify(expected))
    }
    await send('mouseup',x+dx,y+dy)
    if(!part){
      await sleep(100)
      assert.equal(await read('checkState.hitId'),before+1,'Double strike on release')
    }
  }
  try {
    await wait('checkState.ready && checkState.page==="HOME" && document.getElementById("boot").hidden',25000)
    await sleep(600)
    await capture('home')
    const seeded=await read('checkState.testProfile')
    const gpu=await read(`(()=>{const gl=document.querySelector('#world').getContext('webgl2');const ext=gl.getExtension('WEBGL_debug_renderer_info');return ext?gl.getParameter(ext.UNMASKED_RENDERER_WEBGL):'WebGL 2'})()`)
    console.log('Device',gpu)
    const wallet=await read('checkState.souls+checkState.dailyReward')
    if(await read('!checkState.checkedIn')){
      await click('daily')
      await wait('checkState.checkedIn && document.querySelector("[data-id=daily]").disabled')
      assert.equal(await read('checkState.souls'),wallet)
    }
    for(const [id,title] of [['shop','拳套商店'],['upgrade','蛙魂升级'],['gear','我的拳套']]){
      await click(id)
      await wait('checkState.menu?.title==='+JSON.stringify(title))
      await sleep(390)
      await capture(id)
      await tap('Escape')
      await wait('checkState.page==="HOME"')
    }
    await click('free')
    await wait('checkState.menu?.title==="自由对战"')
    const count=await read('checkState.menu.items.filter(b=>/^(free_|boss_)/.test(b.id)&&b.enabled).length')
    assert.equal(count,seeded?16:0)
    assert.equal(await read("document.querySelectorAll('.rq-fighter[data-id^=free_],.rq-fighter[data-id^=boss_]').length"),16)
    await sleep(290)
    await capture('roster')
    if(seeded){
      await click('boss_RIFT')
    }else{
      await click('story')
      await wait('checkState.menu?.title==="剧情模式"')
      await click('story_5')
    }
    await wait('checkState.menu?.items.some(x=>x.id==="fight")')
    await click('fight')
    await wait('checkState.page==="PLAY" && checkState.ready')
    await tap('Enter')
    await wait('checkState.phase==="FIGHT"')
    await wait('checkState.phaseTime>.35 && !document.querySelector(".nq-call").hidden')
    assert(await read(`(()=>{
      const text=id=>document.querySelector('[data-h="'+id+'"]').textContent
      return ['caption','instruction'].every(k=>text(k) && text(k)===text('side'+k))
    })()`),'Mismatched combat prompts')
    await capture('fight')
    await stroke(0,'BELLY')
    await wait('checkState.hitId>0 && checkState.hitMotion==="JAB"')
    await stroke(2,null,'UPPER',0,-75)
    // Use identical openings for both gestures, independent of randomized
    // counters on landing. An aimed jab closes the initial retreat each time.
    await tap('Escape')
    await wait('checkState.page==="PAUSE"')
    await click('retry')
    await wait('checkState.page==="PLAY" && checkState.ready')
    await tap('Enter')
    await wait('checkState.phase==="FIGHT" && checkState.canDash')
    await stroke(0,'BELLY')
    await wait('checkState.hitId>0 && checkState.hitMotion==="JAB" && !checkState.canDash')
    await stroke(0,null,'HOOK',96,0)
    for(const k of ['A','S','D','Q','E']){
      await key(k)
      await wait('checkState.held.includes("'+k+'")')
      await key(k,false)
    }
    await tap('Escape')
    await wait('checkState.page==="PAUSE"')
    await sleep(300)
    await capture('pause')
    await click('home')
    await wait('checkState.page==="HOME"')
    if(seeded){
      await click('stats')
      await wait('checkState.menu?.title==="战绩图鉴"')
      await click('mirror')
      await wait('checkState.inMirror && checkState.ready')
      if(process.argv.includes('--use-fake-device-for-media-stream')){
        await tap('C')
        await wait("['searching','partial','tracking'].includes(document.querySelector('.nqm').dataset.body)",25000)
        await sleep(600)
        await capture('mirror-camera')
        await tap('C')
        await wait("document.querySelector('.nqm').dataset.body==='off'")
      }
      await tap('P')
      await tap('R')
      await wait('document.querySelector("[data-do=record]").ariaPressed==="true"')
      await capture('mirror-mode')
      await sleep(1100)
      await tap('R')
      for(const ext of ['png','webm']){
        const file=path.join(output,'mirror.'+ext)
        for(let i=0;i<100 && !fs.existsSync(file);i++)await sleep(100)
        assert(fs.statSync(file).size>1000,ext)
      }
      await tap('Escape')
      await wait('!checkState.inMirror')
      await tap('Escape')
      await wait('checkState.page==="HOME"')
      await click('trail')
      await wait('checkState.page==="MENU"')
      await sleep(300)
      await capture('expedition')
    }
    assert.deepEqual(errors,[])
    const report={ok:true,seeded,count,log}
    fs.writeFileSync(path.join(output,'check.json'),JSON.stringify(report))
    console.log('NQ_PASS '+JSON.stringify(report))
  } catch(error) {
    try { await capture('failure') } catch {}
    fs.writeFileSync(path.join(output,'error.txt'),String(error.stack)+'\n'+errors.join('\n'))
    console.error('NQ_FAIL '+error.stack)
    process.exitCode=1
  } finally {win.close()}
}
