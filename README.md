<p align="center"><img src="app/src/main/res/drawable-nodpi/ink_marquee.png" alt="奶拳" width="350"></p>

<h1 align="center">奶拳 · NaiQuan</h1>

<p align="center">在 Windows 或 PICO 上玩一场肉鸽拳击。进店问老板能不能打折，结果老板亮了血条。</p>

<h3 align="center"><a href="https://github.com/a506703561-wq/NaiQuan/releases/download/pc-v1.8.9/NaiQuan-PC-1.8.9-win-x64.zip">下载 PC 版 · Windows 免安装 ZIP</a>　｜　<a href="https://github.com/a506703561-wq/NaiQuan/releases/tag/v1.8.2">下载 PICO 版 · APK 和素材包</a></h3>

<p align="center"><a href="pc/README.md">PC 玩法</a> · <a href="https://github.com/a506703561-wq/NaiQuan/releases/tag/pc-v1.8.9">PC 版本说明</a> · <a href="#从源码构建">从源码构建</a> · <a href="ASSETS.md">素材授权</a> · <a href="https://github.com/a506703561-wq/NaiQuan/issues">反馈问题</a></p>

![奶蛙和擂台](docs/images/landscape.jpg)

## PC 版 · Windows 键鼠

[下载 1.8.9 免安装 ZIP](https://github.com/a506703561-wq/NaiQuan/releases/download/pc-v1.8.9/NaiQuan-PC-1.8.9-win-x64.zip)，完整解压，双击 **奶拳.exe**。

蓝色提示左手，红色提示右手。瞄准指定部位点按出直拳，任意位置按鼠标键向内划出勾拳，向上划出上勾拳。无需长按。A、S、D 闪避，Q、E 格挡。奶镜按 C 开启[摄像头全身动捕](pc/docs/body.md)，按 V 校准站姿。自由对战按胜利记录解锁。[完整键位和构建方法](pc/README.md)

## PICO 版

- **想直接玩**　打开 PICO Vibe Lab，搜索「奶拳」。
- **想手动安装**　在 [PICO 发布页](https://github.com/a506703561-wq/NaiQuan/releases/tag/v1.8.2) 选择以 `arm64-v8a.apk` 结尾的文件。电脑连上已开启开发者调试的头显并授权后，可在下载目录运行 `adb install -r NaiQuan-1.8.2-arm64-v8a.apk`。
- **想看素材**　下载同页的 `NaiQuan-1.8.2-assets.zip`，里面有 180 个原创模型和 36 个合成音效。完整游戏资源可直接浏览 [模型](app/src/main/assets) 和 [声音](app/src/main/res/raw)。

游戏面向 PICO Space Pro 等支持对应 PICO 空间能力的头显，要求 arm64-v8a 和 Android API 35 或以上。GitHub 版在应用列表中显示为「奶拳 GitHub 版」，包名 `dev.naiquan.github`，与 Vibe Lab 版各自保存进度。首次游玩请留足挥拳和闪避空间，按设备提示开启所需权限。

## 擂台上有什么

| 看见什么 | 怎么打 |
| --- | --- |
| 红色靶点、黄色预警 | 用手柄或手部追踪挥拳，跟着箭头侧闪、下潜，再抓住破绽反击。 |
| 肉鸽远征 | 选路线、拿祝福、换装备。进商店可以购物，也可以和老板过两招。 |
| 三大首领 | 紫球要连续格挡 10 次，斩击要跟着箭头闪避 10 次，对波则要在 12 秒内打出 40 拳。 |

<p align="center"><img src="docs/images/detail-1.jpg" width="32%" alt="对手登场"> <img src="docs/images/detail-4.jpg" width="32%" alt="挥拳击中靶点"> <img src="docs/images/detail-5.jpg" width="32%" alt="奶蛙被击飞"></p>

## 从源码构建

工程使用 Kotlin、PICO Spatial SDK 6.3.4、Gradle Wrapper 8.13 和 C++。准备 JDK 21、Android SDK Platform 35、Build Tools 35.0.0，配置 `JAVA_HOME` 和 `ANDROID_HOME`。第一次构建需要联网下载 Gradle 及 Maven 依赖。Windows 建议使用纯英文目录。

```sh
git clone https://github.com/a506703561-wq/NaiQuan.git
cd NaiQuan
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Windows PowerShell 下将最后一行换成 `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug`。调试包位于 `app/build/outputs/apk/debug/app-debug.apk`，包名为 `dev.naiquan.github.debug`。运行 `:app:assembleRelease` 会生成未签名 APK，自行发布时请用自己的密钥签名。

仓库包含 arm64 的 `libnaimirror.so` 及[原生源码](app/src/main/cpp)。如修改原生代码，请在 Windows 安装 NDK r28c，设置 `ANDROID_NDK_HOME` 并运行 `.\tools\build_mirror_xr.ps1` 后重新构建。

### 找到你想改的地方

| 内容 | 入口 |
| --- | --- |
| 出拳识别与战斗判定 | [MotionDetector.kt](app/src/main/java/dev/naiquan/MotionDetector.kt) · [Fight.kt](app/src/main/java/dev/naiquan/Fight.kt) |
| 远征路线与首领 | [TrailMap.kt](app/src/main/java/dev/naiquan/TrailMap.kt) · [TrailRun.kt](app/src/main/java/dev/naiquan/TrailRun.kt) · [TrailBossLogic.kt](app/src/main/java/dev/naiquan/TrailBossLogic.kt) |
| 权限和追踪能力 | [AndroidManifest.xml](app/src/main/AndroidManifest.xml) |
| 原创素材生成 | [Python 脚本](tools/original) · [文件和校验值](tools/original/files.sha256) |
| 单元测试 | [app/src/test](app/src/test) |

## 授权

原创代码采用 [MIT](LICENSE)。原创素材采用 [CC BY-NC 4.0](ASSETS.md)，允许署名后非商业使用。歌曲、原声、Coffey 原模型等外部内容保留各自权利，详见[第三方来源](THIRD_PARTY.md)。
