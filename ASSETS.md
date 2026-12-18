# 《奶拳》素材使用说明

[下载最新版本的素材包](https://github.com/a506703561-wq/NaiQuan/releases/latest) 后，解压 `NaiQuan-1.8.2-assets.zip`，即可按工程原路径取用 **180 个 GLB 和 36 个 WAV**。其中有拳套、远征装备、商店道具、击打反馈、打击音和擂台音效。包内素材均由项目脚本生成，已逐个比对游戏文件。素材按 CC BY-NC 4.0 授权，随包提供的生成脚本按 MIT 授权。

如果想修改造型或合成参数，可用 Python 3.12 运行 `python tools/original/generate.py`。生成结果位于 `tools/original/app/`，不会覆盖游戏文件。脚本会对照 [文件清单](tools/original/files.sha256) 报告匹配数量。不同平台的浮点运算可能使生成结果的字节略有差异。

## 完整游戏资源

下表为[源码仓库](https://github.com/a506703561-wq/NaiQuan)中的完整资源目录。独立素材包仅选取上述 216 项，不含外部歌曲、语音、原角色模型或展示图。

| 路径 | 内容 |
| --- | --- |
| `app/src/main/assets/frog/` | 奶蛙造型和远征首领模型 |
| `app/src/main/assets/arena/` | 场景、道具和战斗效果 |
| `app/src/main/res/raw/` | 对战音效、语音提示和音乐 |
| `app/src/main/res/` | 图标、界面图片与本地化文本等 Android 资源 |
| `docs/images/` | 项目展示图 |

## 原创素材

《奶拳》项目方拥有权利的原创美术、模型、音效及展示图采用 [知识共享 署名-非商业性使用 4.0 国际许可协议](https://creativecommons.org/licenses/by-nc/4.0/deed.zh-hans)（[法律文本](https://creativecommons.org/licenses/by-nc/4.0/legalcode)）。可在非商业用途下分享及改编。请保留署名、项目链接与许可链接，修改过的内容请说明改动。商业使用请另行取得授权。

署名示例

> 《奶拳》 / a506703561-wq · [项目主页](https://github.com/a506703561-wq/NaiQuan) · [CC BY-NC 4.0](https://creativecommons.org/licenses/by-nc/4.0/) · 已调整配色

## 其他内容

外部歌曲、视频原声、Coffey 原模型及其衍生素材中的第三方部分等，均按[第三方来源说明](THIRD_PARTY.md)处理。使用混合素材前，请先确认涉及的各项权利。项目原创代码另按 MIT 授权。
