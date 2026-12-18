package dev.glass.widgets.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutTest {
    private val sizes = listOf(1000f to 480f, 720f to 360f, 1100f to 420f, 640f to 520f)
    private val dp = 2.75f

    private fun assertInside(outer: Box, inner: Box, what: String) {
        val eps = 0.5f
        assertTrue("$what $inner outside $outer",
            inner.x >= outer.x - eps && inner.y >= outer.y - eps &&
                inner.right <= outer.right + eps && inner.bottom <= outer.bottom + eps)
    }

    private fun overlap(a: Box, b: Box) =
        a.x < b.right && b.x < a.right && a.y < b.bottom && b.y < a.bottom

    @Test fun clockTilesStayInsideAndApart() = sizes.forEach { (w, h) ->
        val l = ClockLayout(w, h, dp)
        val bounds = Box(0f, 0f, w, h)
        val tiles = listOf(l.clockTile, l.datePill, l.weatherPill)
        tiles.forEach { assertInside(bounds, it, "tile") }
        for (i in tiles.indices) for (j in i + 1 until tiles.size) assertTrue(!overlap(tiles[i], tiles[j]))
        assertInside(l.datePill, l.dateCircle, "date circle")
        assertInside(l.datePill, l.dateText, "date text")
        assertInside(l.weatherPill, l.weatherCircle, "weather circle")
        assertInside(l.weatherPill, l.weatherText, "weather text")
        assertTrue(!overlap(l.dateCircle, l.dateText))
        assertTrue(!overlap(l.weatherCircle, l.weatherText))
    }

    @Test fun clockDigitsAndDateFitTheirTiles() = sizes.forEach { (w, h) ->
        val l = ClockLayout(w, h, dp)
        assertTrue(2 * GLYPH_EM * l.clockEm <= l.clockTile.w)
        assertTrue(2 * 0.9f * l.clockEm + l.clockRowGap <= l.clockTile.h)
        assertTrue("date must fit", 8 * GLYPH_EM * l.labelEm <= l.dateText.w)
    }

    @Test fun infoContentStaysInsideItsTiles() = sizes.forEach { (w, h) ->
        val l = InfoLayout(w, h, dp)
        assertInside(l.netPill, l.netCircle, "net circle")
        assertInside(l.netPill, l.netText, "net text")
        assertInside(l.batteryPill, l.batteryRing, "battery ring")
        assertInside(l.batteryPill, l.batteryText, "battery text")
        listOf(l.avatar, l.social1, l.social2, l.greetingText).forEach { assertInside(l.profileTile, it, "profile") }
        assertTrue(!overlap(l.social1, l.social2))
        assertTrue(!overlap(l.avatar, l.social1))
        assertEquals(l.social1.w, l.social1.h, 0.01f)
    }

    @Test fun dockButtonsAreRoundSpreadAndClearOfTheSearchPill() = sizes.forEach { (w, h) ->
        val l = DockLayout(w, h, dp)
        val bounds = Box(0f, 0f, w, h)
        l.buttons.forEach {
            assertInside(bounds, it, "button")
            assertEquals(it.w, it.h, 0.01f)
            assertTrue(!overlap(it, l.searchPill))
        }
        for (i in 0 until 3) assertTrue(l.buttons[i].right <= l.buttons[i + 1].x)
        assertInside(bounds, l.searchPill, "search")
        listOf(l.googleIcon, l.micIcon, l.lensIcon).forEach { assertInside(l.searchPill, it, "icon") }
        assertTrue(l.micIcon.right <= l.lensIcon.x)
    }

    @Test fun searchButtonsSitInsideThePillAndApart() = sizes.forEach { (w, h) ->
        val l = DockLayout(w, h, dp)
        assertInside(l.searchPill, l.micButton, "mic")
        assertInside(l.searchPill, l.lensButton, "lens")
        assertTrue(!overlap(l.micButton, l.lensButton))
        assertTrue(l.googleIcon.right <= l.micButton.x)
    }

    @Test fun centerCropKeepsAspectAndCentres() {
        val wide = centerCrop(4000, 2000, 1000, 2000)       // landscape image on a portrait screen
        assertEquals(1000f, wide.w, 0.01f); assertEquals(2000f, wide.h, 0.01f)
        assertEquals(1500f, wide.x, 0.01f); assertEquals(0f, wide.y, 0.01f)
        val same = centerCrop(1280, 2772, 1280, 2772)       // a screenshot maps 1:1
        assertEquals(Box(0f, 0f, 1280f, 2772f), same)
        val tall = centerCrop(1000, 4000, 1000, 2000)
        assertEquals(1000f, tall.y, 0.01f); assertEquals(2000f, tall.h, 0.01f)
    }
}
