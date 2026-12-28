package dev.glass.widgets

import android.app.ActivityOptions
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import dev.glass.widgets.core.Loudness
import dev.glass.widgets.core.RecordLayout
import dev.glass.widgets.core.Titles
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** A song or an episode, and the app ([pkg]) that plays it. [length] is in milliseconds, 0 if it has none (radio). */
data class Track(val pkg: String, val title: String, val artist: String, val length: Long = 0, val podcast: Boolean = false)

/** Where the sound comes out. [name] is null for the phone itself. */
data class Output(val icon: String, val name: String?)

/** Everything the player shows, as it was at one moment. */
class Playing(
    /** Whether the user let this app see what is playing. */
    val linked: Boolean,
    /** What plays, or what played last; null if nothing has yet. */
    val track: Track? = null,
    val cover: Bitmap? = null,
    /** Tells covers apart without comparing all of their pixels. */
    val coverKey: Int = 0,
    /** Whether the player app is still there. If not, [track] is only a memory of it. */
    val live: Boolean = false,
    val playing: Boolean = false,
    val position: Long = 0,
    /** When [position] was true (elapsedRealtime) and how fast it runs since. */
    val at: Long = 0,
    val speed: Float = 1f,
    val canPrev: Boolean = false,
    val canNext: Boolean = false,
    val canSeek: Boolean = false,
    val output: Output = Output("phone_speaker_fill", null),
    val level: Int = 0,
    val maxLevel: Int = 0,
) {
    val length get() = track?.length ?: 0

    /** What only a new picture can show. The position and the volume are not in it: they are dots lit by number. */
    val look: Any get() = listOf(linked, track?.copy(length = 0), coverKey, live, playing, canPrev, canNext, output.icon)

    fun positionAt(now: Long): Long {
        val p = if (playing && at > 0) position + ((now - at) * speed).toLong() else position
        return if (length > 0) p.coerceIn(0, length) else max(0, p)
    }

    /** Lit dots of the ring: one from the very start, all of them at the end. */
    fun dots(now: Long): Int =
        if (!live || length <= 0) 0 else (1 + positionAt(now) * RecordLayout.DOTS / length).toInt().coerceIn(1, RecordLayout.DOTS)

    /** Milliseconds until another dot lights up, or null if none will. */
    fun untilNextDot(now: Long): Long? {
        val n = dots(now)
        if (!playing || speed <= 0 || n == 0 || n == RecordLayout.DOTS) return null
        return ((n * length / RecordLayout.DOTS - positionAt(now)) / speed).toLong().coerceAtLeast(0)
    }

    val beads get() = Loudness.beads(level, maxLevel)
}

/**
 * Reads what other apps play and passes them the taps. Android shows this only to apps with
 * access to notifications; the notifications themselves are neither wanted nor received
 * (see MusicListener).
 */
object Music {
    const val APPLE_MUSIC = "com.apple.android.music"
    private const val COVER_PX = 640
    private val ui = Handler(Looper.getMainLooper())

    // ---------------------------------------------------------------- reading

    fun listener(ctx: Context) = ComponentName(ctx, MusicListener::class.java)

    fun allowed(ctx: Context): Boolean = runCatching {
        ctx.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(listener(ctx))
    }.getOrDefault(false)

    fun sessions(ctx: Context): List<MediaController> = if (!allowed(ctx)) emptyList() else runCatching {
        ctx.getSystemService(MediaSessionManager::class.java).getActiveSessions(listener(ctx))
    }.getOrDefault(emptyList())

    /** The player to show: one that plays, else the one Android lists first, which is the last one used. */
    fun controller(ctx: Context): MediaController? = sessions(ctx).let { all ->
        all.firstOrNull(::plays) ?: all.firstOrNull { title(it.metadata).isNotEmpty() }
    }

    fun plays(c: MediaController): Boolean = when (c.playbackState?.state) {
        // Loading and skipping are moments inside playing; showing them as a pause would make the widget blink.
        PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING,
        PlaybackState.STATE_FAST_FORWARDING, PlaybackState.STATE_REWINDING, PlaybackState.STATE_SKIPPING_TO_NEXT,
        PlaybackState.STATE_SKIPPING_TO_PREVIOUS, PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM -> true
        else -> false
    }

