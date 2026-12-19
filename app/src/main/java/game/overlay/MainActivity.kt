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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.FileProvider
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.*
import java.util.Date
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import rikka.shizuku.Shizuku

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
    private val updates by viewModels<Updates>()
    private val installAccess =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val ready = updates.state.value as? UpdateStatus.Ready
            if (ready != null && packageManager.canRequestPackageInstalls()) installUpdate(ready)
            else
                Toast.makeText(this, ui.getString(R.string.install_missing), Toast.LENGTH_LONG)
                    .show()
        }
    private var ui: Context = this
    private val pages
        get() =
            listOf(
                ui.getString(R.string.home),
                ui.getString(R.string.metrics),
                ui.getString(R.string.appearance),
                ui.getString(R.string.about),
            )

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
    private val modes
        get() =
            linkedMapOf(
                "0" to ui.getString(R.string.normal),
                "shizuku" to ui.getString(R.string.shizuku_mode),
                "root" to ui.getString(R.string.root_mode),
            )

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
    private var syncDockControls: ((Preferences) -> Unit)? = null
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
        val selected = if (key == "language") languageChoice(prefs) else prefs.str(key, default)
        entry(title, options[selected] ?: selected) {
            val keys = options.keys.toList()
            dialog()
                .setTitle(title)
                .setSingleChoiceItems(options.values.toTypedArray(), keys.indexOf(selected)) { d, i
                    ->
                    d.dismiss()
                    if (key == "language" && Build.VERSION.SDK_INT >= 33) {
                        getSystemService(android.app.LocaleManager::class.java).applicationLocales =
                            LocaleList.forLanguageTags(if (keys[i] == "system") "" else keys[i])
                        // Android may skip recreation when the system and explicit languages match.
                        render()
                    } else {
                        model.write(key to keys[i])
                        if (key == "mode" && keys[i] == "shizuku") authorizeShizuku()
                    }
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

    private var shizukuLabel: TextView? = null
    private val shizukuResult =
        Shizuku.OnRequestPermissionResultListener { code, _ ->
            if (code == 15) {
                updateShizukuLabel()
                val message =
                    if (shizukuAccess() == ShizukuAccess.READY) R.string.shizuku_connected
                    else R.string.shizuku_retry
                Toast.makeText(this, ui.getString(message), Toast.LENGTH_LONG).show()
            }
        }
    private val shizukuReady = Shizuku.OnBinderReceivedListener { updateShizukuLabel() }
    private val shizukuDead = Shizuku.OnBinderDeadListener { updateShizukuLabel() }

    private fun updateShizukuLabel() {
        shizukuLabel?.text = ui.getString(shizukuAccess().text)
    }

    private fun authorizeShizuku() {
        val info =
            when (shizukuAccess()) {
                ShizukuAccess.ASK ->
                    try {
                        if (!Shizuku.shouldShowRequestPermissionRationale()) {
                            Shizuku.requestPermission(15)
                            return
                        }
                        R.string.shizuku_retry
                    } catch (_: Exception) {
                        R.string.shizuku_help
                    }
                ShizukuAccess.READY -> R.string.shizuku_connected
                else -> R.string.shizuku_help
            }
        updateShizukuLabel()
        dialog()
            .setTitle(ui.getString(R.string.shizuku_access))
            .setMessage(ui.getString(info))
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        updateShizukuLabel()
        if (pending) {
            pending = false
            if (Settings.canDrawOverlays(this)) begin()
            else Toast.makeText(this, ui.getString(R.string.permission), Toast.LENGTH_SHORT).show()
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
        Shizuku.addRequestPermissionResultListener(shizukuResult)
        Shizuku.addBinderReceivedListener(shizukuReady)
        Shizuku.addBinderDeadListener(shizukuDead)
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
                .onEach {
                    prefs = it
                    syncDockControls?.invoke(it)
                }
                .distinctUntilChangedBy { p ->
                    p.asMap().filterKeys {
                        it.name !in
                            listOf("x1", "x2", "y1", "y2", "dockX1", "dockX2", "dockY1", "dockY2")
                    }
                }
                .collect {
                    val y = if (::scroll.isInitialized) scroll.scrollY else 0
                    ui = localized(it)
                    render(y)
                }
        }
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(shizukuResult)
        Shizuku.removeBinderReceivedListener(shizukuReady)
        Shizuku.removeBinderDeadListener(shizukuDead)
        super.onDestroy()
    }

    private fun render(y: Int = 0) {
        shizukuLabel = null
        currentJob?.cancel()
        syncDockControls = null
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
                contentDescription = ui.getString(R.string.back)
                tap { back.handleOnBackPressed() }
            }
        head.txt(
            when (page) {
                0 -> if (wide) pages[0] else "Statix"
                3 -> ui.getString(R.string.author_info)
                4 -> ui.getString(R.string.developer)
                5 -> ui.getString(R.string.sources)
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
            (modes[prefs.str("mode", "0")] ?: ui.getString(R.string.normal)) +
                "    ·    ${ui.getString(R.string.enabled_count, enabled.size)}    ·    ${prefs.str("rate","500")} ms",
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
        hero.entry(
            ui.getString(R.string.monitor_tile),
            if (Build.VERSION.SDK_INT >= 33) ui.getString(R.string.add_tile)
            else ui.getString(R.string.how_tile),
        ) {
            addMonitorTile(ui)
        }
        hero.entry(
            ui.getString(R.string.lock_tile),
            if (Build.VERSION.SDK_INT >= 33) ui.getString(R.string.add_tile)
            else ui.getString(R.string.how_tile),
        ) {
            addMonitorTile(ui, true)
        }
        content
            .txt(ui.getString(R.string.readings), 14, muted, true)
            .setPadding(dp(4), dp(20), 0, dp(6))
        val views = mutableMapOf<Int, Pair<TextView, TextView>>()
        val cols = if (wide) 3 else 2
        enabled.chunked(cols).forEach { chunk ->
            val r = content.stack(true)
            for (i in chunk) {
                val tile = r.stack(pad = 14, layout = params(0, -2, 1f, 4))
                tile.background = box(card)
                val top = tile.stack(true)
                top.icon(i)
                val name = top.txt(ui.metric(items[i]), 14, muted, true)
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
            content.group(ui.getString(R.string.notifications)).entry(
                ui.getString(R.string.allow_notifications),
                ui.getString(R.string.grant),
            ) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
            }
        }
        var lastRunning: Boolean? = null
        var lastError: String? = null
        watch { data, running, err ->
            if (running != lastRunning || err != lastError) {
                lastRunning = running
                lastError = err
                status.text =
                    ui.diagnostic(err).ifBlank {
                        if (running) ui.getString(R.string.running)
                        else ui.getString(R.string.stopped)
                    }
                status.setTextColor(if (running) accent else ink)
                action.text =
                    if (running) ui.getString(R.string.stop_monitor)
                    else ui.getString(R.string.start_monitor)
            }
            views.forEach { (i, pair) ->
                val d = data[i]
                val title = ui.metric(d?.label ?: items[i])
                if (pair.first.text != title) pair.first.text = title
                val value = if (running) d?.display ?: "N/A" else "—"
                if (pair.second.text != value) pair.second.text = value
            }
        }
    }

    private fun modules(head: LinearLayout) {
        val sort =
            head.txt(
                if (sorting) ui.getString(R.string.done) else ui.getString(R.string.reorder),
                15,
                accent,
                true,
                params(-2, dp(48)),
            )
        sort.tap {
            sorting = !sorting
            render()
        }
        if (sorting) {
            val order = prefs.order().toMutableList()
            val parent = content.group(ui.getString(R.string.order))
            order.forEachIndexed { idx, i ->
                val r = parent.stack(true, 6)
                r.icon(i)
                r.txt(ui.metric(items[i]), 16, ink, false, params(0, -2, 1f))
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
            for (i in ids) group.toggle(ui.metric(items[i]), prefs.str("hide$i") != "1", i) { v ->
                if (!v && items.indices.count { prefs.str("hide$it") != "1" } <= 1) {
                    Toast.makeText(this, ui.getString(R.string.keep_one), Toast.LENGTH_SHORT).show()
                    render(scroll.scrollY)
                } else model.write("hide$i" to if (v) "0" else "1")
            }
        }
        section(ui.getString(R.string.basic), listOf(3, 4, 6, 5))
        section(ui.getString(R.string.advanced_metrics), listOf(0, 1, 2))
        val group = content.group(ui.getString(R.string.sampling))
        group.choose(ui.getString(R.string.mode), "mode", modes, "0")
        if (prefs.str("mode") == "shizuku") {
            val access = group.stack(true, 8)
            access.minimumHeight = dp(50)
            access.txt(ui.getString(R.string.shizuku_access), 15, ink, false, params(0, -2, 1f))
            shizukuLabel = access.txt("", 14, accent, true, params(-2))
            access.txt("   ›", 20, muted, false, params(-2))
            access.tap { authorizeShizuku() }
            updateShizukuLabel()
        }
        val metrics =
            linkedMapOf(
                "freq" to ui.getString(R.string.frequency),
                "usage" to ui.getString(R.string.usage),
            )
        if (prefs.str("hide0") != "1")
            group.choose(ui.getString(R.string.cpu_display), "cpuMetric", metrics, "freq")
        if (prefs.str("hide1") != "1")
            group.choose(ui.getString(R.string.gpu_display), "gpuMetric", metrics, "freq")
        group.choose(
            ui.getString(R.string.sensor),
            "sensor",
            sensors.mapValues { ui.metric(it.value) },
            "battery",
        )
        group.choose(
            ui.getString(R.string.interval),
            "rate",
            listOf("250", "500", "1000", "2000").associateWith { it + " ms" },
            "500",
        )
        content.txt(ui.getString(R.string.root_help), 13, muted)
        content.txt(ui.getString(R.string.power_help), 13, muted)
    }

    private fun appearance() {
        content
            .group(ui.getString(R.string.language))
            .choose(
                "语言 / Language",
                "language",
                linkedMapOf(
                    "system" to ui.getString(R.string.system),
                    "zh-CN" to "简体中文",
                    "en" to "English",
                ),
                "system",
            )
        val theme = content.group(ui.getString(R.string.theme))
        theme.choose(
            ui.getString(R.string.appearance_mode),
            "theme",
            linkedMapOf(
                "system" to ui.getString(R.string.system),
                "light" to ui.getString(R.string.light),
                "dark" to ui.getString(R.string.dark),
            ),
            "system",
        )
        val selected = prefs.toneId()
        theme.txt(ui.getString(R.string.accent) + ui.metric(tones[selected]), 15)
        val swatches = theme.stack(true)
        for (i in listOf(BRAND_TONE) + tones.indices.filter { it != BRAND_TONE }) {
            val t = ui.metric(tones[i])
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
        val panel = content.group(ui.getString(R.string.overlay))
        panel.choose(
            ui.getString(R.string.icons),
            "overlayTint",
            linkedMapOf(
                "white" to ui.getString(R.string.white),
                "theme" to ui.getString(R.string.match),
            ),
            "white",
        )
        panel.toggle(ui.getString(R.string.lock), prefs.str("lock") == "1") {
            model.write("lock" to if (it) "1" else "0")
        }
        panel.toggle(ui.getString(R.string.dock), prefs.str("dock") == "1") {
            model.write("dock" to if (it) "1" else "0")
        }
        if (prefs.str("dock") == "1") {
            panel.choose(
                ui.getString(R.string.position),
                "dockAlign",
                linkedMapOf(
                    "auto" to ui.getString(R.string.auto_position),
                    "left" to ui.getString(R.string.left),
                    "center" to ui.getString(R.string.center),
                    "right" to ui.getString(R.string.right),
                    "custom" to ui.getString(R.string.custom_position),
                ),
                "auto",
            )
            if (prefs.customDock()) panel.dockControls()
            else panel.txt(ui.getString(R.string.dock_help), 13, muted)
        }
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
        slider(ui.getString(R.string.opacity), "opacity", DEFAULT_OPACITY, 10, 100, "%")
        slider(ui.getString(R.string.size), "size", 100, 60, 185, "%")
        content.txt(ui.getString(R.string.size_help), 13, muted)
    }

    private fun LinearLayout.dockControls() {
        val axis = resources.configuration.orientation.toString()
        val area = dockFrame()
        val bounds = area.bounds(area.strip(prefs, resources.displayMetrics.density))
        var point = bounds.position(prefs, axis)
        var tracking = false
        fun commit() = model.write(*point.settings())

        val title = ui.getString(R.string.from_left)
        val header = stack(true, 8)
        header.txt(title, 15, ink, false, params(0, -2, 1f))
        val value = header.txt("", 15, accent, true, params(-2))
        val row = stack(true).apply { layoutDirection = View.LAYOUT_DIRECTION_LTR }
        val slider =
            SeekBar(this@MainActivity).apply {
                contentDescription = title
                max = bounds.maxX
                progress = point.x
                thumbTintList = ColorStateList.valueOf(accent)
                progressTintList = thumbTintList
                progressBackgroundTintList = ColorStateList.valueOf(0x44788493)
            }
        value.text = ui.getString(R.string.distance_px, slider.progress)
        fun update(n: Int) {
            point = point.copy(x = n)
            dockPreview.tryEmit(point)
            if (!tracking) commit()
        }
        slider.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, n: Int, user: Boolean) {
                    value.text = ui.getString(R.string.distance_px, n)
                    if (user) update(n)
                }

                override fun onStartTrackingTouch(s: SeekBar) {
                    tracking = true
                }

                override fun onStopTrackingTouch(s: SeekBar) {
                    tracking = false
                    commit()
                }
            }
        )
        fun step(delta: Int) {
            val label = if (delta < 0) "−" else "+"
            row.txt(label, 21, accent, true, params(dp(48), dp(48))).apply {
                gravity = Gravity.CENTER
                contentDescription = "$title $label 1 px"
                tap {
                    val next = slider.progress + delta
                    if (next in 0..slider.max) {
                        slider.progress = next
                        update(next)
                    }
                }
            }
        }
        step(-1)
        row.addView(slider, params(0, dp(48), 1f))
        step(1)
        syncDockControls = { saved ->
            if (!tracking) {
                point = bounds.position(saved, axis)
                slider.progress = point.x
            }
        }
        txt(ui.getString(R.string.custom_position_help), 13, muted)
        txt(ui.getString(R.string.reset_position), 14, accent, true, params(-1, dp(48))).apply {
            gravity = Gravity.CENTER
            tap {
                point = bounds.center(axis)
                commit()
            }
        }
    }

    private fun installUpdate(ready: UpdateStatus.Ready) {
        if (!ready.file.isFile) {
            updates.check()
            return
        }
        try {
            if (!packageManager.canRequestPackageInstalls()) {
                installAccess.launch(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName"),
                    )
                )
                return
            }
            val uri = FileProvider.getUriForFile(this, "$packageName.updates", ready.file)
            startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
        } catch (_: RuntimeException) {
            Toast.makeText(this, ui.getString(R.string.install_failed), Toast.LENGTH_LONG).show()
        }
    }

    private fun offerUpdate(release: Release) {
        dialog()
            .setTitle(ui.getString(R.string.update_found, release.version))
            .setMessage(
                ui.getString(R.string.update_details, BuildConfig.VERSION_NAME, release.version)
            )
            .setPositiveButton(ui.getString(R.string.update_download)) { _, _ ->
                updates.download(release)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun LinearLayout.updateRow() {
        val row = stack(true, 8)
        row.minimumHeight = dp(52)
        row.txt(ui.getString(R.string.check_updates), 15, ink, false, params(0, -2, 1f))
        val label =
            row.txt("", 14, accent, true, params(-2)).apply {
                maxWidth = dp(if (wide) 300 else 155)
            }
        row.txt("   ›", 20, muted, false, params(-2))
        row.tap {
            when (val state = updates.state.value) {
                is UpdateStatus.Available -> offerUpdate(state.release)
                is UpdateStatus.Ready -> installUpdate(state)
                is UpdateStatus.Downloading -> updates.cancel()
                UpdateStatus.Checking -> Unit
                else -> updates.check()
            }
        }
        currentJob =
            lifecycleScope.launch {
                repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    updates.state.collect { state ->
                        label.text =
                            when (state) {
                                UpdateStatus.Idle -> "GitHub"
                                UpdateStatus.Checking -> ui.getString(R.string.update_checking)
                                is UpdateStatus.Available ->
                                    ui.getString(R.string.update_found, state.release.version)
                                is UpdateStatus.Downloading ->
                                    ui.getString(R.string.update_progress, state.percent)
                                is UpdateStatus.Ready -> ui.getString(R.string.install_now)
                                is UpdateStatus.Current ->
                                    if (state.remote == BuildConfig.VERSION_NAME)
                                        ui.getString(R.string.up_to_date)
                                    else ui.getString(R.string.local_newer, state.remote)
                                is UpdateStatus.Failed -> ui.getString(R.string.retry)
                            }
                        if (updates.consumePrompt()) {
                            when (state) {
                                is UpdateStatus.Available -> offerUpdate(state.release)
                                is UpdateStatus.Ready -> installUpdate(state)
                                is UpdateStatus.Failed ->
                                    dialog()
                                        .setTitle(ui.getString(R.string.check_updates))
                                        .setMessage(ui.getString(state.error))
                                        .setPositiveButton(ui.getString(R.string.retry)) { _, _ ->
                                            updates.check()
                                        }
                                        .setNeutralButton(ui.getString(R.string.github_repo)) { _, _
                                            ->
                                            openRepository()
                                        }
                                        .setNegativeButton(android.R.string.cancel, null)
                                        .show()
                                else -> Unit
                            }
                        }
                    }
                }
            }
    }

    private fun openRepository() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_URL)))
        } catch (e: RuntimeException) {
            if (e !is ActivityNotFoundException && e !is SecurityException) throw e
            val title = ui.getString(R.string.github_repo)
            dialog()
                .setTitle(title)
                .setMessage(GITHUB_URL)
                .setPositiveButton(android.R.string.copy) { _, _ ->
                    getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText(title, GITHUB_URL))
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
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
        val app = content.group(ui.getString(R.string.app_info))
        val author = app.stack(true, 8)
        author.txt(ui.getString(R.string.author), 15, ink, false, params(0, -2, 1f))
        author.txt("xuan_", 16, accent, true, params(-2))
        val version = app.stack(true, 8)
        version.minimumHeight = dp(52)
        version.txt(ui.getString(R.string.version), 15, ink, false, params(0, -2, 1f))
        version.txt(BuildConfig.VERSION_NAME, 16, accent, true, params(-2))
        version.tap {
            if (prefs.str("developer") == "1") return@tap
            val now = SystemClock.elapsedRealtime()
            if (now - lastTap > 1800) versionTaps = 0
            lastTap = now
            versionTaps++
            if (versionTaps >= 7) {
                model.write("developer" to "1")
                Toast.makeText(this, ui.getString(R.string.dev_on), Toast.LENGTH_SHORT).show()
            } else if (versionTaps >= 4) {
                version.getChildAt(0).let {
                    (it as TextView).text = ui.getString(R.string.tap_more, 7 - versionTaps)
                }
                version.removeCallbacks(resetHint)
                hint = version.getChildAt(0) as TextView
                version.postDelayed(resetHint, 1800)
            }
        }
        app.updateRow()
        app.entry(ui.getString(R.string.github_repo), GITHUB_URL.substringAfter("github.com/")) {
            openRepository()
        }
        if (prefs.str("developer") == "1") {
            content.group(ui.getString(R.string.advanced)).entry(
                ui.getString(R.string.developer),
                "",
            ) {
                page = 4
                render()
            }
        }
        val intro = content.group(ui.getString(R.string.about_statix))
        fun paragraph(t: String) {
            intro.txt(t, 15, ink).apply {
                setLineSpacing(dp(4).toFloat(), 1f)
                setPadding(dp(8), dp(7), dp(8), dp(7))
            }
        }
        paragraph(ui.getString(R.string.intro))
        paragraph(ui.getString(R.string.intro_use))
        paragraph(ui.getString(R.string.intro_metrics))
        paragraph(ui.getString(R.string.intro_design))
        val features = content.group(ui.getString(R.string.features))
        listOf(
                ui.getString(R.string.live),
                ui.getString(R.string.cpu_gpu),
                ui.getString(R.string.game_fps),
                ui.getString(R.string.heat),
                ui.getString(R.string.clock),
                ui.getString(R.string.custom),
                ui.getString(R.string.simple),
                ui.getString(R.string.games),
            )
            .forEach { line ->
                val row = features.stack(true, 4)
                row.txt(" •  ", 16, accent, true, params(-2))
                row.txt(line, 15, ink)
            }
        content.txt(ui.getString(R.string.limits), 13, muted)
        content.txt(ui.getString(R.string.slogan), 15, accent, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(20), 0, dp(8))
        }
    }

    private var hint: TextView? = null
    private val resetHint = Runnable {
        hint?.text = ui.getString(R.string.version)
        hint = null
    }

    private fun developer() {
        val tools = content.group(ui.getString(R.string.diagnostics))
        tools.entry(ui.getString(R.string.sources), "") {
            page = 5
            render()
        }
        content.txt(ui.getString(R.string.sources_help), 14, muted)
        content.group(ui.getString(R.string.settings)).toggle(
            ui.getString(R.string.developer),
            true,
        ) { on ->
            if (!on) {
                page = 3
                model.write("developer" to "0")
            }
        }
        content.txt(ui.getString(R.string.dev_off), 13, muted)
    }

    private fun sources() {
        val details =
            prefs.order().associateWith { i ->
                val panel = content.group(ui.metric(items[i]))
                panel.txt("", 14, ink).apply { setTextIsSelectable(true) }
            }
        watch { data, running, _ ->
            details.forEach { (i, v) ->
                val d = data[i]
                val text =
                    when {
                        prefs.str("hide$i") == "1" -> ui.getString(R.string.disabled)
                        !running -> ui.getString(R.string.idle)
                        d == null -> ui.getString(R.string.waiting)
                        else ->
                            d.display +
                                "    ·    " +
                                time.format(Date(d.timestamp)) +
                                "    ·    " +
                                (d.error?.let { ui.diagnostic(it) }
                                    ?: ui.getString(R.string.available)) +
                                "\n" +
                                ui.diagnostic(d.source)
                    }
                if (v.text.toString() != text) v.text = text
            }
        }
    }
}
