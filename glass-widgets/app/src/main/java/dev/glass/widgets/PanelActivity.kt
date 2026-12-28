package dev.glass.widgets

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.glass.widgets.core.Box
import dev.glass.widgets.core.RADIUS_DP
import dev.glass.widgets.core.Shape
import kotlin.math.roundToInt

/** A glass panel that floats over the home screen. A tap beside it closes it. */
abstract class PanelActivity : Activity() {
    protected lateinit var prefs: Prefs
    protected lateinit var font: Typeface

    protected val Int.dp get() = (this * resources.displayMetrics.density).roundToInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        font = resources.getFont(R.font.glassdot)
        window.setDecorFitsSystemWindows(false)
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        window.attributes = window.attributes.apply { dimAmount = 0.45f; blurBehindRadius = 24.dp }
    }

    protected fun glassPanel() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(16.dp, 16.dp, 16.dp, 16.dp)
        isClickable = true   // a tap beside a button must not close the panel
        background = Glass(this)
        // Moved by the keyboard, it lies on another part of the wallpaper.
        addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> v.background.invalidateSelf() }
    }

    /** The whole screen, with [panel] at its [gravity]. */
    protected fun frame(panel: View, gravity: Int = Gravity.BOTTOM): View = FrameLayout(this).apply {
        setOnClickListener { finish() }
        addView(panel, FrameLayout.LayoutParams(MATCH, WRAP, gravity))
        setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            v.setPadding(bars.left + 14.dp, bars.top + 14.dp, bars.right + 14.dp, bars.bottom + 14.dp)
            WindowInsets.CONSUMED
        }
    }

    protected fun dots(s: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply {
        typeface = font
        text = s.uppercase()
        textSize = size
        setTextColor(color)
        includeFontPadding = false
    }

    protected fun pressed() = getDrawable(R.drawable.veil_row)

    /** A round button with an icon of [size] dp in the middle. */
    protected fun round(icon: String, color: Int, description: String, size: Int, onClick: () -> Unit) = ImageView(this).apply {
        setImageResource(Icons.id(context, icon))
        imageTintList = ColorStateList.valueOf(Color.WHITE)
        scaleType = ImageView.ScaleType.FIT_CENTER
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
        foreground = getDrawable(R.drawable.veil_circle)?.mutate()?.apply { setTint(WidgetRenderer.VEIL_ON_DARK) }
        contentDescription = description
        addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
            val pad = (minOf(r - l, b - t) - size.dp) / 2
            if (v.paddingLeft != pad) v.post { v.setPadding(pad, pad, pad, pad) }
        }
        setOnClickListener { onClick() }
    }

    /** The widgets' own glass, lined up with the wallpaper behind the [panel]. */
    private inner class Glass(private val panel: View) : Drawable() {
        private var painter: Pair<Point, Painter>? = null

        override fun draw(canvas: Canvas) {
            val at = IntArray(2).also(panel::getLocationOnScreen).let { Point(it[0], it[1]) }
            val p = painter?.takeIf { it.first == at }?.second
                ?: Painter(this@PanelActivity, prefs, at).also { painter = at to it }
            p.on(canvas) { p.glass(Box(0f, 0f, bounds.width().toFloat(), bounds.height().toFloat()), Shape.ROUND, RADIUS_DP * p.dp, solid = true) }
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(filter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    protected companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}
