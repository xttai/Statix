package game.overlay

import android.os.Build

private val spaces = Regex("""\s+""")

data class FrameSample(val rate: Double? = null, val reason: String = "")

fun analyzeFrames(lines: List<String>, now: Long, observed: Boolean = false): FrameSample {
    val stamps =
        lines
            .mapNotNull { line ->
                val fields = line.trim().split(spaces)
                if (fields.size != 3) null else fields[1].toLongOrNull()?.takeIf { it in 1..now }
            }
            .distinct()
            .sorted()
    if (stamps.isEmpty()) return FrameSample(reason = "系统未返回有效的上屏时间")
    val boundary = now - 1_000_000_000L
    val times = stamps.filter { it > boundary }
    if (times.isEmpty()) return FrameSample(0.0)
    val span = times.last() - times.first()
    val age = now - times.last()
    // With a complete observation window, count sparse frames directly. Older
    // timestamps establish coverage only and never contribute to the count.
    if (
        (observed || stamps.first() <= boundary) &&
            (age > 350_000_000L || times.size < 5 || span < 300_000_000L)
    )
        return FrameSample(times.size.toDouble())
    if (age > 350_000_000L) return FrameSample(reason = "画面暂停更新，采样窗口尚不完整")
    if (times.size < 2 || (span < 300_000_000L && times.size < 6))
        return FrameSample(reason = "正在等待足够的上屏帧")
    return FrameSample((times.size - 1) * 1e9 / span)
}

fun frameRate(lines: List<String>, now: Long) = analyzeFrames(lines, now).rate

fun fpsText(fps: Double) = fmt("%.0f", fps)

fun layers(lines: List<String>, pkg: String, modern: Boolean): List<String> {
    val found =
        lines
            .map {
                it.removePrefix("RequestedLayerState{")
                    .substringBefore(" parentId=")
                    .substringBefore(" z=")
                    .removeSuffix("}")
            }
            .filter {
                it.contains("SurfaceView") &&
                    !it.contains("Background") &&
                    Regex("(^|[^a-zA-Z0-9_.])" + Regex.escape(pkg) + "/").containsMatchIn(it)
            }
    if (modern) return found.filter { it.contains("(BLAST)") }.ifEmpty { found }
    return found
}

fun foregroundLayers(
    lines: List<String>,
    component: String,
    token: String,
    modern: Boolean,
): List<String> {
    val pkg = component.substringBefore('/')
    val short = component.replace("$pkg/$pkg.", "$pkg/.")
    val names = listOf(component, short).distinct()
    val surfaces =
        layers(lines, pkg, modern).filter { layer ->
            names.any {
                layer.contains(it + "]") ||
                    layer.contains(it + "#") ||
                    layer.contains(it + ")") ||
                    layer.endsWith(it)
            }
        }
    if (surfaces.isNotEmpty()) return surfaces
    val main = lines.filter { raw -> names.any { raw.contains("$token $it#") } }
    val id = main.singleOrNull()?.substringAfterLast('#')?.substringBefore(' ')
    val candidates =
        lines
            .filter { raw ->
                names.any {
                    raw.contains("VRI-$it#") ||
                        raw.contains("$it(BLAST)#") ||
                        raw.startsWith("$it#")
                } &&
                    (id == null ||
                        !raw.contains("parentId=") ||
                        raw.substringAfter("parentId=").substringBefore(" ").trimEnd('}') == id)
            }
            .ifEmpty { main }
    return candidates.map {
        it.removePrefix("RequestedLayerState{")
            .substringBefore(" parentId=")
            .substringBefore(" z=")
            .removeSuffix("}")
    }
}

private val parentPattern = Regex(""" parentId=(\d+)\b""")
private val childName = Regex("""[A-Za-z0-9_][A-Za-z0-9_. -]*#\d+""")

// Native renderers may attach a separately named buffer layer below the app SurfaceView.
fun renderChildren(lines: List<String>, parents: List<String>): List<String> {
    val ids = parents.mapNotNull { it.substringAfterLast('#', "").toLongOrNull() }.toSet()
    if (ids.isEmpty()) return emptyList()
    return lines
        .mapNotNull { row ->
            val match = parentPattern.find(row) ?: return@mapNotNull null
            if (match.groupValues[1].toLongOrNull() !in ids) return@mapNotNull null
            val name = row.substring(0, match.range.first).removePrefix("RequestedLayerState{")
            name.takeIf {
                childName.matches(it) && !it.startsWith("Background") && !it.contains("InputSink")
            }
        }
        .distinct()
}

