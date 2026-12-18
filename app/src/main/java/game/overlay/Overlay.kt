package game.overlay

import android.app.*
import android.content.*
import android.content.res.Configuration
import android.graphics.*
import android.os.*
import android.view.*
import android.view.WindowManager.LayoutParams as LP
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlin.math.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

fun initialSettings(previous: Preferences): Preferences {
    val next = previous.toMutablePreferences()
    if (previous.asMap().isEmpty()) for (i in 0..2) next[stringPreferencesKey("hide$i")] = "1"
    val old = next.remove(stringPreferencesKey("adb"))
    next[stringPreferencesKey("mode")] =
        if ((old ?: previous.str("mode")) == "root") "root" else "0"
    next.remove(stringPreferencesKey("font"))?.toIntOrNull()?.let {
        next[stringPreferencesKey("size")] =
            (it * 100f / 12f).roundToInt().coerceIn(60, 185).toString()
    }
    next[stringPreferencesKey("initialized")] = "3"
    return next.toPreferences()
}

val Context.store by
    preferencesDataStore(
        "settings",
        produceMigrations = {
            listOf(
                object : androidx.datastore.core.DataMigration<Preferences> {
                    override suspend fun shouldMigrate(currentData: Preferences) =
                        currentData.str("initialized") != "3"

                    override suspend fun migrate(currentData: Preferences) =
                        initialSettings(currentData)

                    override suspend fun cleanUp() {}
                }
            )
        },
    )
const val DEFAULT_OPACITY = 50

fun Preferences.overlayAccent() = if (str("overlayTint") == "theme") tone(true) else Color.WHITE

fun Preferences.overlaySize() = num("size", 100).coerceIn(60, 185)

// Append the brand swatch so existing saved color IDs remain stable.
const val BRAND_TONE = 6
const val GRAPHITE = 0x15171D
const val ORANGE = 0xFE8C01
val tones = listOf("海蓝", "紫罗兰", "玫瑰", "琥珀", "森林", "薄荷", "炭黑橙")
private val colors = listOf(0x3763DB, 0x7852CE, 0xBD3566, 0xAC5907, 0x167747, 0x00796C, 0xA34800)
private val highlights = listOf(0x8FB4FF, 0xC1A6FF, 0xFF94B6, 0xFFC071, 0x78DCA2, 0x79ECD3, ORANGE)

fun Preferences.toneId() = num("tone", BRAND_TONE).takeIf { it in tones.indices } ?: BRAND_TONE

fun toneColor(id: Int, dark: Boolean) = (if (dark) highlights else colors)[id] or (0xff shl 24)

fun Preferences.tone(dark: Boolean) = toneColor(toneId(), dark)

val items = listOf("CPU", "GPU", "FPS", "温度", "电池", "时间", "功耗")

fun Preferences.str(k: String, d: String = "") = get(stringPreferencesKey(k)) ?: d

fun Preferences.num(k: String, d: Int) = str(k).toIntOrNull() ?: d

fun moduleOrder(saved: String): List<Int> {
    val ids =
        saved
            .mapNotNull { it.digitToIntOrNull() }
            .filter { it in items.indices }
            .distinct()
            .toMutableList()
    if (6 !in ids) ids.add(ids.indexOf(4).let { if (it < 0) ids.size else it + 1 }, 6)
    return ids + items.indices.filterNot { it in ids }
}

fun Preferences.order() = moduleOrder(str("order", "0123465"))

suspend fun Context.save(vararg pairs: Pair<String, String>) {
    store.edit { p -> pairs.forEach { p[stringPreferencesKey(it.first)] = it.second } }
}

fun dockPosition(left: Int, right: Int, width: Int, center: Int, gap: Int, align: String): Int {
    val end = max(left, right - width)
    val middle = left + (end - left) / 2
    return when (align) {
        "left" -> left
        "right" -> end
        "auto" ->
            when {
                middle >= center + gap || middle + width <= center - gap -> middle
                end >= center + gap -> ((center + gap) + end) / 2
                left + width <= center - gap -> (left + center - gap - width) / 2
                else -> middle
            }
        else -> middle
    }
}

