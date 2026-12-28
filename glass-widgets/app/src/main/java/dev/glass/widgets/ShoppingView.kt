package dev.glass.widgets

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import dev.glass.widgets.core.Box
import dev.glass.widgets.core.Shape
import dev.glass.widgets.core.ShoppingLayout
import java.lang.ref.SoftReference

/**
 * What is special about the shopping widget: the list. Its rows are RemoteViews sent along
 * with the widget itself, not fetched from a service later, so they cannot come up empty when
 * the system has stopped this app. (The header and the "add again" pills are ordinary pieces.)
 */
class ShoppingView(private val ctx: Context, private val l: ShoppingLayout) {
    val items = Shopping.items(ctx)
    private val again = if (items.isEmpty()) Shopping.suggestions(ctx, count = l.againPills.size) else emptyList()

    private fun px(id: Int) = ctx.resources.getDimensionPixelSize(id)
    private val pad = px(R.dimen.shop_word_pad)
    private val dp = ctx.resources.displayMetrics.density

    // ---------------------------------------------------------------- pieces

    fun pieces(): List<Piece> {
        val left = items.count { !it.done }
        val status = if (items.isEmpty()) "EMPTY" else if (left == 0) "ALL DONE" else "$left LEFT"
        return listOf(
            Piece("shopping", l.basketPill, Shape.PILL, { castShadow(l.basketPill, Shape.PILL) }) {
                glass(l.basketPill, Shape.PILL)
                val level = if (items.isEmpty()) 0f else 1f - left.toFloat() / items.size
                gauge(l.basketRing, level, "basket_fill", 0.38f, bed = 0x1FFFFFFF)
                label(l.basketText, l.labelEm, "SHOPPING" to 1f, status to 1f)
            },
            Piece("shopping_mic", l.micDisc, Shape.CIRCLE, { castShadow(l.micDisc, Shape.CIRCLE) }) {
                glass(l.micDisc, Shape.CIRCLE)
                icon("mic_fill", l.micDisc.cx, l.micDisc.cy, l.headH * 0.36f)
            },
            Piece("shopping_add", l.addDisc, Shape.CIRCLE, { castShadow(l.addDisc, Shape.CIRCLE) }) {
                disc(l.addDisc, Slot.ACCENT, onTile = false)
                icon("plus_line", l.addDisc.cx, l.addDisc.cy, l.headH * 0.34f)
            },
        ) + again.mapIndexed { i, name ->
            val b = l.againPills[i]
            Piece(AGAIN + name, b, Shape.PILL) {
                flatPill(b, 0x1CFFFFFF)
                val d = Box.centered(b.x + b.h / 2, b.cy, b.h * 0.74f)
                disc(d, "dim")
                icon("plus_line", d.cx, d.cy, b.h * 0.3f)
                val x = b.x + b.h * 1.02f
                line(name, x, b.cy, 18f * dp, maxW = b.right - x - b.h * 0.25f, minEm = 12f * dp)
            }
        }
    }

    /** The layer under everything: shadows and the big pane of glass. It is [keep]t, because ticking an item does not change it. */
    fun base(p: Painter, prefs: Prefs, cal: Cal, pieces: List<Piece>, keep: Boolean): Bitmap = synchronized(Companion) {
        val key = listOf(cal, prefs.clarity, prefs.tone, Wallpaper.stamp(ctx), items.isEmpty(), Shopping.hasHistory(ctx), dp)
        kept?.get()?.takeIf { it.first == key }?.second ?: p.layer(0, 0, cal.w, cal.h) {
            pieces.forEach { it.shadow?.invoke(p) }
            drawBase(p)
        }.also { if (keep) kept = SoftReference(key to it) }
    }

    /** The glass under the list. */
    fun drawBase(p: Painter) = with(p) {
        castShadow(l.listTile, Shape.ROUND, l.radius)
        glass(l.listTile, Shape.ROUND, l.radius)
        if (items.isEmpty()) line(if (Shopping.hasHistory(ctx)) "ADD AGAIN" else "QUICK ADD", l.againTitleX, l.againTitleY, l.againEm, color = 0xD8FFFFFF.toInt())
    }

