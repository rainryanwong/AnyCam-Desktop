# AnyCam Desktop · RAW 显影室

适用于 Windows x64 的中文 RAW 桌面工具。打开手机或相机拍摄的 DNG，选择徕卡 M9、M10-R、M240P、富士 X100VI 或 ARRI LogC3 显影。支持从手机选择原片、导入镜头 DCP、原图与成片对照、六图预览和全尺寸 PNG 导出。

## 下载与使用

1. 在 [Releases](https://github.com/rainryanwong/AnyCam-Desktop/releases/latest) 下载 Windows x64 Lite ZIP，完整解压至可写目录。
2. 首次使用请按 [部署说明](share/HANDOFF.md) 配置引擎、Python 和对应风格的色彩资源。也可以将解压目录里的 HANDOFF.md 交给自己的 AI 协助配置。支持 CUDA 和 CPU。
3. 双击 AnyCam.exe，打开 DNG，核对镜头与 DCP，选择风格并渲染。详见[使用说明](使用说明.txt)。

桌面端使用 Kotlin、Compose Desktop 和 Miuix。显影由 [AnyCam v1.2.0 上游](https://github.com/benbaobaoshigemi/AnyCam/tree/8405aad0bfefb22769e21932a8dc467a025ec974) 提供。轻量包附带 Java 桌面运行环境，引擎、Python、Adobe DCP 与 ARRI LUT 在接收方电脑单独配置。

## 从源码构建

Windows x64，JDK 21。在仓库根目录运行 Gradle Wrapper：

~~~powershell
.\gradlew.bat shareZip
~~~

构建输出位于 dist，应用目录位于 build/desktop/main/app/AnyCam。仓库 releases/v1.2.0 目录保留此版本已经打包的 Windows 成品。
