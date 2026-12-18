package game.overlay

import android.app.Activity
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

fun Activity.addMonitorTile(lock: Boolean = false) {
    val title = if (lock) "锁定悬浮窗" else "Statix"
    val target = if (lock) LockTile::class.java else MonitorTile::class.java
    fun hint(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    val manual = "下拉快捷设置，点击编辑，将 $title 拖到常用区域"
    if (Build.VERSION.SDK_INT < 33) {
        hint(manual)
        return
    }
    try {
        getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(this, target),
            title,
            Icon.createWithResource(
                this,
                if (lock) R.drawable.ic_tile_lock else R.drawable.ic_status,
            ),
            mainExecutor,
        ) { result ->
            hint(
                when (result) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "已添加 $title 磁贴"
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                        "磁贴已添加，下拉快捷设置即可使用"
                    else -> manual
                }
            )
        }
    } catch (_: RuntimeException) {
        hint(manual)
    }
}

class MonitorTile : TileService() {
    private var watching: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        watching?.cancel()
        watching =
            CoroutineScope(Dispatchers.Main.immediate).launch {
                Hub.running.collect { running ->
                    val tile = qsTile ?: return@collect
                    tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                    val message =
                        when {
                            running -> "监控中"
                            !Settings.canDrawOverlays(this@MonitorTile) -> "需要悬浮窗权限"
                            else -> "已停止"
                        }
                    tile.label = "Statix"
                    tile.contentDescription = "Statix · $message"
                    if (Build.VERSION.SDK_INT >= 29) tile.subtitle = message
                    tile.updateTile()
                }
            }
    }

    override fun onStopListening() {
        watching?.cancel()
        watching = null
        super.onStopListening()
    }

    override fun onDestroy() {
        watching?.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        val service = Intent(this, Overlay::class.java)
        if (Hub.running.value) {
            stopService(service)
            return
        }
        if (isLocked) {
            unlockAndRun { if (!Hub.running.value) startMonitor() }
        } else startMonitor()
    }

    // PendingIntent overload exists only on API 34+. Older releases require Intent.
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    private fun startMonitor() {
        if (Settings.canDrawOverlays(this)) {
            try {
                startForegroundService(Intent(this, Overlay::class.java))
                return
            } catch (_: IllegalStateException) {}
        }
        val intent =
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Build.VERSION.SDK_INT >= 34)
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 2, intent, PendingIntent.FLAG_IMMUTABLE)
            )
        else @Suppress("DEPRECATION") startActivityAndCollapse(intent)
    }
}

class LockTile : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        watching?.cancel()
        watching =
            scope.launch {
                store.data
                    .map { it.str("lock") == "1" }
                    .distinctUntilChanged()
                    .collect { locked ->
                        val tile = qsTile ?: return@collect
                        tile.state = if (locked) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                        val state = if (locked) "已锁定" else "已解锁"
                        tile.label = "锁定悬浮窗"
                        tile.contentDescription = "Statix · 悬浮窗$state"
                        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = state
                        tile.updateTile()
                    }
            }
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) unlockAndRun { toggleLock() } else toggleLock()
    }

    private fun toggleLock() {
        scope.launch {
            store.edit {
                it[stringPreferencesKey("lock")] = if (it.str("lock") == "1") "0" else "1"
            }
        }
    }

    override fun onStopListening() {
        watching?.cancel()
        watching = null
        super.onStopListening()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
