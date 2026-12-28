package dev.glass.widgets

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.widget.RemoteViews
import dev.glass.widgets.core.Box
import dev.glass.widgets.core.RecordLayout
import dev.glass.widgets.core.Shape
import java.lang.ref.SoftReference
import kotlin.math.cos
import kotlin.math.sin

/** What is special about the music widget: a record with the cover in dots, and dots that light up as the song goes. */
class MusicView(private val ctx: Context, private val l: RecordLayout, val now: Playing = Music.read(ctx)) {
    private val idle = !now.live
    private val dots = now.dots(SystemClock.elapsedRealtime())
    private val pkg = Music.appAction(ctx, now.track?.pkg.takeIf { now.live }).removePrefix("app:")

    private fun white(alpha: Float) = Color.argb((255 * alpha).toInt(), 255, 255, 255)

    /** Buttons that cannot do anything now are dimmed. */
    private fun ink(works: Boolean) = white(if (idle || !works) 0.45f else 1f)

    private val title: String
    private val subtitle: String
    init {
        val t = now.track
        when {
            !now.linked -> { title = "CONNECT MUSIC"; subtitle = "TAP TO SET UP" }
            t == null -> { title = "NOTHING PLAYING"; subtitle = Actions.label(ctx, "app:$pkg").takeIf { !it.contains(pkg) } ?: "TAP PLAY TO START" }
            else -> { title = t.title; subtitle = t.artist.ifEmpty { Actions.label(ctx, "app:${t.pkg}") } }
        }
    }

    /** Every piece says what its picture depends on, so that pausing does not repaint the discs. */
    fun pieces(): List<Piece> {
        val speech = now.track?.podcast == true
        return listOf(
            Piece("music", l.dial, Shape.CIRCLE, { castShadow(l.dial, Shape.CIRCLE) },
                same = listOf(now.coverKey, now.linked, idle, now.playing, speech), says = "Přehrávač, otevře ovládání") {
                glass(l.dial, Shape.CIRCLE)
                flat(l.cover.inset(-8f * l.u), Shape.CIRCLE, 0x6B000000)
                grooves(now.cover ?: symbol(if (speech) "podcast_fill" else "music_2_fill"), l.cover, white(if (idle) 0.36f else if (now.playing) 0.96f else 0.66f))
                for (i in 0 until RecordLayout.DOTS) {
                    val a = Math.toRadians(-90.0 + 360.0 * i / RecordLayout.DOTS)
                    dot(l.dial.cx + RecordLayout.RING_R * l.u * cos(a).toFloat(), l.dial.cy + RecordLayout.RING_R * l.u * sin(a).toFloat(), 10.8f * l.u, 0x47FFFFFF)
                }
            },
            Piece(APP, l.app, Shape.CIRCLE, { castShadow(l.app, Shape.CIRCLE) }, light = !idle,
                same = listOf(pkg, idle), says = "Otevřít ${Actions.label(ctx, "app:$pkg")}") {
                if (idle) glass(l.app, Shape.CIRCLE) else disc(l.app, Slot.WHITE, onTile = false)
                val color = if (idle) ink(false) else inkOn(Slot.WHITE)
                val icon = Music.icon(pkg)
                if (icon != null || !appIcon(pkg, l.app, l.d * 0.48f, color)) icon(icon ?: "music_2_fill", l.app.cx, l.app.cy, l.d * 0.48f, color)
            },
            button(OUTPUT, l.output, now.output.icon, "Zvuk hraje: ${now.output.name ?: "telefon"}, vybrat jiný výstup"),
            button(LOUDER, l.louder, "speaker_high_fill", "Hlasitěji", nudge = 0.008f),
            button(QUIETER, l.quieter, "speaker_low_fill", "Tišeji", nudge = 0.07f),
            Piece(TITLE, l.title, Shape.PILL, { castShadow(l.title, Shape.PILL) },
                same = listOf(title, subtitle, idle), says = if (now.linked) "$title, $subtitle, otevře ovládání" else "Propojit přehrávač s hudbou") {
                glass(l.title, Shape.PILL)
                val room = l.title.w - 124f * l.u
                val soft = if (idle && now.linked) 0.72f else 1f
                centred(title, l.title.cx, l.title.cy - 23f * l.u, 68f * l.u, 44f * l.u, room, white(soft))
                centred(subtitle, l.title.cx, l.title.cy + 36f * l.u, 40f * l.u, 34f * l.u, room - 40f * l.u, white(soft * 0.85f))
            },
            skip(PREV, l.prev, "skip_prev_fill", "-15 S", speech, now.canPrev, if (speech) "O 15 sekund zpět" else "Předchozí skladba"),
            Piece(PLAY, l.play, Shape.PILL, { castShadow(l.play, Shape.PILL) }, same = now.playing, says = if (now.playing) "Pozastavit" else "Přehrát") {
                accentPill(l.play)
                icon(if (now.playing) "pause_fill" else "play_fill", l.play.cx, l.play.cy, l.d * 0.42f)
            },
            skip(NEXT, l.next, "skip_next_fill", "+30 S", speech, now.canNext, if (speech) "O 30 sekund dál" else "Další skladba"),
        )
    }

