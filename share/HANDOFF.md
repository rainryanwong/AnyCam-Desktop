# AnyCam Desktop 轻量版 · 接收方 AI 部署说明

目标是在接收者的 Windows x64 电脑上，让收到的 AnyCam.exe 打开 DNG、显影并保存全尺寸 PNG。把整个 ZIP 解压到当前用户可写的位置，保留 app 和 runtime 两个子目录。runtime 提供 Java 桌面运行环境。Python、PyTorch、显影引擎、Adobe DCP 和 ARRI LUT 由本机配置。

## 1. 先定位已安装的环境

记录这份 EXE 的绝对路径。检查本机已有 AnyCam、独立 Python 虚拟环境、Adobe Standard 和 ARRI 资源。如果可复用，直接跳到配置步骤。打开软件无需安装 JDK 或 Gradle。使用本机已有资源时，请尊重用户现有文件和环境；如果要修改其他项目使用的环境，优先新建专用环境。

## 2. 在新机器安装上游

这个桌面适配器，包括批量预览，基于上游 AnyCam v1.3.0，验证过的提交为 `1caf8fac9f55d2f6be08cb7f484548eb694457a2`。先核对版本。新安装的示例布局为 EXE 旁的 engine/source 和 engine/.venv。在解压目录打开 PowerShell，以下命令用于尚无对应环境的机器。

~~~powershell
$studio = (Resolve-Path .).Path
$engineHome = Join-Path $studio 'engine'
New-Item -ItemType Directory -Force $engineHome | Out-Null
git clone https://github.com/benbaobaoshigemi/AnyCam.git (Join-Path $engineHome 'source')
git -C (Join-Path $engineHome 'source') switch --detach 1caf8fac9f55d2f6be08cb7f484548eb694457a2
git -C (Join-Path $engineHome 'source') rev-parse HEAD
~~~

选择有 PyTorch 和 rawpy 安装包的 64 位 Python。上游要求 3.10 或以上，开发机使用过 3.13。以下示例使用已安装的 Python 3.13；也可以指定另一个兼容解释器的绝对路径。

~~~powershell
py -3.13 -m venv (Join-Path $engineHome '.venv')
$py = Join-Path $engineHome '.venv/Scripts/python.exe'
& $py -m pip install --upgrade pip
~~~

先将适合本机的 PyTorch 安装到这个环境。NVIDIA 用户按官方选择器选 Windows、Pip、Python 和兼容驱动的 CUDA wheel，用上面的 `& $py -m pip` 执行安装。只有 CPU 时可用以下第一条命令。随后安装其余依赖。需要完整的上游目录，包括 anycam 和 assets，桌面版直接调用源代码。

~~~powershell
# 仅 CPU 安装使用这一行
& $py -m pip install torch --index-url https://download.pytorch.org/whl/cpu
# 两种环境均执行
& $py -m pip install numpy rawpy tifffile pillow threadpoolctl
& $py -m pip check
~~~

