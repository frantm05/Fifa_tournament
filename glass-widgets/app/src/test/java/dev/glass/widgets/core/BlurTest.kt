package dev.glass.widgets.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlurTest {
    private fun red(p: Int) = p shr 16 and 0xFF

    @Test fun flatColourIsUnchanged() {
        val px = IntArray(20 * 12) { 0xFF336699.toInt() }
        Blur.blur(px, 20, 12, 4)
        px.forEach { assertEquals(0xFF336699.toInt(), it) }
    }

    @Test fun brightPixelSpreadsSymmetrically() {
        val w = 31; val h = 31
        val px = IntArray(w * h) { 0xFF000000.toInt() }
        px[15 * w + 15] = 0xFFFFFFFF.toInt()
        // A single pixel is too faint to survive integer division; use a 5x5 block.
        for (y in 13..17) for (x in 13..17) px[y * w + x] = 0xFFFFFFFF.toInt()
        Blur.blur(px, w, h, 3)
        assertTrue(red(px[15 * w + 15]) in 1..254)
        assertTrue("light reaches beyond the block", red(px[15 * w + 21]) > 0)
        assertEquals(red(px[15 * w + 10]), red(px[15 * w + 20]))
        assertEquals(red(px[10 * w + 15]), red(px[20 * w + 15]))
        assertTrue(red(px[15 * w + 15]) > red(px[15 * w + 20]))
    }

    @Test fun zeroRadiusDoesNothing() {
        val px = intArrayOf(1, 2, 3, 4)
        Blur.blur(px, 2, 2, 0)
        assertEquals(listOf(1, 2, 3, 4), px.toList())
    }
}
