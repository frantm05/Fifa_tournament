package dev.glass.widgets

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.text.method.ReplacementTransformationMethod
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.glass.widgets.core.Box
import dev.glass.widgets.core.RADIUS_DP
import dev.glass.widgets.core.Shape
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * The glass panel that floats over the home screen: a field to type or dictate items into,
 * things bought often as one-tap suggestions and, when opened from the basket, the whole
 * list with editing, reordering and deleting.
 */
class ShoppingActivity : Activity() {
    private val painter = Executors.newSingleThreadExecutor()
    private lateinit var prefs: Prefs
    private lateinit var font: Typeface
    private lateinit var panel: LinearLayout
    private lateinit var listPart: LinearLayout
    private lateinit var status: TextView
    private lateinit var clear: View
    private lateinit var scroll: ScrollView
    private lateinit var rows: LinearLayout
    private lateinit var field: EditText
    private lateinit var confirm: ImageView
    private lateinit var chips: LinearLayout
    /** The item whose text is in the field, or null while adding new ones. */
    private var editing: Long? = null
    /** What was in the field before an item was opened for editing. */
    private var draft = ""
    private var wantKeyboard = false
    /** Bought items move down a moment after the last tick, as in the widget, so that no row slips under the finger. */
    private var settling = false
    private val settle = Runnable { settling = false; change { Shopping.settle(it) } }

