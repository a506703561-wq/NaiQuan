# 奶拳 · Windows 键鼠版 1.8.3

**[下载 Windows x64 免安装包](https://github.com/a506703561-wq/NaiQuan/releases/download/pc-v1.8.3/NaiQuan-PC-1.8.3-win-x64.zip)**

完整解压 ZIP，双击 `奶拳.exe`。游戏自带运行环境，可离线游玩。建议 Windows 10/11 64 位，显卡需支持 WebGL 2。请保留程序旁的 `resources` 和其他文件。

![PC 版剧情对战画面](fight.png)

## 第一场

在“训练场 → 基础教学”练习出拳和闪避，或从“剧情模式”第一关开始。红圈要打，黄圈按提示闪避并保持到合圈，金圈是反击机会。喜欢格挡可以在开打前切换为“经典格挡”。

| 操作 | 键鼠 |
| --- | --- |
| 瞄准 | 移动鼠标，准星旁显示部位 |
| 左直拳、右直拳 | 点按鼠标左键、右键 |
| 左勾拳、右勾拳 | 按住对应鼠标键至少 0.18 秒再松开 |
| 上勾拳 | 长按时上划鼠标或按住 W，瞄准后松开 |
| 蓄力重拳 | 按满 0.30 秒，亮金后松开。F 取消蓄力 |
| 左闪、下闪、右闪 | 分别按住 A、S、D |
| 左防、右防、双防 | 按住 Q、E 或 Q + E |
| 挣脱眩晕 | 交替按 A 和 D，或交替点击左右键 |
| 拳域、挑衅 | 能量满时按空格，按住 T 挑衅 |
| 菜单、暂停、全屏 | 鼠标点击或方向键和 Enter。Esc 返回或暂停，F11 全屏 |

## 解锁和存档

- 自由对战初始为 0/16。剧情获胜解锁对应奶蛙。每关两项挑战可分局完成，失败也能保留挑战星，只有胜利才算过关。
- 集齐 36 星后可挑战觉醒奶蛙。完成真结局可用奶镜、无尽远征和连战。远征里打赢哪位首领，自由对战和自由陪练就能选哪位。陪练不影响战绩或解锁。
- 商店、配装和选路都用菜单操作。擂台自动就位，空间斩仅劈开虚拟场景。奶镜用键鼠控制动作，P 拍照，R 录制最多 90 秒的无声 WebM，无需摄像头或麦克风。
- 进度保存在 `%APPDATA%\NaiQuanPC\save`，与 PICO 分开。安装新版时可解压到新目录继续使用本机进度。

## 从源码构建

在 Windows x64 上准备 JDK 21、PowerShell 7.2+、Node.js 22 或 24。完整克隆本仓库后进入 `pc` 目录。首次构建需要联网获取依赖。

```powershell
npm ci
.\tools\build.ps1
```

成品在 `dist`。构建会从同一仓库的 `app/src/main` 读取模型、音频和图标，不需要安装 Android SDK 或 PICO 工具。`core` 保留 1.8.3 的回合、远征和养成逻辑，`src` 负责键鼠、导航和存档，`ui` 用 Three.js 渲染。

运行离线回归和窗口自检时使用临时进度，不读取玩家的正式存档。

```powershell
.\tools\compile.ps1 -Tests
$cp = 'build/tests.jar;build/kotlin-stdlib.jar'
java -cp $cp dev.naiquan.ControlsTest
java -cp $cp dev.naiquan.CampaignTest
.\dist\NaiQuan-PC-1.8.3-win-x64\奶拳.exe --verify-pc
```

项目代码按 [MIT](../LICENSE) 授权。模型、音乐和其他素材请参阅[素材使用说明](../ASSETS.md)与[第三方来源](../THIRD_PARTY.md)。运行时许可随下载包提供。
