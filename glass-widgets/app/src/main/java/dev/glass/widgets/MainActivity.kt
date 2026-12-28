package dev.glass.widgets

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetHostView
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
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import dev.glass.widgets.core.centerCrop
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/** Settings: wallpaper for the glass, colours, profile, weather place, buttons, setup help. */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var content: LinearLayout
    private val ui = Handler(Looper.getMainLooper())
    private val painter = Executors.newSingleThreadExecutor()
    /** Section titles and their headings, for the shortcuts at the top. */
    private val sections = mutableListOf<Pair<String, View>>()
    private val applyLater = Runnable { applyChanges() }
    private var scrollY = 0

    private val Int.dp get() = (this * resources.displayMetrics.density).roundToInt()

    /** The shopping list as its preview shows it. */
    private var shownItems: List<ShopItem>? = null
    /** Whether this screen was last drawn with access to what is playing. */
    private var shownLinked = false
    /** The section to scroll to once it is there. */
    private var goTo: String? = null
    /** The user came for one section and is not to be asked about anything else. */
    private var cameForSection = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        if (intent.getBooleanExtra(EXTRA_ASK_LOCATION, false)) prefs.askedLocation = false
        if (savedInstanceState == null) goTo = intent.getStringExtra(EXTRA_SECTION)
        cameForSection = goTo != null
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        goTo = intent.getStringExtra(EXTRA_SECTION) ?: return
        cameForSection = true
        rebuild()
    }

    override fun onStop() {
        cameForSection = false
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        MusicWatch.start(this)
        // The first time the weather wants the phone's position, ask for it right away.
        if (prefs.autoPlace && !Locator.allowed(this) && !prefs.askedLocation && !cameForSection) {
            prefs.askedLocation = true
            askLocation()
        }
        thread {
            val backdrop = runCatching { Wallpaper.syncWithLiveWallpaper(this) }.getOrDefault(false)
            ui.post { if (backdrop) { updateWidgets(); rebuild() } }
        }
        locate()
        // The list may have changed in the panel or on the home screen; its preview shows the same one.
        if (Shopping.items(this) != shownItems) {
            shownItems = Shopping.items(this)
            refreshPreviews(Kind.SHOPPING)
        }
        if (Music.allowed(this) != shownLinked) {
            // Back from the phone's settings with the access switched on (or off).
            if (!shownLinked) toast("Přehrávač je propojený ✓")
            goTo = MUSIC
            updateWidgets()
            rebuild()
        } else refreshPreviews(Kind.MUSIC)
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
        shownItems = Shopping.items(this)
        shownLinked = Music.allowed(this)
        val scroll = content.parent as ScrollView
        scrollY = scroll.scrollY
        content.removeAllViews()

        content.addView(text("Glass Widgets", 26f, Color.WHITE, bold = true))
        content.addView(text("Widgety z mléčného skla. Ikony i font jsou součástí aplikace, takže nemají jak zmizet.", 14f, MUTED).pad(top = 4, bottom = 14))

        Kind.values().forEachIndexed { i, kind -> content.addView(preview(kind, i)) }

        // Shortcuts to the sections below; filled in as the sections are added.
        sections.clear()
        val jumps = LinearLayout(this)
        content.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(jumps)
        })

        section("Profil", "Pozdrav, jméno a fotka na dlaždici profilu. Co se po klepnutí na ni otevře, nastavíš hned níže.")
        field("Pozdrav", prefs.greeting) { prefs.greeting = it }
        field("Jméno", prefs.name) { prefs.name = it }
        content.addView(button("Vybrat profilovou fotku") { pick(REQ_AVATAR) })

        section("Co se otevře po klepnutí", "Každou dlaždici jde nasměrovat na jinou aplikaci. Hledání otevírá tvůj výchozí prohlížeč${Actions.defaultBrowser(this)?.let { " (${Actions.label(this, "app:$it")})" } ?: ""}.")
        Prefs.TILE_NAMES.keys.forEach { content.addView(tileRow(it)) }

        section("Kulatá tlačítka", "Klepni na řádek a změň aplikaci, ikonu nebo styl.")
        Prefs.SLOT_KEYS.forEach { content.addView(slotRow(it)) }

        section("Nákupní seznam", "Klepnutí na položku ji odškrtne přímo na ploše. Plus přidá další, mikrofon diktuje, košík otevře celý seznam k úpravám. Množství se píše rovnou za název (jogurt 4 ks), víc položek oddělíš čárkou. Seznam zůstává jen v tvém telefonu (a v jeho záloze, pokud ji máš zapnutou).")
        content.addView(button("Otevřít nákupní seznam") { Actions.run(this, "builtin:shopping") })

        musicSection()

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
        content.addView(button("Formát data: ${dateLabel(prefs.dateMode)}") {
            val modes = listOf(Region.AUTO) + Region.DATE_PATTERNS.keys
            AlertDialog.Builder(this).setTitle("Formát data")
                .setItems(modes.map(::dateLabel).toTypedArray()) { _, i -> prefs.dateMode = modes[i]; updateWidgets(); rebuild() }.show()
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
        content.addView(button("Jednotky: ${unitLabel(prefs.unitMode)}") {
            val modes = listOf(Region.AUTO, "C", "F")
            AlertDialog.Builder(this).setTitle("Jednotky teploty")
                .setItems(modes.map(::unitLabel).toTypedArray()) { _, i ->
                    prefs.unitMode = modes[i]
                    updateWidgets(); rebuild()
                    thread { runCatching { WeatherRepo.refresh(this) }; updateWidgets() }
                }.show()
        })
        content.addView(text("„Automaticky“ se řídí zemí, kde telefon používáš (podle SIM karty), ne jazykem telefonu. 12/24hodinový čas se bere z nastavení telefonu.", 13f, MUTED).pad(top = 8))

        section("Přidat na plochu",
            "Po přidání na widget jednou klepni – tím zjistí, kde na ploše leží: sklo se zarovná s tapetou a každá dlaždice pak reaguje na dotek zvlášť. Po přesunutí widgetu stačí klepnout na kteroukoli dlaždici, u nákupního seznamu na košík, mikrofon nebo plus.")
        val mgr = AppWidgetManager.getInstance(this)
        listOf(Kind.CLOCK to "Hodiny, datum, počasí", Kind.INFO to "Síť, baterie, profil", Kind.DOCK to "Dock a hledání", Kind.SHOPPING to "Nákupní seznam", Kind.MUSIC to "Přehrávač hudby").forEach { (kind, label) ->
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
            "Aby hodiny, počasí a baterie běžely včas a nákupní seznam i přehrávač reagovaly i po tom, co systém aplikaci uklidí, povol jí automatické spouštění a vypni pro ni omezení baterie.")
        content.addView(button("Automatické spouštění") {
            open(Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")), appDetails())
        })
        content.addView(button("Omezení baterie pro tuto aplikaci") {
            open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), appDetails())
        })

        sections.forEach { (title, view) ->
            jumps.addView(TextView(this).apply {
                text = JUMP_NAMES[title] ?: title
                textSize = 13.5f
                setTextColor(Color.WHITE)
                background = card()
                setPadding(14.dp, 9.dp, 14.dp, 9.dp)
                setOnClickListener { scroll.smoothScrollTo(0, view.top - 8.dp) }
            }, LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = 8.dp })
        }

        content.addView(text("Ikony: Phosphor · Počasí: Open-Meteo", 12f, MUTED).pad(top = 28))
        val section = goTo?.let { title -> sections.firstOrNull { it.first == title }?.second }
        goTo = null
        scroll.post { scroll.scrollTo(0, section?.let { it.top - 8.dp } ?: scrollY) }
    }

    /** The music player: what it needs, step by step until the access is on, and then what it can do. */
    private fun musicSection() {
        if (Music.allowed(this)) {
            section(MUSIC, "Propojeno ✓ Widget ukazuje a ovládá to, co právě hraje – ${Actions.label(this, prefs.action("music_app"))} i jiné přehrávače. Klepnutí na desku otevře panel s posuvníkem skladby a hlasitosti.")
            content.addView(button("Otevřít panel přehrávače") { Actions.run(this, "builtin:music") })
            content.addView(button("Odpojit přehrávač") { openAccess() })
            return
        }
        section(MUSIC, "Aby widget viděl, co hraje, potřebuje v Androidu „přístup k oznámením“ – jinou cestu k přehrávání systém aplikacím nedává. Samotná oznámení aplikace nečte: v nastavení má všechny jejich druhy vypnuté. Údaje o skladbách z telefonu neodcházejí.")
        step("1", "Otevři přístup a zapni ho pro Glass Widgets. Android přitom vypíše, že aplikace bude moct číst oznámení a odpovídat na ně. Je to jeho obecný text pro tohle povolení. Po zapnutí uvidíš, že u všech druhů oznámení zůstalo políčko prázdné.")
        content.addView(button("Povolit přístup k přehrávání") { openAccess() })
        step("2", "Nejde zapnout, nebo se ukáže „Omezené nastavení“? U aplikací nainstalovaných mimo Obchod Play je to běžné. Zavři hlášku, otevři informace o aplikaci a vpravo nahoře v nabídce ⋮ (na Xiaomi může být až dole na stránce) klepni na „Povolit omezená nastavení“.")
        content.addView(button("Informace o aplikaci") { open(appDetails()) })
        step("3", "Vrať se ke kroku 1 a přístup zapni. Položka v nabídce ⋮ se objeví až potom, co ho poprvé zkusíš zapnout.")
    }

    private fun step(number: String, what: String) = content.addView(text("$number.  $what", 14f, Color.WHITE).pad(top = 10, bottom = 4))

    private fun openAccess() = open(
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, Music.listener(this).flattenToString()),
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
    )

    /** A live copy of the widget on top of the piece of wallpaper it would cover. */
    private fun preview(kind: Kind, index: Int): View {
        val w = resources.displayMetrics.widthPixels - 32.dp
        val h = (w * if (kind.tall) 1.07f else 0.47f).roundToInt()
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
            val cal = Cal(16.dp, (screen.y * if (kind.tall) 0.16f else 0.14f + 0.2f * index).roundToInt(), w, h, 0, 0)
            val backdrop = Wallpaper.region(app, Rect(cal.x, cal.y, cal.x + w, cal.y + h))
            val rv = WidgetRenderer.build(app, kind, -1, cal.takeIf { backdrop != null }, Point(w, h), interactive = false)
            ui.post {
                if (isDestroyed) return@post
                host.background = if (backdrop != null) BitmapDrawable(resources, backdrop) else placeholder()
                host.removeAllViews()
                host.addView(rv.apply(app, AppWidgetHostView(app)))   // the rows of a list are only filled in for a widget host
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
        refreshPreviews()   // only them; rebuilding everything would drop the keyboard
    }

    private fun refreshPreviews(only: Kind? = null) {
        Kind.values().forEachIndexed { i, kind ->
            if (only != null && kind != only) return@forEachIndexed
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
                            0 -> pickApp(Prefs.SLOT_NAMES.getValue(key)) { saveSlot(key, prefs.slot(key).copy(action = it)) }
                            1 -> pickIcon { saveSlot(key, prefs.slot(key).copy(icon = it)) }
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

    /** A fixed tile: what a tap on it opens, and for the search bar's buttons also the icon. */
    private fun tileRow(key: String): View {
        val name = Prefs.TILE_NAMES.getValue(key)
        val hasIcon = key in Prefs.ICON_TILES
        return LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = card()
            setPadding(14.dp, 12.dp, 14.dp, 12.dp)
            if (hasIcon) addView(ImageView(context).apply {
                setImageResource(Icons.id(context, Actions.iconFor(prefs, key)))
                imageTintList = ColorStateList.valueOf(Color.WHITE)
            }, LinearLayout.LayoutParams(26.dp, 26.dp).apply { rightMargin = 14.dp })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(name, 15f, Color.WHITE))
                addView(text(Actions.label(context, prefs.action(key)), 13f, MUTED))
            })
            setOnClickListener {
                val setAction = { pickApp(name, appsOnly = key == "music_app") { prefs.setAction(key, it); updateWidgets(); rebuild() } }
                if (!hasIcon) setAction() else AlertDialog.Builder(context).setTitle(name)
                    .setItems(arrayOf("Změnit, co se otevře", "Změnit ikonu")) { _, which ->
                        if (which == 0) setAction() else pickIcon { prefs.setIcon(key, it); updateWidgets(); rebuild() }
                    }.show()
            }
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = 8.dp }
        }
    }

    private fun unitLabel(mode: String) = when (mode) {
        "C" -> "°C"
        "F" -> "°F"
        else -> "Automaticky (teď ${if (Region.fahrenheit(mode, Region.country(this))) "°F" else "°C"})"
    }

    private fun dateLabel(mode: String): String {
        val sample = SimpleDateFormat(Region.datePattern(mode, Region.country(this)), Locale.getDefault()).format(Date())
        return if (mode == Region.AUTO) "Automaticky podle země ($sample)" else sample
    }

    private fun pickApp(title: String, appsOnly: Boolean = false, onPick: (String) -> Unit) {
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcher, 0)
            .map { it.loadLabel(pm).toString() to "app:${it.activityInfo.packageName}" }
            .distinctBy { it.second }.sortedBy { it.first.lowercase() }
        val all = (if (appsOnly) emptyList() else Actions.BUILTINS.map { it.value to it.key }) + apps
        AlertDialog.Builder(this).setTitle("$title – co otevřít")
            .setItems(all.map { it.first }.toTypedArray()) { _, i -> onPick(all[i].second) }.show()
    }

    private fun pickIcon(onPick: (String) -> Unit) {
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
            onPick(Icons.PICKABLE[position])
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
        val heading = text(title, 18f, Color.WHITE, bold = true).pad(top = 26, bottom = 6)
        sections += title to heading
        content.addView(heading)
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

        /** The title of the section to open the settings on. */
        const val EXTRA_SECTION = "section"
        const val MUSIC = "Přehrávač hudby"

        /** Short names of the sections for the shortcuts at the top. */
        val JUMP_NAMES = mapOf(
            "Co se otevře po klepnutí" to "Klepnutí", "Kulatá tlačítka" to "Tlačítka", "Sklo a tapeta" to "Sklo",
            "Nákupní seznam" to "Nákup", MUSIC to "Hudba",
            "Barva akcentu" to "Barva", "Přidat na plochu" to "Přidat widget", "Spolehlivost na HyperOS" to "HyperOS",
        )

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
