import { PoseLandmarker, FilesetResolver } from '../node_modules/@mediapipe/tasks-vision/vision_bundle.mjs'

// The SDK normally schedules a metrics submission. In this dedicated worker,
// allow only local file reads, in addition to the app's network deny rule.
const readLocal = self.fetch.bind(self)
self.fetch = (resource, options) => {
  const url = new URL(resource instanceof Request ? resource.url : resource, self.location.href)
  if (url.protocol !== 'file:') return Promise.reject(new TypeError('Offline pose tracker'))
  return readLocal(resource, options)
}

// Keep coordinates raw. The avatar and the skeleton preview mirror them
// once at presentation time. No camera pixels return to the main thread.
async function prepare() {
  const dir = new URL('../node_modules/@mediapipe/tasks-vision/wasm', import.meta.url)
  const wasm = await FilesetResolver.forVisionTasks(dir.href, true)
  const tracker = await PoseLandmarker.createFromOptions(wasm, {
    baseOptions: {
      modelAssetPath: new URL('../body/pose_landmarker_full.task', import.meta.url).href,
      delegate: 'CPU'
    },
    runningMode: 'VIDEO',
    numPoses: 1,
    minPoseDetectionConfidence: .55,
    minPosePresenceConfidence: .50,
    minTrackingConfidence: .50,
    outputSegmentationMasks: false
  })
  onmessage = ({data: {frame, time}}) => {
    try {
      const result = tracker.detectForVideo(frame, time)
      postMessage({type:'sample', points:result.landmarks[0], world:result.worldLandmarks[0]})
    } catch (error) {
      console.error('Pose detection failed', error.message)
      postMessage({type:'error'})
    } finally {
      frame.close()
    }
  }
  postMessage({type:'ready'})
}

prepare().catch(error => {
  console.error('Pose model unavailable', error.message)
  postMessage({type:'error'})
})