    // ---------------------------------------------------------------- rows

    private sealed interface Row
    private class ItemRow(val item: ShopItem, val name: Bitmap, val qty: Bitmap?, val line: Boolean) : Row
    private class Heading(val title: Bitmap, val clear: Bitmap) : Row
    private class More(val text: Bitmap, val count: Int) : Row

    private fun tick(item: ShopItem) = when {
        !item.done -> R.drawable.tick_open
        item.parked -> R.drawable.tick_parked
        else -> R.drawable.tick_done
    }

    /** The rows top to bottom, as many as fit into [budget] bytes of pictures. */
    private fun rows(p: Painter, budget: Long): List<Row> {
        val out = mutableListOf<Row>()
        var used = 0L
        fun picture(s: String, em: Float, maxW: Float = Float.MAX_VALUE, minEm: Float = em, alpha: Int = 0xFF) =
            p.word(s, em * dp, pad, maxW, minEm * dp, Color.argb(alpha, 255, 255, 255)).also { used += it.byteCount }

        items.forEachIndexed { i, item ->
            if (item.parked && (i == 0 || !items[i - 1].parked)) {
                out += Heading(picture("BOUGHT", 14.5f, alpha = 0xD8), picture("CLEAR", 14.5f))
            }
            // Bought items are only dimmed: a line through dot-matrix letters makes them unreadable.
            val qty = item.qty.takeIf { it.isNotEmpty() }?.let { picture(it, 16f, alpha = if (item.done) 0xA0 else 0xF0) }
            val room = l.listTile.w - px(R.dimen.shop_name) - px(R.dimen.shop_margin) - if (qty == null) 0f else qty.width - 2 * pad + 13f * dp
            val name = picture(item.name, 20.4f, room, 14f, when { !item.done -> 0xFF; item.parked -> 0xA8; else -> 0xC0 })
            if (used > budget) {
                out += More(picture("+${items.size - i} MORE", 14.5f, alpha = 0xD8), items.size - i)
                return out
            }
            out += ItemRow(item, name, qty, line = !item.parked && i + 1 < items.size && !items[i + 1].parked)
        }
        return out
    }

    /** Fills the list of a placed widget. [used] is how much memory the widget's other pictures take. */
    fun fillList(rv: RemoteViews, p: Painter, used: Long, interactive: Boolean) {
        if (items.isEmpty()) {
            rv.setViewVisibility(R.id.shop_box, View.GONE)
            return
        }
        // Android refuses a widget whose pictures take more than six bytes per pixel of the screen.
        val screen = Wallpaper.screen(ctx)
        val rows = rows(p, (screen.x.toLong() * screen.y * 6 * 0.8).toLong() - used)
        val list = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(2)
        for (row in rows) when (row) {
            is ItemRow -> list.addItem(row.item.id, RemoteViews(ctx.packageName, R.layout.shop_row).apply {
                setImageViewResource(R.id.row_tick, tick(row.item))
                setImageViewBitmap(R.id.row_name, row.name)
                setImageViewBitmap(R.id.row_qty, row.qty)
                setViewVisibility(R.id.row_tick, View.VISIBLE)
                setViewVisibility(R.id.row_qty, if (row.qty == null) View.GONE else View.VISIBLE)
                setViewVisibility(R.id.row_line, if (row.line) View.VISIBLE else View.GONE)
                setContentDescription(R.id.row, listOf(row.item.name, row.item.qty, if (row.item.done) "koupeno" else "koupit").filter { it.isNotEmpty() }.joinToString(", "))
                if (interactive) setOnClickFillInIntent(R.id.row, Intent().putExtra(ShopReceiver.EXTRA_DO, ShopReceiver.TOGGLE).putExtra(ShopReceiver.EXTRA_ITEM, row.item.id))
            })
            is Heading -> list.addItem(HEADING_ID, RemoteViews(ctx.packageName, R.layout.shop_heading).apply {
                setImageViewBitmap(R.id.row_name, row.title)
                setImageViewBitmap(R.id.row_clear_word, row.clear)
                setContentDescription(R.id.row_clear, "Smazat koupené")
                if (interactive) setOnClickFillInIntent(R.id.row_clear, Intent().putExtra(ShopReceiver.EXTRA_DO, ShopReceiver.CLEAR))
            })
            is More -> list.addItem(MORE_ID, RemoteViews(ctx.packageName, R.layout.shop_row).apply {
                setViewVisibility(R.id.row_tick, View.GONE)
                setImageViewBitmap(R.id.row_name, row.text)
                setViewVisibility(R.id.row_qty, View.GONE)
                setViewVisibility(R.id.row_line, View.GONE)
                // The launcher may reuse the view of an item for this row, and with it what a tap did there.
                setContentDescription(R.id.row, "Nezobrazené položky: ${row.count}")
                if (interactive) setOnClickFillInIntent(R.id.row, Intent())
            })
        }
        rv.setRemoteAdapter(R.id.shop_list, list.build())
        if (interactive) rv.setPendingIntentTemplate(R.id.shop_list, PendingIntent.getBroadcast(ctx, 0, receiver(ctx),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE))   // mutable: each row fills in what it does
        rv.setViewVisibility(R.id.shop_box, View.VISIBLE)
    }

