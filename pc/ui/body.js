// The video never enters the scene graph, DOM, photo canvas or recording stream.
// Only a single transferred frame can be in flight. A slow detector skips frames.
const deviceErrors = {
  NotAllowedError: '摄像头被拒绝，请在 Windows 隐私设置中允许桌面应用访问',
  SecurityError: '系统已禁止摄像头访问',
  NotFoundError: '未找到摄像头，请连接后重试',
  NotReadableError: '摄像头不可用，请关闭占用它的应用再试',
  AbortError: '摄像头已断开，请重新开启'
}
const unavailable = '全身动捕组件无法启动，请完整解压游戏后重试'
const stale = 280
const complete = pts => pts?.length === 33 && pts.every(p =>
  p && [p.x,p.y,p.z,p.visibility].every(Number.isFinite))

// A cropped upper body is still useful. Require both shoulders plus head
// or hips before driving a rig. Extrapolated ankles outside the video must
// never enable calibration. An occluded wrist does not change the framing.
export function framing(points, world) {
  if (!complete(points) || !complete(world)) return 'searching'
  const visible = i => {
    const p = points[i]
    return p.visibility >= .45 && p.x>0 && p.y>0 && p.x<1 && p.y<1
  }
  const head = visible(0) || (visible(7) && visible(8))
  const hips = visible(23) && visible(24)
  if (!visible(11) || !visible(12) || (!head && !hips)) return 'searching'
  return head && hips && [25,26,27,28].every(visible) ? 'tracking' : 'partial'
}

export class BodyCapture {
  constructor(onState) {
    this.onState = onState
    this.state = 'off'
    this.session = null
  }
  get active() { return this.session !== null }
  setState(state, message='') {
    if (this.state === state) return
    this.state = state
    this.onState(state, message)
  }
  async start() {
    if (this.active) return
    const session = this.session = { center:null, pose:null, busy:false, lastPose:-Infinity, lastTime:-100 }
    this.setState('starting')
    const fail = reason => {
      if (this.session === session) this.stop(reason)
    }
    const media = navigator.mediaDevices
    if (!media?.getUserMedia) return fail('此电脑无法使用摄像头')
    const video = session.video = document.createElement('video')
    video.muted = true
    video.playsInline = true
    session.timeout = setTimeout(() => fail('全身动捕启动超时，请检查摄像头后重试'), 18000)
    session.abort = new AbortController()
    const {signal} = session.abort
    window.addEventListener('pagehide', () => this.stop(), {signal})
    document.addEventListener('visibilitychange', () => {
      if (document.hidden) this.stop()
    }, {signal})
    try {
      if (!await window.ring.camera(true)) return fail('摄像头未获授权')
      if (this.session !== session) return
      const stream = await media.getUserMedia({
        video: {width:{ideal:960}, height:{ideal:720}, frameRate:{ideal:30}},
        audio: false
      })
      // The user may have closed the mirror while the OS permission dialog was open.
      if (this.session !== session) {
        stream.getTracks().forEach(t => t.stop())
        return
      }
      session.stream = stream
      const track = stream.getVideoTracks()[0]
      if (!track || track.readyState === 'ended') return fail(deviceErrors.AbortError)
      track.addEventListener('ended', () => fail(deviceErrors.AbortError), {signal})
      video.srcObject = stream
      await video.play()
    } catch (error) {
      return fail(deviceErrors[error.name] || '无法开启摄像头，请检查设备和权限')
    }
    if (this.session !== session) return
    try {
      const worker = session.worker = new Worker(new URL('./body-worker.js',import.meta.url), {type:'module'})
      worker.onerror = worker.onmessageerror = () => fail(unavailable)
      worker.onmessage = ({data}) => {
        if (this.session !== session) return
        if (data.type === 'ready') {
          clearTimeout(session.timeout)
          this.setState('searching')
          session.progress = performance.now()
          session.watch = setInterval(() => {
            const now = performance.now()
            if (now - session.progress > 5500) fail('摄像头或全身动捕已停止，请重试')
            else if (now - session.lastPose > stale) this.lost(session)
          }, 500)
          const next = async (time) => {
            if (this.session !== session) return
            session.request = video.requestVideoFrameCallback(next)
            if (session.busy || video.readyState < 2 || time - session.lastTime < 29) return
            session.busy = true
            session.lastTime = time
            try {
              const frame = await createImageBitmap(video)
              if (this.session !== session) return frame.close()
              try { worker.postMessage({time,frame}, [frame]) }
              catch (err) { frame.close(); throw err }
            } catch {
              fail('摄像头画面不可用，请重新开启')
            }
          }
          session.request = video.requestVideoFrameCallback(next)
        } else if (data.type === 'sample') {
          session.busy = false
          const now = session.progress = performance.now()
          const {points,world} = data
          const state = framing(points,world)
          if (state !== 'searching') {
            session.lastPose = now
            session.pose = {points,world,center:session.center,aspect:video.videoWidth / video.videoHeight}
            // Brief occlusions during a step shouldn't flicker the controls.
            if (state === 'tracking') session.lastFull = now
            if (state === 'tracking' || this.state !== 'tracking' || now-session.lastFull > 160)
              this.setState(state)
          } else if (now - session.lastPose > stale) {
            this.lost(session)
          }
        } else fail(unavailable)
      }
    } catch {
      fail(unavailable)
    }
  }
  lost(session) {
    if (session !== this.session) return
    session.pose = null
    this.setState('searching')
  }
  sample() {
    const s = this.session
    return s && performance.now() - s.lastPose <= stale ? s.pose : null
  }
  calibrate() {
    const s = this.session
    const pose = this.sample()
    if (!pose || framing(pose.points,pose.world) !== 'tracking') return false
    s.center = {points:pose.points,world:pose.world}
    s.pose = {...pose,center:s.center}
    return true
  }
  stop(reason='') {
    const s = this.session
    this.session = null
    if (s) {
      clearTimeout(s.timeout)
      clearInterval(s.watch)
      s.abort?.abort()
      if (s.request != null) s.video.cancelVideoFrameCallback(s.request)
      s.worker?.terminate()
      s.stream?.getTracks().forEach(t => t.stop())
      if (s.video) {
        s.video.pause()
        s.video.srcObject = null
      }
      window.ring.camera(false).catch(() => {})
    }
    this.setState(reason ? 'error' : 'off', reason)
  }
}
