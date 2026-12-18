package game.overlay

import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.view.WindowInsets
import android.view.WindowManager
import androidx.datastore.preferences.core.Preferences
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow

internal val moduleWidths = floatArrayOf(5.55f, 5.35f, 4.2f, 4.9f, 4.55f, 5.25f, 6.1f)

internal data class StripLayout(
    val visible: List<Int>,
    val scale: Float,
    val width: Int,
    val height: Int,
)

// Settings and the window must agree on how much room is left after scaling the strip.
internal fun Preferences.stripLayout(width: Int, height: Int, density: Float): StripLayout {
    val visible = order().filter { str("hide$it") != "1" }
    val total = visible.sumOf { moduleWidths[it].toDouble() }.toFloat()
    val scale =
        minOf(
            12f * density * overlaySize() / 100f,
            (width - 4).coerceAtLeast(1) / total,
            height / 3.5f,
        )
    return StripLayout(visible, scale, ceil(total * scale).toInt(), ceil(3.5f * scale).toInt())
}

internal data class DockFrame(
    val width: Int,
    val height: Int,
    val statusHeight: Int,
    val cutouts: List<Rect> = emptyList(),
) {
    fun strip(p: Preferences, density: Float, availableWidth: Int = width) =
        p.stripLayout(availableWidth, (statusHeight - 4).coerceAtLeast(1), density)

    fun bounds(strip: StripLayout) =
        DockBounds(
            (width - strip.width).coerceAtLeast(0),
            (height - strip.height).coerceAtLeast(0),
            (statusHeight - strip.height).coerceAtLeast(0) / 2,
        )
}

internal fun Context.dockFrame(): DockFrame {
    val m = resources.displayMetrics
    val fallback = (24 * m.density).roundToInt()
    if (Build.VERSION.SDK_INT < 30) return DockFrame(m.widthPixels, m.heightPixels, fallback)
    val metrics = getSystemService(WindowManager::class.java).currentWindowMetrics
    val insets = metrics.windowInsets
    val top = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
    return DockFrame(
        metrics.bounds.width(),
        metrics.bounds.height(),
        top.takeIf { it > 0 } ?: fallback,
        insets.displayCutout?.boundingRects.orEmpty(),
    )
}

internal fun Preferences.customDock() = str("dock") == "1" && str("dockAlign") == "custom"

internal fun Preferences.passTouches() = str("lock") == "1" || (str("dock") == "1" && !customDock())

internal data class DockBounds(val maxX: Int, val maxY: Int, val initialY: Int) {
    fun center(axis: String) = DockPoint(axis, maxX / 2, initialY.coerceIn(0, maxY))

    fun position(p: Preferences, axis: String) =
        DockPoint(
            axis,
            p.num("dockX" + axis, maxX / 2).coerceIn(0, maxX),
            p.num("dockY" + axis, initialY).coerceIn(0, maxY),
        )
}

internal data class DockPoint(val axis: String, val x: Int, val y: Int) {
    fun settings() = arrayOf("dockX" + axis to x.toString(), "dockY" + axis to y.toString())
}

// No replay: moving a slider never starts monitoring or overrides a later service restart.
internal val dockPreview =
    MutableSharedFlow<DockPoint>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
