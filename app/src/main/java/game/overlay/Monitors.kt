package game.overlay

import android.content.*
import android.os.*
import android.text.format.DateFormat
import java.io.File
import java.util.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class MonitorData(
    val value: String,
    val unit: String,
    val available: Boolean,
    val timestamp: Long,
    val source: String,
    val error: String?,
    val label: String,
    val tick: Long = SystemClock.elapsedRealtime(),
) {
    val display
        get() = if (available) value + unit else "N/A"
}

fun sample(
    label: String,
    source: String,
    value: String? = null,
    unit: String = "",
    error: String? = null,
) =
    MonitorData(
        value.orEmpty(),
        unit,
        value != null,
        System.currentTimeMillis(),
        source,
        error,
        label,
    )

fun fmt(pattern: String, n: Double) = String.format(Locale.US, pattern, n)

fun displayChanged(old: Map<Int, MonitorData>, new: Map<Int, MonitorData>): Boolean {
    if (old.size != new.size) return true
    return new.any { (id, d) ->
        val prev = old[id]
        prev == null ||
            prev.available != d.available ||
            prev.value != d.value ||
            prev.label != d.label ||
            prev.unit != d.unit
    }
}

private val numberBuffer = ThreadLocal.withInitial { ByteArray(64) }

fun File.number(): Long? {
    val buf = numberBuffer.get() ?: return null
    return try {
        val n = inputStream().use { it.read(buf) }
        if (n <= 0 || n == buf.size) null
        else String(buf, 0, n, Charsets.US_ASCII).trim().toLongOrNull()
    } catch (_: java.io.IOException) {
        null
    } catch (_: SecurityException) {
        null
    }
}

interface Monitor {
    fun read(): MonitorData
}

class CpuMonitor : Monitor {
    private val root = File("/sys/devices/system/cpu")
    private val cores =
        root
            .listFiles()
            ?.filter { it.name.matches(Regex("cpu[0-9]+")) }
            ?.sortedBy { it.name.drop(3).toInt() }
            .orEmpty()
    private val policies =
        File(root, "cpufreq").listFiles()?.filter { it.name.startsWith("policy") }.orEmpty()

    private class Node(dir: File, root: File) {
        val online = File(dir, "online").takeIf { it.canRead() }
        val files =
            listOf("cpuinfo_cur_freq", "scaling_cur_freq").map {
                File(dir, if (dir.name.startsWith("cpu")) "cpufreq/" + it else it)
            }
        val paths = files.map { it.relativeTo(root).path }
        var preferred = 0
    }

    private val groups = listOf(cores, policies).map { dirs -> dirs.map { Node(it, root) } }

    override fun read(): MonitorData {
        val report = StringBuilder()
        var peak = 0L
        for (group in groups) {
            if (peak > 0) break
            for (node in group) {
                if (node.online?.number() == 0L) continue
                for (offset in 0..1) {
                    val index = (node.preferred + offset) % 2
                    val n = node.files[index].number() ?: continue
                    if (n <= 0) continue
                    node.preferred = index
                    peak = maxOf(peak, n)
                    report
                        .append("\n")
                        .append(node.paths[index])
                        .append(" = ")
                        .append(n)
                        .append(" kHz")
                    break
                }
            }
        }
        return if (peak > 0)
            sample("CPU", "$root · 可读核心/策略峰值$report", fmt("%.2f", peak / 1e6), "GHz")
        else sample("CPU", root.path, error = "当前频率节点缺失或访问受限")
    }
}

