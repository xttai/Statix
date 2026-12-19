package game.overlay

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

// Entire privileged program. No user content is interpolated into the shell program.
// The only variable argument to dumpsys is a quoted layer name from SurfaceFlinger.
internal val readOnlyProgram =
    """
if [ "$(/system/bin/id -u)" != 0 ]; then exit 1; fi
printf 'READY\n'
while IFS= read -r op; do
 case "§op" in
  cpuUsage) /system/bin/head -n 1 /proc/stat;;
  gpuUsage) /system/bin/cat /sys/class/kgsl/kgsl-3d0/gpubusy;;
  gpu)
   for f in /sys/class/kgsl/kgsl-3d0/gpuclk /sys/class/kgsl/kgsl-3d0/devfreq/cur_freq /sys/class/devfreq/*mali*/cur_freq /sys/class/devfreq/*gpu*/cur_freq /sys/class/misc/mali0/device/devfreq/*/cur_freq; do
    case "§f" in *bus*|*bw*|*mem*) continue;; esac
    if [ -r "§f" ] && IFS= read -r hz < "§f"; then
     case "§hz" in ''|*[!0-9]*|0) continue;; esac
     printf '%s %s\n' "§hz" "§f"
     break
    fi
   done;;
  focus) /system/bin/dumpsys -t 1 window displays | /system/bin/grep 'mCurrentFocus=';;
  windows) /system/bin/dumpsys -t 1 window windows | /system/bin/grep 'mCurrentFocus=';;
  list) /system/bin/dumpsys -t 1 SurfaceFlinger --list | /system/bin/grep -E '/| parentId=';;
  frames)
   IFS= read -r layer || exit
   /system/bin/dumpsys -t 1 SurfaceFlinger --latency "§layer";;
  *) exit 1;;
 esac
 printf '\nEND\n'
done
"""
        .trimIndent()
        .replace('§', '$')

class ReadOnlyRoot : ReadBackend {
    override val name = "Root"
    @Volatile private var process: Process? = null
    @Volatile private var closed = false
    private var attempted = false
    private val gpuPattern = Regex("[0-9]+ /sys/.*")
    private val lines = LinkedBlockingQueue<String>(8192)

    private fun next(ms: Long = 1800): String =
        lines.poll(ms, TimeUnit.MILLISECONDS) ?: error("Root 读取超时")

    private fun start(): Process {
        check(!closed) { "Root 会话已结束，请切换模式重试" }
        process?.let {
            return it
        }
        check(!attempted) { "Root 未授权" }
        attempted = true
        val proc = ProcessBuilder("su", "-c", readOnlyProgram).redirectErrorStream(true).start()
        process = proc
        if (closed) {
            proc.destroy()
            error("监控已停止")
        }
        Thread(
                {
                    try {
                        proc.inputStream.bufferedReader().useLines { seq ->
                            seq.forEach { if (!lines.offer(it)) error("输出过长") }
                        }
                    } catch (_: Exception) {} finally {
                        lines.offer("EOF")
                    }
                },
                "Root monitor output",
            )
            .start()
        check(next(30000) == "READY") { "Root 未获授权或 su 不兼容" }
        return proc
    }

    private fun read(op: String): List<String> {
        val out = start().outputStream
        out.write((op + "\n").toByteArray())
        out.flush()
        val rows = mutableListOf<String>()
        while (true) {
            val row = next()
            when (row) {
                "END" -> return rows
                "EOF" -> error("Root 连接已断开")
                "" -> Unit
                else -> rows.add(row)
            }
        }
    }

    @Synchronized
    override fun request(req: String): String =
        try {
            if (req == "cpuUsage" || req == "gpuUsage") read(req).firstOrNull() ?: ""
            else if (req == "gpu")
                read("gpu").firstOrNull { it.matches(gpuPattern) } ?: "Root 下未找到可读的 GPU 频率"
            else
                FrameReader.frames(req) { service, option, layer ->
                    when {
                        service == "window" ->
                            read(if (option == "displays") "focus" else "windows")
                        option == "--list" -> read("list")
                        else -> {
                            require(
                                !layer.contains('\n') &&
                                    !layer.contains('\r') &&
                                    (layer.contains("/") ||
                                        Regex("""[A-Za-z0-9_][A-Za-z0-9_. -]*#\d+""")
                                            .matches(layer)) &&
                                    !layer.startsWith("-")
                            )
                            read("frames\n" + layer)
                        }
                    }
                }
        } catch (e: Exception) {
            close()
            e.message ?: "Root 不可用"
        }

    override fun close() {
        closed = true
        lines.offer("EOF")
        val proc = process ?: return
        process = null
        proc.destroy()
        runCatching { proc.outputStream.close() }
        runCatching { proc.inputStream.close() }
    }
}
