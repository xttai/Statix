package game.overlay

import android.app.AlertDialog
import android.app.Application
import android.content.*
import android.content.res.*
import android.graphics.*
import android.graphics.drawable.*
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.*
import java.util.Date
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

class MonitorViewModel(app: Application) : AndroidViewModel(app) {
    val prefs = app.store.data
    val sensors = viewModelScope.async(Dispatchers.IO) { app.sensorOptions() }
    val readings = Hub.data

    fun write(vararg pairs: Pair<String, String>) {
        viewModelScope.launch { getApplication<Application>().save(*pairs) }
    }
}

class MainActivity : ComponentActivity() {
    private val model by viewModels<MonitorViewModel>()
    private val pages = listOf("概览", "监控项", "外观", "关于")
    private var versionTaps = 0
    private var lastTap = 0L
    private val back =
        object : androidx.activity.OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                if (page <= 3) {
                    finish()
                    return
                }
                page--
                render()
            }
        }
    private val modes = linkedMapOf("0" to "普通模式", "root" to "Root 只读")
    private var page = 0
    private var pending = false
    private var sorting = false
    private lateinit var prefs: Preferences
    private lateinit var sensors: Map<String, String>
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private var dark = false
    private var wide = false
    private var accent = 0
    private var bg = 0
    private var card = 0
    private var ink = 0
    private var muted = 0
    private var soft = 0
    private var currentJob: Job? = null
    private val time = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.getDefault())

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private fun color(rgb: Int) = rgb or (0xff shl 24)

    private fun box(fill: Int, r: Int = 18) =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(r).toFloat()
        }

    private fun params(w: Int = -1, h: Int = -2, weight: Float = 0f, margin: Int = 0) =
        LinearLayout.LayoutParams(w, h, weight).apply {
            val m = dp(margin)
            setMargins(m, m, m, m)
        }

    private fun LinearLayout.stack(
        horizontal: Boolean = false,
        pad: Int = 0,
        layout: LinearLayout.LayoutParams = params(),
    ): LinearLayout {
        val v = LinearLayout(this@MainActivity)
        v.orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        if (horizontal) v.gravity = Gravity.CENTER_VERTICAL
        v.setPadding(dp(pad), dp(pad), dp(pad), dp(pad))
        addView(v, layout)
        return v
    }

    private fun LinearLayout.txt(
        t: String,
        size: Int = 15,
        tint: Int = ink,
        bold: Boolean = false,
        layout: LinearLayout.LayoutParams = params(),
    ): TextView {
        val v = TextView(this@MainActivity)
        v.text = t
        v.textSize = size.toFloat()
        v.setTextColor(tint)
        v.gravity = Gravity.CENTER_VERTICAL
        v.setPadding(0, dp(4), 0, dp(4))
        if (bold) v.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        addView(v, layout)
        return v
    }

    private fun View.tap(action: () -> Unit) {
        foreground = RippleDrawable(ColorStateList.valueOf(0x227e8aad), null, box(Color.WHITE, 12))
        isFocusable = true
        setOnClickListener { action() }
    }

    private fun LinearLayout.group(title: String): LinearLayout {
        txt(title, 14, muted, true).setPadding(dp(4), dp(18), 0, dp(8))
        return stack(pad = 10).apply { background = box(card) }
    }

    private fun LinearLayout.entry(t: String, value: String, action: () -> Unit) {
        val row = stack(true, 8)
        row.minimumHeight = dp(50)
        row.txt(t, 15, ink, false, params(0, -2, 1f))
        row.txt(value, 14, accent, true, params(-2)).apply { maxWidth = dp(if (wide) 300 else 138) }
        row.txt("   ›", 20, muted, false, params(-2))
        row.tap(action)
    }

    private fun dialog() =
        AlertDialog.Builder(
            this,
            if (dark) android.R.style.Theme_Material_Dialog_Alert
            else android.R.style.Theme_Material_Light_Dialog_Alert,
        )

    private fun LinearLayout.choose(
        title: String,
        key: String,
        options: Map<String, String>,
        default: String,
    ) {
        val selected = prefs.str(key, default)
        entry(title, options[selected] ?: selected) {
            val keys = options.keys.toList()
            dialog()
                .setTitle(title)
                .setSingleChoiceItems(options.values.toTypedArray(), keys.indexOf(selected)) { d, i
                    ->
                    d.dismiss()
                    model.write(key to keys[i])
                }
                .show()
        }
    }

    private fun LinearLayout.toggle(
        title: String,
        on: Boolean,
        icon: Int? = null,
        change: (Boolean) -> Unit,
    ) {
        val row = stack(true, 8)
        row.minimumHeight = dp(50)
        if (icon != null) row.icon(icon)
        row.txt(title, 15, ink, false, params(0, -2, 1f))
        val control =
            Switch(this@MainActivity).apply {
                contentDescription = title
                isChecked = on
                val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
                thumbTintList = ColorStateList(states, intArrayOf(accent, muted))
                trackTintList =
                    ColorStateList(
                        states,
                        intArrayOf((accent and 0xffffff) or 0x55000000, 0x44788493),
                    )
                setOnCheckedChangeListener { _, v -> change(v) }
            }
        row.addView(control)
        row.tap { control.toggle() }
    }

    private fun LinearLayout.icon(i: Int) {
        val icon =
            object : View(this@MainActivity) {
                private val pen =
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = accent
                        strokeJoin = Paint.Join.ROUND
                        strokeCap = Paint.Cap.ROUND
                    }

                override fun onDraw(canvas: Canvas) {
                    canvas.translate(width / 2f, height / 2f)
                    canvas.scale(width * .86f, width * .86f)
                    StripIcons.draw(canvas, pen, i, null)
                }
            }
        addView(icon, params(dp(23), dp(23)).apply { marginEnd = dp(10) })
    }

    private fun begin() {
        if (Settings.canDrawOverlays(this))
            startForegroundService(Intent(this, Overlay::class.java))
        else {
            pending = true
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        }
    }

    override fun onResume() {
        super.onResume()
        if (pending) {
            pending = false
            if (Settings.canDrawOverlays(this)) begin()
            else Toast.makeText(this, "需要悬浮窗权限", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("page", page)
        outState.putBoolean("pending", pending)
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == android.service.quicksettings.TileService.ACTION_QS_TILE_PREFERENCES) {
            page = 0
            sorting = false
            if (::prefs.isInitialized) render()
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        onBackPressedDispatcher.addCallback(this, back)
        page =
            if (
                intent.action ==
                    android.service.quicksettings.TileService.ACTION_QS_TILE_PREFERENCES &&
                    state == null
            )
                0
            else state?.getInt("page") ?: 0
        pending = state?.getBoolean("pending") ?: false
        wide = resources.configuration.screenWidthDp >= 760
        lifecycleScope.launch {
            sensors = model.sensors.await()
            model.prefs
                .distinctUntilChangedBy { p ->
                    p.asMap().filterKeys { it.name !in listOf("x1", "x2", "y1", "y2") }
                }
                .collect {
                    val y = if (::scroll.isInitialized) scroll.scrollY else 0
                    prefs = it
                    render(y)
                }
        }
    }

    private fun render(y: Int = 0) {
        currentJob?.cancel()
        if (page > 3 && prefs.str("developer") != "1") page = 3
        back.isEnabled = true
        versionTaps = 0
        dark =
            when (prefs.str("theme")) {
                "dark" -> true
                "light" -> false
                else ->
                    resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                        Configuration.UI_MODE_NIGHT_YES
            }
        accent = prefs.tone(dark)
        val branded = prefs.toneId() == BRAND_TONE
        bg =
            color(
                if (branded) {
                    if (dark) 0x0F1014 else 0xF7F6F4
                } else if (dark) 0x101216 else 0xf3f5f9
            )
        card = color(if (dark) (if (branded) 0x202127 else 0x1c2027) else 0xffffff)
        ink = color(if (dark) 0xf3f5fb else if (branded) GRAPHITE else 0x182033)
        muted = color(if (dark) 0xb8b9c1 else if (branded) 0x636369 else 0x58667d)
        soft = (if (branded) ORANGE else accent and 0xffffff) or 0x1e000000
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.decorView.systemUiVisibility =
            if (dark) 0
            else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        val root =
            LinearLayout(this).apply {
                orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
                setBackgroundColor(bg)
                setOnApplyWindowInsetsListener { v, i ->
                    v.setPadding(
                        i.systemWindowInsetLeft,
                        i.systemWindowInsetTop,
                        i.systemWindowInsetRight,
                        i.systemWindowInsetBottom,
                    )
                    i
                }
            }
        fun navigation() {
            val nav =
                root.stack(!wide, if (wide) 16 else 5, if (wide) params(dp(204), -1) else params())
            nav.setBackgroundColor(card)
            if (wide) nav.txt("Statix", 22, ink, true).setPadding(dp(9), dp(20), 0, dp(32))
            pages.forEachIndexed { i, t ->
                val active = i == minOf(page, 3)
                val v =
                    nav.txt(
                        t,
                        if (wide) 16 else 14,
                        if (active) accent else muted,
                        active,
                        if (wide) params(-1, dp(50), 0f, 3) else params(0, dp(48), 1f, 1),
                    )
                if (wide) v.setPadding(dp(16), 0, 0, 0) else v.gravity = Gravity.CENTER
                if (active) v.background = box(soft, 13)
                v.isSelected = active
                v.tap {
                    if (page != i) {
                        page = i
                        sorting = false
                        render()
                    }
                }
            }
        }
        if (wide) navigation()
        scroll = ScrollView(this)
        root.addView(scroll, if (wide) params(0, -1, 1f) else params(-1, 0, 1f))
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content, FrameLayout.LayoutParams(-1, -2))
        val gutter =
            dp(if (wide) maxOf(30, (resources.configuration.screenWidthDp - 204 - 820) / 2) else 16)
        content.setPadding(gutter, dp(22), gutter, dp(32))
        if (!wide) navigation()
        val head = content.stack(true)
        if (page > 3)
            head.txt("‹", 32, accent, true, params(dp(42), dp(48))).apply {
                contentDescription = "返回"
                tap { back.handleOnBackPressed() }
            }
        head.txt(
            when (page) {
                0 -> if (wide) pages[0] else "Statix"
                3 -> "关于作者"
                4 -> "开发者选项"
                5 -> "数据来源"
                else -> pages[page]
            },
            27,
            ink,
            true,
            params(0, -2, 1f),
        )
        when (page) {
            0 -> overview()
            1 -> modules(head)
            2 -> appearance()
            3 -> about()
            4 -> developer()
            5 -> sources()
        }
        setContentView(root)
        if (y > 0) scroll.post { scroll.scrollTo(0, y) }
    }

    private fun watch(action: (Map<Int, MonitorData>, Boolean, String) -> Unit) {
        currentJob =
            lifecycleScope.launch {
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    combine(model.readings, Hub.running, Hub.failure) { d, r, e -> action(d, r, e) }
                        .collect()
                }
            }
    }

    private fun overview() {
        val hero = content.stack(pad = 20, layout = params().apply { topMargin = dp(16) })
        val branded = prefs.toneId() == BRAND_TONE
        val buttonColor = if (branded) color(ORANGE) else accent
        hero.background = box(card, 22)
        val status = hero.txt("", 19, ink, true)
        val enabled = prefs.order().filter { prefs.str("hide$it") != "1" }
        hero.txt(
            (modes[prefs.str("mode", "0")] ?: "普通模式") +
                "    ·    已启用 ${enabled.size} 项    ·    ${prefs.str("rate","500")} ms",
            14,
            muted,
        )
        val action =
            hero.txt(
                "",
                16,
                if (branded) color(GRAPHITE) else if (dark) bg else Color.WHITE,
                true,
                params(-1, dp(48)).apply { topMargin = dp(14) },
            )
        action.background = box(buttonColor, 14)
        action.gravity = Gravity.CENTER
        action.tap {
            if (Hub.running.value) stopService(Intent(this, Overlay::class.java)) else begin()
        }
        hero.entry("监控开关磁贴", if (Build.VERSION.SDK_INT >= 33) "添加磁贴" else "查看添加方法") {
            addMonitorTile()
        }
        hero.entry("锁定悬浮窗磁贴", if (Build.VERSION.SDK_INT >= 33) "添加磁贴" else "查看添加方法") {
            addMonitorTile(true)
        }
        content.txt("实时读数", 14, muted, true).setPadding(dp(4), dp(20), 0, dp(6))
        val views = mutableMapOf<Int, Pair<TextView, TextView>>()
        val cols = if (wide) 3 else 2
        enabled.chunked(cols).forEach { chunk ->
            val r = content.stack(true)
            for (i in chunk) {
                val tile = r.stack(pad = 14, layout = params(0, -2, 1f, 4))
                tile.background = box(card)
                val top = tile.stack(true)
                top.icon(i)
                val name = top.txt(items[i], 14, muted, true)
                val value = tile.txt("—", 23, ink, true)
                value.setSingleLine()
                value.setAutoSizeTextTypeUniformWithConfiguration(
                    12,
                    23,
                    1,
                    android.util.TypedValue.COMPLEX_UNIT_SP,
                )
                value.height = dp(42)
                views[i] = name to value
            }
            repeat(cols - chunk.size) { r.addView(Space(this), params(0, 0, 1f, 4)) }
        }
        if (
            Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            content.group("通知").entry("允许监控通知", "去授权") {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
            }
        }
        var lastRunning: Boolean? = null
        var lastError: String? = null
        watch { data, running, err ->
            if (running != lastRunning || err != lastError) {
                lastRunning = running
                lastError = err
                status.text = err.ifBlank { if (running) "●  正在监控" else "监控已停止" }
                status.setTextColor(if (running) accent else ink)
                action.text = if (running) "停止监控" else "开启监控"
            }
            views.forEach { (i, pair) ->
                val d = data[i]
                val title = d?.label ?: items[i]
                if (pair.first.text != title) pair.first.text = title
                val value = if (running) d?.display ?: "N/A" else "—"
                if (pair.second.text != value) pair.second.text = value
            }
        }
    }

    private fun modules(head: LinearLayout) {
        val sort = head.txt(if (sorting) "完成" else "调整顺序", 15, accent, true, params(-2, dp(48)))
        sort.tap {
            sorting = !sorting
            render()
        }
        if (sorting) {
            val order = prefs.order().toMutableList()
            val parent = content.group("悬浮条从左到右的顺序")
            order.forEachIndexed { idx, i ->
                val r = parent.stack(true, 6)
                r.icon(i)
                r.txt(items[i], 16, ink, false, params(0, -2, 1f))
                for (step in listOf(-1, 1)) {
                    val next = idx + step
                    val b =
                        r.txt(if (step < 0) "↑" else "↓", 20, accent, true, params(dp(48), dp(46)))
                    b.gravity = Gravity.CENTER
                    if (next !in order.indices) b.visibility = View.INVISIBLE
                    else
                        b.tap {
                            val copy = order.toMutableList()
                            copy.removeAt(idx)
                            copy.add(next, i)
                            model.write("order" to copy.joinToString(""))
                        }
                }
            }
            return
        }
        fun section(title: String, ids: List<Int>) {
            val group = content.group(title)
            for (i in ids) group.toggle(items[i], prefs.str("hide$i") != "1", i) { v ->
                if (!v && items.indices.count { prefs.str("hide$it") != "1" } <= 1) {
                    Toast.makeText(this, "至少保留一项", Toast.LENGTH_SHORT).show()
                    render(scroll.scrollY)
                } else model.write("hide$i" to if (v) "0" else "1")
            }
        }
        section("基础监控", listOf(3, 4, 6, 5))
        section("高级监控", listOf(0, 1, 2))
        val group = content.group("采集设置")
        group.choose("采集模式", "mode", modes, "0")
        val metrics = linkedMapOf("freq" to "频率", "usage" to "使用率")
        if (prefs.str("hide0") != "1") group.choose("CPU 显示", "cpuMetric", metrics, "freq")
        if (prefs.str("hide1") != "1") group.choose("GPU 显示", "gpuMetric", metrics, "freq")
        group.choose("温度来源", "sensor", sensors, "battery")
        group.choose(
            "采样周期",
            "rate",
            listOf("250", "500", "1000", "2000").associateWith { it + " ms" },
            "500",
        )
        content.txt("全局 FPS 需要 Root。Root 只读模式会申请超级用户权限，用于读取 CPU、GPU 和前台图层统计。", 13, muted)
        content.txt("电池充电显示 +，放电显示 −。接电时显示电池净功率，拔电时估算整机功耗。", 13, muted)
    }

    private fun appearance() {
        val theme = content.group("界面主题")
        theme.choose(
            "外观模式",
            "theme",
            linkedMapOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色"),
            "system",
        )
        val selected = prefs.toneId()
        theme.txt("  主题色   ·   " + tones[selected], 15)
        val swatches = theme.stack(true)
        for (i in listOf(BRAND_TONE) + tones.indices.filter { it != BRAND_TONE }) {
            val t = tones[i]
            val shade = toneColor(i, dark || i == BRAND_TONE)
            val cell =
                swatches.txt(
                    if (selected == i) "✓" else "",
                    19,
                    if (i == BRAND_TONE) color(GRAPHITE) else if (dark) bg else Color.WHITE,
                    true,
                    params(0, dp(44), 1f, 3),
                )
            cell.gravity = Gravity.CENTER
            cell.background = box(shade, 14)
            cell.contentDescription = t
            cell.isSelected = selected == i
            cell.tap { model.write("tone" to i.toString()) }
        }
        val panel = content.group("悬浮条")
        panel.choose(
            "图标颜色",
            "overlayTint",
            linkedMapOf("white" to "白色", "theme" to "跟随主题色"),
            "white",
        )
        panel.toggle("锁定位置并穿透触摸", prefs.str("lock") == "1") {
            model.write("lock" to if (it) "1" else "0")
        }
        panel.toggle("贴靠状态栏", prefs.str("dock") == "1") {
            model.write("dock" to if (it) "1" else "0")
        }
        if (prefs.str("dock") == "1") panel.txt("贴靠时自动缩放并穿透触摸。关闭贴靠后恢复原位置。部分系统会遮挡顶部内容。", 13, muted)
        if (prefs.str("dock") == "1")
            panel.choose(
                "状态栏位置",
                "dockAlign",
                linkedMapOf("auto" to "自动避开中央", "left" to "靠左", "center" to "居中", "right" to "靠右"),
                "auto",
            )
        fun slider(title: String, key: String, default: Int, low: Int, high: Int, unit: String) {
            val r = panel.stack(true, 8)
            r.txt(title, 15, ink, false, params(0, -2, 1f))
            val v = r.txt(prefs.num(key, default).toString() + unit, 15, accent, true, params(-2))
            val bar = SeekBar(this)
            bar.max = high - low
            bar.progress = prefs.num(key, default) - low
            bar.thumbTintList = ColorStateList.valueOf(accent)
            bar.progressTintList = bar.thumbTintList
            bar.progressBackgroundTintList = ColorStateList.valueOf(0x44788493)
            bar.setOnSeekBarChangeListener(
                object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, n: Int, user: Boolean) {
                        v.text = (n + low).toString() + unit
                    }

                    override fun onStartTrackingTouch(s: SeekBar) {}

                    override fun onStopTrackingTouch(s: SeekBar) {
                        model.write(key to (s.progress + low).toString())
                    }
                }
            )
            panel.addView(bar, params(-1, dp(38)))
        }
        slider("背景不透明度", "opacity", DEFAULT_OPACITY, 10, 100, "%")
        slider("悬浮窗大小", "size", 100, 60, 185, "%")
        content.txt("图标、文字和间距会一起缩放。超出屏幕宽度时，悬浮窗会自动缩小。", 13, muted)
    }

    private fun about() {
        val profile = content.stack(pad = 26, layout = params().apply { topMargin = dp(18) })
        profile.background = box(card, 24)
        profile.gravity = Gravity.CENTER_HORIZONTAL
        profile.addView(
            ImageView(this).apply {
                setImageResource(R.mipmap.ic_launcher)
                contentDescription = "Statix"
            },
            params(dp(76), dp(76)),
        )
        profile.txt("Statix", 26, ink, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, 0)
        }
        profile.txt("Smart Status, Always in Sight.", 15, accent, true).gravity = Gravity.CENTER
        val app = content.group("应用信息")
        val author = app.stack(true, 8)
        author.txt("作者", 15, ink, false, params(0, -2, 1f))
        author.txt("xuan_", 16, accent, true, params(-2))
        val version = app.stack(true, 8)
        version.minimumHeight = dp(52)
        version.txt("版本号", 15, ink, false, params(0, -2, 1f))
        version.txt(BuildConfig.VERSION_NAME, 16, accent, true, params(-2))
        version.tap {
            if (prefs.str("developer") == "1") return@tap
            val now = SystemClock.elapsedRealtime()
            if (now - lastTap > 1800) versionTaps = 0
            lastTap = now
            versionTaps++
            if (versionTaps >= 7) {
                model.write("developer" to "1")
                Toast.makeText(this, "已开启开发者选项", Toast.LENGTH_SHORT).show()
            } else if (versionTaps >= 4) {
                version.getChildAt(0).let { (it as TextView).text = "再点 ${7-versionTaps} 次开启开发者选项" }
                version.removeCallbacks(resetHint)
                hint = version.getChildAt(0) as TextView
                version.postDelayed(resetHint, 1800)
            }
        }
        if (prefs.str("developer") == "1") {
            content.group("高级").entry("开发者选项", "") {
                page = 4
                render()
            }
        }
        val intro = content.group("关于 Statix")
        fun paragraph(t: String) {
            intro.txt(t, 15, ink).apply {
                setLineSpacing(dp(4).toFloat(), 1f)
                setPadding(dp(8), dp(7), dp(8), dp(7))
            }
        }
        paragraph("Statix 是一款轻量、简洁的 Android 实时状态显示与悬浮监控工具。")
        paragraph("它能够将设备的重要运行信息以悬浮窗的形式呈现在屏幕上，让你在玩游戏、观看视频或日常使用手机时，无需退出当前应用，即可随时掌握设备状态。")
        paragraph(
            "Statix 支持实时显示 CPU、GPU 使用率、FPS 帧率、设备温度、功耗、电池电量及系统时间等信息。用户可以根据自己的使用习惯，自由选择需要显示的数据和调整悬浮窗布局。"
        )
        paragraph("我们希望通过简洁直观的设计、轻量化的运行方式和灵活的自定义选项，让设备状态信息变得触手可及。")
        val features = content.group("主要特点")
        listOf(
                "实时设备状态监控",
                "CPU / GPU 使用率显示",
                "游戏 FPS 帧率监测",
                "设备温度与功耗显示",
                "电池电量与系统时间显示",
                "自定义悬浮窗内容与布局",
                "简洁轻量的用户界面",
                "面向游戏场景优化的信息展示体验",
            )
            .forEach { line ->
                val row = features.stack(true, 4)
                row.txt(" •  ", 16, accent, true, params(-2))
                row.txt(line, 15, ink)
            }
        content.txt("部分指标依赖设备接口和权限。全局 FPS 需要 Root 只读模式。", 13, muted)
        content.txt("Statix，让每一项重要信息都触手可及。", 15, accent, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(20), 0, dp(8))
        }
    }

    private var hint: TextView? = null
    private val resetHint = Runnable {
        hint?.text = "版本号"
        hint = null
    }

    private fun developer() {
        val tools = content.group("监控诊断")
        tools.entry("数据来源", "") {
            page = 5
            render()
        }
        content.txt("查看每项读数的采样时间、系统接口及不可用原因。", 14, muted)
        content.group("设置").toggle("开发者选项", true) { on ->
            if (!on) {
                page = 3
                model.write("developer" to "0")
            }
        }
        content.txt("关闭后将隐藏此入口，不影响监控功能。", 13, muted)
    }

    private fun sources() {
        val details =
            prefs.order().associateWith { i ->
                val panel = content.group(items[i])
                panel.txt("", 14, ink).apply { setTextIsSelectable(true) }
            }
        watch { data, running, _ ->
            details.forEach { (i, v) ->
                val d = data[i]
                val text =
                    when {
                        prefs.str("hide$i") == "1" -> "已关闭，暂停采集"
                        !running -> "监控未启动"
                        d == null -> "等待采样"
                        else ->
                            d.display +
                                "    ·    " +
                                time.format(Date(d.timestamp)) +
                                "    ·    " +
                                (d.error ?: "可读取") +
                                "\n" +
                                d.source
                    }
                if (v.text.toString() != text) v.text = text
            }
        }
    }
}