object GpuPaths {
    fun discover(): List<File> {
        val nodes =
            mutableListOf(
                    "/sys/class/kgsl/kgsl-3d0/gpuclk",
                    "/sys/class/kgsl/kgsl-3d0/devfreq/cur_freq",
                    "/sys/class/devfreq/gpufreq/cur_freq",
                    "/sys/class/devfreq/gpu/cur_freq",
                    "/sys/class/devfreq/5000000.qcom,kgsl-3d0/cur_freq",
                    "/sys/class/devfreq/3d00000.gpu/cur_freq",
                    "/sys/class/devfreq/13000000.mali/cur_freq",
                    "/sys/class/devfreq/13000000.gpu/cur_freq",
                    "/sys/class/misc/mali0/device/devfreq/gpu/cur_freq",
                )
                .map(::File)
                .toMutableList()
        for (dir in listOf("/sys/class/devfreq", "/sys/class/misc/mali0/device/devfreq")) {
            File(dir)
                .listFiles()
                ?.filter {
                    Regex("gpu|mali|kgsl-3d", RegexOption.IGNORE_CASE).containsMatchIn(it.name) &&
                        !Regex("bus|bw|mem|gpubw", RegexOption.IGNORE_CASE).containsMatchIn(it.name)
                }
                ?.forEach { nodes.add(File(it, "cur_freq")) }
        }
        return nodes.distinct()
    }

    fun current(nodes: List<File>) =
        nodes.firstNotNullOfOrNull { f -> f.number()?.takeIf { it > 0 }?.let { "$it ${f.path}" } }
}

class GpuMonitor(private val backend: ReadBackend?) : Monitor {
    private val candidates = GpuPaths.discover()
    private val nodes = candidates.filter { it.canRead() }

    override fun read(): MonitorData {
        val local = GpuPaths.current(nodes)
        val raw = local ?: backend?.request("gpu") ?: ""
        val hz = raw.substringBefore(' ').toLongOrNull()
        return if (hz != null && hz > 0)
            sample(
                "GPU",
                (if (local != null) "" else "${backend?.name} · ") + raw.substringAfter(' '),
                fmt("%.0f", hz / 1e6),
                "MHz",
            )
        else
            sample(
                "GPU",
                (if (backend != null) "${backend.name} · " else "") + candidates.joinToString("\n"),
                error = raw.ifBlank { "GPU 频率接口缺失、休眠或无读取权限" },
            )
    }
}

fun Context.battery(): Intent? = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

class BatteryMonitor(val c: Context) : Monitor {
    override fun read(): MonitorData {
        val i = c.battery()
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val max = i?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val pct =
            if (max > 0 && level in 0..max) level * 100 / max
            else
                c.getSystemService(BatteryManager::class.java)
                    .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val state =
            when (i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
                BatteryManager.BATTERY_STATUS_CHARGING -> "充电"
                BatteryManager.BATTERY_STATUS_FULL -> "已满"
                BatteryManager.BATTERY_STATUS_DISCHARGING -> "放电"
                BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "未充电"
                else -> "电池"
            }
        return sample(
            state,
            "BatteryManager / ACTION_BATTERY_CHANGED",
            pct.takeIf { it in 0..100 }?.toString(),
            "%",
            if (pct !in 0..100) "系统未提供电量" else if (state == "电池") "充电状态未知" else null,
        )
    }
}

fun Context.sensorOptions(): Map<String, String> {
    val options = linkedMapOf("battery" to "电池", "cpu" to "CPU", "gpu" to "GPU", "skin" to "机身")
    File("/sys/class/thermal")
        .listFiles()
        ?.filter { it.name.startsWith("thermal_zone") }
        ?.forEach { f ->
            runCatching { File(f, "type").readText().trim() }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?.let { options[f.path] = it }
        }
    return options
}

class ThermalMonitor(val c: Context, val key: String) : Monitor {
    private val name = c.sensorOptions()[key] ?: key.substringAfterLast('/')

