package dev.glass.widgets

import android.app.Application
import android.app.PendingIntent
import android.appwidget.AppWidgetHostView
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.Rect
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Looper
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** What the player reads from other apps, what its widget shows and what its buttons do. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31, 35], qualifiers = "w465dp-h1008dp-440dpi")
class MusicTest {
    private lateinit var ctx: Context
    private val cal = Cal(103, 459, 1074, 1156, 0, 0)

    @Before fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        Music.Last.forget(ctx)
        Music.asleep = false
        Prefs(ctx).volumeLock = ""
        FakePlayer.allow(ctx, true)
    }

    private fun widget(): View = WidgetRenderer.build(ctx, Kind.MUSIC, 1, cal, Point(cal.w, cal.h)).apply(ctx, AppWidgetHostView(ctx)).also {
        it.measure(View.MeasureSpec.makeMeasureSpec(cal.w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(cal.h, View.MeasureSpec.EXACTLY))
        it.layout(0, 0, cal.w, cal.h)
    }

    private fun gone() = shadowOf(ctx.getSystemService(MediaSessionManager::class.java)).clearControllers()
    private fun level(v: View, id: Int) = v.findViewById<ImageView>(id).drawable.level
    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test fun withoutAccessNothingIsReadAndTheWidgetAsksForIt() {
        FakePlayer(ctx).song("Night Drive", "Nova Signal").plays()
        FakePlayer.allow(ctx, false)
        val now = Music.read(ctx)
        assertFalse(now.linked)
        assertNull(now.track)
        val title = widget().findViewById<View>(WidgetRenderer.FRAME_IDS[5])
        assertEquals("Propojit přehrávač s hudbou", title.contentDescription)
        Actions.run(ctx, "builtin:music")
        val opened = shadowOf(ctx as Application).nextStartedActivity
        assertEquals(MainActivity::class.java.name, opened.component?.className)
        assertEquals(MainActivity.MUSIC, opened.getStringExtra(MainActivity.EXTRA_SECTION))
    }

    @Test fun readsWhatAppleMusicTells() {
        FakePlayer(ctx).song("Don’t Stop…", "Nova Signal").plays(100_000)
        val now = Music.read(ctx)
        assertEquals(Track(Music.APPLE_MUSIC, "Don't Stop...", "Nova Signal", 222_000), now.track)
        assertTrue(now.live && now.playing && now.canPrev && now.canNext && now.canSeek)
        assertFalse("songs are skipped, not moved through by seconds", now.track!!.podcast)
        assertNotEquals(0, now.coverKey)
    }

    @Test fun loadingBetweenTwoSongsIsNotAPause() {
        val p = FakePlayer(ctx).song("A", "B")
        for (s in listOf(PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING, PlaybackState.STATE_SKIPPING_TO_NEXT)) {
            assertTrue("state $s", Music.read(ctx).let { _ -> p.state(s); Music.read(ctx).playing })
        }
        assertEquals("time stands still while it loads", 0L, p.state(PlaybackState.STATE_BUFFERING, 0).let { Music.read(ctx).positionAt(Long.MAX_VALUE / 2) })
        assertFalse(p.pauses().let { Music.read(ctx).playing })
    }

    @Test fun thePlayingAppWinsOverAPausedOne() {
        FakePlayer(ctx, "org.example.video").song("Clip", "Somebody").pauses()
        FakePlayer(ctx).song("Night Drive", "Nova Signal").plays()
        assertEquals("Night Drive", Music.read(ctx).track?.title)
    }

    @Test fun theLastSongStaysWhenThePlayerIsGone() {
        FakePlayer(ctx).song("Night Drive", "Nova Signal").plays()
        Music.Last.save(ctx, Music.read(ctx))
        gone()
        val now = Music.read(ctx)
        assertEquals("Night Drive", now.track?.title)
        assertFalse(now.live || now.playing)
        assertTrue(now.cover != null)
        assertEquals("a memory has no position", 0, now.dots(1))
        Music.Last.forget(ctx)
        assertNull(Music.read(ctx).track)
    }

    @Test fun dotsFollowTheSong() {
        fun at(pos: Long, playing: Boolean = true) = Playing(true, Track("a", "b", "c", 60_000), live = true, playing = playing, position = pos, at = 1000)
        assertEquals("one from the start", 1, at(0).dots(1000))
        assertEquals(31, at(0).dots(31_000))
        assertEquals(60, at(0).dots(10_000_000))
        assertEquals("paused", 1, at(0, playing = false).dots(31_000))
        assertEquals(1000L, at(0).untilNextDot(1000))
        assertEquals(400L, at(0).untilNextDot(1600))
        assertNull(at(0, playing = false).untilNextDot(1000))
        assertNull("all are lit", at(59_500).untilNextDot(1000))
        assertEquals("radio has no length", 0, Playing(true, Track("a", "b", "c"), live = true, playing = true, position = 5, at = 1).dots(1000))
    }

    @Test fun theWidgetLightsDotsByNumberAndNeverSendsPicturesForThem() {
        FakePlayer(ctx).song("Night Drive", "Nova Signal", length = 200_000).plays(100_000)
        val audio = ctx.getSystemService(AudioManager::class.java)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 0)
        val v = widget()
        assertEquals(31, level(v, R.id.music_ring))
        assertEquals(9, level(v, R.id.music_volume))
        val rv = android.widget.RemoteViews(ctx.packageName, R.layout.widget_music).also { MusicView.setLights(it, 45, 3) }
        rv.reapply(ctx, v)
        assertEquals(45, level(v, R.id.music_ring))
        assertEquals(3, level(v, R.id.music_volume))
    }

    @Test fun buttonsActInPlaceWhileAPlayerRunsAndGoThroughAnActivityWhenItMayHaveToOpen() {
        FakePlayer(ctx).song("Night Drive", "Nova Signal").plays()
        fun intent(key: String) = MusicView(ctx, dev.glass.widgets.core.RecordLayout(1074f, 1156f, 2.75f)).tap(1, key)
        for (key in MusicView.TRANSPORT + MusicView.LOUDER + MusicView.QUIETER) assertTrue(key, shadowOf(intent(key)).isBroadcast)
        for (key in listOf("music", MusicView.TITLE, MusicView.APP, MusicView.OUTPUT)) assertNull(key, intent(key))
        gone()
        assertNull("nothing to pause: play has to be able to open the app", intent(MusicView.PLAY))
        assertTrue(shadowOf(intent(MusicView.LOUDER)).isBroadcast)
        Prefs(ctx).volumeLock = VolumeLock.today()
        assertNull("a phone that refuses gets the panel instead", intent(MusicView.LOUDER))
    }

    @Test fun volumeMovesByOneBeadPerTap() {
        val audio = ctx.getSystemService(AudioManager::class.java)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
        val seen = mutableListOf(Music.read(ctx).beads)
        repeat(12) { assertTrue(Music.turn(ctx, louder = true)); seen += Music.read(ctx).beads }
        assertEquals((0..9) + listOf(9, 9, 9), seen)
        repeat(12) { Music.turn(ctx, louder = false) }
        assertEquals(0, Music.read(ctx).level)
    }

    @Test fun aMovedWidgetIsAlignedByATapOnAnyButton() {
        FakePlayer(ctx).song("Night Drive", "Nova Signal").plays()
        val id = shadowOf(android.appwidget.AppWidgetManager.getInstance(ctx)).createWidget(MusicWidget::class.java, R.layout.widget)
        Prefs(ctx).setCal(id, cal)
        val at = WidgetRenderer.pieceBounds(ctx, Kind.MUSIC, cal, MusicView.PLAY)!!
        TapActivity.follow(ctx, id, Kind.MUSIC, MusicView.PLAY, Rect(at).apply { offset(103, 764) })
        assertEquals(cal.copy(y = 764), Prefs(ctx).cal(id))
    }

    @Test fun podcastsMoveBySeconds() {
        val p = FakePlayer(ctx, "org.example.podcasts").song("Epizoda 48", "Ranní káva", cover = null)
        p.state(PlaybackState.STATE_PLAYING, 0, PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND)
        assertTrue(Music.read(ctx).track!!.podcast)
        assertEquals("O 30 sekund dál", widget().findViewById<View>(WidgetRenderer.FRAME_IDS[8]).contentDescription)
        p.song("Night Drive", "Nova Signal", more = { putString(MediaMetadata.METADATA_KEY_MEDIA_ID, "spotify:episode:1") }).plays()
        assertTrue(Music.read(ctx).track!!.podcast)
    }

    @Test fun aSongWithoutItsCoverYetDoesNotBlink() {
        // Same song, cover later: the look has to change only when there is something new to see.
        val p = FakePlayer(ctx).song("Night Drive", "Nova Signal").plays()
        val a = Music.read(ctx)
        assertEquals("the same state looks the same", a.look, Music.read(ctx).look)
        p.plays(120_000)
        assertEquals("moving on changes no picture", a.look, Music.read(ctx).look)
        p.song("Night Drive", "Nova Signal", cover = FakePlayer.sleeve(android.graphics.Color.CYAN))
        assertNotEquals(a.look, Music.read(ctx).look)
    }

    @Test fun wakingOpensTheAppIfNothingStarts() {
        val app = ctx as Application
        val pm = shadowOf(ctx.packageManager)
        val main = android.content.ComponentName(Music.APPLE_MUSIC, "com.apple.android.music.common.MainActivity")
        pm.addActivityIfNotPresent(main)
        pm.addIntentFilterForActivity(main, android.content.IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        Music.wake(ctx)
        idle(3000)
        assertNull("it gets time to start by itself", shadowOf(app).nextStartedActivity)
        idle(4000)
        assertEquals(main, shadowOf(app).nextStartedActivity.component)
        Music.wake(ctx)
        assertEquals("the second time there is no point in waiting", main, shadowOf(app).nextStartedActivity.component)
    }

    @Test fun picturesThatDidNotChangeAreNotPaintedAgain() {
        val p = FakePlayer(ctx).song("Night Drive", "Nova Signal").plays()
        fun picture(v: View, i: Int): Bitmap = (v.findViewById<ImageView>(WidgetRenderer.PICTURE_IDS[i]).drawable as android.graphics.drawable.BitmapDrawable).bitmap
        val a = widget()
        p.pauses()
        val b = widget()
        assertTrue("the title stays", picture(a, 5) === picture(b, 5))
        assertTrue("the play button turns", picture(a, 7) !== picture(b, 7))
        assertEquals("Přehrát", b.findViewById<View>(WidgetRenderer.FRAME_IDS[7]).contentDescription)
        Prefs(ctx).tone = -40
        assertTrue("other glass, other pictures", picture(b, 5) !== picture(widget(), 5))
    }

    @Test fun thePanelShowsTheSongAndItsSliders() {
        FakePlayer(ctx).song("Night Drive", "Nova Signal").pauses(89_000)
        val c = Robolectric.buildActivity(MusicActivity::class.java).setup()
        repeat(5) { Thread.sleep(150); idle(10) }
        val texts = mutableListOf<String>(); val bars = mutableListOf<DotBar>()
        fun walk(v: View) { if (v is TextView) texts += v.text.toString(); if (v is DotBar) bars += v; if (v is android.view.ViewGroup) (0 until v.childCount).forEach { walk(v.getChildAt(it)) } }
        walk(c.get().window.decorView)
        for (t in listOf("NIGHT DRIVE", "NOVA SIGNAL", "1:29", "3:42", "OUTPUT", "OPEN")) assertTrue("$t in $texts", t in texts)
        assertEquals(89, bars[0].progress)
        assertEquals(222, bars[0].max)
        assertTrue(bars[0].isEnabled)
        c.pause().stop().destroy()
    }

    @Test fun settingsLeadToTheAccessAndSayWhenItIsOn() {
        fun texts(): List<String> {
            val out = mutableListOf<String>()
            fun walk(v: View) { if (v is TextView) out += v.text.toString(); if (v is android.view.ViewGroup) (0 until v.childCount).forEach { walk(v.getChildAt(it)) } }
            val c = Robolectric.buildActivity(MainActivity::class.java, Intent().putExtra(MainActivity.EXTRA_SECTION, MainActivity.MUSIC)).setup()
            walk(c.get().window.decorView)
            c.pause().stop().destroy()
            return out
        }
        FakePlayer.allow(ctx, false)
        assertTrue("Povolit přístup k přehrávání" in texts())
        FakePlayer.allow(ctx, true)
        assertTrue(texts().let { t -> "Povolit přístup k přehrávání" !in t && t.any { it.startsWith("Propojeno ✓") } })
    }
}
