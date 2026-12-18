<p align="center"><img src="Statix-icon-512.png" width="88" alt="Statix"></p>
<h1 align="center">Statix</h1>
<p align="center"><strong>Smart Status, Always in Sight.</strong><br>Android 8.0+ · v0.1.4 · by xuan_</p>
<p align="center">
  <a href="https://github.com/xttai/Statix/releases/download/v0.1.4/Statix-0.1.4.apk"><strong>下载 APK · Download APK</strong></a> ·
  <a href="#install-cn">安装教程</a> ·
  <a href="#english">English guide</a> ·
  <a href="https://github.com/xttai/Statix/releases/tag/v0.1.4">发布说明 · Release notes</a>
</p>

玩游戏时想看掉帧、发热和耗电情况？**Statix** 把你关心的数据放在一条可拖动的悬浮栏里，打开游戏或视频就能边用边看。基础监控无需 Root，全局 FPS 需要 Root 和设备支持。

**Statix** puts temperature, battery power, time and optional performance stats in a small floating bar over games and other Android apps. Basic monitoring works without root. Global FPS requires root and a compatible device.

![真机悬浮栏，已开启全部七项监控 · Live overlay with all seven metrics enabled](Statix-dock.png)

| 浅色概览 · Home in light mode | 深色关于页 · About in dark mode |
| :---: | :---: |
| [<img src="docs/images/overview.png" width="440" alt="实时读数与快捷磁贴 · Live readings and tiles">](docs/images/overview.png) | [<img src="docs/images/about.png" width="440" alt="关于 Statix · About Statix 0.1.4">](docs/images/about.png) |

## 用起来有什么方便？

- **游戏里随时看帧率**。自动跟随前台应用，无需填写包名。FPS 根据图层实际显示的帧计算，与屏幕刷新率和游戏引擎内部帧率有区别。
- **看懂发热和耗电**。默认显示电池温度，可切换设备开放的其他传感器。功率以 W 显示，正号表示充电，负号表示放电。插电时读数是电池净功率。
- **只留想看的数据**。可单独开启 CPU、GPU 频率或使用率，调整排列、大小和透明度。横竖屏分别记住位置，锁定后手指可以直接操作下方游戏。
- **贴靠状态栏**。在「外观 → 贴靠状态栏 → 状态栏位置」选「自定义」，通过「距左侧」滑杆左右移动。即使锁定悬浮窗，也能点 − / + 微调 1 像素。
- **下拉就能控制**。在系统快捷设置里添加「Statix」和「锁定悬浮窗」两块磁贴，分别控制监控开关和位置锁定。
- **息屏暂停采集**。隐藏的监控项也会停止采样。应用无需联网权限。

<a id="install-cn"></a>
## 安装与首次使用