    override fun read(): MonitorData {
        var source = "HardwarePropertiesManager · $key"
        val label = "温度"
        val degrees =
            when (key) {
                "battery" -> {
                    source = "ACTION_BATTERY_CHANGED / EXTRA_TEMPERATURE"
                    c.battery()
                        ?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                        ?.takeUnless { it == Int.MIN_VALUE }
                        ?.div(10.0)
                }
                "cpu",
                "gpu",
                "skin" -> {
                    val type =
                        when (key) {
                            "cpu" -> HardwarePropertiesManager.DEVICE_TEMPERATURE_CPU
                            "gpu" -> HardwarePropertiesManager.DEVICE_TEMPERATURE_GPU
                            else -> HardwarePropertiesManager.DEVICE_TEMPERATURE_SKIN
                        }
                    runCatching {
                            c.getSystemService(HardwarePropertiesManager::class.java)
                                .getDeviceTemperatures(
                                    type,
                                    HardwarePropertiesManager.TEMPERATURE_CURRENT,
                                )
                                .filter {
                                    it != HardwarePropertiesManager.UNDEFINED_TEMPERATURE &&
                                        it.isFinite()
                                }
                                .maxOrNull()
                                ?.toDouble()
                        }
                        .getOrNull()
                }
                else -> {
                    source = "$key/temp · $name"
                    if (
                        key.matches(Regex("/sys/class/thermal/thermal_zone[0-9]+")) &&
                            File(key, "type").readText().trim() == name
                    )
                        File(source.substringBefore(" ·")).number()?.let {
                            if (kotlin.math.abs(it) >= 1000) it / 1000.0 else null
                        }
                    else null
                }
            }
        source = "$name · $source"
        return if (degrees != null && degrees in -50.0..200.0)
            sample(label, source, fmt("%.1f", degrees), "°C")
        else sample(label, source, error = "未提供有效温度、单位不明或无传感器权限")
    }
}

fun batteryWatts(microamps: Int, millivolts: Int): String? {
    if (microamps == Int.MIN_VALUE || millivolts <= 0) return null
    val watts = kotlin.math.abs(microamps.toDouble()) * millivolts / 1e9
    return if (watts > 0 && watts < 0.005) "<0.01" else fmt("%.2f", watts)
}

fun signedPower(value: String, status: Int, plugged: Int): String? {
    if (value == "0.00") return value
    val sign =
        when {
            plugged == 0 || status == BatteryManager.BATTERY_STATUS_DISCHARGING -> "-"
            status == BatteryManager.BATTERY_STATUS_CHARGING -> "+"
            else -> return null
        }
    return sign + value
}

class PowerMonitor(private val c: Context) : Monitor {
    private val manager = c.getSystemService(BatteryManager::class.java)

    override fun read(): MonitorData {
        val state = c.battery()
        val mv = state?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1
        val plugged = state?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) ?: -1
        val current = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val value = batteryWatts(current, mv)
        val status = state?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val label = if (plugged == 0) "功耗" else "净功率"
        val source =
            "BatteryManager.BATTERY_PROPERTY_CURRENT_NOW × ACTION_BATTERY_CHANGED.EXTRA_VOLTAGE"
        if (value == null)
            return sample(label, source, error = if (mv <= 0) "系统未提供有效电池电压" else "系统未提供瞬时电池电流")
        val signed =
            signedPower(value, status, plugged)
                ?: return sample(label, source, error = "已满或暂停充电，无法确认电池功率方向")
        val desc = if (plugged == 0) "电池供电时的整机功耗估算" else "电池端净功率，正值充电，负值放电"
        return sample(label, "$desc\n$source · |$current µA| × $mv mV", signed, "W")
    }
}

class ClockMonitor(val c: Context) : Monitor {
    override fun read() = sample("时间", "Android 系统时间", DateFormat.getTimeFormat(c).format(Date()))
}

object Hub {
    private val readers = Dispatchers.IO.limitedParallelism(3)
    val data = MutableStateFlow<Map<Int, MonitorData>>(emptyMap())
    val running = MutableStateFlow(false)
    val failure = MutableStateFlow("")

    fun clear() {
        running.value = false
        data.value = emptyMap()
    }

