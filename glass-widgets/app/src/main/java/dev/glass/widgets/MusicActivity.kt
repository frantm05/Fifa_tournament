package dev.glass.widgets

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.media.MediaRouter2
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.glass.widgets.core.Box
import dev.glass.widgets.core.Shape
import java.util.concurrent.Executors

/**
 * The glass panel of the music player, opened from the record: the cover in colour and what a
 * widget cannot offer, above all the two sliders.
 */
class MusicActivity : PanelActivity() {
    private val reader = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var cover: ImageView
    private lateinit var title: TextView
    private lateinit var artist: TextView
    private lateinit var position: DotBar
    private lateinit var elapsed: TextView
    private lateinit var total: TextView
    private lateinit var prev: ImageView
    private lateinit var play: ImageView
    private lateinit var next: ImageView
    private lateinit var volume: DotBar
    private lateinit var outputIcon: ImageView
    private lateinit var outputName: TextView
    private lateinit var appIcon: ImageView
    private lateinit var appName: TextView

    private var now = Playing(linked = true)
    private var drawnCover: Int? = null
    private var drawnApp: String? = null
    private var drawnSpeech = false
    /** Until when the sliders wait for the player to follow the finger, instead of jumping back. */
    private var trustUntil = 0L
    private var wantOutput = false
    private var visible = false
    private var reading = false
    private val beat = Runnable { read() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Music.giveSeekingAnotherChance()
        setContentView(build())
        wantOutput = savedInstanceState == null && intent.getBooleanExtra(EXTRA_OUTPUT, false)
        show(now)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        wantOutput = intent.getBooleanExtra(EXTRA_OUTPUT, false)
        if (hasWindowFocus() && wantOutput) chooseOutput()
    }

    override fun onStart() {
        super.onStart()
        visible = true
        read()
    }

    override fun onStop() {
        visible = false
        ui.removeCallbacks(beat)
        super.onStop()
    }

