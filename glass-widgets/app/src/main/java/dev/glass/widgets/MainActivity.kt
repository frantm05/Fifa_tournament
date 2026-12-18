package dev.glass.widgets

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Point
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import dev.glass.widgets.core.centerCrop
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/** Settings: wallpaper for the glass, colours, profile, weather place, buttons, setup help. */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var content: LinearLayout
    private val ui = Handler(Looper.getMainLooper())
    private val painter = Executors.newSingleThreadExecutor()
    private val applyLater = Runnable { applyChanges() }
    private var scrollY = 0

    private val Int.dp get() = (this * resources.displayMetrics.density).roundToInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        if (intent.getBooleanExtra(EXTRA_ASK_LOCATION, false)) prefs.askedLocation = false
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dp, 20.dp, 16.dp, 40.dp)
        }
        setContentView(ScrollView(this).apply {
            id = R.id.root
            fitsSystemWindows = true
            addView(content)
        })
        rebuild()
    }

    override fun onResume() {
        super.onResume()
        // The first time the weather wants the phone's position, ask for it right away.
        if (prefs.autoPlace && !Locator.allowed(this) && !prefs.askedLocation) {
            prefs.askedLocation = true
            askLocation()
        }
        thread {
            val backdrop = runCatching { Wallpaper.syncWithLiveWallpaper(this) }.getOrDefault(false)
            ui.post { if (backdrop) { updateWidgets(); rebuild() } }
        }
        locate()
    }

    private fun askLocation() = requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOCATION)

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_LOCATION) return
        rebuild()
        locate()
    }

    /** Reads the phone's position and, if it moved, fetches the weather for the new place. */
    private fun locate() {
        if (!prefs.autoPlace || !Locator.allowed(this)) return
        thread {
            val hadPlace = prefs.hasPlace
            val moved = runCatching { Locator.update(this, wait = true) }.getOrDefault(false)
            if (moved || prefs.weatherAt == 0L) runCatching { WeatherRepo.refresh(this, force = true) }
            ui.post {
                updateWidgets()
                if (moved || hadPlace != prefs.hasPlace) rebuild()
            }
        }
    }

    // ---------------------------------------------------------------- screen

    private fun rebuild() {
        val scroll = content.parent as ScrollView
        scrollY = scroll.scrollY
        content.removeAllViews()

        content.addView(text("Glass Widgets", 26f, Color.WHITE, bold = true))
        content.addView(text("Widgety z mléčného skla. Ikony i font jsou součástí aplikace, takže nemají jak zmizet.", 14f, MUTED).pad(top = 4, bottom = 14))

        Kind.values().forEachIndexed { i, kind -> content.addView(preview(kind, i)) }

        val live = Wallpaper.livePackage(this)
        val fromLive = Wallpaper.fromLive(this)
        val known = Wallpaper.installedKnown(this)
        section("Sklo a tapeta", when {
            fromLive -> "Živá tapeta rozpoznána ✓ Sklo se bere přímo z jejího obrazu, nic se nevybírá. Pohyb tapety pod sklem lehce prosvítá."
            known.isNotEmpty() -> "Máš nainstalovanou živou tapetu, kterou aplikace zná. Sklo jde brát přímo z jejího obrazu – tlačítkem níže."
            live != null -> "Máš živou tapetu, do které aplikace nevidí. Vyber screenshot prázdné plochy, ať má sklo z čeho být; bez něj je sklo čiré."
            else -> "Widget nevidí, co je pod ním. Vyber obrázek své tapety – nebo ještě lépe screenshot prázdné plochy (sedí pak na pixel). Z něj se vyrobí rozmazané sklo."
        })
        if (!fromLive) known.forEach { pkg ->
            content.addView(button("Brát sklo ze živé tapety (${Actions.label(this, "app:$pkg")})") {
                thread {
                    val ok = Wallpaper.useLiveWallpaper(this, pkg)
                    ui.post {
                        if (!ok) toast("Obraz tapety se nepodařilo načíst")
                        updateWidgets(); rebuild()
                    }
                }
            })
        }
        row(
            button(if (fromLive) "Vybrat vlastní obrázek" else "Vybrat obrázek") { pick(REQ_WALLPAPER) },
            button("Odebrat", enabled = Wallpaper.exists(this) && !fromLive) {
                Wallpaper.clear(this); applyChanges(); rebuild()
            },
        )
        if (live == null) {
            if (Wallpaper.exists(this)) {
                content.addView(button("Nastavit tento obrázek i jako tapetu") {
                    thread {
                        val ok = runCatching { Wallpaper.applyAsSystemWallpaper(this) }.getOrDefault(false)
                        ui.post { toast(if (ok) "Tapeta nastavena" else "Tapetu se nepodařilo nastavit") }
                    }
                })
            }
            content.addView(button("Vyzkoušet na ukázkové tapetě") {
                thread {
                    Wallpaper.store(this, Wallpaper.sample(this))
                    prefs.backdrop = "picked"
                    ui.post { updateWidgets(); rebuild() }
                }
            })
        }
        slider("Průhlednost skla (kolik tapety prosvítá)", prefs.clarity, 0, 100) { prefs.clarity = it; applyChanges() }
        slider("Rozmazání", prefs.blur, 0, 100) { prefs.blur = it; thread { Wallpaper.buildFrost(this); ui.post { applyChanges() } } }
        slider("Tón skla (tmavší ↔ mléčnější)", prefs.tone + 100, 0, 200) { prefs.tone = it - 100; applyChanges() }

        section("Hodiny",
            "Tečkové číslice překresluje aplikace každou minutu. Kdyby ti na telefonu zamrzaly (systém aplikaci zabil), zapni systémové číslice – ty kreslí přímo launcher a běží vždy.")
        content.addView(Switch(this).apply {
            text = "Systémové číslice místo tečkových"
            setTextColor(Color.WHITE)
            isChecked = prefs.systemClock
            setOnCheckedChangeListener { _, on -> prefs.systemClock = on; Ticker.schedule(context); applyChanges() }
        })

        section("Barva akcentu", null)
        content.addView(LinearLayout(this).apply {
            ACCENTS.forEach { color ->
                addView(View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(color)
                        if (color == prefs.accent) setStroke(3.dp, Color.WHITE)
                    }
                    setOnClickListener { prefs.accent = color; applyChanges(); rebuild() }
                }, LinearLayout.LayoutParams(40.dp, 40.dp).apply { rightMargin = 10.dp })
            }
        })

        section("Profil", null)
        field("Pozdrav", prefs.greeting) { prefs.greeting = it }
        field("Jméno", prefs.name) { prefs.name = it }
        content.addView(button("Vybrat profilovou fotku") { pick(REQ_AVATAR) })

        section("Počasí", when {
            !prefs.autoPlace && prefs.hasPlace -> "Místo: ${prefs.city}"
            !prefs.autoPlace -> "Zatím není vybrané místo."
            !Locator.allowed(this) -> "Počasí se řídí polohou telefonu, jen k ní aplikace ještě nemá přístup."
            prefs.hasPlace -> "Podle polohy telefonu (%.2f, %.2f). Stačí přibližná poloha; ven se posílá zaokrouhlená asi na kilometr, a jen službě s počasím.".format(prefs.lat, prefs.lon)
            else -> "Podle polohy telefonu – čekám na první zjištění polohy. Je zapnutá poloha v telefonu?"
        })
        content.addView(Switch(this).apply {
            text = "Brát místo z polohy telefonu"
            setTextColor(Color.WHITE)
            isChecked = prefs.autoPlace
            setOnCheckedChangeListener { _, on ->
                prefs.autoPlace = on
                if (on && !Locator.allowed(context)) askLocation() else { locate(); rebuild() }
            }
        })
        if (prefs.autoPlace) {
            if (!Locator.allowed(this)) {
                content.addView(button("Povolit polohu") { askLocation() })
            } else if (!Locator.allowedInBackground(this)) {
                content.addView(text("Poloha se teď obnovuje, když otevřeš tuto aplikaci nebo klepneš na widget. Aby se počasí přepnulo samo i cestou, povol polohu „Vždy“.", 13.5f, MUTED).pad(top = 6, bottom = 4))
                content.addView(button("Povolit polohu vždy") {
                    requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), REQ_LOCATION)
                })
            }
        } else {
            val city = EditText(this).apply {
                hint = "Město, např. Praha"
                setSingleLine()
                setTextColor(Color.WHITE); setHintTextColor(MUTED)
            }
            row(city, button("Hledat") { searchCity(city.text.toString().trim()) }, weights = floatArrayOf(1f, 0f))
        }
        content.addView(text("Jednotky teploty, pořadí data a 12/24hodinový čas se berou z nastavení telefonu.", 13f, MUTED).pad(top = 8))

        section("Tlačítka", "Klepni na řádek a změň aplikaci, ikonu nebo styl.")
        Prefs.SLOT_KEYS.forEach { content.addView(slotRow(it)) }

        section("Přidat na plochu",
            "Po přidání na widget jednou klepni – tím zjistí, kde na ploše leží: sklo se zarovná s tapetou a každá dlaždice pak reaguje na dotek zvlášť. Po přesunutí widgetu stačí klepnout na kteroukoli dlaždici.")
        val mgr = AppWidgetManager.getInstance(this)
        listOf(Kind.CLOCK to "Hodiny, datum, počasí", Kind.INFO to "Síť, baterie, profil", Kind.DOCK to "Dock a hledání").forEach { (kind, label) ->
            content.addView(button("＋ $label") {
                if (mgr.isRequestPinAppWidgetSupported) {
                    mgr.requestPinAppWidget(ComponentName(this, Widgets.PROVIDERS.getValue(kind)), null, null)
                } else {
                    toast("Přidej widget ručně: podrž prst na ploše → Widgety → Glass Widgets")
                }
            })
        }
        content.addView(button("Znovu zarovnat sklo u všech widgetů") {
            prefs.clearAllCals(); updateWidgets(); toast("Klepni jednou na každý widget")
        })

        section("Spolehlivost na HyperOS",
            "Aby hodiny, počasí a baterie běžely včas i po tom, co systém aplikaci uklidí, povol jí automatické spouštění a vypni pro ni omezení baterie.")
        content.addView(button("Automatické spouštění") {
            open(Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")), appDetails())
        })
        content.addView(button("Omezení baterie pro tuto aplikaci") {
            open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), appDetails())
        })

        content.addView(text("Ikony: Phosphor · Počasí: Open-Meteo", 12f, MUTED).pad(top = 28))
        scroll.post { scroll.scrollTo(0, scrollY) }
    }

    /** A live copy of the widget on top of the piece of wallpaper it would cover. */
    private fun preview(kind: Kind, index: Int): View {
        val w = resources.displayMetrics.widthPixels - 32.dp
        val h = (w * 0.47f).roundToInt()
        val host = FrameLayout(this)
        host.background = placeholder()
        host.clipToOutline = true
        host.layoutParams = LinearLayout.LayoutParams(w, h).apply { bottomMargin = 12.dp }
        paintPreview(host, kind, index, w, h)
        return host
    }

    private fun placeholder() = GradientDrawable(
        GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF7A1C16.toInt(), 0xFF2A0907.toInt()))

    /** Painting takes a while with a large wallpaper, so it stays off the main thread. */
    private fun paintPreview(host: FrameLayout, kind: Kind, index: Int, w: Int, h: Int) {
        val app = applicationContext
        painter.execute {
            val screen = Wallpaper.screen(app)
            val cal = Cal(16.dp, (screen.y * (0.14f + 0.2f * index)).roundToInt(), w, h, 0, 0)
            val backdrop = Wallpaper.region(app, Rect(cal.x, cal.y, cal.x + w, cal.y + h))
            val rv = WidgetRenderer.build(app, kind, -1, cal.takeIf { backdrop != null }, Point(w, h), interactive = false)
            ui.post {
                if (isDestroyed) return@post
                host.background = if (backdrop != null) BitmapDrawable(resources, backdrop) else placeholder()
                host.removeAllViews()
                host.addView(rv.apply(app, host))
            }
        }
    }

    // ---------------------------------------------------------------- actions

    /** Repaints the widgets on the home screen, off the main thread. */
    private fun updateWidgets() {
        val app = applicationContext
        painter.execute { Widgets.updateAll(app) }
    }

    private fun applyChanges() {
        updateWidgets()
        // Refresh only the previews; rebuilding everything would drop the keyboard.
        Kind.values().forEachIndexed { i, kind ->
            val host = content.getChildAt(FIRST_PREVIEW + i) as? FrameLayout ?: return@forEachIndexed
            paintPreview(host, kind, i, host.layoutParams.width, host.layoutParams.height)
        }
    }

    private fun pick(request: Int) {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), request)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        thread {
            val ok = runCatching {
                if (requestCode == REQ_WALLPAPER) Wallpaper.import(this, uri) else importAvatar(uri)
            }.isSuccess
            ui.post {
                if (!ok) toast("Obrázek se nepodařilo načíst")
                updateWidgets()
                rebuild()
            }
        }
    }

    private fun importAvatar(uri: Uri) {
        val size = 320
        val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val s = size.toFloat() / minOf(info.size.width, info.size.height)
            if (s < 1f) d.setTargetSize((info.size.width * s).roundToInt().coerceAtLeast(1), (info.size.height * s).roundToInt().coerceAtLeast(1))
        }
        val crop = centerCrop(bmp.width, bmp.height, 1, 1)
        val square = Bitmap.createBitmap(bmp, crop.x.toInt(), crop.y.toInt(), crop.w.toInt().coerceAtLeast(1), crop.h.toInt().coerceAtLeast(1))
        Painter.avatarFile(this).outputStream().use { square.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun searchCity(query: String) {
        if (query.isEmpty()) return
        toast("Hledám…")
        thread {
            val places = runCatching { WeatherRepo.search(query) }.getOrNull()
            ui.post {
                when {
                    places == null -> toast("Hledání selhalo – zkontroluj připojení")
                    places.isEmpty() -> toast("Nic nenalezeno")
                    else -> AlertDialog.Builder(this)
                        .setTitle("Vyber místo")
                        .setItems(places.map { "${it.name} – ${it.detail}" }.toTypedArray()) { _, i ->
                            val p = places[i]
                            prefs.autoPlace = false
                            prefs.city = p.name; prefs.lat = p.lat; prefs.lon = p.lon; prefs.weatherAt = 0
                            thread {
                                runCatching { WeatherRepo.refresh(this, force = true) }
                                ui.post { updateWidgets(); rebuild() }
                            }
                        }.show()
                }
            }
        }
    }

    private fun slotRow(key: String): View {
        val slot = prefs.slot(key)
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = card()
            setPadding(14.dp, 12.dp, 14.dp, 12.dp)
            addView(ImageView(context).apply {
                setImageResource(Icons.id(context, slot.icon))
                imageTintList = ColorStateList.valueOf(Color.WHITE)
            }, LinearLayout.LayoutParams(26.dp, 26.dp).apply { rightMargin = 14.dp })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(Prefs.SLOT_NAMES.getValue(key), 15f, Color.WHITE))
                addView(text("${Actions.label(context, slot.action)} · ${STYLE_NAMES.getValue(slot.style)}", 13f, MUTED))
            })
            setOnClickListener {
                AlertDialog.Builder(context).setTitle(Prefs.SLOT_NAMES.getValue(key))
                    .setItems(arrayOf("Změnit aplikaci", "Změnit ikonu", "Styl: ${STYLE_NAMES.getValue(slot.style)} → další")) { _, which ->
                        when (which) {
                            0 -> pickApp(key)
                            1 -> pickIcon(key)
                            else -> {
                                val next = Slot.STYLES[(Slot.STYLES.indexOf(slot.style) + 1) % Slot.STYLES.size]
                                saveSlot(key, slot.copy(style = next))
                            }
                        }
                    }.show()
            }
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = 8.dp }
        }
    }

    private fun saveSlot(key: String, slot: Slot) {
        prefs.setSlot(key, slot)
        updateWidgets()
        rebuild()
    }

    private fun pickApp(key: String) {
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcher, 0)
            .map { it.loadLabel(pm).toString() to "app:${it.activityInfo.packageName}" }
            .distinctBy { it.second }.sortedBy { it.first.lowercase() }
        val all = Actions.BUILTINS.map { it.value to it.key } + apps
        AlertDialog.Builder(this).setTitle("Co má tlačítko otevřít")
            .setItems(all.map { it.first }.toTypedArray()) { _, i ->
                saveSlot(key, prefs.slot(key).copy(action = all[i].second))
            }.show()
    }

    private fun pickIcon(key: String) {
        val grid = GridView(this).apply {
            numColumns = 6
            setPadding(12.dp, 12.dp, 12.dp, 12.dp)
            adapter = object : BaseAdapter() {
                override fun getCount() = Icons.PICKABLE.size
                override fun getItem(position: Int) = Icons.PICKABLE[position]
                override fun getItemId(position: Int) = position.toLong()
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                    ((convertView as? ImageView) ?: ImageView(context).apply {
                        layoutParams = ViewGroup.LayoutParams(MATCH, 52.dp)
                        setPadding(12.dp, 12.dp, 12.dp, 12.dp)
                        imageTintList = ColorStateList.valueOf(Color.WHITE)
                    }).apply { setImageResource(Icons.id(context, Icons.PICKABLE[position])) }
            }
        }
        val dialog = AlertDialog.Builder(this).setTitle("Ikona").setView(grid).create()
        grid.setOnItemClickListener { _, _, position, _ ->
            dialog.dismiss()
            saveSlot(key, prefs.slot(key).copy(icon = Icons.PICKABLE[position]))
        }
        dialog.show()
    }

    private fun appDetails() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))

    private fun open(vararg intents: Intent) {
        for (i in intents) if (runCatching { startActivity(i) }.isSuccess) return
        toast("Tohle nastavení se nepodařilo otevřít")
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    // ---------------------------------------------------------------- view helpers

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun View.pad(top: Int = 0, bottom: Int = 0) = apply { setPadding(paddingLeft, top.dp, paddingRight, bottom.dp) }

    private fun card() = GradientDrawable().apply { setColor(getColor(R.color.card)); cornerRadius = 14.dp.toFloat() }

    private fun section(title: String, note: String?) {
        content.addView(text(title, 18f, Color.WHITE, bold = true).pad(top = 26, bottom = 6))
        if (note != null) content.addView(text(note, 13.5f, MUTED).pad(bottom = 10))
    }

    private fun button(label: String, enabled: Boolean = true, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        isEnabled = enabled
        setOnClickListener { onClick() }
    }

    private fun row(vararg views: View, weights: FloatArray? = null) {
        content.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            views.forEachIndexed { i, v ->
                val weight = weights?.get(i) ?: 1f
                addView(v, LinearLayout.LayoutParams(if (weight > 0) 0 else WRAP, WRAP, weight))
            }
        })
    }

    private fun slider(label: String, value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
        content.addView(text(label, 14f, Color.WHITE).pad(top = 12))
        content.addView(SeekBar(this).apply {
            this.min = min; this.max = max; progress = value
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {}
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) = onChange(s.progress)
            })
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 6.dp })
    }

    private fun field(label: String, value: String, onChange: (String) -> Unit) {
        content.addView(text(label, 13f, MUTED).pad(top = 8))
        content.addView(EditText(this).apply {
            setText(value)
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            setTextColor(Color.WHITE)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    onChange(s.toString())
                    ui.removeCallbacks(applyLater)
                    ui.postDelayed(applyLater, 500)
                }
            })
        })
    }

    companion object {
        /** Set when the weather tile opens the settings: ask for the location again. */
        const val EXTRA_ASK_LOCATION = "ask_location"

        /** Index of the first preview in [content]: it follows the title and the intro line. */
        private const val FIRST_PREVIEW = 2
        private const val REQ_WALLPAPER = 1
        private const val REQ_AVATAR = 2
        private const val REQ_LOCATION = 3
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val MUTED = 0xFFA0A0A8.toInt()
        private val STYLE_NAMES = mapOf(Slot.GLASS to "sklo", Slot.ACCENT to "akcent", Slot.WHITE to "bílá")
        private val ACCENTS = listOf(
            0xFFCC3228.toInt(), 0xFFE8622C.toInt(), 0xFFE0A526.toInt(), 0xFF3FA65B.toInt(),
            0xFF2F8FD8.toInt(), 0xFF6C5CE7.toInt(), 0xFFD6408A.toInt(),
        )
    }
}