    private val Int.dp get() = (this * resources.displayMetrics.density).roundToInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        font = resources.getFont(R.font.glassdot)
        window.setDecorFitsSystemWindows(false)
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        window.attributes = window.attributes.apply { dimAmount = 0.45f; blurBehindRadius = 24.dp }
        setContentView(build())
        editing = savedInstanceState?.getLong(STATE_EDITING, -1)?.takeIf { it >= 0 }
        draft = savedInstanceState?.getString(STATE_DRAFT).orEmpty()
        showMode()
        start(intent, fresh = savedInstanceState == null)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        start(intent, fresh = true)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(STATE_EDITING, editing ?: -1)
        outState.putString(STATE_DRAFT, draft)
    }

    override fun onResume() {
        super.onResume()
        refresh()   // the widget may have changed the list meanwhile
    }

    override fun onStop() {
        super.onStop()
        if (settling) { rows.removeCallbacks(settle); settle.run() }
    }

    override fun onDestroy() {
        painter.shutdown()
        super.onDestroy()
    }

    private fun start(intent: Intent, fresh: Boolean) {
        val mode = intent.getStringExtra(EXTRA_MODE)
        listPart.visibility = if (mode == MODE_LIST) View.VISIBLE else View.GONE
        refresh()
        if (!fresh) return
        // Left with Home in the middle of an edit: what comes now is a new item, not a new name for that one.
        if (editing != null) stopEditing()
        field.hint = HINT
        when (mode) {
            MODE_MIC -> dictate()
            MODE_ADD -> askKeyboard()
        }
    }

    // ---------------------------------------------------------------- screen

    private fun build(): View {
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dp, 16.dp, 16.dp, 16.dp)
            isClickable = true   // a tap beside a button must not close the panel
            background = Glass()
            // Moved by the keyboard, it lies on another part of the wallpaper.
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> v.background.invalidateSelf() }
        }
        listPart = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val head = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(dots("SHOPPING", 17f))
                    status = dots("", 14.5f, 0xD8FFFFFF.toInt())
                    addView(status)
                }, LinearLayout.LayoutParams(0, WRAP, 1f))
                clear = chip("CLEAR", "Smazat koupené") { change { Shopping.clearDone(it) } }
                addView(clear, LinearLayout.LayoutParams(WRAP, 44.dp).apply { rightMargin = 10.dp })
                addView(round("close_line", 0x2BFFFFFF, "Zavřít", 16) { finish() }, LinearLayout.LayoutParams(44.dp, 44.dp))
            }
            addView(head, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = 8.dp })
            rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            scroll = ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                isVerticalFadingEdgeEnabled = true
                setFadingEdgeLength(20.dp)
                addView(rows)
            }
            addView(scroll, LinearLayout.LayoutParams(MATCH, WRAP, 1f).apply { bottomMargin = 12.dp })
        }
        // As tall as its rows; the weight makes it give way when there are too many or the keyboard is up.
        panel.addView(listPart, LinearLayout.LayoutParams(MATCH, WRAP, 1f))

        field = EditText(this).apply {
            id = R.id.shop_field
            typeface = font
            textSize = 20f
            setTextColor(Color.WHITE)
            setHintTextColor(0x99FFFFFF.toInt())
            hint = HINT
            background = null
            setPadding(20.dp, 0, 4.dp, 0)
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
            imeOptions = EditorInfo.IME_ACTION_DONE
            transformationMethod = Capitals
            setOnEditorActionListener { _, _, _ -> submit(); true }   // and keep the keyboard for the next item
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) = fillChips()
            })
        }
        val pill = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply { cornerRadius = 100.dp.toFloat(); setColor(0x3D000000) }
            addView(field, LinearLayout.LayoutParams(0, MATCH, 1f))
            addView(round("mic_fill", 0x2BFFFFFF, "Nadiktovat", 22) { dictate() }, LinearLayout.LayoutParams(46.dp, 46.dp).apply { rightMargin = 7.dp })
        }
        confirm = round("plus_line", prefs.accent, "Přidat", 22) { submit() }
        panel.addView(LinearLayout(this).apply {
            addView(pill, LinearLayout.LayoutParams(0, MATCH, 1f).apply { rightMargin = 10.dp })
            addView(confirm, LinearLayout.LayoutParams(60.dp, 60.dp))
        }, LinearLayout.LayoutParams(MATCH, 60.dp))
        chips = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // Always room for both rows: the field must not jump as the suggestions thin out while typing.
            minimumHeight = 2 * (44.dp + 9.dp)
        }
        panel.addView(chips, LinearLayout.LayoutParams(MATCH, WRAP))

        return FrameLayout(this).apply {
            setOnClickListener { finish() }
            addView(panel, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                v.setPadding(bars.left + 14.dp, bars.top + 14.dp, bars.right + 14.dp, bars.bottom + 14.dp)
                WindowInsets.CONSUMED
            }
        }
    }

    /** Shows the list and the suggestions as they are now. */
    private fun refresh() {
        val items = Shopping.items(this)
        if (editing != null && items.none { it.id == editing }) stopEditing()
        if (listPart.visibility == View.VISIBLE) {
            val left = items.count { !it.done }
            status.text = if (items.isEmpty()) "EMPTY" else if (left == 0) "ALL DONE" else "$left LEFT"
            clear.visibility = if (items.any { it.done }) View.VISIBLE else View.GONE
            rows.removeAllViews()
            items.forEach { rows.addView(row(it), LinearLayout.LayoutParams(MATCH, 50.dp)) }
        }
        fillChips()
    }

    private fun row(item: ShopItem): View = LinearLayout(this).apply row@{
        tag = item
        gravity = Gravity.CENTER_VERTICAL
        val shade = if (item.done) 0xA8FFFFFF.toInt() else Color.WHITE
        addView(ImageView(context).apply {
            setImageResource(if (item.done) R.drawable.tick_done else R.drawable.tick_open)
            setPadding(0, 11.dp, 12.dp, 11.dp)
            contentDescription = if (item.done) "Vrátit na seznam: ${item.name}" else "Koupeno: ${item.name}"
            foreground = pressed()
            setOnClickListener { change { Shopping.toggle(it, item.id) }; settleLater() }
        }, LinearLayout.LayoutParams(40.dp, MATCH))
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            foreground = pressed()
            contentDescription = "Upravit: ${item.name} ${item.qty}".trim()
            addView(dots(item.name, 18f, shade).apply { setSingleLine(); ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP, 1f))
            if (item.qty.isNotEmpty()) addView(dots(item.qty, 15f, shade), LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = 8.dp })
            setOnClickListener { edit(item) }
        }, LinearLayout.LayoutParams(0, MATCH, 1f))
        val handle = if (item.done) View(context) else small("drag_line", "Přesunout: ${item.name}").apply { setOnTouchListener(Drag(this@row)) }
        addView(handle, LinearLayout.LayoutParams(44.dp, MATCH))
        addView(small("close_line", "Smazat: ${item.name}", 0xB0FFFFFF.toInt()).apply {
            setOnClickListener { change { Shopping.remove(it, item.id) } }
        }, LinearLayout.LayoutParams(40.dp, MATCH))
    }

    /** Two rows of suggestions that fit what is being typed. A tap adds one right away. */
    private fun fillChips() {
        chips.removeAllViews()
        val typed = field.text.toString()
        val space = resources.displayMetrics.widthPixels - 60.dp
        val measure = dots("", CHIP_TEXT).paint
        fun wide(name: String) = measure.measureText(name.uppercase()).roundToInt() + 32.dp
        var left = if (editing != null) emptyList() else Shopping.suggestions(this, typed.substringAfterLast(',').trim(), 24).filter { wide(it) <= space }
        repeat(2) {
            var used = 0
            val fit = left.takeWhile { name ->
                used += wide(name)
                used <= space
            }
            if (fit.isEmpty()) return
            left = left.drop(fit.size)
            chips.addView(LinearLayout(this).apply {
                fit.forEachIndexed { i, name ->
                    // A full row is stretched to the edges, a short one is not.
                    val lp = if (left.isEmpty()) LinearLayout.LayoutParams(wide(name), 44.dp) else LinearLayout.LayoutParams(0, 44.dp, wide(name).toFloat())
                    addView(chip(name, "Přidat na seznam: $name") { addSuggestion(name) }, lp.apply { if (i > 0) leftMargin = 8.dp })
                }
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 9.dp })
        }
    }

    // ---------------------------------------------------------------- actions

    /** Changes the list, then shows it here and on the home screen. */
    private fun change(block: (Activity) -> Unit) {
        block(this)
        refresh()
        val app = applicationContext
        painter.execute { Widgets.updateAll(app, Kind.SHOPPING) }
    }

    private fun settleLater() {
        rows.removeCallbacks(settle)
        rows.postDelayed(settle, Shopping.SETTLE_MS)
        settling = true
    }

    private fun submit() {
        val text = field.text.toString()
        val id = editing
        if (id != null) {
            if (text.isNotBlank()) change { Shopping.edit(it, id, text) }
            stopEditing()
            fillChips()
        } else {
            added(text)
        }
    }

    private fun addSuggestion(name: String) {
        // The chip completes the last thing typed; anything before it ("mléko, chl") is added too.
        added(field.text.toString().substringBeforeLast(',', ""), name)
    }

    /** Adds what was typed and possibly a suggestion, then gets the field ready for the next item. */
    private fun added(text: String, suggestion: String? = null) {
        var names = emptyList<String>()
        change { ctx -> names = Shopping.add(ctx, text) + suggestion?.let { Shopping.addName(ctx, it) }.orEmpty() }
        if (names.isEmpty()) return
        field.setText("")
        field.hint = if (names.size == 1) "+ ${names[0].uppercase()}" else "+ ${names.size} ITEMS"
        if (listPart.visibility == View.VISIBLE) {
            val newest = Shopping.items(this).indexOfFirst { it.name == names.last() }
            scroll.post { rows.getChildAt(newest)?.let { scroll.smoothScrollTo(0, it.top) } }
        }
    }

    private fun edit(item: ShopItem) {
        if (editing == null) draft = field.text.toString()
        editing = item.id
        field.setText(item.text)
        field.setSelection(field.text.length)
        showMode()
        askKeyboard()
    }

    private fun stopEditing() {
        editing = null
        field.setText(draft)
        field.setSelection(field.text.length)
        field.hint = HINT
        draft = ""
        showMode()
    }

    /** The button beside the field either adds or saves an edit. */
    private fun showMode() {
        confirm.setImageResource(if (editing != null) R.drawable.ic_check_fill else R.drawable.ic_plus_line)
        confirm.contentDescription = if (editing != null) "Uložit" else "Přidat"
    }

    private fun dictate() {
        val speak = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Region.speech(Region.country(this)))
            // Asks for punctuation, where the phone can do it: commas are what separates the items.
            .apply { if (Build.VERSION.SDK_INT >= 33) putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY) }
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Co koupit? Třeba: mléko 2 litry")
        try {
            @Suppress("DEPRECATION") startActivityForResult(speak, REQ_SPEECH)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "V telefonu není rozpoznávání řeči. Zkus mikrofon na klávesnici.", Toast.LENGTH_LONG).show()
            askKeyboard()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val heard = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (requestCode != REQ_SPEECH || resultCode != RESULT_OK || heard.isNullOrBlank()) return
        // Into the field rather than straight onto the list: what was heard may need a correction.
        val before = field.text.toString().trim()
        field.setText(if (before.isEmpty() || editing != null) heard else "$before, $heard")
        field.setSelection(field.text.length)
    }

    // ---------------------------------------------------------------- keyboard

    private fun askKeyboard() {
        field.requestFocus()
        wantKeyboard = true
        if (hasWindowFocus()) showKeyboard()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && wantKeyboard) showKeyboard()   // the system ignores the request before this moment
    }

    private fun showKeyboard() {
        wantKeyboard = false
        field.post { field.windowInsetsController?.show(WindowInsets.Type.ime()) }
    }

    // ---------------------------------------------------------------- reordering

    /** Drags a row by its handle; the rows it passes make way, and near an edge the list scrolls. */
    private inner class Drag(private val row: View) : View.OnTouchListener {
        /** Where on the screen the finger is, and where it would be if the row had not moved in the list. */
        private var finger = 0f
        private var from = 0f
        private var creeping = false
        private val creep = object : Runnable {
            override fun run() {
                val by = pull()
                val old = scroll.scrollY
                scroll.scrollBy(0, by)
                from -= scroll.scrollY - old
                step()
                creeping = scroll.scrollY != old
                if (creeping) scroll.postOnAnimation(this)
            }
        }

        override fun onTouch(handle: View, e: MotionEvent): Boolean {
            finger = e.rawY
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    from = finger
                    rows.removeCallbacks(settle)   // it would replace the row being dragged
                    rows.requestDisallowInterceptTouchEvent(true)
                    row.alpha = 0.75f
                }
                MotionEvent.ACTION_MOVE -> {
                    step()
                    if (!creeping && pull() != 0) { creeping = true; scroll.postOnAnimation(creep) }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    scroll.removeCallbacks(creep)
                    creeping = false
                    row.translationY = 0f
                    row.alpha = 1f
                    val order = (0 until rows.childCount).map { (rows.getChildAt(it).tag as ShopItem).id }
                    rows.post { change { Shopping.reorder(it, order) } }
                    if (settling) settleLater()
                }
            }
            return true
        }

        private fun top() = IntArray(2).also(scroll::getLocationOnScreen)[1]

        /** How far to scroll in one frame: nothing unless the finger is near the upper or lower edge. */
        private fun pull(): Int {
            val y = finger - top()
            return if (y < 40.dp) -6.dp else if (y > scroll.height - 40.dp) 6.dp else 0
        }

        /** Brings the row to the finger, but never out of sight. */
        private fun step() {
            var shift = finger.coerceIn(top().toFloat(), (top() + scroll.height).toFloat()) - from
            val h = row.height
            while (shift > h / 2 && swap(1)) { from += h; shift -= h }
            while (shift < -h / 2 && swap(-1)) { from -= h; shift += h }
            row.translationY = shift.coerceIn(-h * 0.6f, h * 0.6f)
        }

        /** Moves the neighbour to the other side; moving [row] itself would end its touch. */
        private fun swap(by: Int): Boolean {
            val i = rows.indexOfChild(row)
            val other = rows.getChildAt(i + by) ?: return false
            if ((other.tag as ShopItem).parked) return false
            rows.removeView(other)
            rows.addView(other, rows.indexOfChild(row) + if (by > 0) 0 else 1)
            return true
        }
    }

    // ---------------------------------------------------------------- view helpers

    private fun dots(s: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply {
        typeface = font
        text = s.uppercase()
        textSize = size
        setTextColor(color)
        includeFontPadding = false
    }

    private fun pressed() = getDrawable(R.drawable.veil_row)

    private fun chip(label: String, description: String, onClick: () -> Unit) = dots(label, CHIP_TEXT).apply {
        gravity = Gravity.CENTER
        setSingleLine()
        setPadding(14.dp, 0, 14.dp, 0)
        background = GradientDrawable().apply { cornerRadius = 100.dp.toFloat(); setColor(0x24FFFFFF) }
        foreground = pressed()
        contentDescription = description
        setOnClickListener { onClick() }
    }

    private fun small(icon: String, description: String, color: Int = Color.WHITE) = ImageView(this).apply {
        setImageResource(Icons.id(context, icon))
        imageTintList = ColorStateList.valueOf(color)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(12.dp, 12.dp, 12.dp, 12.dp)
        foreground = pressed()
        contentDescription = description
    }

    /** A round button with an icon of [size] dp in the middle. */
    private fun round(icon: String, color: Int, description: String, size: Int, onClick: () -> Unit) = ImageView(this).apply {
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

    /** The widgets' own glass, lined up with the wallpaper behind the panel. */
    private inner class Glass : Drawable() {
        private var painter: Pair<Point, Painter>? = null

        override fun draw(canvas: Canvas) {
            val at = IntArray(2).also(panel::getLocationOnScreen).let { Point(it[0], it[1]) }
            val p = painter?.takeIf { it.first == at }?.second
                ?: Painter(this@ShoppingActivity, prefs, at).also { painter = at to it }
            p.on(canvas) { p.glass(Box(0f, 0f, bounds.width().toFloat(), bounds.height().toFloat()), Shape.ROUND, RADIUS_DP * p.dp, solid = true) }
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(filter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** Shows what is typed in capitals, as everywhere in the widgets, and keeps the text as typed. */
    private object Capitals : ReplacementTransformationMethod() {
        private val small = (('a'..'z') + "áčďéěíňóřšťúůýžäöüľĺŕô".toList()).toCharArray()
        // Line breaks of a pasted list are shown as spaces, or only its last line would be seen.
        override fun getOriginal() = small + charArrayOf('\n', '\r')
        override fun getReplacement() = String(small).uppercase(Locale.ROOT).toCharArray() + charArrayOf(' ', '\uFEFF')
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val MODE_LIST = "shopping"
        const val MODE_ADD = "shopping_add"
        const val MODE_MIC = "shopping_mic"
        private const val HINT = "ADD ITEM"
        private const val CHIP_TEXT = 15f
        private const val STATE_EDITING = "editing"
        private const val STATE_DRAFT = "draft"
        private const val REQ_SPEECH = 1
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}
