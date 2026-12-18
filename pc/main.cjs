'use strict'
const { app, BrowserWindow, ipcMain, session, dialog } = require('electron')
const fs = require('node:fs')
const path = require('node:path')
const {pathToFileURL} = require('node:url')
const readline = require('node:readline')
const {spawn} = require('node:child_process')
const pcVersion = require('./package.json').version
const testing = process.argv.includes('--verify-pc')
const seed = path.join(__dirname,'build','seed','profile.properties')
const testProfile = (app.isPackaged || process.argv.includes('--seeded')) && fs.existsSync(seed)
const data = testing ? fs.mkdtempSync(path.join(app.getPath('temp'),'nq-check-')) :
  path.join(app.getPath('appData'),testProfile?'NaiQuanPC-Test':'NaiQuanPC')
fs.mkdirSync(path.join(data,'save'),{recursive:true})
app.setPath('userData', data)
app.commandLine.appendSwitch('autoplay-policy','no-user-gesture-required')
app.commandLine.appendSwitch('disable-http-cache')
app.commandLine.appendSwitch('disable-background-networking')
let win, game, leaving = false, failure = '', pending = []
if (!app.requestSingleInstanceLock()) app.quit()
else {
  app.on('second-instance',()=> { if(win?.isMinimized())win.restore(); win?.focus() })
  app.whenReady().then(start).catch(fatal)
}
function fatal(err) {
  if(leaving) return
  leaving = true
  const detail=String(err?.stack||err).slice(-1300)
  for(const p of pending) p.reject(new Error(detail))
  pending.length=0
  if(testing) console.error(detail)
  else dialog.showErrorBox('奶拳 · 无法继续', '请完整解压游戏目录后再打开奶拳。\n\n'+detail)
  if(game?.stdin?.writable)game.stdin.end()
  app.quit()
}
function start() {
  if(testProfile && !['profile.properties','profile.bak'].some(f=>fs.existsSync(path.join(data,'save',f))))
    fs.copyFileSync(seed,path.join(data,'save','profile.properties'),fs.constants.COPYFILE_EXCL)
  const java=path.join(__dirname,'runtime','bin','java.exe')
  const cmd=fs.existsSync(java)?java:'java.exe'
  game=spawn(cmd,['-Xms24m','-Xmx192m','-XX:+UseSerialGC','-Dfile.encoding=UTF-8',
    '-cp', 'build/game.jar;build/kotlin-stdlib.jar','dev.naiquan.BridgeKt',path.join(data,'save')],
    {cwd:__dirname,windowsHide:true,stdio:['pipe','pipe','pipe']})
  game.on('error', fatal)
  game.stdin.on('error',fatal)
  game.stderr.setEncoding('utf8').on('data',chunk=>{failure=(failure+chunk).slice(-2000)})
  game.once('exit',code=>{
    if(!leaving) fatal(failure || new Error('对战引擎意外退出 '+code))
  })
  readline.createInterface({input:game.stdout}).on('line',line=>{
    const p=pending.shift()
    if(!p) return
    try {p.resolve({...JSON.parse(line),testProfile,pcVersion})} catch(err){p.reject(err);fatal(err)}
  })
  const localPage=pathToFileURL(path.join(__dirname,'ui','index.html')).href+(testing?'?check':'')
  let cameraOpen=false
  function canUseVideo(contents,permission,details) {
    return cameraOpen && !leaving && permission==='media' && contents===win?.webContents &&
      contents.getURL()===localPage && details.isMainFrame===true
  }
  session.defaultSession.setPermissionRequestHandler((contents,permission,reply,details)=>{
    const kinds=details.mediaTypes
    reply(canUseVideo(contents,permission,details) && kinds?.length===1 && kinds[0]==='video')
  })
  session.defaultSession.setPermissionCheckHandler((contents,permission,_origin,details)=>
    canUseVideo(contents,permission,details) && details.mediaType==='video')
  session.defaultSession.webRequest.onBeforeRequest({urls:['http://*/*','https://*/*']},(_,reply)=>reply({cancel:true}))
  win=new BrowserWindow({width:1360,height:800,minWidth:880,minHeight:550,useContentSize:true,
    title:testProfile?'奶拳 · 全解锁测试版':'奶拳  ·  NAIQUAN',backgroundColor:'#08141d',show:false,autoHideMenuBar:true,
    icon:path.join(__dirname,'assets','icon.png'),
    webPreferences:{preload:path.join(__dirname,'preload.cjs'),nodeIntegration:false,
      contextIsolation:true,sandbox:true,webSecurity:true,devTools:!app.isPackaged || testing}})
  win.removeMenu()
  ipcMain.handle('mirror-camera',(evt,enable)=>{
    if(evt.sender!==win.webContents || evt.senderFrame!==win.webContents.mainFrame || evt.senderFrame.url!==localPage)return false
    // Self-tests can only request Chromium's artificial video device.
    cameraOpen=enable===true && (!testing || app.commandLine.hasSwitch('use-fake-device-for-media-stream'))
    return cameraOpen
  })
  win.webContents.on('did-start-navigation',()=>{cameraOpen=false})
  win.webContents.setWindowOpenHandler(()=>({action:'deny'}))
  win.webContents.on('will-navigate',event=>event.preventDefault())
  win.webContents.on('render-process-gone',(_,d)=>fatal('显示进程退出 '+d.reason))
  win.once('ready-to-show',()=>{ if(!testing)win.show() })
  if(testing) {
    win.webContents.setBackgroundThrottling(false)
    console.log('Graphics',app.getGPUFeatureStatus().webgl2)
  }
  ipcMain.handle('ring',(evt,line)=>{
    if(leaving || !win || win.isDestroyed())return null
    if(evt.sender!==win.webContents || typeof line!=='string' || line.length>1024 ||
       /[\r\n]/.test(line) || !/^(s$|[ta]\t)/.test(line)) throw new Error('无效输入')
    return new Promise((resolve,reject)=>{
      pending.push({resolve,reject})
      game.stdin.write(line+'\n')
    })
  })
  ipcMain.on('window',(evt,op)=>{
    if(evt.sender!==win.webContents) return
    if(op==='fullscreen') win.setFullScreen(!win.isFullScreen())
    if(op==='quit') win.close()
  })
  ipcMain.handle('save',async(evt,format,bytes)=>{
    if(evt.sender!==win.webContents || !['png','webm'].includes(format) ||
       !(bytes instanceof ArrayBuffer) || bytes.byteLength<8 || bytes.byteLength>128*1024*1024)return false
    const data=Buffer.from(bytes)
    const head=data.readUInt32BE(0)
    if(head!==(format==='png'?0x89504e47:0x1a45dfa3))return false
    if(testing) {
      await fs.promises.writeFile(path.join(app.getPath('userData'),'checks','mirror.'+format),data)
      return true
    }
    const base=app.getPath(format==='png'?'pictures':'videos')
    const name='奶镜-'+new Date().toISOString().slice(0,19).replaceAll(':','-')+'.'+format
    const result=await dialog.showSaveDialog(win,{title:'保存奶镜作品',defaultPath:path.join(base,name),
      filters:[{name:format.toUpperCase(),extensions:[format]}]})
    if(result.canceled || !result.filePath?.toLowerCase().endsWith('.'+format))return false
    await fs.promises.writeFile(result.filePath,data)
    return true
  })
  win.on('close',()=>{
    leaving=true
    if(game.stdin.writable) game.stdin.end('close\n')
  })
  win.loadFile('ui/index.html',testing?{search:'check'}:{}).catch(fatal)
  if(testing) require('./tools/verify.cjs')(win, data).catch(fatal)
}
app.on('window-all-closed',()=>app.quit())
