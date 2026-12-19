package game.overlay

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.datastore.preferences.core.Preferences
import java.util.Locale

fun Context.languageChoice(p: Preferences): String {
    if (Build.VERSION.SDK_INT < 33) return p.str("language", "system")
    val locales = getSystemService(LocaleManager::class.java).applicationLocales
    return if (locales.isEmpty) "system" else if (locales[0].language == "zh") "zh-CN" else "en"
}

fun Context.localized(p: Preferences) = localized(p.str("language"))

fun resolveLanguage(choice: String, system: String) =
    when (choice) {
        "zh-CN",
        "en" -> choice
        else -> if (system == "zh") "zh-CN" else "en"
    }

fun Context.languageTag(legacy: String): String {
    val system = resources.configuration.locales[0].language
    return resolveLanguage(if (Build.VERSION.SDK_INT >= 33) "" else legacy, system)
}

fun Context.localized(legacy: String): Context {
    val tag = languageTag(legacy)
    return createConfigurationContext(
        Configuration().apply { setLocale(Locale.forLanguageTag(tag)) }
    )
}

fun Context.metric(value: String): String {
    if (resources.configuration.locales[0].language == "zh") return value
    return when (value) {
        "温度" -> "Temp"
        "电池" -> "Battery"
        "时间" -> "Time"
        "功耗" -> "Power"
        "净功率" -> "Net W"
        "充电" -> "Charge"
        "已满" -> "Full"
        "放电" -> "Drain"
        "未充电" -> "Idle"
        "机身" -> "Skin"
        "海蓝" -> "Ocean"
        "紫罗兰" -> "Violet"
        "玫瑰" -> "Rose"
        "琥珀" -> "Amber"
        "森林" -> "Forest"
        "薄荷" -> "Mint"
        "炭黑橙" -> "Orange"
        else -> value
    }
}

// Keep raw monitor records unchanged so diagnostics can switch languages mid-session.
private val diagnostics =
    mapOf(
        "系统未返回有效的上屏时间" to "No valid presentation timestamps",
        "画面暂停更新，采样窗口尚不完整" to "No new frames yet. Waiting for a full sample window.",
        "正在等待足够的上屏帧" to "Waiting for more presented frames",
        "未找到前台图层" to "Foreground layer not found",
        "候选图层过多" to "Too many candidate layers",
        "多个活跃图层，无法确认" to "Multiple active layers",
        "仅支持自动识别" to "Only automatic detection is supported",
        "系统未公开前台窗口" to "Foreground window unavailable",
        "无法识别前台应用" to "Cannot identify the foreground app",
        "普通模式" to "Standard",
        "普通应用无权读取前台图层，请授权 Shizuku 或 Root" to
            "Foreground layer stats require Shizuku or root access",
        "Shizuku 未连接" to "Shizuku is disconnected",
        "Shizuku 未授权" to "Shizuku access denied",
        "Shizuku 需要通过非 Root 方式启动" to "Start Shizuku in shell mode",
        "Shizuku 采集服务未连接" to "Shizuku reader is disconnected",
        "Shizuku 无可读 GPU 频率节点" to "GPU frequency is not accessible to Shizuku",
        "可读核心/策略峰值" to "Highest readable core or policy frequency",
        "当前频率节点缺失或访问受限" to "Frequency node unavailable or restricted",
        "GPU 频率接口缺失、休眠或无读取权限" to "GPU frequency unavailable, asleep or restricted",
        "系统未提供电量" to "Battery level unavailable",
        "充电状态未知" to "Unknown charging state",
        "未提供有效温度、单位不明或无传感器权限" to "Temperature unavailable, unit unknown or sensor restricted",
        "系统未提供有效电池电压" to "Battery voltage unavailable",
        "系统未提供瞬时电池电流" to "Instantaneous battery current unavailable",
        "已满或暂停充电，无法确认电池功率方向" to "Battery full or charging paused. Power direction unknown.",
        "电池供电时的整机功耗估算" to "Estimated device power on battery",
        "电池端净功率，正值充电，负值放电" to "Net battery power (+ charging, − discharging)",
        "Android 系统时间" to "Android system time",
        "读取超时，数据已过期" to "Read timed out. Data expired.",
        "悬浮窗权限失效" to "Overlay permission revoked",
        "Root 读取超时" to "Root read timed out",
        "Root 会话已结束，请切换模式重试" to "Root session ended. Switch modes to retry.",
        "Root 未授权" to "Root access denied",
        "监控已停止" to "Monitoring stopped",
        "输出过长" to "Output too long",
        "Root 未获授权或 su 不兼容" to "Root access denied or incompatible su",
        "Root 连接已断开" to "Root session disconnected",
        "Root 下未找到可读的 GPU 频率" to "GPU frequency unavailable with root",
        "Root 不可用" to "Root unavailable",
        "等待下一次 CPU 计数" to "Waiting for the next CPU sample",
        "使用率计数不可用或权限受限" to "Usage counters unavailable or restricted",
        "使用率" to "Usage",
        "电池" to "Battery",
        "机身" to "Skin",
    )

fun Context.diagnostic(value: String): String {
    if (value.isEmpty() || resources.configuration.locales[0].language == "zh") return value
    diagnostics[value]?.let {
        return it
    }
    if (value.none { it in '一'..'龥' }) return value
    var result = value
    for ((raw, translated) in diagnostics) result = result.replace(raw, translated)
    return result
}