class Overlay : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private val bar by lazy { Strip(this) }
    private val lp =
        LP(
                LP.WRAP_CONTENT,
                LP.WRAP_CONTENT,
                LP.TYPE_APPLICATION_OVERLAY,
                LP.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT,
            )
            .apply { gravity = Gravity.TOP or Gravity.LEFT }
    private var prefs: Preferences = emptyPreferences()
    private var frame: DockFrame? = null
    private var dragging = false
    private val axis
        get() = resources.configuration.orientation.toString()

    override fun onBind(i: Intent?) = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == "stop") stopSelf()
        return START_NOT_STICKY
    }

    private lateinit var ui: Context

    private fun refreshLanguage() {
        val tag = languageTag(prefs.str("language"))
        if (::ui.isInitialized && ui.resources.configuration.locales[0].toLanguageTag() == tag)
            return
        ui = localized(prefs)
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(
                NotificationChannel(
                    "live",
                    ui.getString(R.string.channel),
                    NotificationManager.IMPORTANCE_LOW,
                )
            )
        startForeground(
            1,
            Notification.Builder(this, "live")
                .setSmallIcon(R.drawable.ic_status)
                .setContentTitle(ui.getString(R.string.active))
                .setOngoing(true)
                .setContentIntent(
                    PendingIntent.getActivity(
                        this,
                        0,
                        Intent(this, MainActivity::class.java),
                        PendingIntent.FLAG_IMMUTABLE,
                    )
                )
                .addAction(
                    Notification.Action.Builder(
                            null,
                            ui.getString(R.string.stop),
                            PendingIntent.getService(
                                this,
                                1,
                                Intent(this, Overlay::class.java).setAction("stop"),
                                PendingIntent.FLAG_IMMUTABLE,
                            ),
                        )
                        .build()
                )
                .build(),
        )
    }

    override fun onCreate() {
        super.onCreate()
        refreshLanguage()
        var dx = 0f
        var dy = 0f
        bar.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (prefs.passTouches()) return@setOnTouchListener false
                    dragging = true
                    dx = e.rawX - lp.x
                    dy = e.rawY - lp.y
                }
                MotionEvent.ACTION_MOVE ->
                    if (dragging) {
                        lp.x = (e.rawX - dx).roundToInt()
                        lp.y = (e.rawY - dy).roundToInt()
                        place()
                    }
                MotionEvent.ACTION_UP ->
                    if (dragging) {
                        dragging = false
                        val coords =
                            if (prefs.customDock()) DockPoint(axis, lp.x, lp.y).settings()
                            else
                                arrayOf(
                                    "x" + axis to lp.x.toString(),
                                    "y" + axis to lp.y.toString(),
                                )
                        scope.launch { save(*coords) }
                    }
                MotionEvent.ACTION_CANCEL -> if (dragging) restore()
            }
            true
        }
        scope.launch {
            store.data.collect { p ->
                prefs = p
                refreshLanguage()
                restore()
            }
        }
        scope.launch {
            dockPreview.collect { point ->
                if (prefs.customDock() && point.axis == axis && !dragging) {
                    lp.x = point.x
                    lp.y = point.y
                    place()
                }
            }
        }
        scope.launch {
            Hub.data.collect {
                val redraw = displayChanged(bar.values, it)
                bar.values = it
                if (redraw) bar.postInvalidateOnAnimation()
            }
        }
        Hub.start(applicationContext, scope)
    }

    private fun restore() {
        dragging = false
        val dock = prefs.str("dock") == "1"
        val pass = prefs.passTouches()
        lp.flags =
            LP.FLAG_NOT_FOCUSABLE or
                (if (pass) LP.FLAG_NOT_TOUCHABLE else 0) or
                (if (dock) LP.FLAG_LAYOUT_IN_SCREEN else 0)
        lp.alpha = if (pass) 0.78f else 1f
        val m = resources.displayMetrics
        if (Build.VERSION.SDK_INT >= 30) {
            lp.setFitInsetsTypes(if (dock) 0 else WindowInsets.Type.systemBars())
            lp.layoutInDisplayCutoutMode =
                if (dock) LP.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                else LP.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
        }
        val area = if (dock) dockFrame() else null
        frame = area
        if (area != null) {
            var left = 0
            var right = area.width
            var top = 0
            val height = area.statusHeight
            // Presets reserve space for system icons and the camera. Custom placement
            // can cross the center so the user can pick either side of a cutout.
            if (!prefs.customDock() && Build.VERSION.SDK_INT >= 30) {
                val margin = minOf(right / 5, (112 * m.density).roundToInt())
                left += margin
                right -= margin
                val cut =
                    area.cutouts.firstOrNull {
                        it.top < height && it.right > left && it.left < right
                    }
                if (cut != null) {
                    if (max(cut.left - left, right - cut.right) < 100 * m.density) top = height
                    else if (cut.left - left > right - cut.right) right = cut.left
                    else left = cut.right
                }
            }
            val layout = area.strip(prefs, m.density, right - left)
            bar.configure(layout)
            if (prefs.customDock()) {
                val point = area.bounds(layout).position(prefs, axis)
                lp.x = point.x
                lp.y = point.y
            } else {
                lp.x =
                    dockPosition(
                        left,
                        right,
                        lp.width,
                        area.width / 2,
                        (30 * m.density).roundToInt(),
                        prefs.str("dockAlign", "auto"),
                    )
                lp.y = top + max(0, (height - lp.height) / 2)
            }
        } else {
            lp.x = prefs.num("x" + axis, 8)
            lp.y = prefs.num("y" + axis, 8)
            bar.configure(prefs.stripLayout(m.widthPixels, m.heightPixels, m.density))
        }
        place()
    }

    private fun place() {
        val m = resources.displayMetrics
        lp.x = lp.x.coerceIn(0, max(0, (frame?.width ?: m.widthPixels) - lp.width))
        lp.y = lp.y.coerceIn(0, max(0, (frame?.height ?: m.heightPixels) - lp.height))
        try {
            if (bar.parent == null) wm.addView(bar, lp) else wm.updateViewLayout(bar, lp)
        } catch (e: RuntimeException) {
            Hub.failure.value = e.message ?: "悬浮窗权限失效"
            stopSelf()
        }
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        refreshLanguage()
        restore()
    }

    override fun onDestroy() {
        scope.cancel()
        Hub.clear()
        if (bar.parent != null) wm.removeViewImmediate(bar)
        super.onDestroy()
    }

    private inner class Strip(c: Context) : View(c) {
        var values = emptyMap<Int, MonitorData>()
        private val pen =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
            }
        private var visible = items.indices.toList()
        private val widths = moduleWidths
        private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        private var accent = Color.WHITE
        private var scale = 1f

        fun configure(layout: StripLayout) {
            accent = prefs.overlayAccent()
            visible = layout.visible
            scale = layout.scale
            lp.width = layout.width
            lp.height = layout.height
            invalidate()
        }

        override fun onDraw(c: Canvas) {
            c.scale(scale, scale)
            val p = pen
            p.style = Paint.Style.FILL
            p.color = Color.argb(prefs.num("opacity", DEFAULT_OPACITY) * 255 / 100, 7, 13, 20)
            val w = width / scale
            c.drawRoundRect(0f, 0f, w, 3.5f, 1.02f, 1.02f, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = .055f
            p.color = 0x35ffffff
            c.drawRoundRect(.035f, .035f, w - .035f, 3.465f, 1f, 1f, p)
            for (i in visible) {
                val d = values[i]
                val mid = widths[i] / 2
                val title = ui.metric(d?.label ?: items[i])
                p.typeface = medium
                p.textSize = .78f * scale
                p.textSize *= min(1f, (widths[i] - 1.75f) * scale / p.measureText(title))
                val titleWidth = p.measureText(title) / scale
                p.color = accent
                c.save()
                c.translate(mid - titleWidth / 2 - .14f, 1.02f)
                StripIcons.draw(c, p, i, d)
                c.restore()
                p.style = Paint.Style.FILL
                c.save()
                c.scale(1f / scale, 1f / scale)
                p.color = Color.rgb(226, 235, 242)
                c.drawText(title, (mid - titleWidth / 2 + .70f) * scale, 1.30f * scale, p)
                val value = if (d?.available == true) d.value else "N/A"
                val unit = if (d?.available == true && i != 2) d.unit else ""
                val numberSize = 1.19f * scale
                val unitSize = .78f * scale
                p.textSize = numberSize
                val n = p.measureText(value)
                p.textSize = unitSize
                val total = n + if (unit.isEmpty()) 0f else p.measureText(unit) + .12f * scale
                val fit = min(1f, (widths[i] - .58f) * scale / total)
                val x = mid * scale - total * fit / 2
                p.color = if (d?.available == true) Color.WHITE else Color.LTGRAY
                p.textSize = numberSize * fit
                c.drawText(value, x, 2.84f * scale, p)
                p.textSize = unitSize * fit
                p.color = Color.rgb(210, 222, 232)
                c.drawText(unit, x + (n + .12f * scale) * fit, 2.84f * scale, p)
                c.restore()
                c.translate(widths[i], 0f)
                if (i != visible.last()) {
                    p.color = 0x32ffffff
                    p.strokeWidth = .05f
                    c.drawLine(0f, .83f, 0f, 2.67f, p)
                }
            }
        }
    }
}
