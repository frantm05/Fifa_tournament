package dev.glass.widgets

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.notification.NotificationListenerService

/**
 * The key to what is playing: Android gives it to apps that may read notifications, and only
 * those have such a service. This one is empty and its manifest entry asks for no notifications
 * at all. While it is switched on, Android also keeps this app running, so the widget follows.
 */
class MusicListener : NotificationListenerService() {
    override fun onListenerConnected() {
        connected = true
        MusicWatch.start(this)
        MusicWatch.changed()
    }

    override fun onListenerDisconnected() {
        connected = false
        if (Music.allowed(this)) reconnect(this) else MusicWatch.unlinked(this)
    }

    companion object {
        @Volatile private var connected = false

        /** Asks for the connection back if the system dropped it. */
        fun reconnect(ctx: Context) {
            if (!connected && Music.allowed(ctx)) runCatching { requestRebind(Music.listener(ctx)) }
        }
    }
}

/** Follows the players and keeps the widget up to date, for as long as this process lives. */
object MusicWatch {
    private val ui = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private val watched = HashMap<MediaSession.Token, Pair<MediaController, MediaController.Callback>>()
    private val sync = Runnable { sync() }
    private val tick = Runnable { light() }
    /** When the oldest change not yet shown happened, so that a stream of changes cannot put the update off for ever. */
    private var waitingSince = 0L
    private var tappedAt = 0L

    /** What the widget shows now, set by WidgetRenderer, and how many dots of it are lit. */
    @Volatile var shown: Playing? = null
    @Volatile private var lit = -1 to -1

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { watch(); changed() }

    /** Does nothing if it already runs, or if the user has not allowed it. Main thread only. */
    fun start(ctx: Context) {
        MusicListener.reconnect(ctx)
        if (app != null || !Music.allowed(ctx)) return
        val c = ctx.applicationContext
        // The access may be taken away between the question and the call.
        runCatching { c.getSystemService(MediaSessionManager::class.java).addOnActiveSessionsChangedListener(sessionsChanged, Music.listener(c), ui) }
            .onFailure { return }
        app = c
        c.getSystemService(AudioManager::class.java).registerAudioDeviceCallback(devices, ui)
        val filter = IntentFilter().apply {
            addAction("android.media.VOLUME_CHANGED_ACTION")
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        if (Build.VERSION.SDK_INT >= 33) c.registerReceiver(events, filter, Context.RECEIVER_NOT_EXPORTED) else c.registerReceiver(events, filter)
        watch()
    }

    /** The user took the access back. */
    fun unlinked(ctx: Context) {
        val c = ctx.applicationContext
        if (app != null) {
            runCatching { c.getSystemService(MediaSessionManager::class.java).removeOnActiveSessionsChangedListener(sessionsChanged) }
            c.getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(devices)
            runCatching { c.unregisterReceiver(events) }
            watched.values.forEach { (m, cb) -> runCatching { m.unregisterCallback(cb) } }
            watched.clear()
            ui.removeCallbacks(sync); ui.removeCallbacks(tick)
            app = null
        }
        Widgets.inBackground(null) { Music.Last.forget(c); Widgets.updateAll(c, Kind.MUSIC) }
    }

    private val devices = object : AudioDeviceCallback() {
        // The sound moves to the new device a moment after the device appears.
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) { changed(DEVICE_MS) }
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) { changed(DEVICE_MS) }
    }

    private val events = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> ui.removeCallbacks(tick)
                Intent.ACTION_SCREEN_ON -> { watch(); changed(0) }
                else -> changed()
            }
        }
    }

    /** Listens to every player there is: a paused one may start again. */
    private fun watch() {
        val ctx = app ?: return
        val now = Music.sessions(ctx).associateBy { it.sessionToken }
        (watched.keys - now.keys).forEach { token -> watched.remove(token)?.let { (c, cb) -> runCatching { c.unregisterCallback(cb) } } }
        for ((token, c) in now) if (token !in watched) {
            val cb = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = changed()
                override fun onMetadataChanged(metadata: MediaMetadata?) = changed()
                override fun onAudioInfoChanged(info: MediaController.PlaybackInfo) = changed()
                override fun onSessionDestroyed() { watch(); changed() }
            }
            runCatching { c.registerCallback(cb, ui) }.onSuccess { watched[token] = c to cb }
        }
    }

    /** Something may look different now. Several changes in a row are shown at once. */
    fun changed(after: Long = SOON_MS) {
        if (app == null) return
        val now = SystemClock.uptimeMillis()
        if (waitingSince == 0L) waitingSince = now
        ui.removeCallbacks(sync)
        ui.postAtTime(sync, minOf(now + after, waitingSince + maxOf(after, PATIENCE_MS)))
    }

    /** A tap in the widget: what comes next is meant, not a gap between two songs. */
    fun tapped() { tappedAt = SystemClock.uptimeMillis() }

    /**
     * After a tap, look twice in case nobody tells us what came of it. [pending] keeps the
     * system from putting this app to sleep before the first look.
     */
    fun follow(ctx: Context, pending: BroadcastReceiver.PendingResult?) {
        val c = ctx.applicationContext
        for (ms in listOf(400L, 1500L)) ui.postDelayed({ Widgets.inBackground(pending.takeIf { ms < 1000 }) { refresh(c) } }, ms)
    }

    private fun sync() {
        val ctx = app ?: return
        val waited = SystemClock.uptimeMillis() - waitingSince
        Widgets.inBackground(null) {
            val now = Music.read(ctx)
            // Between two songs players say for a moment that they stopped, or do not have the cover yet.
            val gap = waited < PATIENCE_MS && SystemClock.uptimeMillis() - tappedAt > MEANT_MS && gap(shown, now)
            ui.post {
                if (gap) changed(PATIENCE_MS - waited)
                else waitingSince = 0
            }
            if (!gap) show(ctx, now)
        }
    }

    private fun gap(was: Playing?, now: Playing): Boolean =
        was != null && was.live && was.playing && (!now.playing || was.cover != null && now.cover == null)

    /** Shows the present state wherever it differs from what the widget shows. Not on the main thread. */
    fun refresh(ctx: Context) = show(ctx, Music.read(ctx))

    private fun show(ctx: Context, now: Playing) {
        Music.Last.save(ctx, now)
        if (now.live) Music.asleep = false
        // A dark screen shows nothing; the light brings everything up to date.
        if (!ctx.getSystemService(PowerManager::class.java).isInteractive || !Widgets.has(ctx, Kind.MUSIC)) return
        if (now.look != shown?.look) {
            Widgets.updateAll(ctx, Kind.MUSIC)
            ui.post { schedule() }
        } else {
            shown = now
            ui.post { light() }
        }
    }

    /** Called with every widget that is being painted. */
    fun painted(state: Playing, dots: Int) {
        shown = state
        lit = dots to state.beads
        ui.post { schedule() }
    }

    /** Lights the right number of dots and waits for the next one. */
    private fun light() {
        val ctx = app ?: return
        val state = shown ?: return
        val now = state.dots(SystemClock.elapsedRealtime()) to state.beads
        if (now != lit) {
            lit = now
            Widgets.inBackground(null) { Widgets.lightMusic(ctx, now.first, now.second) }
        }
        schedule()
    }

    private fun schedule() {
        ui.removeCallbacks(tick)
        val ctx = app ?: return
        val next = shown?.untilNextDot(SystemClock.elapsedRealtime()) ?: return
        if (ctx.getSystemService(PowerManager::class.java).isInteractive) ui.postDelayed(tick, (next + 20).coerceAtLeast(1000))
    }

    private const val SOON_MS = 120L
    private const val DEVICE_MS = 500L
    private const val PATIENCE_MS = 900L
    private const val MEANT_MS = 2500L
}