[PyTorch 安装选择器](https://pytorch.org/get-started/locally/) · [固定版本上游交接文档](https://github.com/benbaobaoshigemi/AnyCam/blob/1caf8fac9f55d2f6be08cb7f484548eb694457a2/FORAGENT.md)

## 3. 配置 AnyCam.properties

用 UTF-8 保存，路径使用正斜杠，不加引号。相对路径均从 AnyCam.exe 所在位置解析。重启应用后生效。

| 键 | 含义 |
|---|---|
| engineRoot | 默认 engine。若按上述布局新装，保留随包模板即可。 |
| python | 可指定解释器，默认 engineRoot/.venv/Scripts/python.exe。 |
| entry | 可指定上游入口，默认 engineRoot/source/run_anycam.py。 |
| device | auto 优先 CUDA，否则选择 CPU。cpu 或 cuda 强制指定设备。单张、批量、保存均遵循此配置。CUDA 能被识别但实际运算失败时，修复驱动或设为 cpu 并复测。 |
| profiles | 直接包含 Adobe Standard DCP 的目录。依次选取显式配置、ANYCAM_ADOBE_DIR、已存在的 engineRoot/inputs/adobe-profiles/commonappdata/Adobe/CameraRaw/CameraProfiles/Adobe Standard 或 Windows ProgramData 下 Adobe 的标准安装位置。 |
| arriDir | 包含 LUTs 和 LookLibrary 的目录。未配置时取 ANYCAM_ARRI_DIR 或 engineRoot/inputs/arri-logc3。 |

如果引擎和解释器在两个位置，可分别填 python=E:/RawEnv/Scripts/python.exe 和 entry=F:/Photography/AnyCam/run_anycam.py，盘符与目录请换为机器上的实际位置。

## 4. 资源与功能范围

DNG 需要匹配拍摄相机和镜头的源 DCP。用软件的「导入配置」导入 .dcp 或 ZIP，保存在当前用户的 %LOCALAPPDATA%/AnyCam/DCP。无法可靠自动匹配时使用「选择 DCP」。小米 14 Ultra 默认从 profiles 下找 Xiaomi 14 Ultra Rear 加上 Ultrawide、Wide、Telephoto 或 Super Telephoto，再加 Camera Adobe Standard.dcp，各词间有空格。

徕卡、富士和 OPPO 另外需要目标机的 Adobe Standard。下列文件应直接放在 profiles 中。这与用户导入的源配置库用途不同。

| 风格 | 文件 |
|---|---|
| OPPO 大师模式 | OPPO Find X9 Ultra wide camera 23mm f1.5 Adobe Standard.dcp |
| M9 | M9 Digital Camera Adobe Standard.dcp |
| M10-R | LEICA M10-R Adobe Standard.dcp |
| M240P | LEICA M (Typ 240) Adobe Standard.dcp |
| X100VI | Fujifilm X100VI Adobe Standard.dcp |

可以复用已安装的 Adobe 文件，也可从 Adobe DNG Converter 获取。ARRI 使用源 DCP 和官方 LogC3 资源。SDR 需要 LUTs/ARRI_LogC3-to-Gamma24_Rec709_D65-Classic_33.cube；HDR 还需要 LUTs/ARRI_LogC3-to-St2084_2K_P3-D65_DW203_v2_65.cube。桌面 HDR 提供 SDR 参考图，所以两个显示 LUT 都要有。87 款额外风格使用 LogC3 log-to-log .cube，直接放在 LookLibrary 中，保留四位编号和原文件名。只验收一种风格时可先准备相应资源；七图模式需要六个引擎对应资源齐备。

[Adobe DNG Converter](https://helpx.adobe.com/camera-raw/using/adobe-dng-converter.html) · [ARRI 显示 LUT](https://www.arri.com/en/software/postproduction-software/legacy/lut-generator) · [ARRI Look Library](https://www.arri.com/en/software/previs-software/image-comparison-tool-looks)

## 5. 无界面检查

从解压目录运行同一份 EXE，指定新的报告文件。使用 Start-Process 等待 GUI 子系统程序退出。此接口不安装软件。

~~~powershell
$exe = (Resolve-Path './AnyCam.exe').Path
$report = Join-Path $env:TEMP ("AnyCam-doctor-" + [guid]::NewGuid() + ".json")
$p = Start-Process -FilePath $exe -ArgumentList ('--doctor "' + $report + '"') -Wait -PassThru
$p.ExitCode
Get-Content -LiteralPath $report -Raw -Encoding UTF8 | ConvertFrom-Json | Format-List
~~~

runtime=ok 和退出码 0 表示指定解释器可导入运行依赖和六个引擎，并在所选设备完成实际张量运算。runtimeDetail 给出设备或错误。运行环境不完整时退出码为 1。DCP、ARRI 文件有独立 present/missing 状态，Look 数量另列，不影响核心环境退出码。缺少报告时先排查 EXE 路径和输出目录权限。

## 6. 实际验收

1. 启动这份解压的 EXE，使用经过用户允许的本地 DNG，核对源 DCP。也可以将该 DNG 的完整路径作为 EXE 第一个参数打开。
2. 点击「单张渲染」，在「运行详情」核对风格、配置及实际设备。点击「保存成片…」，选择一个新文件名，读取输出 PNG 的真实像素尺寸。
3. 六种风格资源齐备时点「全部渲染」检查七图。批量走独立适配器，单张出图不能代替这一步。还可将富士或 ARRI 切到「全部预览」，打开一款再保存全尺寸。
4. 汇报 EXE 和配置的绝对位置、上游提交、CPU/GPU、诊断报告、实际保存的图片路径和尺寸。列出未测试以及缺少资源的风格。若只完成了命令行验证，明确说明。

## 可选景深虚化

所有引擎均可单独开启景深。安装 opencv-python-headless。使用自动估深时另按 [Depth Pro 2 官方说明](https://github.com/apple-aiml-research/ml-depth-pro-2) 安装模型代码与依赖，在 AnyCam.properties 设 depthDir 指向权重根目录。默认 S 模型的 config.json 与 model.safetensors 放在该目录下的 DepthPro2-S 中。也可选择与当前照片方向一致、单位为米的二维 .npy 深度图。普通渲染无需模型。
