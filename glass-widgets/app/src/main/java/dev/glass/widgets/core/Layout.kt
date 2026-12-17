package dev.glass.widgets.core

import kotlin.math.min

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

enum class Shape { ROUND, PILL, CIRCLE }

/** A tappable area. [key] names the action; [shape] picks the ripple mask. */
data class Target(val key: String, val box: Box, val shape: Shape)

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

    val targets = listOf(
        Target("clock", clockTile, Shape.ROUND),
        Target("date", datePill, Shape.PILL),
        Target("weather", weatherPill, Shape.PILL),
    )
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

    val targets = listOf(
        Target("network", netPill, Shape.PILL),
        Target("battery", batteryPill, Shape.PILL),
        Target("profile", Box(profileTile.x, profileTile.y, colW, inner.h * 0.5f), Shape.ROUND),
        Target("social1", social1, Shape.CIRCLE),
        Target("social2", social2, Shape.CIRCLE),
    )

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

    val targets = listOf(
        Target("dock1", buttons[0], Shape.CIRCLE),
        Target("dock2", buttons[1], Shape.CIRCLE),
        Target("dock3", buttons[2], Shape.CIRCLE),
        Target("dock4", buttons[3], Shape.CIRCLE),
        Target("search", searchPill, Shape.PILL),
        Target("mic", Box.centered(micIcon.cx, searchPill.cy, pillH * 0.62f), Shape.CIRCLE),
        Target("lens", Box.centered(lensIcon.cx, searchPill.cy, pillH * 0.62f), Shape.CIRCLE),
    )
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
