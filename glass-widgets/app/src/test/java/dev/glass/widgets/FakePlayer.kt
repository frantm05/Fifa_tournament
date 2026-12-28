package dev.glass.widgets

import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowMediaController

/** A player app as Android would show it to the widget. */
class FakePlayer(private val ctx: Context, pkg: String = Music.APPLE_MUSIC) {
    val controller = MediaController(ctx, MediaSession(ctx, pkg).sessionToken)
    private val shadow: ShadowMediaController = Shadow.extract(controller)

    init {
        shadow.setPackageName(pkg)
        allow(ctx, true)
        shadowOf(ctx.getSystemService(MediaSessionManager::class.java)).addController(controller)
    }

    fun song(title: String, artist: String, length: Long = 222_000, cover: Bitmap? = sleeve(), more: MediaMetadata.Builder.() -> Unit = {}) = apply {
        shadow.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title).putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, length)
            .apply { if (cover != null) putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover) }.apply(more).build())
    }

    fun state(state: Int, position: Long = 0, actions: Long = APPLE_ACTIONS) = apply {
        shadow.setPlaybackState(PlaybackState.Builder().setState(state, position, 1f, SystemClock.elapsedRealtime()).setActions(actions).build())
    }

    fun plays(position: Long = 89_000) = state(PlaybackState.STATE_PLAYING, position)
    fun pauses(position: Long = 89_000) = state(PlaybackState.STATE_PAUSED, position)

    companion object {
        /** What Apple Music says it can do while it plays: neither PLAY nor PLAY_PAUSE is in it. */
        const val APPLE_ACTIONS = 0x25FDB3L

        fun allow(ctx: Context, on: Boolean) =
            shadowOf(ctx.getSystemService(NotificationManager::class.java)).setNotificationListenerAccessGranted(Music.listener(ctx), on)

        /** An invented album cover. */
        fun sleeve(tint: Int = Color.rgb(230, 120, 60)): Bitmap = Bitmap.createBitmap(315, 315, Bitmap.Config.ARGB_8888).also {
            val c = Canvas(it); val p = Paint(Paint.ANTI_ALIAS_FLAG)
            c.drawColor(Color.rgb(12, 14, 40))
            p.color = tint; c.drawCircle(158f, 140f, 80f, p)
            p.color = Color.rgb(40, 60, 120); c.drawRect(0f, 210f, 315f, 315f, p)
        }
    }
}