/** Taps on the buttons of the music widget. They act in place, without opening anything. */
class MusicReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getIntExtra(TapActivity.EXTRA_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val key = intent.getStringExtra(TapActivity.EXTRA_KEY) ?: return
        MusicWatch.start(ctx)
        MusicWatch.tapped()
        when (key) {
            MusicView.LOUDER, MusicView.QUIETER -> VolumeLock.note(ctx, key == MusicView.LOUDER, Music.turn(ctx, key == MusicView.LOUDER))
            // The player may have ended since the widget was painted. The key of a headset still reaches it.
            else -> if (!Music.command(ctx, key.removePrefix("music_"))) Music.wake(ctx)
        }
        val app = ctx.applicationContext
        intent.sourceBounds?.let { src -> Widgets.inBackground(null) { TapActivity.follow(app, id, Kind.MUSIC, key, src) } }
        // Android holds back the next tap until this one is finished, so it must not wait for the looks
        // below. The access to what is playing keeps this process awake; only without it we have to.
        MusicWatch.follow(ctx, if (Music.allowed(ctx)) null else goAsync())
    }
}

/**
 * Since Android 17 an app without a visible screen may change the volume only while it runs a
 * foreground service. A tap on a widget may start one, so there the volume buttons lead here.
 */
class VolumeService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val channel = NotificationChannel("volume", getString(R.string.volume_channel), NotificationManager.IMPORTANCE_MIN)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val note = Notification.Builder(this, channel.id).setSmallIcon(R.drawable.ic_speaker_high_fill).setContentTitle(channel.name).build()
        val up = runCatching {
            if (Build.VERSION.SDK_INT >= 34) startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, note)
        }.isSuccess
        val louder = intent?.getStringExtra(TapActivity.EXTRA_KEY) != MusicView.QUIETER
        MusicWatch.start(this)
        turn(louder, if (up) 4 else 1, startId)
        return START_NOT_STICKY
    }

    /** The sound system learns of the service a moment later, so it may take more than one [attempts]. */
    private fun turn(louder: Boolean, attempts: Int, startId: Int) {
        val ok = Music.turn(this, louder)
        if (!ok && attempts > 1) {
            Handler(Looper.getMainLooper()).postDelayed({ turn(louder, attempts - 1, startId) }, 80)
            return
        }
        VolumeLock.note(this, louder, ok)
        MusicWatch.follow(this, null)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }
}

/**
 * Remembers that this phone refuses to change the volume from the widget; the buttons then open the
 * panel, which may. Only for a day, in case the reason was a passing one.
 */
object VolumeLock {
    fun today() = "${Build.VERSION.INCREMENTAL}:${System.currentTimeMillis() / 86_400_000}"

    fun locked(ctx: Context) = Prefs(ctx).volumeLock == today()

    /** Whether the refusal has a reason that has nothing to do with who asks. */
    private fun excused(ctx: Context) = ctx.getSystemService(AudioManager::class.java).isVolumeFixed ||
        ctx.getSystemService(NotificationManager::class.java).currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL

    fun note(ctx: Context, louder: Boolean, worked: Boolean) {
        val prefs = Prefs(ctx)
        val (level, max) = Music.volume(ctx, null)
        when {
            worked -> if (prefs.volumeLock.isNotEmpty()) prefs.volumeLock = ""
            Build.VERSION.SDK_INT < 37 || excused(ctx) -> {}
            // A loud phone may refuse to get louder only to protect the ears.
            if (louder) level < max / 2 else level < max -> {
                prefs.volumeLock = today()
                val app = ctx.applicationContext
                Widgets.inBackground(null) { Widgets.updateAll(app, Kind.MUSIC) }
            }
        }
    }
}
