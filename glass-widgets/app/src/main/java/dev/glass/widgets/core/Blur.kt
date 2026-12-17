package dev.glass.widgets.core

/** Three box-blur passes over ARGB pixels: a close, cheap stand-in for a Gaussian blur. */
object Blur {
    fun blur(pixels: IntArray, w: Int, h: Int, radius: Int) {
        if (radius < 1) return
        val tmp = IntArray(pixels.size)
        repeat(3) {
            pass(pixels, tmp, w, h, radius, horizontal = true)
            pass(tmp, pixels, w, h, radius, horizontal = false)
        }
    }

    private fun pass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        val window = 2 * r + 1
        for (line in 0 until lines) {
            var sr = 0; var sg = 0; var sb = 0
            fun at(i: Int): Int {
                val c = i.coerceIn(0, len - 1)   // repeat the edge pixel
                return if (horizontal) src[line * w + c] else src[c * w + line]
            }
            for (i in -r..r) {
                val p = at(i)
                sr += p shr 16 and 0xFF; sg += p shr 8 and 0xFF; sb += p and 0xFF
            }
            for (i in 0 until len) {
                val out = (0xFF shl 24) or (sr / window shl 16) or (sg / window shl 8) or (sb / window)
                if (horizontal) dst[line * w + i] = out else dst[i * w + line] = out
                val add = at(i + r + 1)
                val sub = at(i - r)
                sr += (add shr 16 and 0xFF) - (sub shr 16 and 0xFF)
                sg += (add shr 8 and 0xFF) - (sub shr 8 and 0xFF)
                sb += (add and 0xFF) - (sub and 0xFF)
            }
        }
    }
}