    fun start(c: Context, scope: CoroutineScope) {
        failure.value = ""
        running.value = true
        scope.launch {
            val interactive =
                MutableStateFlow(c.getSystemService(PowerManager::class.java).isInteractive)
            val screen =
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        interactive.value = intent.action == Intent.ACTION_SCREEN_ON
                    }
                }
            c.registerReceiver(
                screen,
                IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) },
            )
            try {
                c.store.data
                    .map { p ->
                        listOf(
                            p.str("rate", "500"),
                            p.str("sensor", "battery"),
                            p.str("mode", "0"),
                            p.str("cpuMetric", "freq"),
                            p.str("gpuMetric", "freq"),
                        ) + items.indices.map { p.str("hide$it") }
                    }
                    .distinctUntilChanged()
                    .combine(interactive) { cfg, awake -> if (awake) cfg else null }
                    .collectLatest { cfg ->
                        if (cfg == null) {
                            data.value = emptyMap()
                            return@collectLatest
                        }
                        data.value = emptyMap()
                        coroutineScope {
                            val backend =
                                when (cfg[2]) {
                                    "root" -> ReadOnlyRoot()
                                    "shizuku" -> ShizukuReader(c)
                                    else -> null
                                }
                            if (backend != null)
                                launch {
                                    try {
                                        awaitCancellation()
                                    } finally {
                                        withContext(NonCancellable + Dispatchers.IO) {
                                            backend.close()
                                        }
                                    }
                                }
                            for (i in items.indices) {
                                if (cfg[5 + i] == "1") continue
                                val rate = cfg[0].toLong()
                                val period =
                                    when (i) {
                                        1 -> if (backend != null) maxOf(500L, rate) else rate
                                        2 -> maxOf(1000L, rate)
                                        3 -> maxOf(2000L, rate)
                                        4 -> 60000L
                                        5 -> 1000L
                                        6 -> maxOf(rate, 1000L)
                                        else -> rate
                                    }
                                val ttl = maxOf(1500L, period * 3)
                                launch(readers) {
                                    val monitor =
                                        when (i) {
                                            0 ->
                                                if (cfg[3] == "usage") UsageMonitor(true, backend)
                                                else CpuMonitor()
                                            1 ->
                                                if (cfg[4] == "usage") UsageMonitor(false, backend)
                                                else GpuMonitor(backend)
                                            2 -> FpsMonitor(backend)
                                            3 -> ThermalMonitor(c, cfg[1])
                                            4 -> BatteryMonitor(c)
                                            6 -> PowerMonitor(c)
                                            else -> ClockMonitor(c)
                                        }
                                    val signals =
                                        kotlinx.coroutines.channels.Channel<Unit>(
                                            kotlinx.coroutines.channels.Channel.CONFLATED
                                        )
                                    val receiver =
                                        object : BroadcastReceiver() {
                                            override fun onReceive(
                                                context: Context,
                                                intent: Intent,
                                            ) {
                                                signals.trySend(Unit)
                                            }
                                        }
                                    if (i == 4)
                                        c.registerReceiver(
                                            receiver,
                                            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                                        )
                                    try {
                                        while (isActive) {
                                            val start = SystemClock.elapsedRealtime()
                                            val d =
                                                try {
                                                    monitor.read()
                                                } catch (e: Exception) {
                                                    sample(
                                                        items[i],
                                                        monitor.javaClass.simpleName,
                                                        error = e.message ?: e.javaClass.simpleName,
                                                    )
                                                }
                                            withContext(Dispatchers.Main.immediate) {
                                                ensureActive()
                                                if (SystemClock.elapsedRealtime() - start < ttl)
                                                    data.update { it + (i to d) }
                                            }
                                            if (i == 4)
                                                withTimeoutOrNull(period) { signals.receive() }
                                            else if (i == 2 && backend == null) awaitCancellation()
                                            else if (i == 1 && !d.available)
                                                delay(maxOf(5000L, period))
                                            else delay(period)
                                        }
                                    } finally {
                                        if (i == 4) c.unregisterReceiver(receiver)
                                    }
                                }
                                launch {
                                    while (isActive) {
                                        delay(period.coerceIn(500L, 2000L))
                                        val d = data.value[i] ?: continue
                                        if (
                                            d.available &&
                                                SystemClock.elapsedRealtime() - d.tick >= ttl
                                        )
                                            data.update {
                                                it +
                                                    (i to
                                                        sample(
                                                            d.label,
                                                            d.source,
                                                            error = "读取超时，数据已过期",
                                                        ))
                                            }
                                    }
                                }
                            }
                        }
                    }
            } finally {
                c.unregisterReceiver(screen)
            }
        }
    }
}