    private fun title(m: MediaMetadata?): String = m?.let {
        Titles.plain(it.getText(MediaMetadata.METADATA_KEY_TITLE)).ifEmpty { Titles.plain(it.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)) }
    }.orEmpty()

    /** The present state. Reads the cover, so not for the main thread. */
    fun read(ctx: Context): Playing {
        val linked = allowed(ctx)
        val c = if (linked) controller(ctx) else null
        val (level, max) = volume(ctx, c)
        val output = output(ctx, c)
        val m = c?.metadata
        val state = c?.playbackState
        if (c == null) {
            val (track, cover) = if (linked) Last.load(ctx) else null to null
            return Playing(linked, track, cover, keyOf(cover), output = output, level = level, maxLevel = max)
        }
        val actions = state?.actions ?: 0
        // Some players do not say what they can do; then everything is worth trying.
        fun can(action: Long) = actions == 0L || actions and action != 0L
        val track = Track(
            pkg = c.packageName,
            title = title(m).ifEmpty { Actions.label(ctx, "app:${c.packageName}") },
            artist = artist(m),
            length = m?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0) ?: 0,
            podcast = podcast(m, actions),
        )
        val cover = m?.let { cover(ctx, it) }
        return Playing(
            linked = true, track = track, cover = cover, coverKey = keyOf(cover), live = true, playing = plays(c),
            position = state?.position?.coerceAtLeast(0) ?: 0,
            // Only running time runs: a player that is loading stands still.
            at = if (state?.state == PlaybackState.STATE_PLAYING) state.lastPositionUpdateTime else 0,
            speed = state?.playbackSpeed ?: 1f,
            canPrev = can(PlaybackState.ACTION_SKIP_TO_PREVIOUS), canNext = can(PlaybackState.ACTION_SKIP_TO_NEXT),
            canSeek = can(PlaybackState.ACTION_SEEK_TO),
            output = output, level = level, maxLevel = max,
        )
    }

    private fun artist(m: MediaMetadata?): String {
        if (m == null) return ""
        return listOf(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, MediaMetadata.METADATA_KEY_ALBUM)
            .firstNotNullOfOrNull { Titles.plain(m.getText(it)).ifEmpty { null } }.orEmpty()
    }

    /** Speech is moved through by seconds, not by songs. */
    private fun podcast(m: MediaMetadata?, actions: Long): Boolean {
        if (m == null) return false
        if (m.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)?.contains(":episode:") == true) return true
        if (m.getString(MediaMetadata.METADATA_KEY_GENRE)?.contains("podcast", ignoreCase = true) == true) return true
        val songs = PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        val seconds = PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND
        return actions and songs == 0L && actions and seconds == seconds
    }

    // ---------------------------------------------------------------- cover

    private var lastUri: Pair<String, Bitmap>? = null

    private fun cover(ctx: Context, m: MediaMetadata): Bitmap? {
        for (key in listOf(MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON)) {
            val b = m.getBitmap(key) ?: continue
            if (b.width < 8 || b.height < 8) continue
            // A picture in graphics memory cannot be read pixel by pixel.
            return if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b
        }
        for (key in listOf(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)) {
            val uri = m.getString(key)?.takeIf { it.startsWith("content:") || it.startsWith("android.resource:") } ?: continue
            synchronized(this) { lastUri?.takeIf { it.first == uri }?.let { return it.second } }
            val b = runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, Uri.parse(uri))) { d, info, _ ->
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val s = COVER_PX.toFloat() / max(info.size.width, info.size.height)
                    if (s < 1f) d.setTargetSize((info.size.width * s).roundToInt().coerceAtLeast(1), (info.size.height * s).roundToInt().coerceAtLeast(1))
                }
            }.getOrNull() ?: continue
            synchronized(this) { lastUri = uri to b }
            return b
        }
        return null
    }

    private fun keyOf(b: Bitmap?): Int {
        if (b == null) return 0
        val small = Bitmap.createScaledBitmap(b, 12, 12, true)
        return IntArray(144).also { small.getPixels(it, 0, 12, 0, 0, 12, 12) }.contentHashCode()
    }

    // ---------------------------------------------------------------- the last song

    /** What played last, kept on this phone only (not in its backup) for the time when no player is running. */
    object Last {
        private var memory: Pair<Track?, Bitmap?>? = null
        private var stored: Any? = null
        private fun text(ctx: Context) = File(ctx.noBackupFilesDir, "music.json")
        private fun picture(ctx: Context) = File(ctx.noBackupFilesDir, "music.jpg")

        @Synchronized
        fun load(ctx: Context): Pair<Track?, Bitmap?> = memory ?: run {
            val track = runCatching {
                JSONObject(text(ctx).readText()).run { Track(getString("app"), getString("title"), getString("artist"), 0, optBoolean("podcast")) }
            }.getOrNull()
            (track to track?.let { picture(ctx).takeIf(File::exists)?.let { f -> BitmapFactory.decodeFile(f.path) } }).also { memory = it }
        }

        @Synchronized
        fun save(ctx: Context, now: Playing) {
            val track = now.track?.copy(length = 0) ?: return
            val id = track to now.coverKey
            if (!now.live || id == stored) return
            val cover = now.cover?.let { b ->
                val s = COVER_PX.toFloat() / max(b.width, b.height)
                if (s >= 1f) b else Bitmap.createScaledBitmap(b, (b.width * s).roundToInt().coerceAtLeast(1), (b.height * s).roundToInt().coerceAtLeast(1), true)
            }
            runCatching {
                if (cover == null) picture(ctx).delete()
                else picture(ctx).outputStream().use { cover.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                text(ctx).writeText(JSONObject().put("app", track.pkg).put("title", track.title).put("artist", track.artist).put("podcast", track.podcast).toString())
            }
            stored = id
            memory = track to cover
        }

        @Synchronized
        fun forget(ctx: Context) {
            text(ctx).delete(); picture(ctx).delete()
            memory = null; stored = null
        }
    }

    // ---------------------------------------------------------------- volume and output

    private fun audio(ctx: Context) = ctx.getSystemService(AudioManager::class.java)

    private fun remote(c: MediaController?) = c?.playbackInfo?.takeIf { it.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE }

    /** The level and its maximum: of the phone, or of the speaker the music is cast to. */
    fun volume(ctx: Context, c: MediaController?): Pair<Int, Int> =
        remote(c)?.let { it.currentVolume to it.maxVolume }
            ?: audio(ctx).let { it.getStreamVolume(AudioManager.STREAM_MUSIC) to it.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }

    /** With [warn] Android may ask with its own slider before it goes above the level that is safe for hearing. */
    fun setVolume(ctx: Context, c: MediaController?, level: Int, warn: Boolean = false) {
        runCatching {
            if (remote(c) != null) return c!!.setVolumeTo(level, 0)
            val audio = audio(ctx)
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0)
            if (warn && audio.getStreamVolume(AudioManager.STREAM_MUSIC) < level) audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, AudioManager.FLAG_SHOW_UI)
        }
    }

    /** One bead louder or quieter. @return false if the phone did not let us. */
    fun turn(ctx: Context, louder: Boolean): Boolean {
        val c = controller(ctx)
        val (level, max) = volume(ctx, c)
        val want = Loudness.step(level, max, louder)
        if (want == level) return true
        setVolume(ctx, c, want)
        if (remote(c) != null || volume(ctx, c).first != level) return true
        // Above the level that is safe for hearing Android wants to ask first, with its own slider.
        if (louder) runCatching { audio(ctx).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI) }
        return volume(ctx, c).first != level
    }

    private val HEADPHONES = setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID)
    private val SPEAKERS = setOf(AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_HDMI_EARC,
        AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_DOCK, AudioDeviceInfo.TYPE_IP)

    fun output(ctx: Context, c: MediaController?): Output {
        if (remote(c) != null) return Output("speaker_hifi_fill", "SPEAKER")
        val audio = audio(ctx)
        val devices = runCatching {
            if (Build.VERSION.SDK_INT >= 33) audio.getAudioDevicesForAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            else audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        }.getOrDefault(emptyList())
        val d = devices.firstOrNull { it.type in HEADPHONES } ?: devices.firstOrNull { it.type in SPEAKERS } ?: return Output("phone_speaker_fill", null)
        // Things on a wire often have no name, and Android then gives that of the phone.
        val name = Titles.plain(d.productName).takeIf { it.isNotEmpty() && !it.equals(Build.MODEL, ignoreCase = true) }
        return if (d.type in HEADPHONES) Output("headphone_fill", name ?: "HEADPHONES") else Output("speaker_hifi_fill", name ?: "SPEAKER")
    }

    // ---------------------------------------------------------------- commands

    const val PLAY = "play"
    const val PREV = "prev"
    const val NEXT = "next"
    private const val PAUSE = "pause"
    private const val SEEK_BACK_MS = 15_000L
    private const val SEEK_ON_MS = 30_000L

    /**
     * The ways to pass a button to a player. ASK is the usual one, but some players take it only
     * from Android itself; Apple Music is said to be one of them. They do react to KEY, which is
     * how the buttons of headphones reach them, or to SYSTEM, where Android picks the player.
     */
    private enum class Way { ASK, KEY, SYSTEM }

    private fun ways(ctx: Context, pkg: String): List<Way> {
        val usual = if (pkg == APPLE_MUSIC) listOf(Way.KEY, Way.SYSTEM, Way.ASK) else listOf(Way.ASK, Way.KEY)
        val known = Prefs(ctx).musicWay(pkg)?.let { name -> Way.values().firstOrNull { it.name == name } }
        return (listOfNotNull(known) + usual).distinct()
    }

    /** Passes a tap to the player. @return false if there is none. */
    fun command(ctx: Context, what: String): Boolean {
        val c = controller(ctx) ?: return false
        val app = ctx.applicationContext
        ui.removeCallbacksAndMessages(CHECK)
        ui.removeCallbacksAndMessages(SEEK)
        when {
            what == PLAY -> send(app, c, if (plays(c)) PAUSE else PLAY, ways(app, c.packageName))
            podcast(c.metadata, c.playbackState?.actions ?: 0) -> jump(c, if (what == PREV) -SEEK_BACK_MS else SEEK_ON_MS)
            else -> send(app, c, what, ways(app, c.packageName))
        }
        return true
    }

    /** Sends [what] the first of [ways], and the next one only if the player does not react at all, so that no song is skipped twice. */
    private fun send(ctx: Context, c: MediaController, what: String, ways: List<Way>) {
        val way = ways.firstOrNull() ?: return
        val before = Moment(c)
        val t = c.transportControls
        val code = when (what) {
            PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
            PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
            PREV -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> KeyEvent.KEYCODE_MEDIA_NEXT
        }
        runCatching {
            when (way) {
                Way.ASK -> when (what) { PLAY -> t.play(); PAUSE -> t.pause(); PREV -> t.skipToPrevious(); else -> t.skipToNext() }
                Way.KEY -> press(code) { c.dispatchMediaButtonEvent(it) }
                Way.SYSTEM -> if (getsKeys(ctx, c)) press(code) { audio(ctx).dispatchMediaKeyEvent(it) }
            }
        }
        val playing = when (what) { PLAY -> true; PAUSE -> false; else -> null }
        // Going back at the very start of a song looks the same whether it worked or not.
        if (what == PREV && before.position < 1500) return
        val until = SystemClock.uptimeMillis() + if (playing != null) 1500 else 2500
        fun look() {
            val worked = if (playing != null) plays(c) == playing else before.passed()
            when {
                // Seen once is enough: what comes later may be the wish of the user, or of the headphones.
                worked -> if (way != ways(ctx, c.packageName).first()) Prefs(ctx).setMusicWay(c.packageName, way.name)
                SystemClock.uptimeMillis() < until -> ui.postDelayed(::look, CHECK, 150)
                else -> send(ctx, c, what, ways.drop(1))
            }
        }
        ui.postDelayed(::look, CHECK, 150)
    }

    /** Marks the checks above in the queue, so that a new tap can call them off. */
    private val CHECK = Any()

    private fun press(code: Int, send: (KeyEvent) -> Unit) = listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).forEach { send(KeyEvent(it, code)) }

    /** Whether the system would give a media key to this player and not to another one. */
    private fun getsKeys(ctx: Context, c: MediaController): Boolean =
        if (Build.VERSION.SDK_INT >= 33) runCatching { ctx.getSystemService(MediaSessionManager::class.java).mediaKeyEventSession == c.sessionToken }.getOrDefault(false)
        else sessions(ctx).firstOrNull()?.sessionToken == c.sessionToken

    /** Where a player was, to tell later whether it did anything but go on. */
    private class Moment(private val c: MediaController) {
        private val song = song()
        val position = running(c.playbackState)
        private val at = SystemClock.elapsedRealtime()

        fun sameSong() = song() == song

        /** Where the song would be now if it had simply gone on. */
        fun onward() = position + if (c.playbackState?.state == PlaybackState.STATE_PLAYING) SystemClock.elapsedRealtime() - at else 0

        private fun song() = c.metadata?.let { listOf(it.getString(MediaMetadata.METADATA_KEY_MEDIA_ID), title(it)) }

        fun passed(): Boolean {
            val s = c.playbackState ?: return true
            if (s.state != PlaybackState.STATE_PLAYING && plays(c) || song() != song) return true
            val expected = position + if (plays(c)) SystemClock.elapsedRealtime() - at else 0
            return abs(running(s) - expected) > 1200
        }
    }

    /** The position now, not when the player last mentioned it. */
    private fun running(s: PlaybackState?): Long = when {
        s == null -> 0
        s.state == PlaybackState.STATE_PLAYING && s.lastPositionUpdateTime > 0 ->
            s.position + ((SystemClock.elapsedRealtime() - s.lastPositionUpdateTime) * s.playbackSpeed).toLong()
        else -> s.position
    }

    private fun jump(c: MediaController, by: Long) {
        val s = c.playbackState ?: return
        if (s.actions and PlaybackState.ACTION_SEEK_TO == 0L) {
            if (by < 0) c.transportControls.rewind() else c.transportControls.fastForward()
            return
        }
        val end = c.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0 } ?: Long.MAX_VALUE
        c.transportControls.seekTo((running(s) + by).coerceIn(0, end))
    }

    /** Players that turned out to ignore a wish to move within the song. */
    private val stubborn = mutableSetOf<String>()
    fun seekable(pkg: String?) = pkg !in stubborn
    fun giveSeekingAnotherChance() = stubborn.clear()
    private val SEEK = Any()

    /** Moves the song to [to]; [refused] is called if the player just plays on. Main thread only. */
    fun seek(ctx: Context, to: Long, refused: (String) -> Unit) {
        val c = controller(ctx) ?: return
        ui.removeCallbacksAndMessages(SEEK)
        val before = Moment(c)
        c.transportControls.seekTo(to)
        ui.postDelayed({
            val s = c.playbackState
            // A song that is still loading has not refused anything, and neither has one that is over.
            val settled = s?.state == PlaybackState.STATE_PLAYING || s?.state == PlaybackState.STATE_PAUSED
            if (settled && before.sameSong() && abs(before.position - to) > 4000 && abs(running(s) - before.onward()) < 1500) {
                stubborn += c.packageName
                refused(c.packageName)
            }
        }, SEEK, 2000)
    }

    /** Set after a player did not start on its own: the next tap opens it at once instead of waiting again. */
    @Volatile var asleep = false
    private val WAKING = Any()
    private var knocking: MediaBrowser? = null

    /**
     * Starts the music when no player is running. The key for playing goes to the app that played
     * last, as from headphones. At the same time that app is asked for its library, which only
     * serves to start it; once it is there it gets the key again. If nothing plays after
     * [WAKE_MS], the app is opened.
     */
    fun wake(ctx: Context) {
        val app = ctx.applicationContext
        controller(app)?.let { c ->
            if (!plays(c)) send(app, c, PLAY, ways(app, c.packageName))
            return
        }
        if (asleep) return openApp(ctx)
        ui.removeCallbacksAndMessages(WAKING)
        knocking?.disconnect()
        val pkg = appAction(app, null).removePrefix("app:")
        // The system gives the key to the app that played last, which need not be the chosen one.
        if (pkg == Last.load(app).first?.pkg) runCatching { press(KeyEvent.KEYCODE_MEDIA_PLAY) { audio(app).dispatchMediaKeyEvent(it) } }
        var asked = false
        fun ask(c: MediaController) { if (!asked) { asked = true; send(app, c, PLAY, ways(app, c.packageName)) } }
        // A player that has not played yet is not among the active ones, only its library leads to it.
        knocking = knock(app, pkg) { if (!plays(it)) ask(it) }
        fun done() { knocking?.disconnect(); knocking = null }
        val until = SystemClock.uptimeMillis() + WAKE_MS
        fun look() {
            val c = controller(app)
            when {
                c != null && plays(c) -> done()
                SystemClock.uptimeMillis() > until -> { done(); asleep = true; openApp(app) }
                else -> {
                    c?.let(::ask)
                    ui.postDelayed(::look, WAKING, 400)
                }
            }
        }
        ui.postDelayed(::look, WAKING, 700)
    }

    private const val WAKE_MS = 5000L

    /** Starts the player [pkg] in the background if it has a library to offer, and hands over the way to control it. */
    private fun knock(ctx: Context, pkg: String, open: (MediaController) -> Unit): MediaBrowser? = runCatching {
        val service = ctx.packageManager.queryIntentServices(Intent("android.media.browse.MediaBrowserService").setPackage(pkg), 0).first().serviceInfo
        var browser: MediaBrowser? = null
        val callback = object : MediaBrowser.ConnectionCallback() {
            override fun onConnected() { runCatching { browser?.sessionToken?.let { open(MediaController(ctx, it)) } } }
        }
        MediaBrowser(ctx, ComponentName(service.packageName, service.name), callback, null).also { browser = it; it.connect() }
    }.getOrNull()

    /** Opens the player that is shown, on its playing song if it says where that is, else the app chosen for music. */
    fun openApp(ctx: Context) {
        val c = controller(ctx)
        val screen = c?.sessionActivity
        if (screen != null) {
            val options = ActivityOptions.makeBasic()
            if (Build.VERSION.SDK_INT >= 34) options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            val bundle: Bundle = options.toBundle()
            val ok = runCatching { ctx.startIntentSender(screen.intentSender, null, Intent.FLAG_ACTIVITY_NEW_TASK, Intent.FLAG_ACTIVITY_NEW_TASK, 0, bundle) }.isSuccess
            if (ok) return
        }
        Actions.run(ctx, appAction(ctx, c?.packageName))
    }

    /** What the app button opens: the [playing] app, else the one the user chose, else the one that played last. */
    fun appAction(ctx: Context, playing: String?): String {
        if (playing == null) Prefs(ctx).chosenPlayer?.let { return it }
        val pkg = playing ?: Last.load(ctx).first?.pkg
        return if (pkg != null && ctx.packageManager.getLaunchIntentForPackage(pkg) != null) "app:$pkg" else Prefs(ctx).action("music_app")
    }

    private val ICONS = mapOf(
        APPLE_MUSIC to "music_2_fill", "com.spotify.music" to "spotify_fill",
        "com.google.android.youtube" to "youtube_fill", "com.google.android.apps.youtube.music" to "youtube_fill",
        "com.google.android.apps.podcasts" to "podcast_fill", "com.brave.browser" to "global_fill", "com.android.chrome" to "global_fill",
    )

    /** One of the bundled icons for an app, or null if the app has to show its own. */
    fun icon(pkg: String): String? = ICONS[pkg]
}
