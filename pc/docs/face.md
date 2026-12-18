# 奶镜 · 摄像头面捕

在奶镜里按 C 开启面捕，正对摄像头，让脸部光线均匀。保持自然表情，按 V 校准。再次按 C 关闭面捕。头部转动、歪头、眼神、眨眼、张嘴与微笑会带动奶蛙。暂时识别不到脸时，可继续使用键鼠。

- 摄像头默认关闭。只申请视频，不申请麦克风。关闭面捕、退出奶镜或页面隐藏后释放设备。
- 游戏在本机的独立线程里处理视频帧，只跟踪一张脸。表情数值与校准仅用于当前会话，不写入存档。
- 奶镜的照片和无声录像取自游戏画布，不包含摄像头原画。
- 如系统拒绝访问，请检查 Windows 摄像头隐私设置是否允许桌面应用访问，或关闭其他正在使用摄像头的程序。

## 离线组件与授权

[MediaPipe Tasks Vision 1.4.0](https://www.npmjs.com/package/@mediapipe/tasks-vision/v/1.4.0) 提供 [Face Landmarker](https://developers.google.com/edge/mediapipe/solutions/vision/face_landmarker?tab=Web) 的 JavaScript 和 WebAssembly 运行时。原始运行时按 Apache 2.0 提供。发行包在 `resources/app/node_modules/@mediapipe/tasks-vision/` 保留 LICENSE 和 NOTICE。SDK 默认带有使用统计功能，本游戏的面捕线程仅允许读取本地文件，主进程也阻止网络请求。

使用 Google 的 [Face Landmarker FP16 v1 原始模型](https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task)，未经修改。[完整模型卡](https://huggingface.co/litert-community/MediaPipe-FaceLandmarker) 列明 Apache 2.0 许可和校验值。许可全文随发行包提供，见 `licenses/Apache-2.0.txt`。

| 文件 | SHA-256 |
| --- | --- |
| `face/face_landmarker.task` | `64184e229b263107bc2b804c6625db1341ff2bb731874b0bcc2fe6544e0bc9ff` |

开发时在 `pc` 目录运行 `npm ci` 安装锁定版本。运行免安装包时无需下载模型、启用网络或另装软件。
