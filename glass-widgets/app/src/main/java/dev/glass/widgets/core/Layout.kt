package dev.glass.widgets.core

import kotlin.math.min
import kotlin.math.roundToInt

/** A rectangle in widget pixels. Pure Kotlin so the layouts can be unit-tested off-device. */
data class Box(val x: Float, val y: Float, val w: Float, val h: Float) {
    val right get() = x + w
    val bottom get() = y + h
    val cx get() = x + w / 2
    val cy get() = y + h / 2
    fun inset(d: Float) = Box(x + d, y + d, w - 2 * d, h - 2 * d)

    companion object {
        fun centered(cx: Float, cy: Float, d: Float) = Box(cx - d / 2, cy - d / 2, d, d)
    }
}

/** The outline of a tile; it also picks the mask of the touch ripple. */
enum class Shape { ROUND, PILL, CIRCLE }

/** Tiles sit this far inside the widget so their soft shadow is not cut off. */
const val INSET_DP = 4f

/** Corner radius of the big tiles. Fixed in dp because the ripple masks are XML drawables. */
const val RADIUS_DP = 28f

/** Width of one glyph of the dot-matrix font, in em. */
const val GLYPH_EM = 0.6f

/**
 * The two-column widgets are drawn for a roughly 2:1 area. A widget resized taller than
 * that keeps the proportions and centres the tiles instead of stretching the pills.
 */
private fun designArea(w: Float, h: Float, dp: Float): Box {
    val full = Box(0f, 0f, w, h).inset(INSET_DP * dp)
    val height = min(full.h, full.w * 0.56f)
    return Box(full.x, full.y + (full.h - height) / 2, full.w, height)
}

private fun roundRadius(box: Box, dp: Float) = min(RADIUS_DP * dp, min(box.w, box.h) / 2)

/** Clock tile on the left; date pill and weather pill stacked on the right. */
class ClockLayout(w: Float, h: Float, dp: Float) {
    val inner = designArea(w, h, dp)
    val gap = inner.h * 0.074f
    val colW = (inner.w - gap) / 2
    val pillH = (inner.h - gap) / 2

    val clockTile = Box(inner.x, inner.y, colW, inner.h)
    val radius = roundRadius(clockTile, dp)
    val clockEm = min(inner.h * 0.43f, colW * 0.62f)
    val clockRowGap = clockEm * 0.09f

    val datePill = Box(inner.x + colW + gap, inner.y, colW, pillH)
    val dateCircle = Box(datePill.x, datePill.y, pillH, pillH)
    val dateText = Box(dateCircle.right + pillH * 0.23f, datePill.y, colW - pillH * 1.43f, pillH)

    val weatherPill = Box(datePill.x, inner.y + pillH + gap, colW, pillH)
    val weatherCircle = Box(weatherPill.right - pillH, weatherPill.y, pillH, pillH)
    val weatherText = Box(weatherPill.x + pillH * 0.27f, weatherPill.y, colW - pillH * 1.35f, pillH)

    /** Sized so "17/12/26" always fits beside the circle. */
    val labelEm = min(pillH * 0.155f, dateText.w / (8.2f * GLYPH_EM))

}

/** Network and battery pills on the left; profile tile with two round buttons on the right. */
class InfoLayout(w: Float, h: Float, dp: Float) {
    val inner = designArea(w, h, dp)
    val gap = inner.h * 0.074f
    val colW = (inner.w - gap) / 2
    val pillH = (inner.h - gap) / 2
    val labelEm = pillH * 0.155f

    val netPill = Box(inner.x, inner.y, colW, pillH)
    val netCircle = Box.centered(netPill.x + pillH * 0.58f, netPill.cy, pillH * 0.775f)
    val netText = textAfter(netCircle, netPill)

    val batteryPill = Box(inner.x, inner.y + pillH + gap, colW, pillH)
    val batteryRing = Box.centered(batteryPill.x + pillH * 0.58f, batteryPill.cy, pillH * 0.79f)
    val batteryText = textAfter(batteryRing, batteryPill)

    val profileTile = Box(inner.x + colW + gap, inner.y, colW, inner.h)
    val radius = roundRadius(profileTile, dp)
    private val button = min(inner.h, colW) * 0.355f
    private val leftCx = profileTile.x + colW * 0.30f
    private val rightCx = profileTile.x + colW * 0.727f
    val avatar = Box.centered(leftCx, profileTile.y + inner.h * 0.282f, button)
    val greetingText = Box(avatar.right + colW * 0.07f, avatar.y, profileTile.right - avatar.right - colW * 0.13f, avatar.h)
    val social1 = Box.centered(leftCx, profileTile.y + inner.h * 0.72f, button)
    val social2 = Box.centered(rightCx, profileTile.y + inner.h * 0.72f, button)


    private fun textAfter(circle: Box, pill: Box): Box {
        val x = circle.right + pillH * 0.12f
        return Box(x, pill.y, pill.right - x - pillH * 0.22f, pill.h)
    }
}

/** A row of four round app buttons above a search pill. */
class DockLayout(w: Float, h: Float, dp: Float) {
    val inner = Box(0f, 0f, w, h).inset(INSET_DP * dp)
    val button = min((inner.w - 3 * inner.w * 0.0355f) / 4, inner.h * 0.46f)
    val buttons: List<Box> = (0 until 4).map { i ->
        val step = (inner.w - button) / 3
        Box(inner.x + i * step, inner.y, button, button)
    }
    val pillH = min(button * 0.85f, inner.h - button - inner.h * 0.1f)
    val searchPill = Box(inner.x, inner.bottom - pillH, inner.w, pillH)
    val iconSize = pillH * 0.38f
    val googleIcon = Box.centered(searchPill.x + pillH * 0.46f, searchPill.cy, iconSize)
    val lensIcon = Box.centered(searchPill.right - pillH * 0.44f, searchPill.cy, iconSize)
    val micIcon = Box.centered(lensIcon.cx - pillH * 0.63f, searchPill.cy, iconSize)
    val micButton = Box.centered(micIcon.cx, searchPill.cy, pillH * 0.62f)
    val lensButton = Box.centered(lensIcon.cx, searchPill.cy, pillH * 0.62f)
}

