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
import dev.glass.widgets.core.Box
import dev.glass.widgets.core.Shape
import java.io.File
import java.util.Random
import kotlin.math.max
import kotlin.math.min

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

    /** A pane of glass. */
    fun glass(box: Box, shape: Shape, radius: Float = 0f) {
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
            fill.alpha = (255 * (1f - prefs.clarity / 100f * 0.7f)).toInt()
            c.drawPath(p, fill)
            fill.shader = null; fill.colorFilter = null; fill.alpha = 255
        } else {
            fill.color = 0x1AFFFFFF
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
        fill.strokeWidth = 7f * dp
        fill.color = 0x1FFFFFFF
        fill.maskFilter = BlurMaskFilter(5f * dp, BlurMaskFilter.Blur.NORMAL)
        c.drawPath(p, fill)
        fill.maskFilter = null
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

    /** Ring gauge with a liquid fill for the battery level. */
    fun battery(ring: Box, level: Int) {
        val stroke = ring.w * 0.035f
        fill.reset(); fill.isAntiAlias = true
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = stroke
        fill.color = Color.WHITE
        c.drawCircle(ring.cx, ring.cy, ring.w / 2 - stroke / 2, fill)
        fill.style = Paint.Style.FILL

        // The liquid is the inner circle cut off at the fill line.
        val r = ring.w / 2 - stroke - ring.w * 0.065f
        val top = ring.cy + r - 2 * r * level.coerceIn(0, 100) / 100f
        val liquid = Path().apply { addCircle(ring.cx, ring.cy, r, Path.Direction.CW) }
        liquid.op(Path().apply { addRect(ring.cx - r, top, ring.cx + r, ring.cy + r, Path.Direction.CW) }, Path.Op.INTERSECT)
        fill.shader = vertical(Box(ring.cx - r, ring.cy - r, 2 * r, 2 * r), intArrayOf(shade(accent, 1.12f), shade(accent, 0.92f)))
        c.drawPath(liquid, fill)
        fill.shader = null
        icon("flashlight_fill", ring.cx, ring.cy, ring.w * 0.36f)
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
