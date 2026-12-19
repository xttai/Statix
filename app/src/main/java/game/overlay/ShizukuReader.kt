package game.overlay

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.Process
import androidx.annotation.Keep
import java.io.Closeable
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess
import rikka.shizuku.Shizuku

interface ReadBackend : Closeable {
    val name: String

    fun request(req: String): String
}

private const val SHELL_UID = 2000

enum class ShizukuAccess(val text: Int, val reason: String) {
    OFF(R.string.shizuku_off, "Shizuku 未连接"),
    WRONG_UID(R.string.shizuku_wrong, "Shizuku 需要通过非 Root 方式启动"),
    ASK(R.string.shizuku_denied, "Shizuku 未授权"),
    READY(R.string.shizuku_ok, ""),
}

fun shizukuAccess(): ShizukuAccess =
    try {
        when {
            !Shizuku.pingBinder() -> ShizukuAccess.OFF
            Shizuku.getUid() != SHELL_UID -> ShizukuAccess.WRONG_UID
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> ShizukuAccess.ASK
            else -> ShizukuAccess.READY
        }
    } catch (_: Exception) {
        ShizukuAccess.OFF
    }

// This class is instantiated only in a Shizuku user-service process. No IPC method accepts
// an executable, path, target package, layer name or arbitrary command from the client.
@Keep
class StatixUserService : IStatixReader.Stub() {
    private fun requireShell() = check(Process.myUid() == SHELL_UID)

    private val gpuNodes by lazy { GpuPaths.discover().filter { it.canRead() } }

    @Synchronized
    override fun frames(): String {
        requireShell()
        return FrameReader.frames("auto") { service, option, layer ->
                val args =
                    when {
                        service == "window" && option in listOf("displays", "windows") ->
                            listOf("window", option)
                        service == "SurfaceFlinger" && option == "--list" ->
                            listOf("SurfaceFlinger", "--list")
                        service == "SurfaceFlinger" && option == "--latency" && validLayer(layer) ->
                            listOf("SurfaceFlinger", "--latency", layer)
                        else -> return@frames emptyList()
                    }
                val proc =
                    ProcessBuilder(listOf("/system/bin/dumpsys", "-t", "1") + args)
                        .redirectErrorStream(true)
                        .start()
                try {
                    proc.inputStream.bufferedReader().useLines { lines ->
                        lines
                            .filter { row ->
                                when {
                                    service == "window" -> row.contains("mCurrentFocus=")
                                    option == "--list" -> '/' in row || " parentId=" in row
                                    else -> true
                                }
                            }
                            .take(8192)
                            .toList()
                    }
                } finally {
                    proc.destroy()
                }
            }
            .take(4096)
    }

    override fun gpuFrequency(): String {
        requireShell()
        return GpuPaths.current(gpuNodes) ?: "Shizuku 无可读 GPU 频率节点"
    }

    override fun gpuUsage(): String {
        requireShell()
        return firstLine("/sys/class/kgsl/kgsl-3d0/gpubusy")
    }

    override fun cpuUsage(): String {
        requireShell()
        return firstLine("/proc/stat")
    }

    private fun firstLine(path: String) =
        runCatching { File(path).bufferedReader().use { it.readLine().orEmpty().take(512) } }
            .getOrDefault("")

    override fun destroy() {
        requireShell()
        exitProcess(0)
    }
}

internal fun validLayer(name: String) =
    name.isNotBlank() &&
        name.length <= 1024 &&
        !name.startsWith("-") &&
        name.none { it.isISOControl() }

class ShizukuReader(context: Context) : ReadBackend {
    override val name = "Shizuku"
    private val args =
        Shizuku.UserServiceArgs(ComponentName(context, StatixUserService::class.java))
            .daemon(false)
            .processNameSuffix("statix_reader")
            .tag("statix-read")
            .version(BuildConfig.VERSION_CODE)
    @Volatile private var remote: IStatixReader? = null
    @Volatile private var closed = false
    private var bound = false
    private var lastBind = -1L
    private var connected = CountDownLatch(1)
    private val connection =
        object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                if (!closed) remote = IStatixReader.Stub.asInterface(service)
                connected.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName) {
                remote = null
                connected.countDown()
            }
        }

    @Synchronized
    override fun request(req: String): String {
        if (closed) return "Shizuku 未连接"
        val access = shizukuAccess()
        if (access != ShizukuAccess.READY) return access.reason
        return try {
            val now = android.os.SystemClock.elapsedRealtime()
            if (
                remote?.asBinder()?.isBinderAlive != true &&
                    (lastBind < 0 || now - lastBind >= 5000)
            ) {
                lastBind = now
                connected = CountDownLatch(1)
                Shizuku.bindUserService(args, connection)
                bound = true
                connected.await(900, TimeUnit.MILLISECONDS)
            }
            val reader = remote ?: return "Shizuku 采集服务未连接"
            when (req) {
                "auto" -> reader.frames()
                "gpu" -> reader.gpuFrequency()
                "gpuUsage" -> reader.gpuUsage()
                "cpuUsage" -> reader.cpuUsage()
                else -> error("Unsupported metric")
            }
        } catch (_: Exception) {
            remote = null
            "Shizuku 采集服务未连接"
        }
    }

    @Synchronized
    override fun close() {
        closed = true
        if (bound) runCatching { Shizuku.unbindUserService(args, connection, true) }
        remote = null
    }
}