/** A header (basket pill, dictation, add) above one big tile that holds the list. */
class ShoppingLayout(w: Float, h: Float, dp: Float) {
    val inner = Box(0f, 0f, w, h).inset(INSET_DP * dp)
    /** The gap and the columns of the two-column widgets at their usual 2:1 shape, so the edges line up with them. */
    val gap = inner.w * 0.037f
    private val colW = (inner.w - gap) / 2
    /** The two round buttons share the right column. */
    val headH = min((colW - gap) / 2, inner.h * 0.3f)
    val labelEm = headH * 0.188f

    val addDisc = Box(inner.right - headH, inner.y, headH, headH)
    val micDisc = Box(addDisc.x - gap - headH, inner.y, headH, headH)
    val basketPill = Box(inner.x, inner.y, micDisc.x - gap - inner.x, headH)
    val basketRing = Box.centered(basketPill.x + headH * 0.58f, basketPill.cy, headH * 0.79f)
    val basketText = (basketRing.right + headH * 0.12f).let { Box(it, basketPill.y, basketPill.right - it - headH * 0.14f, headH) }

    val listTile = Box(inner.x, inner.y + headH + gap, inner.w, inner.h - headH - gap)
    val radius = roundRadius(listTile, dp)

    // An empty list: a title and pills with what is usually bought, two in a row.
    private val margin = 16f * dp
    val againEm = 14.5f * dp
    val againTitleX = listTile.x + margin
    val againTitleY = listTile.y + 27f * dp
    val againPills: List<Box> = run {
        val top = listTile.y + 46f * dp
        val space = listTile.bottom - margin - top
        val gapY = 9f * dp
        val rows = ((space + gapY) / (44f * dp + gapY)).toInt().coerceIn(1, 4)
        val pw = (listTile.w - 2 * margin - gapY) / 2
        val ph = min((space - (rows - 1) * gapY) / rows, 60f * dp)
        (0 until rows * 2).map { i -> Box(listTile.x + margin + (i % 2) * (pw + gapY), top + (i / 2) * (ph + gapY), pw, ph) }
    }
}

/**
 * The music player: a round record between four small discs, a pill with the title and the
 * transport buttons. Everything is drawn in [u]nits of 1/1134 of the usual height, which are
 * also the units of tools/make_rings.py; a wider widget only moves the outer discs apart.
 */
class RecordLayout(w: Float, h: Float, dp: Float) {
    private val full = Box(0f, 0f, w, h).inset(INSET_DP * dp)
    val u = min(full.h / 1134f, full.w / 1052f)
    val inner = (1134f * u).let { Box(full.x, full.y + (full.h - it) / 2, full.w, it) }
    val gap = 39f * u
    /** All small discs share one size. */
    val d = 200f * u

    val dial = Box(inner.cx - 346f * u, inner.y, 692f * u, 692f * u)
    /** The bed of the cover; the ring of dots that shows the position runs around it. */
    val cover = Box.centered(dial.cx, dial.cy, 566f * u)
    val app = Box(inner.x, dial.y, d, d)
    val output = Box(inner.x, dial.bottom - d, d, d)
    val louder = Box(inner.right - d, dial.y, d, d)
    val quieter = Box(inner.right - d, dial.bottom - d, d, d)
    /** The strip with the beads of the volume, beside the record. */
    val volume = Box(dial.cx + 394f * u, dial.cy - 114f * u, 48f * u, 228f * u)

    val title = Box(inner.x, dial.bottom + gap, inner.w, 164f * u)
    val prev = Box(inner.x, title.bottom + gap, d, d)
    val next = Box(inner.right - d, prev.y, d, d)
    val play = Box(prev.right + gap, prev.y, next.x - prev.right - 2 * gap, d)

    companion object {
        /** Dots around the cover, and the radius of their ring in units. */
        const val DOTS = 60
        const val RING_R = 315f
        /** Beads of the volume, the radius of the arc they lie on and how far it reaches up and down. */
        const val BEADS = 9
        const val BEADS_R = 424f
        const val SPREAD = 13f
    }
}

/** The volume as [RecordLayout.BEADS] beads. */
object Loudness {
    /** How many beads are lit at [level] of [max]; only silence shows none. */
    fun beads(level: Int, max: Int): Int =
        if (level <= 0 || max <= 0) 0 else (level.toFloat() * RecordLayout.BEADS / max).roundToInt().coerceIn(1, RecordLayout.BEADS)

    /** The level one bead [up] or down from [level]. Phones have 15 to 150 steps, so one step may not show. */
    fun step(level: Int, max: Int, up: Boolean): Int {
        val now = beads(level, max)
        return if (up) (level + 1..max).firstOrNull { beads(it, max) > now } ?: max
        else (level - 1 downTo 0).firstOrNull { beads(it, max) < now } ?: 0
    }
}

/**
 * The part of a [srcW]x[srcH] image that fills [dstW]x[dstH] when centre-cropped,
 * the way a launcher shows a wallpaper.
 */
fun centerCrop(srcW: Int, srcH: Int, dstW: Int, dstH: Int): Box {
    val scale = min(srcW.toFloat() / dstW, srcH.toFloat() / dstH)
    val w = dstW * scale
    val h = dstH * scale
    return Box((srcW - w) / 2, (srcH - h) / 2, w, h)
}
