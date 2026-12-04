# Hush · 白噪声播放器

Hush 是一个用 Kotlin、Jetpack Compose 和 AndroidX Media3 开发的 Android 白噪声播放器。它在手机本地管理音频和播放列表，适合睡前、阅读或专注时作背景声。内置音源和导入的本地副本都支持离线播放。

## 安装与使用

Hush 支持 Android 8.0（API 26）或以上。下载 APK 后，将文件传到手机并打开安装。 [下载 Hush APK](https://github.com/Van-cheta/hush-android/releases/tag/v0.1)

- 点播放列表右上角的 **＋** 进入音频仓库。可以导入手机里的音频，也可以从视频提取音轨，再勾选需要的声音加入当前列表。
- 点列表名称可以新建或切换播放列表。拖动条目左侧的六点把手调整顺序，点右侧循环次数修改重复设置，点垃圾桶移除当前列表里的条目。
- 点正在播放的条目可以暂停，再点从原位置继续。底部播放卡片显示当前音频的进度和时间。
- 定时作用于整条播放列表。倒计时随播放暂停和恢复，「到点」模式按选定的钟表时刻执行。淡出在定时结束或列表播完前降低音量。
- 开始播放后可以锁屏或切到其他应用。整夜锁屏播放的稳定性仍需在目标手机上验证。

## 音源

### 六段合成音

每段约 24 秒，使用 24 kHz、单声道、16 位 PCM WAV。生成脚本使用固定的随机种子，并在循环接缝做约 0.25 秒的交叉过渡。可用 Node.js 从项目根目录运行 `node android/tools/generate-sounds.mjs` 重建这六段声音。

| 音频仓库显示名 | 文件 | 生成方式与听感 |
| --- | --- | --- |
| 白噪音 | `white.wav` | 逐采样点生成伪随机值，声音均匀明亮，接近宽频的嘶声。 |
| 粉红噪音 | `pink.wav` | 混合不同平滑速度的噪声，让低频和中频更突出，听起来比白噪音柔和。 |
| 布朗噪音 | `brown.wav` | 对随机信号做低通平滑，得到带有明显低频的沉厚纹理。 |
| 窗外雨 | `rain.wav` | 将滤波后的噪声和粉红噪声混合，再让音量缓慢起伏，模拟连绵的雨声。 |
| 远岸海浪 | `wave.wav` | 让低频噪声按约 6 秒和 12 秒的节奏交替起伏，模拟海浪涌来和退去。 |
| 风扇低鸣 | `fan.wav` | 在平滑噪声上叠加粉红噪声和低幅度的 96 Hz 音调，模拟风扇持续运转的底声。 |

[内置音源目录](android/app/src/main/assets/sounds) · [生成脚本](android/tools/generate-sounds.mjs)

### 白噪声测试素材来源

视频音轨导入功能曾用这段雨声做开发测试。 [哔哩哔哩原视频 BV1hmWw6HEiK（上传者 985睡务局）](https://www.bilibili.com/video/BV1hmWw6HEiK/)

## 项目目录

| 路径 | 内容 |
| --- | --- |
| `apk/` | 本地调试安装包 `Hush-debug.apk`。 |
| [`android/`](android) | Android Studio 工程、应用源码、内置合成音源及生成脚本。 |
| [`design/`](design) | [高保真界面稿](design/hush-ui.html)和[可点击交互原型](design/hush-prototype.html)。 |
| [`docs/`](docs) | [PRD v2.0](docs/PRD-v2.0.md)、[界面设计](docs/04-UI设计方案.md)、规格、竞品分析和产品路线图。 |

## 用 Android Studio 开发和打包

1. 在 Android Studio 选择 **Open**，打开本项目里的 `android` 文件夹，等待 Gradle Sync 完成。工程使用 **JDK 21**、**Android SDK Platform 36** 和 **Android SDK Build-Tools 35.0.0**。
2. 打开 [HushScreen.kt](android/app/src/main/java/com/hush/whitenoise/HushScreen.kt)，在编辑器右上角选择 **Split** 或 **Design** 查看 Compose 预览。选择模拟器或真机，点 **Run ▶** 运行。
3. 使用 **Build → Generate Bundle(s) / APK(s) → Generate APK(s)** 生成调试安装包。在完成通知中点 **Locate** 查看 Gradle 的输出位置。

也可以在项目根目录用 PowerShell 构建并更新 `apk/` 内的安装包。

```powershell
Set-Location .\android
.\gradlew.bat :app:assembleDebug
if ($LASTEXITCODE -eq 0) {
    New-Item -ItemType Directory -Path ..\apk -Force | Out-Null
    Copy-Item -LiteralPath .\app\build\outputs\apk\debug\app-debug.apk -Destination ..\apk\Hush-debug.apk -Force
}
```
