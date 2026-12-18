# 第三方内容与来源

项目发布者确认下列外部素材可随《奶拳》源码及 APK 公开分发。原作品、角色、商标及第三方素材的权利归各自权利人所有。本项目的 MIT 和 CC BY-NC 4.0 授权均不覆盖这些第三方权利。单独提取、改编或再次分发时，请向相应权利人核实许可。

## 模型

`app/src/main/assets/` 下的以下模型使用了 Coffey 提供的奶蛙原模型、眼部或贴图，包含本项目加工的变体。

- `frog/stand.glb`、`frog/1.glb`、`frog/5.glb` 至 `frog/12.glb`
- `frog/trail/orbit.glb`、`frog/trail/rift.glb`、`frog/trail/echo.glb`
- `arena/orbit_stand.glb`、`arena/orbit_fallen.glb`

## 音乐与语音

资源位于 `app/src/main/res/raw/`。下表链接指向项目记录的音源页面。

| 文件 | 音源 |
| --- | --- |
| `arena_keys.ogg` | [奶蛙之歌 · 钢琴伴奏弹唱](https://www.bilibili.com/video/BV1DVsH6gEGd/) |
| `arena_family.ogg` | [奶家族之歌](https://www.bilibili.com/video/BV1VpkCzvETa/) |
| `arena_rain.ogg` | [雨爱 · 奶娃版](https://www.bilibili.com/video/BV1Dgnb6DE6n/) |
| `arena_sifeng.ogg` | [雨爱 · 司凤版](https://www.bilibili.com/video/BV1faak6AEzm/) |
| `arena_pulse.ogg` | [AIZO · 司凤版](https://www.bilibili.com/video/BV1bzHL67E6u/) |
| `box_laugh.wav` | [奶蛙音效板 · 奶蛙大笑 1](https://www.bilibili.com/toy/naiwa-soundbox/index.html) |

以下部分素材来自项目方提供的语音和视频片段，未附完整的单项许可。涉及原声的剪辑保留原有权利。

- `vo_*.wav` 对战语音
- `nq_echo_aizo.wav`、`nq_echo_dialogue.wav`、`nq_orbit_dialogue.wav`
- `nq_rift_dialogue.wav`、`nq_rift_score.wav`、`nq_rift_finale.wav`
- `nq_surge_guard.wav`、`nq_surge_wave.wav`、`nq_surge_rupture.wav`

教学、战斗及菜单提示等使用 Qwen 和 Microsoft Windows 语音合成，涉及 `nq_hint_*`、`teach_*`、`alarm_*`、`master_1` 至 `master_6`、`break_free`、`finish_it`、`hug`、`return_hit`、`announce`、`fling` 和 `aggro` 等 WAV 文件。使用相关服务及声音时请遵循各自条款。

## 软件依赖

- Khronos OpenXR Loader 1.1.65 随项目提供 Android AAR，见 [Apache License 2.0](app/src/main/assets/licenses/OpenXR-Loader-Apache-2.0.txt) 和 AAR 内的许可文件。
- [Gradle Wrapper](https://github.com/gradle/gradle) 遵循 [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)。
- PICO Spatial SDK、AndroidX、Kotlin 等依赖适用各自许可。版本和依赖坐标见 [版本清单](gradle/libs.versions.toml) 和 [应用构建脚本](app/build.gradle.kts)。

若需补充署名或处理素材问题，请在 [Issues](https://github.com/a506703561-wq/NaiQuan/issues) 中提供文件路径和原作链接。
