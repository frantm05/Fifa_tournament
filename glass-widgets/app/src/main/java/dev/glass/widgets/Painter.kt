package dev.glass.widgets

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Build
import dev.glass.widgets.core.Box
import dev.glass.widgets.core.Shape
import java.io.File
import java.util.Random
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Draws a widget's tiles, discs, icons and labels.
 *
 * All drawing calls take widget coordinates. [layer] decides which bitmap they land in:
 * the whole widget, or one tile of it (each tappable tile is its own view, so that it
 * can react to a press on its own).
 *
 * [origin] is the widget's top-left corner on screen. With it and a stored backdrop the
 * tiles become frosted glass (the blurred wallpaper, partly see-through, with a lit rim);
 * without either they fall back to clear translucent glass.
 */
class Painter(private val ctx: Context, private val prefs: Prefs, private val origin: Point?) {
    val dp = ctx.resources.displayMetrics.density
    private var c = Canvas()
    private val frost = if (origin != null) Wallpaper.frost(ctx) else null
    private val font = ctx.resources.getFont(R.font.glassdot)
    val accent = prefs.accent

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = font
        color = Color.WHITE
        setShadowLayer(3f * dp, 0f, 0.8f * dp, 0x66000000)
    }

    /** Paints [block] into a new bitmap that shows the [w]x[h] part of the widget starting at ([x], [y]). */
    fun layer(x: Int, y: Int, w: Int, h: Int, block: () -> Unit): Bitmap {
        val bitmap = Bitmap.createBitmap(max(1, w), max(1, h), Bitmap.Config.ARGB_8888)
        c = Canvas(bitmap)
        c.translate(-x.toFloat(), -y.toFloat())
        block()
        return bitmap
    }

    /** Paints [block] straight onto the [canvas] of a view. */
    fun on(canvas: Canvas, block: () -> Unit) {
        c = canvas
        block()
    }

    private fun path(box: Box, shape: Shape, radius: Float, inset: Float = 0f): Path {
        val r = RectF(box.x + inset, box.y + inset, box.right - inset, box.bottom - inset)
        return Path().apply {
            when (shape) {
                Shape.CIRCLE -> addOval(r, Path.Direction.CW)
                Shape.PILL -> (min(r.width(), r.height()) / 2).let { addRoundRect(r, it, it, Path.Direction.CW) }
                Shape.ROUND -> max(0f, radius - inset).let { addRoundRect(r, it, it, Path.Direction.CW) }
            }
        }
    }

    /**
     * The soft shadow a tile casts on the wallpaper. Only the part outside the shape is kept,
     * because the glass itself is see-through and must not be darkened from below.
     */
    fun castShadow(box: Box, shape: Shape, radius: Float = 0f) {
        val p = path(box, shape, radius)
        fill.reset(); fill.isAntiAlias = true
        fill.color = Color.BLACK
        fill.setShadowLayer(9f * dp, 0f, 3f * dp, 0x30000000)
        c.drawPath(p, fill)
        fill.clearShadowLayer()
        c.drawPath(p, clear)
    }

    /** The shadow under a solid disc that sits on a tile; the disc covers its middle. */
    fun discShadow(box: Box) {
        fill.reset(); fill.isAntiAlias = true
        fill.color = 0x2E000000
        fill.maskFilter = BlurMaskFilter(5f * dp, BlurMaskFilter.Blur.NORMAL)
        c.drawOval(box.x + 1.5f * dp, box.y + 3.5f * dp, box.right - 1.5f * dp, box.bottom + 2.5f * dp, fill)
        fill.maskFilter = null
    }

    private fun vertical(box: Box, colors: IntArray, stops: FloatArray? = null) =
        LinearGradient(0f, box.y, 0f, box.bottom, colors, stops, Shader.TileMode.CLAMP)

    private fun diagonal(box: Box, colors: IntArray, stops: FloatArray) =
        LinearGradient(box.x, box.y, box.x + box.w * 0.55f, box.bottom, colors, stops, Shader.TileMode.CLAMP)

    /**
     * A pane of glass. A [solid] one is for the floating panel: it hides what is behind it, as
     * that would be other widgets, and is painted with nothing but what a graphics chip can do.
     */
    fun glass(box: Box, shape: Shape, radius: Float = 0f, solid: Boolean = false) {
        val p = path(box, shape, radius)
        fill.reset(); fill.isAntiAlias = true

        if (frost != null && origin != null) {
            // The blurred wallpaper, sampled exactly where this tile sits on screen. It is not
            // fully opaque: what moves on a live wallpaper stays faintly visible through it.
            val m = Matrix()
            m.setScale(Wallpaper.SCALE.toFloat(), Wallpaper.SCALE.toFloat())
            m.postTranslate(-origin.x.toFloat(), -origin.y.toFloat())
            fill.shader = BitmapShader(frost, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(m) }
            fill.isFilterBitmap = true
            fill.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply {
                setSaturation(1.18f)
                postConcat(ColorMatrix().apply { setScale(1.10f, 1.10f, 1.10f, 1f) })
            })
            fill.alpha = if (solid) 255 else (255 * (1f - prefs.clarity / 100f * 0.7f)).toInt()
            c.drawPath(p, fill)
            fill.shader = null; fill.colorFilter = null; fill.alpha = 255
        } else {
            fill.color = if (solid) 0xFF2A2A2F.toInt() else 0x1AFFFFFF
            c.drawPath(p, fill)
        }

        // Tone: milky above zero, smoked below.
        val tone = prefs.tone
        if (tone != 0) {
            val a = (min(100, kotlin.math.abs(tone)) / 100f * 0.45f * 255).toInt()
            fill.color = if (tone > 0) Color.argb(a, 255, 255, 255) else Color.argb(a, 0, 0, 0)
            c.drawPath(p, fill)
        }

        // Body light: brighter toward the upper left where the light comes from.
        fill.shader = diagonal(box, intArrayOf(0x24FFFFFF, 0x0AFFFFFF, 0x00FFFFFF, 0x12000000), floatArrayOf(0f, 0.4f, 0.7f, 1f))
        c.drawPath(p, fill)
        fill.shader = null

        // Thickness: a soft bright band just inside the edge, as light scatters in the rim.
        c.save()
        c.clipPath(p)
        fill.style = Paint.Style.STROKE
        if (solid) {
            fill.color = 0x05FFFFFF
            for (width in 2..16 step 2) { fill.strokeWidth = width * dp; c.drawPath(p, fill) }
        } else {
            fill.strokeWidth = 7f * dp
            fill.color = 0x1FFFFFFF
            fill.maskFilter = BlurMaskFilter(5f * dp, BlurMaskFilter.Blur.NORMAL)
            c.drawPath(p, fill)
            fill.maskFilter = null
        }
        fill.style = Paint.Style.FILL
        c.restore()

        // Grain keeps the blur from banding and gives the frosted feel.
        fill.shader = BitmapShader(noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        c.drawPath(p, fill)
        fill.shader = null

        // Lit rim: bright where the light enters, faint across, a glint where it leaves.
        val sw = 1.1f * dp
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = sw
        fill.shader = LinearGradient(box.x, box.y, box.right, box.bottom,
            intArrayOf(0xD9FFFFFF.toInt(), 0x59FFFFFF, 0x24FFFFFF, 0x73FFFFFF),
            floatArrayOf(0.05f, 0.36f, 0.68f, 0.97f), Shader.TileMode.CLAMP)
        c.drawPath(path(box, shape, radius, sw / 2), fill)
        fill.shader = null
        fill.style = Paint.Style.FILL
    }

    /**
     * A round button in one of the [Slot] styles, or "dim" for a quiet translucent disc.
     * [onTile] is true when the disc lies on a glass tile and may shade it.
     */
    fun disc(box: Box, style: String, onTile: Boolean = true) {
        val p = path(box, Shape.CIRCLE, 0f)
        when (style) {
            Slot.GLASS -> return glass(box, Shape.CIRCLE)
            "dim" -> {
                fill.reset(); fill.isAntiAlias = true
                fill.color = 0x2BFFFFFF
                c.drawPath(p, fill)
                return
            }
        }
        if (onTile) discShadow(box)
        fill.reset(); fill.isAntiAlias = true
        // Nearly flat: a gentle fall-off reads as a soft surface, a strong one as plastic.
        fill.shader = if (style == Slot.WHITE) {
            vertical(box, intArrayOf(0xFFFAFAFC.toInt(), 0xFFECECF1.toInt()))
        } else {
            vertical(box, intArrayOf(shade(accent, 1.07f), shade(accent, 0.95f)))
        }
        c.drawPath(p, fill)
        fill.shader = null
    }

    /** Icon colour that reads on a disc of [style]. */
    fun inkOn(style: String) = if (style == Slot.WHITE) 0xFF16161A.toInt() else Color.WHITE

    fun icon(name: String, cx: Float, cy: Float, size: Float, color: Int = Color.WHITE) {
        val d = ctx.getDrawable(Icons.id(ctx, name))?.mutate() ?: return
        d.setTint(color)
        d.setBounds((cx - size / 2).toInt(), (cy - size / 2).toInt(), (cx + size / 2).toInt(), (cy + size / 2).toInt())
        d.draw(c)
    }

    /**
     * Left-aligned lines of dot-matrix text, centred vertically in [area].
     * Each line is (text, size factor); everything shrinks together if a line is too wide.
     */
    fun label(area: Box, em: Float, vararg lines: Pair<String, Float>) {
        var fit = 1f
        for ((t, k) in lines) {
            text.textSize = em * k
            val wd = text.measureText(t.uppercase())
            if (wd > area.w && wd > 0) fit = min(fit, area.w / wd)
        }
        val sizes = lines.map { em * it.second * fit }
        val total = sizes.first() * CAP + sizes.drop(1).sum() * LINE
        var base = area.cy - total / 2 + sizes.first() * CAP
        lines.forEachIndexed { i, (t, _) ->
            if (i > 0) base += sizes[i] * LINE
            text.textSize = sizes[i]
            c.drawText(t.uppercase(), area.x, base, text)
        }
    }

    /** The big two-row clock: hours over minutes, centred in [tile]. */
    fun clock(tile: Box, em: Float, rowGap: Float, hours: String, minutes: String) {
        text.textSize = em
        val gap = em * 0.2f + rowGap
        val top = tile.cy - (2 * em * CAP + gap) / 2
        // Each glyph ends with one empty dot column; shift half of it to centre the ink.
        val x = tile.cx - text.measureText(hours) / 2 + em * 0.05f
        c.drawText(hours, x, top + em * CAP, text)
        c.drawText(minutes, x, top + em * CAP + gap + em * CAP, text)
    }

    /** One line starting at [x], its capitals centred on [cy]. Shrinks to at most [maxW] wide, but not below [minEm]: then it is cut. */
    fun line(s: String, x: Float, cy: Float, em: Float, maxW: Float = Float.MAX_VALUE, color: Int = Color.WHITE, minEm: Float = 0f) {
        val (t, size) = fit(s.uppercase(), em, maxW, minEm)
        text.textSize = size
        text.color = color
        c.drawText(t, x, cy + size * CAP / 2, text)
        text.color = Color.WHITE
    }

    /** The width of [s] without the empty dot column after its last glyph. */
    fun inkWidth(s: String, em: Float): Float {
        text.textSize = em
        return max(0f, text.measureText(s.uppercase()) - em * 0.1f)
    }

    /** [t] and its size so that it is at most [maxW] wide: shrunk down to [minEm] at most, then cut. */
    private fun fit(t: String, em: Float, maxW: Float, minEm: Float): Pair<String, Float> {
        val size = (em * min(1f, maxW / max(1f, inkWidth(t, em)))).coerceAtLeast(minEm)
        if (minEm == 0f || inkWidth(t, size) <= maxW) return t to size
        var cut = t
        while (cut.isNotEmpty() && inkWidth("$cut...", size) > maxW) cut = cut.dropLast(if (cut.last().isLowSurrogate()) 2 else 1)
        return cut.trimEnd() + "..." to size
    }

    /**
     * [s] as a picture for a row of a list, with [pad] pixels around it and its capitals in the
     * vertical middle. Too long for [maxW], it first shrinks to [minEm] and is then cut.
     */
    fun word(s: String, em: Float, pad: Int, maxW: Float = Float.MAX_VALUE, minEm: Float = em, color: Int = Color.WHITE): Bitmap {
        val (t, size) = fit(s.uppercase(), em, maxW, minEm)
        val w = ceil(inkWidth(t, size)).toInt() + 2 * pad
        val h = 2 * ceil(size * (CAP / 2 + ACCENT)).toInt() + 2 * pad
        return layer(0, 0, w, h) { line(t, pad.toFloat(), h / 2f, size, color = color) }
    }

    fun picture(b: Bitmap, x: Float, y: Float) = c.drawBitmap(b, x, y, null)

    /** [level] picks the picture of a level list, [alpha] is 0..255. */
    fun drawable(id: Int, box: Box, level: Int = 0, alpha: Int = 255) {
        val d = ctx.getDrawable(id)?.mutate() ?: return
        d.level = level
        d.alpha = alpha
        d.setBounds(box.x.toInt(), box.y.toInt(), box.right.toInt(), box.bottom.toInt())
        d.draw(c)
    }

    /** Runs [block] with everything outside [box] cut off. */
    fun clipped(box: Box, block: () -> Unit) {
        c.save()
        c.clipRect(box.x, box.y, box.right, box.bottom)
        block()
        c.restore()
    }

    /** A flat shape in one colour. */
    fun flat(box: Box, shape: Shape, color: Int) {
        fill.reset(); fill.isAntiAlias = true
        fill.color = color
        c.drawPath(path(box, shape, 0f), fill)
    }

    fun flatPill(box: Box, color: Int) = flat(box, Shape.PILL, color)

    /** The widest button: a pill in the accent colour. */
    fun accentPill(box: Box) {
        fill.reset(); fill.isAntiAlias = true
        fill.shader = vertical(box, intArrayOf(shade(accent, 1.07f), shade(accent, 0.95f)))
        c.drawPath(path(box, Shape.PILL, 0f), fill)
        fill.shader = null
    }

    /** One line centred on [cx]. Too long for [maxW], it first shrinks to [minEm] and is then cut. */
    fun centred(s: String, cx: Float, cy: Float, em: Float, minEm: Float, maxW: Float, color: Int = Color.WHITE) {
        val (t, size) = fit(s.uppercase(), em, maxW, minEm)
        line(t, cx - inkWidth(t, size) / 2, cy, size, color = color)
    }

    /** A thick line with round ends along a circle around ([cx], [cy]), [spread] degrees up and down from its right side. */
    fun slot(cx: Float, cy: Float, r: Float, spread: Float, width: Float, color: Int) {
        fill.reset(); fill.isAntiAlias = true
        fill.style = Paint.Style.STROKE; fill.strokeCap = Paint.Cap.ROUND; fill.strokeWidth = width
        fill.color = color
        c.drawArc(cx - r, cy - r, cx + r, cy + r, -spread, 2 * spread, false, fill)
        fill.style = Paint.Style.FILL
    }

    fun dot(cx: Float, cy: Float, d: Float, color: Int) {
        fill.reset(); fill.isAntiAlias = true
        fill.color = color
        c.drawCircle(cx, cy, d / 2, fill)
    }

    /** An album cover as dots on the grooves of a record: the brighter the picture, the bigger the dot. */
    fun grooves(cover: Bitmap, box: Box, color: Int) {
        val rings = 22
        val m = rings * 2 + 1
        val side = min(cover.width, cover.height)
        val square = Bitmap.createBitmap(cover, (cover.width - side) / 2, (cover.height - side) / 2, side, side)
        val small = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(square, m * 4, m * 4, true), m, m, true)
        val light = FloatArray(m * m) { i ->
            small.getPixel(i % m, i / m).let { (0.3f * Color.red(it) + 0.59f * Color.green(it) + 0.11f * Color.blue(it)) / 255f }
        }
        val dark = light.min()
        // A cover in one colour has nothing to show: it becomes a plain record of middling dots.
        val range = light.max() - dark
        fun lum(x: Int, y: Int) = light[y.coerceIn(0, m - 1) * m + x.coerceIn(0, m - 1)]
        fun at(x: Float, y: Float): Float {
            val x0 = floor(x).toInt(); val y0 = floor(y).toInt(); val fx = x - x0; val fy = y - y0
            return (lum(x0, y0) * (1 - fx) + lum(x0 + 1, y0) * fx) * (1 - fy) + (lum(x0, y0 + 1) * (1 - fx) + lum(x0 + 1, y0 + 1) * fx) * fy
        }
        val step = box.w / 2 / (rings + 0.5f)
        fill.reset(); fill.isAntiAlias = true
        fill.color = color
        for (i in 0..rings) {
            val n = max(1, (2 * PI * i).roundToInt())
            for (j in 0 until n) {
                val a = -PI / 2 + 2 * PI * j / n
                val dx = (i * step * cos(a)).toFloat(); val dy = (i * step * sin(a)).toFloat()
                val v = if (range < 0.02f) 0.4f else ((at((0.5f + dx / box.w) * m - 0.5f, (0.5f + dy / box.h) * m - 0.5f) - dark) / range).coerceIn(0f, 1f)
                c.drawCircle(box.cx + dx, box.cy + dy, step / 2 * 0.93f * max(0.2f, v.pow(0.85f)), fill)
            }
        }
    }

    /** The icon of an app that has none here: its one-colour version if it brings one, else as it is, cut to the disc. */
    fun appIcon(pkg: String, disc: Box, size: Float, color: Int): Boolean {
        val d = runCatching { ctx.packageManager.getApplicationIcon(pkg) }.getOrNull() ?: return false
        val mono = if (Build.VERSION.SDK_INT >= 33) (d as? AdaptiveIconDrawable)?.monochrome else null
        val side = if (mono != null) size * 1.9f else disc.w   // the drawing takes up only the middle of an adaptive layer
        val b = Box.centered(disc.cx, disc.cy, side)
        val picture = mono?.mutate()?.apply { setTint(color) } ?: d
        c.save()
        c.clipPath(path(disc, Shape.CIRCLE, 0f))
        picture.setBounds(b.x.toInt(), b.y.toInt(), b.right.toInt(), b.bottom.toInt())
        picture.draw(c)
        c.restore()
        return true
    }

    /** One centred line, used for the "tap to align" hint. */
    fun hint(message: String, cx: Float, cy: Float, em: Float) {
        text.textSize = em
        val wd = text.measureText(message)
        val pad = em * 0.9f
        val box = Box(cx - wd / 2 - pad, cy - em * 0.95f, wd + 2 * pad, em * 1.9f)
        fill.reset(); fill.isAntiAlias = true
        fill.color = 0xB3000000.toInt()
        c.drawPath(path(box, Shape.PILL, 0f), fill)
        c.drawText(message, cx - wd / 2, cy + em * CAP / 2, text)
    }

    fun battery(ring: Box, level: Int) = gauge(ring, level.coerceIn(0, 100) / 100f, "flashlight_fill", 0.36f)

    /** Ring gauge filled with liquid up to [level] (0..1), with an icon in the middle. */
    fun gauge(ring: Box, level: Float, icon: String, iconSize: Float, bed: Int = Color.TRANSPARENT) {
        val stroke = ring.w * 0.035f
        fill.reset(); fill.isAntiAlias = true
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = stroke
        fill.color = Color.WHITE
        c.drawCircle(ring.cx, ring.cy, ring.w / 2 - stroke / 2, fill)
        fill.style = Paint.Style.FILL

        val r = ring.w / 2 - stroke - ring.w * 0.065f
        fill.color = bed
        c.drawCircle(ring.cx, ring.cy, r, fill)
        fill.color = Color.BLACK
        // The liquid is the inner circle cut off at the fill line.
        val top = ring.cy + r - 2 * r * level
        val liquid = Path().apply { addCircle(ring.cx, ring.cy, r, Path.Direction.CW) }
        liquid.op(Path().apply { addRect(ring.cx - r, top, ring.cx + r, ring.cy + r, Path.Direction.CW) }, Path.Op.INTERSECT)
        fill.shader = vertical(Box(ring.cx - r, ring.cy - r, 2 * r, 2 * r), intArrayOf(shade(accent, 1.12f), shade(accent, 0.92f)))
        c.drawPath(liquid, fill)
        fill.shader = null
        icon(icon, ring.cx, ring.cy, ring.w * iconSize)
    }

    /** The profile photo, or a placeholder until one is chosen. */
    fun avatar(box: Box) {
        val file = avatarFile(ctx)
        val photo = if (file.exists()) BitmapFactory.decodeFile(file.path) else null
        val p = path(box, Shape.CIRCLE, 0f)
        if (photo == null) {
            disc(box, "dim")
            icon("user_fill", box.cx, box.cy, box.w * 0.46f)
            return
        }
        discShadow(box)
        val s = max(box.w / photo.width, box.h / photo.height)
        val m = Matrix()
        m.setScale(s, s)
        m.postTranslate(box.cx - photo.width * s / 2, box.cy - photo.height * s / 2)
        fill.reset(); fill.isAntiAlias = true; fill.isFilterBitmap = true
        fill.shader = BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(m) }
        c.drawPath(p, fill)
        fill.shader = null
    }

    companion object {
        /** Cap height and line pitch of the dot font, in em. */
        const val CAP = 0.7f
        const val LINE = 1.035f
        /** How far accents rise above the capitals, in em. */
        const val ACCENT = 0.32f

        fun avatarFile(ctx: Context) = File(ctx.filesDir, "avatar.png")

        fun shade(color: Int, k: Float) = Color.rgb(
            (Color.red(color) * k).toInt().coerceIn(0, 255),
            (Color.green(color) * k).toInt().coerceIn(0, 255),
            (Color.blue(color) * k).toInt().coerceIn(0, 255),
        )

        private val noise: Bitmap by lazy {
            val n = 96
            val rnd = Random(7)
            val px = IntArray(n * n) {
                val a = rnd.nextInt(16)
                if (rnd.nextBoolean()) Color.argb(a, 255, 255, 255) else Color.argb(a, 0, 0, 0)
            }
            Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
        }
    }
}