1. 用 Android 8.0 或更高版本的手机[下载 Statix-0.1.4.apk](https://github.com/xttai/Statix/releases/download/v0.1.4/Statix-0.1.4.apk)。在 GitHub 发布页也可以展开 **Assets** 找到这个文件。**Source code** 是给开发者用的源码包。
2. 打开下载好的 APK，点「安装」。若系统提示限制安装，请确认文件来源后，仅为打开文件的浏览器或文件管理器允许「安装未知应用」。装好后可关闭该权限。
3. 打开 **Statix → 概览 → 开启监控**，按提示允许「显示在其他应用上层」。返回概览，若悬浮栏未出现，再点一次「开启监控」。
4. 首次安装默认显示温度、电量、功率和时间。到「监控项」增减内容，拖动悬浮栏到合适的位置，再到「外观」开启「锁定位置并穿透触摸」。结束时点「停止监控」或使用磁贴。

在 **关于 → GitHub 仓库** 点 **xttai/Statix**，可查看源码和新版安装包。

默认语言跟随系统。打开 **外观 → 语言 / Language**，可切换简体中文、English 或跟随系统。

### 为什么看不到 FPS？

在已有 Root 的设备上，进入 **监控项 → 采集模式 → Root 只读**，开启 FPS 并批准超级用户请求。此模式只执行读取操作，但授予的 Root 权限本身范围更广。普通模式可继续使用其他可用指标。

静止画面下，确认图层一秒没有新帧时显示 **0 FPS**。无法识别图层、系统限制访问或数据过期时显示 **N/A**。要查看具体原因，在「关于」连续点 7 次「版本号」，再打开「开发者选项 → 数据来源」。

<a id="english"></a>
## English

### What you can do

- **Watch FPS across apps.** Statix follows the foreground app automatically. It counts frames presented by the selected display layer. Screen refresh rate and internal engine FPS can differ from this reading.
- **Track heat and battery drain.** Temperature defaults to the battery sensor. Choose another sensor if your device exposes one. Positive watts mean charging and negative watts mean discharging. While plugged in, the reading shows net battery power.
- **Keep the controls accessible.** Pick CPU or GPU frequency or utilization where supported. Reorder and resize the bar, adjust opacity and lock it to let touches pass through. Portrait and landscape positions are saved separately.
- **Dock the bar at the top.** In **Appearance**, enable **Dock to status bar** and select **Status bar position → Custom**. Use **Distance from left** to move the bar horizontally, or tap − / + to adjust by one pixel even when locked.
- **Control it from Quick Settings.** Add the **Statix** and **Lock overlay** tiles to toggle monitoring and position lock. Sampling pauses when the screen turns off. Hidden metrics stop polling. The app requests no internet permission.

### Install and start

Statix follows the system language by default. To switch between English, Simplified Chinese and the system default, open **Appearance → 语言 / Language**. If the interface is in Chinese, look for **外观**.

1. On Android 8.0 or later, [download Statix-0.1.4.apk](https://github.com/xttai/Statix/releases/download/v0.1.4/Statix-0.1.4.apk). On the release page, choose the APK under **Assets**. The source archives are for developers.
2. Open the APK and tap **Install**. If prompted, verify the source and allow your browser or file manager to install unknown apps. You can revoke that permission afterward.
3. Open **Home**, tap **Start monitoring** and allow Statix to display over other apps. Return and tap **Start monitoring** again if needed.
4. Temperature, battery level, power and time are enabled by default. Choose metrics in **Metrics**. Drag the bar into place, then enable **Appearance → Lock position and pass touches through** to lock it. Tap **Stop monitoring** or use the Statix tile to finish.

Open **About → GitHub repository** and tap **xttai/Statix** to find the source code and latest releases.

### How do I enable FPS?

On an already rooted device, choose **Metrics → Mode → Read-only root**, enable FPS and approve the superuser request. Statix uses read-only commands, though the root grant itself is broader. Device restrictions may still limit GPU or frame data.

**0 FPS** means a confirmed layer presented no new frames for a second. **N/A** means the reading is unavailable, stale or ambiguous. To check the reason, open **About**, tap **Version** seven times, then open **Developer options → Data sources**.

## 版本与构建 · Build details

v0.1.4 与本仓库发布的 v0.1.1、v0.1.3 使用相同的开发签名，支持直接覆盖安装。<br>
This APK uses the same development signature as the v0.1.1 and v0.1.3 releases in this repository. You can install it over either version.

**SHA-256** · `312a7b92f0fae4dfb68308e6bcde73ebfc71a1612954cc2f01d6676f29fb1277`

Android Studio · JDK 17 · Android SDK 35<br>
Windows ` .\gradlew.bat assembleOptimized ` · macOS/Linux `sh gradlew assembleOptimized`<br>
APK · `app/build/outputs/apk/optimized/app-optimized.apk`

[采集原理与构建说明 · Technical notes (中文)](TECHNICAL.md) · [0.1.1 性能实测 · Performance report (中文)](Statix-performance.md)