    /** Paints the same rows into the picture of a widget that has not been placed yet. */
    fun drawRows(p: Painter) {
        val t = l.listTile
        // Painted first: each word is a picture of its own and would take the painter's canvas away.
        val rows = rows(Painter(ctx, Prefs(ctx), null), Long.MAX_VALUE)
        p.clipped(Box(t.x, t.y, t.w, t.h - 12f * dp)) {
            var y = t.y + px(R.dimen.shop_pad_top)
            for (row in rows) {
                if (y > t.bottom) break
                val h = px(if (row is Heading) R.dimen.shop_heading else R.dimen.shop_row)
                val cy = y + h / 2f
                fun left(b: Bitmap, x: Int) = p.picture(b, t.x + x - pad, cy - b.height / 2f)
                fun right(b: Bitmap, x: Float) = p.picture(b, t.right - x - b.width + pad, cy - b.height / 2f)
                val margin = px(R.dimen.shop_margin)
                when (row) {
                    is ItemRow -> {
                        val d = px(R.dimen.shop_tick).toFloat()
                        p.drawable(tick(row.item), Box(t.x + margin, cy - d / 2, d, d))
                        left(row.name, px(R.dimen.shop_name))
                        row.qty?.let { right(it, margin.toFloat()) }
                        val x = t.x + px(R.dimen.shop_name)
                        if (row.line) p.drawable(R.drawable.shop_line, Box(x, y + h - 2 * dp, t.right - margin - x, 2 * dp))
                    }
                    is Heading -> {
                        left(row.title, margin)
                        val side = 10f * dp + pad
                        val ph = px(R.dimen.shop_clear_height).toFloat()
                        val pw = row.clear.width - 2 * pad + 2 * side
                        p.flatPill(Box(t.right - margin - pw, cy - ph / 2, pw, ph), 0x24FFFFFF)
                        right(row.clear, margin + side)
                    }
                    is More -> left(row.text, px(R.dimen.shop_name))
                }
                y += h
            }
        }
    }

    companion object {
        /** Prefix of the keys of the pills an empty list offers. */
        const val AGAIN = "again:"
        private var kept: SoftReference<Pair<Any, Bitmap>>? = null
        private const val HEADING_ID = -1L
        private const val MORE_ID = -2L

        private fun receiver(ctx: Context) = Intent(ctx, ShopReceiver::class.java).addFlags(Intent.FLAG_RECEIVER_FOREGROUND)

        /** The tap on an "add again" pill. */
        fun addAgain(ctx: Context, key: String): PendingIntent {
            val name = key.removePrefix(AGAIN)
            val intent = receiver(ctx).setData(Uri.fromParts("glass-add", name, null))   // makes each PendingIntent distinct
                .putExtra(ShopReceiver.EXTRA_DO, ShopReceiver.ADD).putExtra(ShopReceiver.EXTRA_ITEM, name)
            return PendingIntent.getBroadcast(ctx, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
    }
}
