package game.overlay

import android.os.SystemClock
import java.io.File

private val fields = Regex("\\s+")

data class CpuTicks(val active: Long, val total: Long)

fun cpuTicks(line: String): CpuTicks? {
    val parts = line.trim().split(fields)
    if (parts.size < 5 || parts[0] != "cpu") return null
    // guest and guest_nice are already present in user and nice.
    val ticks =
        parts.drop(1).take(8).map { it.toLongOrNull()?.takeIf { v -> v >= 0 } ?: return null }
    val sum = ticks.sum()
    return CpuTicks(sum - ticks[3] - ticks.getOrElse(4) { 0L }, sum)
}

fun percent(busy: Long, total: Long): Double? =
    if (total > 0 && busy in 0..total) 100.0 * busy / total else null

fun gpuUsage(line: String): Double? {
    val pair = line.trim().split(fields)
    if (pair.size != 2) return null
    return percent(pair[0].toLongOrNull() ?: return null, pair[1].toLongOrNull() ?: return null)
}

class UsageMonitor(private val cpu: Boolean, private val backend: ReadBackend?) : Monitor {
    private val node = File(if (cpu) "/proc/stat" else "/sys/class/kgsl/kgsl-3d0/gpubusy")
    private val local = node.canRead()
    private var last: CpuTicks? = null
    private var stamp = 0L

    override fun read(): MonitorData {
        val label = if (cpu) "CPU" else "GPU"
        val direct =
            if (local) runCatching { node.bufferedReader().use { it.readLine() } }.getOrNull()
            else null
        val line = direct ?: backend?.request(if (cpu) "cpuUsage" else "gpuUsage").orEmpty()
        val source =
            (if (direct == null && backend != null) "${backend.name} · " else "") +
                node.path +
                " · 使用率"
        if (line.startsWith("Shizuku ")) return sample(label, source, error = line)
        val now = SystemClock.elapsedRealtime()
        val usage =
            if (cpu) {
                val current = cpuTicks(line)
                val prev = last
                last = current
                val age = now - stamp
                stamp = now
                if (current == null) null
                else if (prev == null || age > 4000L)
                    return sample(label, source, error = "等待下一次 CPU 计数")
                else percent(current.active - prev.active, current.total - prev.total)
            } else gpuUsage(line)
        return if (usage != null) sample(label, source, fmt("%.0f", usage), "%")
        else sample(label, source, error = "使用率计数不可用或权限受限")
    }
}