    private fun button(key: String, box: Box, icon: String, says: String, nudge: Float = 0f) =
        Piece(key, box, Shape.CIRCLE, { castShadow(box, Shape.CIRCLE) }, same = icon, says = says) {
            glass(box, Shape.CIRCLE)
            // The ink of a loudspeaker without its waves does not sit in the middle of the icon.
            icon(icon, box.cx + l.d * 0.40f * nudge, box.cy, l.d * 0.40f)
        }

    private fun skip(key: String, box: Box, icon: String, seconds: String, speech: Boolean, works: Boolean, says: String) =
        Piece(key, box, Shape.CIRCLE, { castShadow(box, Shape.CIRCLE) }, same = listOf(speech, idle, works), says = says) {
            glass(box, Shape.CIRCLE)
            if (speech) centred(seconds, box.cx, box.cy, 44f * l.u, 0f, box.w, ink(true)) else icon(icon, box.cx, box.cy, l.d * 0.40f, ink(works))
        }

    /** An icon as a picture for the record, when there is no cover. */
    private fun symbol(name: String): Bitmap = Painter(ctx, Prefs(ctx), null).run {
        layer(0, 0, 420, 420) { flat(Box(-10f, -10f, 440f, 440f), Shape.ROUND, Color.BLACK); icon(name, 210f, 210f, 250f) }
    }

    /** The bed and the unlit beads of the volume, in the layer under all pieces. */
    fun drawBase(p: Painter) {
        val r = RecordLayout.BEADS_R * l.u
        p.slot(l.dial.cx, l.dial.cy, r, RecordLayout.SPREAD, 34f * l.u, 0x57000000)
        for (i in 0 until RecordLayout.BEADS) {
            val a = Math.toRadians(RecordLayout.SPREAD - 2.0 * RecordLayout.SPREAD * i / (RecordLayout.BEADS - 1))
            p.dot(l.dial.cx + r * cos(a).toFloat(), l.dial.cy + r * sin(a).toFloat(), 11f * l.u, 0x59FFFFFF)
        }
    }

    private val ringAlpha = if (now.playing) 255 else 191

    /** Paints the lit dots into the picture of a widget that has not been placed yet. */
    fun drawLights(p: Painter) {
        p.drawable(R.drawable.music_ring, l.dial, dots, ringAlpha)
        p.drawable(R.drawable.music_volume, l.volume, now.beads)
    }

    /** Lights the dots of a placed widget. */
    fun setLights(rv: RemoteViews) {
        setLights(rv, dots, now.beads)
        rv.setInt(R.id.music_ring, "setImageAlpha", ringAlpha)
    }

    fun remember() = MusicWatch.painted(now, dots)

    /** What a tap on [key] does: the buttons act in place; what opens something has to be an activity. */
    fun tap(id: Int, key: String): PendingIntent? {
        val volume = key == LOUDER || key == QUIETER
        if (volume && VolumeLock.locked(ctx)) return null
        if (!volume && !(key in TRANSPORT && now.live)) return null
        val service = volume && Build.VERSION.SDK_INT >= 37
        val intent = Intent(ctx, if (service) VolumeService::class.java else MusicReceiver::class.java)
            .setData(Uri.parse("glass://music/$id/$key"))   // makes each PendingIntent distinct
            .putExtra(TapActivity.EXTRA_ID, id).putExtra(TapActivity.EXTRA_KEY, key)
        // Mutable so the launcher can fill in where the tapped button is on the screen.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        return if (service) PendingIntent.getForegroundService(ctx, 0, intent, flags)
        else PendingIntent.getBroadcast(ctx, 0, intent.addFlags(Intent.FLAG_RECEIVER_FOREGROUND), flags)
    }

    companion object {
        const val APP = "music_app"
        const val OUTPUT = "music_output"
        const val LOUDER = "music_louder"
        const val QUIETER = "music_quieter"
        const val TITLE = "music_title"
        const val PREV = "music_" + Music.PREV
        const val PLAY = "music_" + Music.PLAY
        const val NEXT = "music_" + Music.NEXT
        val TRANSPORT = setOf(PREV, PLAY, NEXT)

        fun setLights(rv: RemoteViews, dots: Int, beads: Int) {
            rv.setInt(R.id.music_ring, "setImageLevel", dots)
            rv.setInt(R.id.music_volume, "setImageLevel", beads)
        }

        private val pictures = HashMap<String, Pair<Any, SoftReference<Bitmap>>>()

        /** The picture of [piece] from the last time if nothing it depends on has changed, else a new one from [paint]. */
        fun kept(piece: String, on: Any, paint: () -> Bitmap): Bitmap = synchronized(pictures) {
            pictures[piece]?.takeIf { it.first == on }?.second?.get() ?: paint().also { pictures[piece] = on to SoftReference(it) }
        }
    }
}