    override fun onDestroy() {
        reader.shutdown()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && wantOutput) chooseOutput()   // Android shows the list of outputs only over a visible app
    }

    // ---------------------------------------------------------------- screen

    private fun build(): View {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, 16.dp.toFloat())
            }
            contentDescription = "Obal alba"
        }
        title = dots("", 24f).oneLine()
        artist = dots("", 15f, 0xCCFFFFFF.toInt()).oneLine()
        panel.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(cover, LinearLayout.LayoutParams(91.dp, 91.dp).apply { rightMargin = 15.dp })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(title)
                addView(artist, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 9.dp })
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
        })

        position = DotBar(this, 36).apply {
            contentDescription = "Místo ve skladbě"
            onMove = { value, done ->
                elapsed.text = time(value * 1000L)
                if (done) seek(value * 1000L)
            }
        }
        panel.addView(position, LinearLayout.LayoutParams(MATCH, 44.dp).apply { topMargin = 8.dp })
        elapsed = dots("0:00", 13f, 0xCCFFFFFF.toInt())
        total = dots("0:00", 13f, 0xCCFFFFFF.toInt())
        panel.addView(LinearLayout(this).apply {
            setPadding(7.dp, 0, 7.dp, 0)
            addView(elapsed, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(total)
        })

        prev = round("skip_prev_fill", 0x2BFFFFFF, "Předchozí skladba", 26) { command(Music.PREV) }
        play = round("play_fill", prefs.accent, "Přehrát", 28) { command(Music.PLAY) }
        next = round("skip_next_fill", 0x2BFFFFFF, "Další skladba", 26) { command(Music.NEXT) }
        panel.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER
            for (b in listOf(prev, play, next)) addView(b, LinearLayout.LayoutParams(66.dp, 66.dp).apply { if (b !== prev) leftMargin = 19.dp })
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 14.dp })

        volume = DotBar(this, 28).apply {
            contentDescription = "Hlasitost"
            onMove = { value, done ->
                trust()
                Music.setVolume(context, Music.controller(context), value, warn = done)
            }
        }
        panel.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(icon("speaker_low_fill"), LinearLayout.LayoutParams(26.dp, 26.dp))
            addView(volume, LinearLayout.LayoutParams(0, 48.dp, 1f).apply { leftMargin = 6.dp; rightMargin = 6.dp })
            addView(icon("speaker_high_fill"), LinearLayout.LayoutParams(26.dp, 26.dp))
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 10.dp })

        outputIcon = badge(); outputName = dots("", 13.5f).oneLine()
        appIcon = badge(); appName = dots("", 13.5f).oneLine()
        panel.addView(LinearLayout(this).apply {
            addView(pill(outputIcon, "OUTPUT", outputName) { chooseOutput() }, LinearLayout.LayoutParams(0, 62.dp, 1f).apply { rightMargin = 11.dp })
            addView(pill(appIcon, "OPEN", appName) { Music.openApp(this@MusicActivity); finish() }, LinearLayout.LayoutParams(0, 62.dp, 1f))
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 10.dp })
        // On a low screen the rows scroll inside the glass.
        val rows = ScrollView(this).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(panel) }
        return frame(glassPanel().apply { addView(rows, LinearLayout.LayoutParams(MATCH, WRAP)) }, Gravity.CENTER_VERTICAL)
    }

    private fun TextView.oneLine() = apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END }

    private fun icon(name: String) = ImageView(this).apply {
        setImageResource(Icons.id(context, name))
        setColorFilter(Color.WHITE)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun badge() = ImageView(this).apply {
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFF4F4F8.toInt()) }
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun pill(badge: ImageView, what: String, name: TextView, onClick: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply { cornerRadius = 100.dp.toFloat(); setColor(0x1FFFFFFF) }
        foreground = pressed()
        addView(badge, LinearLayout.LayoutParams(48.dp, 48.dp).apply { leftMargin = 7.dp; rightMargin = 9.dp })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(dots(what, 13.5f))
            addView(name, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 5.dp })
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = 12.dp })
        setOnClickListener { onClick() }
    }

    /** Draws a badge of 48 dp: an icon of the bundled set, or the app's own. */
    private fun ImageView.badgeIcon(name: String?, pkg: String? = null) {
        val side = 48.dp
        val p = Painter(context, prefs, null)
        setImageBitmap(p.layer(0, 0, side, side) {
            val disc = Box(0f, 0f, side.toFloat(), side.toFloat())
            val ink = p.inkOn(Slot.WHITE)
            if (name != null || pkg == null || !p.appIcon(pkg, disc, side * 0.48f, ink)) p.icon(name ?: "music_2_fill", disc.cx, disc.cy, side * 0.48f, ink)
        })
    }

    /** A few letters as large as the icon of a round button. */
    private fun words(s: String): Bitmap {
        val p = Painter(this, prefs, null)
        val w = 48.dp; val h = 26.dp
        return p.layer(0, 0, w, h) { p.centred(s, w / 2f, h / 2f, 16.dp.toFloat(), 0f, w.toFloat(), Color.WHITE) }
    }

    // ---------------------------------------------------------------- state

    /** Looks at the player several times a second while the panel is open; there is no cheaper way to be on time. */
    private fun read() {
        ui.removeCallbacks(beat)
        if (!visible || reading) return
        reading = true
        val app = applicationContext
        reader.execute {
            val state = Music.read(app)
            ui.post {
                reading = false
                if (!visible) return@post
                show(state)
                ui.postDelayed(beat, BEAT_MS)
            }
        }
    }

    private fun show(state: Playing) {
        now = state
        val t = state.track
        title.text = (t?.title ?: if (state.linked) "NOTHING PLAYING" else "CONNECT MUSIC").uppercase()
        artist.text = t?.artist.orEmpty().uppercase()
        artist.visibility = if (artist.text.isEmpty()) View.GONE else View.VISIBLE
        if (drawnCover != state.coverKey) {
            drawnCover = state.coverKey
            if (state.cover != null) cover.setImageBitmap(state.cover) else {
                val p = Painter(this, prefs, null)
                cover.setImageBitmap(p.layer(0, 0, 91.dp, 91.dp) {
                    p.flat(Box(-20f, -20f, 91.dp + 40f, 91.dp + 40f), Shape.ROUND, 0x6B000000)
                    p.icon("music_2_fill", 91.dp / 2f, 91.dp / 2f, 42.dp.toFloat(), 0xB0FFFFFF.toInt())
                })
            }
        }
        val settling = SystemClock.uptimeMillis() < trustUntil
        val at = state.positionAt(SystemClock.elapsedRealtime())
        // Switched off under the finger, it would never learn that the finger has left.
        if (!position.held) position.isEnabled = state.live && state.canSeek && state.length > 0 && Music.seekable(t?.pkg)
        if (!position.held && !settling) {
            position.max = (state.length / 1000).toInt()
            position.progress = if (state.live && state.length > 0) (at / 1000).toInt() else 0
            elapsed.text = if (state.live) time(at) else "0:00"
        }
        total.text = if (state.length > 0) time(state.length) else if (state.live) "LIVE" else "0:00"

        val speech = t?.podcast == true
        prev.alpha = if (state.live && (speech || state.canPrev)) 1f else 0.45f
        next.alpha = if (state.live && (speech || state.canNext)) 1f else 0.45f
        if (drawnSpeech != speech) {
            drawnSpeech = speech
            for ((button, icon, seconds) in listOf(Triple(prev, R.drawable.ic_skip_prev_fill, "-15 S"), Triple(next, R.drawable.ic_skip_next_fill, "+30 S"))) {
                button.scaleType = if (speech) ImageView.ScaleType.CENTER else ImageView.ScaleType.FIT_CENTER
                if (speech) button.setImageBitmap(words(seconds)) else button.setImageResource(icon)
            }
        }
        prev.contentDescription = if (speech) "O 15 sekund zpět" else "Předchozí skladba"
        next.contentDescription = if (speech) "O 30 sekund dál" else "Další skladba"
        play.setImageResource(if (state.playing) R.drawable.ic_pause_fill else R.drawable.ic_play_fill)
        play.contentDescription = if (state.playing) "Pozastavit" else "Přehrát"

        if (!volume.held && !settling) {
            volume.max = state.maxLevel
            volume.progress = state.level
        }
        if (outputIcon.tag != state.output) {
            outputIcon.tag = state.output
            outputIcon.badgeIcon(state.output.icon)
            outputName.text = (state.output.name ?: "PHONE").uppercase()
        }
        val pkg = Music.appAction(this, t?.pkg.takeIf { state.live }).removePrefix("app:")
        if (drawnApp != pkg) {
            drawnApp = pkg
            appIcon.badgeIcon(Music.icon(pkg), pkg)
            appName.text = Actions.label(this, "app:$pkg").uppercase()
        }
    }

    private fun time(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    // ---------------------------------------------------------------- actions

    private fun trust() { trustUntil = SystemClock.uptimeMillis() + 1200 }

    private fun command(what: String) {
        MusicWatch.tapped()
        if (!now.linked) Actions.run(this, "builtin:music_setup")
        else if (what == Music.PLAY && !now.live || !Music.command(this, what)) Music.wake(this)
        ui.removeCallbacks(beat)
        ui.postDelayed(beat, 150)
    }

    private fun seek(to: Long) {
        trust()
        Music.seek(this, to) { pkg ->
            if (visible) Toast.makeText(this, "${Actions.label(this, "app:$pkg")} nedovoluje posouvat skladbu z jiné aplikace. Posuň ji přímo tam.", Toast.LENGTH_LONG).show()
        }
    }

    /** Lets the user pick where the sound goes: the phone's own list, or the Bluetooth settings where there is none. */
    private fun chooseOutput() {
        wantOutput = false
        val shown = Build.VERSION.SDK_INT >= 34 && runCatching { MediaRouter2.getInstance(this).showSystemOutputSwitcher() }.getOrDefault(false)
        if (!shown && runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }.isFailure) {
            Toast.makeText(this, "Výběr výstupu se nepodařilo otevřít", Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        /** Set when the output button of the widget opened the panel: go straight to the list of outputs. */
        const val EXTRA_OUTPUT = "output"
        private const val BEAT_MS = 400L
    }
}
