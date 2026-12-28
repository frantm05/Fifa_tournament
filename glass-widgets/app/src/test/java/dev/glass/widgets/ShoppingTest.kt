package dev.glass.widgets

import android.app.Application
import android.appwidget.AppWidgetHostView
import android.content.Context
import android.content.Intent
import android.graphics.Point
import android.graphics.Rect
import android.speech.RecognizerIntent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/** The shopping list itself, its widget and the floating panel. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31, 35], qualifiers = "w465dp-h1008dp-440dpi")
class ShoppingTest {
    private lateinit var ctx: Context
    private val cal = Cal(103, 459, 1074, 1156, 0, 0)

    @Before fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        ctx.getSharedPreferences("shopping", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun names() = Shopping.items(ctx).map { it.name }
    private fun id(name: String) = Shopping.items(ctx).first { it.name == name }.id

    private fun widget(into: ViewGroup = AppWidgetHostView(ctx)): View {
        val v = WidgetRenderer.build(ctx, Kind.SHOPPING, 1, cal, Point(cal.w, cal.h)).apply(ctx, into)
        into.addView(v)
        return layout(v)
    }

    private fun layout(v: View): View {
        v.measure(View.MeasureSpec.makeMeasureSpec(cal.w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(cal.h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, cal.w, cal.h)
        return v
    }

    private fun send(what: String, item: Any? = null) = ShopReceiver().onReceive(ctx, Intent().putExtra(ShopReceiver.EXTRA_DO, what).apply {
        if (item is Long) putExtra(ShopReceiver.EXTRA_ITEM, item) else if (item is String) putExtra(ShopReceiver.EXTRA_ITEM, item)
    })

    // ---------------------------------------------------------------- list

    @Test fun tickedItemsStayPutForAMomentAndThenMoveDown() {
        Shopping.add(ctx, "mléko, chléb, vejce")
        send(ShopReceiver.TOGGLE, id("mléko"))
        assertEquals("nothing moves under the finger", listOf("mléko", "chléb", "vejce"), names())
        assertTrue(Shopping.items(ctx)[0].let { it.done && !it.parked })
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(Shopping.SETTLE_MS + 10))
        assertEquals(listOf("chléb", "vejce", "mléko"), names())
        send(ShopReceiver.TOGGLE, id("mléko"))
        Shopping.settle(ctx)
        assertEquals("a mistake goes back to its old place", listOf("mléko", "chléb", "vejce"), names())
    }

    @Test fun theMoveIsCaughtUpWhenTheProcessWasStopped() {
        Shopping.add(ctx, "mléko, chléb")
        Shopping.toggle(ctx, id("mléko"))
        ctx.getSharedPreferences("shopping", Context.MODE_PRIVATE).edit().putLong("tickedAt", System.currentTimeMillis() - 60_000).commit()
        assertEquals(listOf("chléb", "mléko"), names())
    }

    @Test fun addingAgainDoesNotDouble() {
        Shopping.add(ctx, "Máslo, Mléko 1 l")
        Shopping.add(ctx, "maslo; mléko 2 l")
        assertEquals(listOf("Máslo" to "", "Mléko" to "2 L"), Shopping.items(ctx).map { it.name to it.qty })
        Shopping.toggle(ctx, id("Máslo"))
        Shopping.add(ctx, "máslo")
        assertTrue("bought before, wanted again", Shopping.items(ctx).none { it.done } && names().size == 2)
        assertEquals("ids are never reused", 2, Shopping.items(ctx).map { it.id }.distinct().size)
    }

    @Test fun clearingRemovesWhatWasBoughtAndOffersItAgain() {
        Shopping.add(ctx, "Avokádo, Mléko")
        Shopping.toggle(ctx, id("Avokádo"))
        send(ShopReceiver.CLEAR)
        assertEquals(listOf("Mléko"), names())
        assertEquals("Avokádo", Shopping.suggestions(ctx, count = 3).first())
        assertFalse("what is on the list is not offered", Shopping.suggestions(ctx, count = 99).contains("Mléko"))
        assertEquals(listOf("Jogurt"), Shopping.suggestions(ctx, "jog", 5))
        send(ShopReceiver.ADD, "Avokádo")
        assertEquals(listOf("Mléko", "Avokádo"), names())
    }

    @Test fun aRemovedTypoIsNotOfferedAgain() {
        Shopping.add(ctx, "mlkéo")
        Shopping.remove(ctx, id("mlkéo"))
        assertFalse(Shopping.suggestions(ctx, count = 99).contains("mlkéo"))
        Shopping.add(ctx, "jogrt")
        Shopping.edit(ctx, id("jogrt"), "jogurt bílý 4 ks")
        assertEquals("jogurt bílý" to "4 KS", Shopping.items(ctx).single().let { it.name to it.qty })
        assertFalse(Shopping.suggestions(ctx, count = 99).contains("jogrt"))
    }

    @Test fun aBoughtItemDeletedWithTheCrossIsStillRemembered() {
        Shopping.add(ctx, "Avokádo")
        Shopping.toggle(ctx, id("Avokádo"))
        Shopping.remove(ctx, id("Avokádo"))
        assertEquals("Avokádo", Shopping.suggestions(ctx, count = 1).single())
    }

    @Test fun numbersThatBelongToNamesCanBeKept() {
        Shopping.add(ctx, "Omega 3, omega 6")
        assertEquals(listOf("Omega 3", "omega 6"), names())
        Shopping.remove(ctx, id("Omega 3")); Shopping.remove(ctx, id("omega 6"))
        Shopping.add(ctx, "7 Days")
        assertEquals("Days" to "7", Shopping.items(ctx).single().let { it.name to it.qty })
        Shopping.edit(ctx, id("Days"), "7 Days")
        assertEquals("7 Days" to "", Shopping.items(ctx).single().let { it.name to it.qty })
        Shopping.edit(ctx, id("7 Days"), "7 Days")
        assertEquals("confirming without a change changes nothing", listOf("7 Days"), names())
        Shopping.toggle(ctx, id("7 Days")); Shopping.clearDone(ctx)
        send(ShopReceiver.ADD, "7 Days")
        assertEquals("offered again under the same name", listOf("7 Days"), names())
        assertEquals("and remembered once", 0, Shopping.suggestions(ctx, count = 99).count { it.contains("Days") })
    }

    @Test fun editingLosesNothingAndFixesTheSpellingEverywhere() {
        Shopping.add(ctx, "maslo, jogurt")
        Shopping.edit(ctx, id("jogurt"), "jogurt 6 ks, mléko, chléb")
        assertEquals(listOf("maslo", "jogurt", "mléko", "chléb"), names())
        Shopping.edit(ctx, id("maslo"), "máslo")
        Shopping.toggle(ctx, id("máslo")); Shopping.clearDone(ctx)
        assertEquals("máslo", Shopping.suggestions(ctx, count = 1).single())
    }

    @Test fun reorderingKeepsEverything() {
        Shopping.add(ctx, "a1a, b1b, c1c, d1d")
        Shopping.toggle(ctx, id("d1d")); Shopping.settle(ctx)
        Shopping.reorder(ctx, listOf(id("c1c"), id("a1a"), id("b1b")))
        assertEquals(listOf("c1c", "a1a", "b1b", "d1d"), names())
    }

    // ---------------------------------------------------------------- widget

    @Test fun rowsAreInTheWidgetAndEachTakesItsOwnTap() {
        Shopping.add(ctx, "Mléko 2 l, Chléb, Vejce")
        Shopping.toggle(ctx, id("Vejce")); Shopping.settle(ctx)
        val v = widget()
        val list = v.findViewById<ListView>(R.id.shop_list)
        assertEquals("three items and the bought heading", 4, list.adapter.count)
        val box = list.parent as View
        assertEquals(View.VISIBLE, box.visibility)
        val tile = dev.glass.widgets.core.ShoppingLayout(cal.w.toFloat(), cal.h.toFloat(), ctx.resources.displayMetrics.density).listTile
        assertTrue(kotlin.math.abs(box.top - tile.y) <= 1 && kotlin.math.abs(box.bottom - tile.bottom) <= 1 && list.height == box.height)
        val row = list.getChildAt(0)
        assertEquals(ctx.resources.getDimensionPixelSize(R.dimen.shop_row), row.height)
        val name = row.findViewById<View>(R.id.row_name); val qty = row.findViewById<View>(R.id.row_qty)
        assertTrue("name and quantity do not touch", name.right <= qty.left + 2 * ctx.resources.getDimensionPixelSize(R.dimen.shop_word_pad))
        assertEquals("the middle of the word is the middle of the row", row.height / 2f, (name.top + name.bottom) / 2f, 1f)
        assertEquals("Mléko, 2 L, koupit", row.findViewById<View>(R.id.row).contentDescription)
        assertTrue(row.findViewById<View>(R.id.row).hasOnClickListeners())
        val clear = list.getChildAt(2).findViewById<View>(R.id.row_clear)
        assertTrue(clear.hasOnClickListeners() && clear.width >= 40 * 2.75)
    }

    @Test fun aLongNameStaysClearOfItsQuantity() {
        Shopping.add(ctx, "Bezlepkový chléb s dýňovými semínky a ještě něčím navíc 12 ks")
        val row = widget().findViewById<ListView>(R.id.shop_list).getChildAt(0)
        val pad = ctx.resources.getDimensionPixelSize(R.dimen.shop_word_pad)
        assertTrue(row.findViewById<View>(R.id.row_name).right - pad < row.findViewById<View>(R.id.row_qty).left + pad)
    }

    @Test fun updatingTheSameViewsSwitchesBetweenListAndEmpty() {
        // A launcher keeps the views and applies each update on top of them.
        val host = AppWidgetHostView(ctx)
        val v = widget(host)
        fun shown() = WidgetRenderer.FRAME_IDS.count { v.findViewById<View>(it).visibility == View.VISIBLE }
        assertEquals("three buttons and eight suggestions", 11, shown())
        assertEquals(View.GONE, v.findViewById<View>(R.id.shop_box).visibility)
        Shopping.add(ctx, "Mléko, Chléb")
        WidgetRenderer.build(ctx, Kind.SHOPPING, 1, cal, Point(cal.w, cal.h)).reapply(ctx, v)
        assertEquals(3, shown())
        assertEquals(2, v.findViewById<ListView>(R.id.shop_list).adapter.count)
        val adapter = v.findViewById<ListView>(R.id.shop_list).adapter
        Shopping.toggle(ctx, id("Mléko")); Shopping.settle(ctx)
        WidgetRenderer.build(ctx, Kind.SHOPPING, 1, cal, Point(cal.w, cal.h)).reapply(ctx, v)
        assertTrue("the list is refreshed, not rebuilt, so it keeps its scroll position", adapter === v.findViewById<ListView>(R.id.shop_list).adapter)
        assertEquals(3, adapter.count)
        Shopping.toggle(ctx, id("Chléb")); Shopping.clearDone(ctx)
        WidgetRenderer.build(ctx, Kind.SHOPPING, 1, cal, Point(cal.w, cal.h)).reapply(ctx, v)
        assertEquals(11, shown())
    }

    @Test fun aHugeListStaysWithinWhatAndroidAllows() {
        Shopping.add(ctx, (1..400).joinToString("\n") { "Velmi dlouhý název položky číslo x$it" })
        assertEquals(400, names().size)
        val screen = Wallpaper.screen(ctx)
        val rv = WidgetRenderer.build(ctx, Kind.SHOPPING, 1, cal, Point(cal.w, cal.h))
        val memory = android.widget.RemoteViews::class.java.getMethod("estimateMemoryUsage").invoke(rv) as Int
        assertTrue("$memory bytes", memory in 1..screen.x * screen.y * 6)
        val shown = layout(rv.apply(ctx, AppWidgetHostView(ctx))).findViewById<ListView>(R.id.shop_list).adapter.count
        assertTrue("$shown rows", shown in 30..399)
    }

    @Test fun theLastRowOfAHugeListDoesNotActAsAnItem() {
        // Launchers reuse the views of rows that scrolled away, along with what a tap did there.
        Shopping.add(ctx, (1..400).joinToString("\n") { "Velmi dlouhý název položky číslo x$it" })
        val list = widget().findViewById<ListView>(R.id.shop_list)
        val last = list.adapter.getView(list.adapter.count - 1, list.adapter.getView(0, null, list), list).findViewById<View>(R.id.row)
        assertTrue(last.contentDescription.startsWith("Nezobrazené položky"))
        val app = shadowOf(ctx as Application)
        app.clearBroadcastIntents()
        last.performClick()
        assertTrue(app.broadcastIntents.none { it.hasExtra(ShopReceiver.EXTRA_DO) })
    }

    @Test fun smallAndLargeSizesKeepTheirPartsApart() {
        for ((w, h) in listOf(1074 to 1156, 1074 to 851, 1074 to 546, 700 to 700, 1000 to 1800)) {
            val boxes = WidgetRenderer.pieces(ctx, Kind.SHOPPING, Prefs(ctx), w, h, java.util.Date()).map { it.bounds }
            for (a in boxes) for (b in boxes) if (a !== b) assertFalse("$w x $h: $a $b", Rect(a).apply { inset(2, 2) }.intersect(b))
            assertTrue(boxes.all { it.left >= 0 && it.top >= 0 && it.right <= w && it.bottom <= h })
        }
    }

    // ---------------------------------------------------------------- panel

    private fun panel(mode: String) = Robolectric.buildActivity(ShoppingActivity::class.java, Intent().putExtra(ShoppingActivity.EXTRA_MODE, mode)).setup()

    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
    private fun ShoppingActivity.views() = all(window.decorView).filter { it.isShown }
    private fun ShoppingActivity.press(description: String) = views().first { it.contentDescription == description }.performClick()
    private fun later() = shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(Shopping.SETTLE_MS + 10))
    private fun ShoppingActivity.field() = views().filterIsInstance<EditText>().single()

    @Test fun theBasketPlusAndMicOpenThePanel() {
        val app = ctx as Application
        for (key in listOf("shopping", "shopping_add", "shopping_mic")) {
            Actions.run(ctx, Actions.forKey(Prefs(ctx), key))
            val started = shadowOf(app).nextStartedActivity
            assertEquals(ShoppingActivity::class.java.name, started.component?.className)
            assertEquals(key, started.getStringExtra(ShoppingActivity.EXTRA_MODE))
            assertFalse(Actions.describe(ctx, Prefs(ctx), key).contains("není nainstalováno"))
        }
    }

    @Test fun typingAndSuggestionsAdd() {
        val a = panel(ShoppingActivity.MODE_ADD).get()
        a.field().setText("jogurt 4 ks")
        a.press("Přidat")
        assertEquals("jogurt" to "4 KS", Shopping.items(ctx).single().let { it.name to it.qty })
        assertEquals("ready for the next one", "", a.field().text.toString())
        assertFalse(a.isFinishing)
        a.field().setText("sůl, chl")
        a.press("Přidat na seznam: Chléb")
        assertEquals(listOf("jogurt", "sůl", "Chléb"), names())
        a.press("Přidat")
        assertEquals("nothing typed, nothing added", 3, names().size)
    }

    @Test fun theWholeListCanBeEdited() {
        Shopping.add(ctx, "mléko, chléb, vejce")
        val a = panel(ShoppingActivity.MODE_LIST).get()
        a.press("Koupeno: chléb")
        assertEquals("nothing moves under the finger", listOf("mléko", "chléb", "vejce"), names())
        later()
        assertEquals(listOf("mléko", "vejce", "chléb"), names())
        a.press("Smazat: vejce")
        a.press("Upravit: mléko")
        assertEquals("mléko", a.field().text.toString())
        a.field().setText("mléko 3 l")
        a.press("Uložit")
        assertEquals(listOf("mléko" to "3 L", "chléb" to ""), Shopping.items(ctx).map { it.name to it.qty })
        a.press("Smazat koupené")
        assertEquals(listOf("mléko"), names())
        assertTrue(a.views().filterIsInstance<TextView>().any { it.text == "1 LEFT" })
    }

    @Test fun anEditLeftWithHomeDoesNotSwallowTheNextItem() {
        Shopping.add(ctx, "jogurt")
        val c = panel(ShoppingActivity.MODE_LIST)
        val a = c.get()
        a.press("Upravit: jogurt")
        c.pause().stop()
        c.newIntent(Intent().putExtra(ShoppingActivity.EXTRA_MODE, ShoppingActivity.MODE_ADD)).restart().start().resume()
        assertEquals("", a.field().text.toString())
        a.field().setText("mléko")
        a.press("Přidat")
        assertEquals(listOf("jogurt", "mléko"), names())
    }

    @Test fun whatWasTypedSurvivesAnEditInBetween() {
        Shopping.add(ctx, "jogurt")
        var c = panel(ShoppingActivity.MODE_LIST)
        c.get().field().setText("mléko, chléb")
        c.get().press("Upravit: jogurt")
        c = c.recreate()   // as after a rotation
        val a = c.get()
        assertEquals("jogurt", a.field().text.toString())
        a.field().setText("jogurt 2 ks")
        a.press("Uložit")
        assertEquals("mléko, chléb", a.field().text.toString())
        a.press("Přidat")
        assertEquals(listOf("jogurt", "mléko", "chléb"), names())
    }

    @Test fun leavingThePanelMovesBoughtItemsAtOnce() {
        Shopping.add(ctx, "mléko, chléb")
        val c = panel(ShoppingActivity.MODE_LIST)
        c.get().press("Koupeno: mléko")
        c.pause().stop()
        assertEquals(listOf("chléb", "mléko"), names())
        c.destroy()
        later()
    }

    @Test fun theFieldStaysPutWhileTyping() {
        val a = panel(ShoppingActivity.MODE_ADD).get()
        fun y() = IntArray(2).also(a.field()::getLocationOnScreen)[1]
        val before = y()
        for (text in listOf("š", "šun", "šunkový salám")) {
            a.field().setText(text)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals(text, before, y())
        }
    }

    @Test fun aLongNameDoesNotHideTheSuggestions() {
        val long = "mléko chléb vejce máslo banány jogurt a ještě sýr"
        Shopping.add(ctx, long)
        Shopping.toggle(ctx, id(long)); Shopping.clearDone(ctx)
        val a = panel(ShoppingActivity.MODE_ADD).get()
        assertTrue(a.views().count { it.contentDescription?.startsWith("Přidat na seznam") == true } >= 5)
    }

    @Test fun aRowCanBeDraggedThroughALongList() {
        Shopping.add(ctx, (1..40).joinToString("\n") { "položka x$it" })
        val a = panel(ShoppingActivity.MODE_LIST).get()
        val scroll = a.views().filterIsInstance<android.widget.ScrollView>().single()
        val handle = a.views().first { it.contentDescription == "Přesunout: položka x1" }
        val at = IntArray(2).also(scroll::getLocationOnScreen)
        // An event's raw position is what it was created with, so each is made at its own height.
        fun send(action: Int, y: Float) { val e = android.view.MotionEvent.obtain(0, 0, action, 10f, y, 0); handle.dispatchTouchEvent(e); e.recycle() }
        send(android.view.MotionEvent.ACTION_DOWN, at[1] + 60f)
        send(android.view.MotionEvent.ACTION_MOVE, at[1] + scroll.height - 5f)
        repeat(600) { shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16)) }
        send(android.view.MotionEvent.ACTION_UP, at[1] + scroll.height - 5f)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue("scrolled", scroll.scrollY > 0)
        assertEquals("all are still there", 40, names().size)
        assertTrue("moved to the end: ${names().indexOf("položka x1")}", names().indexOf("položka x1") >= 38)
    }

    @Test fun dictationIsCzechOnAnEnglishPhoneAndLandsInTheField() {
        shadowOf(ctx.getSystemService(android.telephony.TelephonyManager::class.java)).setSimCountryIso("cz")
        val a = panel(ShoppingActivity.MODE_MIC).get()
        val asked = shadowOf(a).nextStartedActivityForResult.intent
        assertEquals("cs-CZ", asked.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
        shadowOf(a).receiveResult(asked, android.app.Activity.RESULT_OK,
            Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf("2 litry mléka, chléb")))
        assertEquals("2 litry mléka, chléb", a.field().text.toString())
        assertTrue("only after it is confirmed", names().isEmpty())
        a.press("Přidat")
        assertEquals(listOf("mléka", "chléb"), names())
        assertNull(shadowOf(a).nextStartedActivityForResult)
    }
}