class LayerHistory {
    private val last = mutableMapOf<String, Long>()

    fun sample(layer: String, rows: List<String>, now: Long): FrameSample {
        last.entries.removeAll { now - it.value > 5_000_000_000L }
        val nonempty = rows.filter { it.isNotBlank() }
        val headerOnly = nonempty.singleOrNull()?.trim()?.toLongOrNull()?.let { it > 0 } == true
        val previous = last[layer]
        val observed = previous != null && now - previous >= 1_000_000_000L
        val sample = analyzeFrames(rows, now, observed)
        if (
            sample.rate != null ||
                sample.reason.startsWith("正在等待") ||
                sample.reason.startsWith("画面暂停")
        ) {
            last[layer] = now
        } else if (headerOnly && observed) {
            last[layer] = now
            return FrameSample(0.0)
        } else if (!headerOnly) last.remove(layer)
        return sample
    }
}

fun selectPresentation(
    lines: List<String>,
    options: List<String>,
    component: String,
    read: (String) -> FrameSample,
): String {
    var candidates = options
    val idle = mutableListOf<String>()
    var reason = "未找到前台图层 · $component"
    val seen = mutableSetOf<String>()
    repeat(4) {
        if (candidates.isEmpty()) return idle.singleOrNull()?.let { "0|" + it } ?: reason
        if (candidates.size > 3 || seen.size + candidates.size > 6) return "候选图层过多 · $component"
        val fresh =
            candidates.mapNotNull { layer ->
                seen.add(layer)
                val sample = read(layer)
                reason = sample.reason + " · " + layer
                if (sample.rate == 0.0) {
                    idle.add(layer)
                    null
                } else sample.rate?.let { it to layer }
            }
        if (fresh.size > 1) return "多个活跃图层，无法确认 · $component"
        fresh.singleOrNull()?.let { (fps, layer) ->
            return fpsText(fps) + "|" + layer
        }
        candidates = renderChildren(lines, candidates).filterNot { it in seen }
    }
    return reason
}

object FrameReader {
    private val history = LayerHistory()

    fun frames(req: String, query: (String, String, String) -> List<String>): String {
        if (req != "auto") return "仅支持自动识别"
        val focus =
            query("window", "displays", "").firstOrNull { it.contains("mCurrentFocus=Window{") }
                ?: query("window", "windows", "").firstOrNull {
                    it.contains("mCurrentFocus=Window{")
                }
                ?: return "系统未公开前台窗口"
        val component =
            Regex("""\s([a-zA-Z0-9_.]+/[a-zA-Z0-9_.$]+)""").find(focus)?.groupValues?.get(1)
                ?: return "无法识别前台应用"
        val lines = query("SurfaceFlinger", "--list", "")
        val options =
            foregroundLayers(
                lines,
                component,
                focus.substringAfter("Window{").substringBefore(' '),
                Build.VERSION.SDK_INT >= 31,
            )
        return selectPresentation(lines, options, component) { layer ->
            val rows = query("SurfaceFlinger", "--latency", layer)
            history.sample(layer, rows, System.nanoTime())
        }
    }
}

class FpsMonitor(private val backend: ReadBackend?) : Monitor {
    override fun read(): MonitorData {
        val source =
            backend
                ?: return sample(
                    "FPS",
                    "SurfaceFlinger · android.permission.DUMP",
                    error = "普通应用无权读取前台图层，请授权 Shizuku 或 Root",
                )
        val src = source.name + " · SurfaceFlinger --latency / actualPresentTime"
        val raw = source.request("auto")
        return if (raw.contains('|') && raw.substringBefore('|').toDoubleOrNull() != null)
            sample(
                "FPS",
                src + "\n" + raw.substringAfter('|'),
                fpsText(raw.substringBefore('|').toDouble()),
                "FPS",
            )
        else sample("FPS", src, error = raw)
    }
}
