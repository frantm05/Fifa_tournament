package dev.glass.widgets

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.widget.SeekBar
import kotlin.math.roundToInt

/** A slider drawn as a row of [count] dots with a white knob. Without [isEnabled] it only shows and has no knob. */
class DotBar(ctx: Context, private val count: Int) : SeekBar(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dp = resources.displayMetrics.density
    /** Called while the finger moves (false) and once when it lets go (true). */
    var onMove: (value: Int, done: Boolean) -> Unit = { _, _ -> }
    var held = false
        private set

    init {
        thumb = null
        progressDrawable = null
        background = null
        splitTrack = false
        val side = (KNOB / 2 * dp).roundToInt()
        setPadding(side, 0, side, 0)   // the knob may stand over either end
        setOnSeekBarChangeListener(object : OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                invalidate()
                // Moved by a key or a screen reader there is no finger to let go.
                if (fromUser) onMove(p, !held)
            }
            override fun onStartTrackingTouch(s: SeekBar) { held = true }
            override fun onStopTrackingTouch(s: SeekBar) { held = false; onMove(progress, true) }
        })
    }

    override fun onDraw(canvas: Canvas) {
        val x0 = paddingLeft.toFloat()
        val w = width - paddingLeft - paddingRight
        val cy = height / 2f
        val part = if (max > 0) progress.toFloat() / max else 0f
        val mirrored = layoutDirection == LAYOUT_DIRECTION_RTL
        fun x(at: Float) = x0 + w * (if (mirrored) 1 - at else at)
        for (i in 0 until count) {
            val at = i / (count - 1f)
            paint.color = if (at <= part && (part > 0 || isEnabled)) Color.WHITE else 0x40FFFFFF
            canvas.drawCircle(x(at), cy, DOT / 2 * dp, paint)
        }
        if (!isEnabled) return
        paint.color = 0xFFF4F4F8.toInt()
        canvas.drawCircle(x(part), cy, KNOB / 2 * dp * if (held) 1.25f else 1f, paint)
    }

    private companion object {
        const val DOT = 4.4f
        const val KNOB = 14.5f
    }
}
