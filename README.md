# Statix — Smart Status, Always in Sight.

0.1.1 · versionCode 6 · 包名 game.overlay

作者 xuan_

<img src="Statix-icon-512.png" alt="Statix" width="96" />

Statix 是一款轻量的 Android 实时硬件监控工具。在游戏、视频或日常应用上方显示设备状态，无需切换应用。

![悬浮窗实机效果](Statix-dock.png)

原生 Kotlin，最低 API 26，编译及目标 API 35。Android Studio 打开项目根目录，用 JDK 17 和 Gradle Wrapper 构建。Windows 可运行 `gradlew.bat assembleOptimized testDebugUnitTest lintOptimized`。APK 在 app/build/outputs/apk/optimized/。optimized 构建开启 R8 及资源压缩，关闭应用调试，沿用本机开发签名供覆盖安装。跨机器构建的签名可能不同，项目不附带签名私钥。请使用 Android Studio 配置本机 SDK 路径。

## 界面与默认设置

概览提供启停和实时卡片。监控项页分基础、高级与采集设置，右上角可调整顺序。全新安装默认仅开启温度、电池、功耗和时间。已有设置升级时保留。外观页支持跟随系统、浅色、深色及七种配色，默认使用图标同款橙色，监控卡片跟随系统或用户选择的深浅主题。悬浮窗默认白色图标、50% 背景不透明度、100% 大小。图标可选择跟随主题色。大小滑杆按比例缩放整条悬浮窗。升级保留原有尺寸及透明度。

在「关于」连续点击版本号 7 次，进入「开发者选项 → 数据来源」查看接口、采集时间和错误。关闭应用内开发者选项可再次隐藏入口。

## 状态栏贴靠

在「外观 → 悬浮条」开启「贴靠状态栏」，横条将自动缩小并在空间足够时避开中央。也可以选择靠左、居中或靠右，以免挡住时间、电池或影响下拉手势。贴靠时穿透触摸，关闭后恢复之前的坐标和锁定偏好。异形屏会尝试避开挖孔；系统可保留或遮挡状态栏区域。应用不覆盖系统图标，不修改系统文件。

## 快捷设置磁贴

先从应用内开启一次监控并允许悬浮窗。Android 13 及以上可在概览点击“添加磁贴”并按系统提示确认。较旧系统或不支持添加对话框的设备可在快捷设置的编辑页手动拖入 Statix。分别添加「Statix」与「锁定悬浮窗」。前者切换监控，后者独立切换自由悬浮时的锁定与触摸穿透。长按任一磁贴通过系统 QS_TILE_PREFERENCES 入口打开概览。部分系统会自行处理长按。锁屏时可能要求解锁。关闭屏幕时暂停采集，点亮后重新读取。磁贴不会启用 Root 或改变模块选择。

详见 Statix-performance.md。

## 使用

1. 点开启监控，允许显示在其他应用上层。通知权限用于从通知栏停止服务。
2. 拖动横条后可锁定并穿透触摸。横竖屏分别保存位置。过窄时自动缩小，隐藏模块也会停止其采集。
3. 普通模式无需提权。全局 FPS 请选择 Root 只读监控，前台应用自动识别，无需填写包名。切换游戏后等下一轮采样。
4. Root 模式需设备已有 su 并由本人授权。仅以固定脚本读取 GPU 节点、窗口焦点、图层列表和呈现时间。可审查 app/src/main/java/game/overlay/ReadOnlyRoot.kt。只读是程序行为约束，su 授予的权限本身更广。切回普通模式或停止服务结束会话。授权被拒后可切换模式重试。
5. 开发者选项中的数据来源显示采样时间、来源和失败原因。无互联网权限。频率读取受机型和内核影响。

## CPU 和 GPU 显示内容

在「监控项」开启 CPU 或 GPU 后，可为对应模块单独选择「频率」或「使用率」。仅采集选中的指标。默认仍为频率。无权限、计数无效时显示 N/A，不推算使用率。Root 只读模式按需读取 /proc/stat 与 KGSL 的 gpubusy。CPU 使用率按两次累计时间差计算，扣除 idle 与 iowait，并避免重复计算 guest。GPU 使用率取 KGSL 提供的忙碌时间与总时间之比，未提供该接口的机型仅可尝试频率。

## 读数定义

- CPU 读取各在线核心 cpuinfo_cur_freq 或 scaling_cur_freq，失败时尝试 policy。显示本次可读值中最高的一项，详情列出原始 kHz。scaling_cur_freq 可能表示驱动申请的频率。
- GPU 读取 KGSL 或 GPU/Mali devfreq 的当前 Hz，转换为 MHz。该指标不代表 GPU 利用率。Root 在普通节点读取失败时补充查询。
- FPS 使用前台焦点和 SurfaceFlinger --list 选择 SurfaceView，Android 12 起优先 BLAST，未匹配时尝试活动主窗口。若外层没有有效帧，按 parentId 追踪独立的原生渲染子图层。读取 --latency 三列中的实际呈现时间，忽略刷新周期行、重复、未来及过期时间戳。取最近一秒内有效帧的间隔计算，完整窗口内低频更新时直接统计最近一秒上屏帧数，连续刷新按帧间隔计算，结果四舍五入为整数。已确认图层一秒无更新显示 0，未确认图层、多层冲突或接口不可用显示 N/A。切换应用存在采样延迟。该值是图层上屏 FPS，无法统计引擎内部未呈现的帧，也无法分辨渲染和插帧。主窗口可能包含视频或 UI。
- 温度默认来自电池广播。可选择 HardwarePropertiesManager 提供的 CPU、GPU、机身温度或具名 thermal_zone。后者按毫摄氏度读取，不确定时拒绝。系统热状态等级不能换算成摄氏度。
- 功耗取电池瞬时电流绝对值（µA）乘系统最近报告的电池电压（mV）除以 10⁹，单位 W。拔电时估计整机耗电功率，充电显示 +，放电显示 -，真实零值无符号。接电时为电池净功率，状态不明且非零显示 N/A，无法据此推算整机功耗或充电器输入功率，最快每秒采样。电池订阅系统广播并每分钟重新查询。时钟跟随系统时间格式。显示时间戳指应用读取时间，驱动和广播可能有自身更新节奏。
- CPU 和普通 GPU 按所选周期采样，高级 GPU 最快 500 ms，FPS 最快 1 秒，温度最快 2 秒。长时间阻塞会通过独立过期检查清空读数。高级模式的 dumpsys 有额外开销，隐藏 FPS 可停止此查询。

## 测试与性能

29 项 JVM 测试已通过。实测结果、测量范围和局限见 Statix-performance.md。

tools/Measure-Statix.ps1 为电脑端独立诊断脚本，应用没有 ADB 采集后端。脚本通过已授权设备上的 adb 读取进程计数，不提权、不抓屏、不改设备设置。示例为 2 小时采样，电脑需安装 PowerShell 7，生成 CSV 另需 Python 3。

```powershell
./tools/Measure-Statix.ps1 -Adb adb -Minutes 120 -IntervalSeconds 30 -OutFile statix-test.txt
python tools/summarize.py statix-test.txt
```

保持待测模式、采样周期、屏幕状态和前台负载一致，开启悬浮窗后按返回键退出设置页。结束后检查 CSV 的 activities、windows、awake、root_readers 列。屏幕关闭时 Statix 会暂停采集，跨息屏区间不宜用于计算亮屏 CPU。
