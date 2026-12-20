# AnyCam Desktop · RAW 显影室

[![License: MITNC-1.0](https://img.shields.io/badge/License-MITNC--1.0-red.svg)](LICENSE)

适用于 Windows x64 的中文 RAW 桌面工具。打开手机或相机拍摄的 DNG，选择徕卡 M9、M10-R、M240P、富士 X100VI、ARRI LogC3 或 OPPO 大师模式 显影。支持从手机选择原片、导入镜头 DCP、原图与成片对照、七图对比、原图与成片联动缩放和全尺寸导出。

## 下载与使用

1. 在 [Releases](https://github.com/rainryanwong/AnyCam-Desktop/releases/latest) 下载 Windows x64 Lite ZIP，完整解压至可写目录。
2. 首次使用请按 [部署说明](share/HANDOFF.md) 配置引擎、Python 和对应风格的色彩资源。也可以将解压目录里的 HANDOFF.md 交给自己的 AI 协助配置。支持 CUDA 和 CPU。
3. 双击 AnyCam.exe，打开 DNG，核对镜头与 DCP，选择风格并渲染。详见[使用说明](使用说明.txt)。

桌面端使用 Kotlin、Compose Desktop 和 Miuix。显影由 [AnyCam v1.3.0 上游](https://github.com/benbaobaoshigemi/AnyCam/tree/1caf8fac9f55d2f6be08cb7f484548eb694457a2) 提供。轻量包附带 Java 桌面运行环境，引擎、Python、Adobe DCP 与 ARRI LUT 在接收方电脑单独配置。

## 查看照片细节

点击原图或成片，窗口会先显示完整照片。在「原图对比」里点击任意一侧，即可联动缩放和拖动。支持滚轮缩放、100% 查看和 Esc 返回。HDR 成片在窗口内使用 SDR 参考图。OPPO 支持标准 PNG、HLG PNG 和 Ultra HDR JPEG。各风格均可开启景深虚化，自动估深需另配模型。

## 从源码构建

Windows x64，JDK 21。在仓库根目录运行 Gradle Wrapper：

~~~powershell
.\gradlew.bat shareZip
~~~

构建输出位于 dist，应用目录位于 build/desktop/main/app/AnyCam。仓库 releases/v1.3.0 目录保留此版本已经打包的 Windows 成品。

## 许可协议

本项目原创代码与文档采用 [MIT + NO CLAUDE License (MITNC-1.0)](LICENSE) 协议发布（基于 [the-shop/mitnc](https://github.com/the-shop/mitnc)）；上游显影引擎（AnyCam）及第三方依赖组件仍保留其原有版权与许可。
