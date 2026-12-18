# 奶镜 · 摄像头全身动捕

在奶镜按 **C** 开启摄像头。面向镜头，退后到头和双脚都能入镜，抬手或侧身试试。奶蛙会自动跟随，**无需先校准**。

- **小骨架**和镜子方向一致。蓝色是左侧，红色是右侧，黄色虚线提示遮挡。只拍到上半身时也能转头和抬手。
- 按 **V** 启动 3 秒倒计时，回到画面中央，自然站直。再次按 V 可取消。移动摄像头或更换玩家后可以重新校准。
- 按 **1** 回到自然跟随，**2–5** 切换招手、大笑、眨眼和起舞。方向键切换造型与场景。蛋形和盘卷造型用整体动作回应抬手、倾斜与蹲起。
- 按 **P** 拍照，按 **R** 开始或结束无声录像，最长 90 秒。只保存游戏画面，不含摄像头原图和操作面板。

## 拍摄建议

一次跟随一人。让镜头保持固定，尽量避免逆光和肢体相互遮挡。全身入镜后可以试着抬起一条腿，观察小骨架和奶蛙是否一起抬腿。单个摄像头估计的前后距离可能有误差。

识别中断时，跟随动作会逐渐收回。重新走入画面即可继续。程序只追踪全身姿态和头部方向。眨眼、大笑等表情使用动作按钮，不识别口型和手指细节。

## 摄像头与隐私

摄像头默认关闭，仅请求视频权限。画面在本机处理，识别结果和校准值仅在当前动捕会话使用。按 C 关闭、退出奶镜或切出游戏会停止采集。回到奶镜后需主动重新开启。

若摄像头不可用，检查 Windows 摄像头隐私设置是否允许桌面应用访问，关闭其他占用设备的应用，再按 C 重试。不开摄像头时可继续用键鼠操作。

## 离线组件

游戏内置 [MediaPipe Tasks Vision 1.4.0](https://www.npmjs.com/package/@mediapipe/tasks-vision/v/1.4.0) 和 [Pose Landmarker Full](https://huggingface.co/litert-community/MediaPipe-PoseLandmarker-Full)，由本地线程读取模型与 WebAssembly 运行时。根据 [Google 的模型说明](https://developers.google.com/edge/mediapipe/solutions/vision/pose_landmarker)，每个人体姿态包括 33 个位置点，分别提供图像和三维世界坐标。

[原始模型文件](https://huggingface.co/litert-community/MediaPipe-PoseLandmarker-Full/resolve/main/pose_landmarker_full.task) 未经修改。模型和运行时按 Apache 2.0 提供。许可全文见发行包的 `licenses/Apache-2.0.txt`，运行时的 LICENSE 和 NOTICE 位于 `resources/app/node_modules/@mediapipe/tasks-vision/`。

| 文件 | SHA-256 |
| --- | --- |
| `body/pose_landmarker_full.task` | `4eaa5eb7a98365221087693fcc286334cf0858e2eb6e15b506aa4a7ecdcec4ad` |
