package dev.glass.widgets

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import dev.glass.widgets.core.ShopEntry
import dev.glass.widgets.core.ShopText
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * One thing on the shopping list. [done] is its tick. [parked] says it is shown among the
 * bought items at the bottom; it follows [done] only after a moment (see [Shopping.settle]),
 * so that rows do not move under a finger that is ticking one after another.
 */
data class ShopItem(val id: Long, val name: String, val qty: String = "", val done: Boolean = false, val parked: Boolean = false) {
    /** The item as it would be typed. */
    val text get() = listOf(name, qty.lowercase()).filter { it.isNotEmpty() }.joinToString(" ")
}

/** The shopping list and what has been bought before. It lives only in this app's files on the phone. */
object Shopping {
    /** How long after the last tick the bought items move down. */
    const val SETTLE_MS = 2500L
    private const val HISTORY_MAX = 200
    private val STARTERS = listOf("Mléko", "Chléb", "Vejce", "Máslo", "Banány", "Jogurt", "Káva", "Rajčata",
        "Rohlíky", "Sýr", "Šunka", "Těstoviny", "Brambory", "Jablka", "Rýže", "Kuřecí prsa",
        "Toaletní papír", "Cibule", "Okurka", "Minerálka", "Olej", "Mouka", "Cukr", "Čaj")

    private class Past(val name: String, val count: Int, val last: Long)

    private val ui = Handler(Looper.getMainLooper())

    private fun sp(ctx: Context): SharedPreferences = ctx.applicationContext.getSharedPreferences("shopping", Context.MODE_PRIVATE)

    // ---------------------------------------------------------------- reading

    /** The list in the order it is shown: what is above the bought heading, then the bought items. */
    @Synchronized
    fun items(ctx: Context): List<ShopItem> {
        val stored = load(ctx)
        // The delayed move is lost if the system stops the process in between; catch up here.
        val overdue = abs(System.currentTimeMillis() - sp(ctx).getLong("tickedAt", 0)) > SETTLE_MS
        val list = if (overdue && stored.any { it.parked != it.done }) settled(stored).also { save(ctx, it) } else stored
        return list.filter { !it.parked } + list.filter { it.parked }
    }

    /** What to offer for adding: names starting with [typed], the most often bought first, without what is on the list. */
    @Synchronized
    fun suggestions(ctx: Context, typed: String = "", count: Int): List<String> {
        val taken = load(ctx).map { ShopText.fold(it.name) }.toSet()
        val want = ShopText.fold(typed)
        return (history(ctx).sortedWith(compareByDescending<Past> { it.count }.thenByDescending { it.last }).map { it.name } + STARTERS)
            .distinctBy(ShopText::fold)
            .filter { ShopText.fold(it).let { f -> f !in taken && f.startsWith(want) } }
            .take(count)
    }

    @Synchronized
    fun hasHistory(ctx: Context) = history(ctx).isNotEmpty()

    // ---------------------------------------------------------------- changing

    /**
     * Adds everything named in [text]. Something already on the list is not doubled: it gets
     * the new quantity, and if it was bought already it is to be bought again.
     * @return the names that were understood.
     */
    @Synchronized
    fun add(ctx: Context, text: String): List<String> {
        val entries = ShopText.parse(text)
        // "Omega 3, omega 6" are two products, not one with two quantities.
        val numbers = entries.filter { it.qty.toIntOrNull() != null }.groupBy { ShopText.fold(it.name) }
        return add(ctx, entries.map { e ->
            val same = numbers[ShopText.fold(e.name)].orEmpty()
            if (e in same && same.distinctBy { it.qty }.size > 1) ShopEntry("${e.name} ${e.qty}", "") else e
        })
    }

    /** Adds something offered by [suggestions]; its name may contain numbers and is not to be read again. */
    @Synchronized
    fun addName(ctx: Context, name: String): List<String> = add(ctx, listOf(ShopEntry(name, "")))

    private fun add(ctx: Context, entries: List<ShopEntry>): List<String> {
        if (entries.isEmpty()) return emptyList()
        val list = load(ctx).toMutableList()
        val past = history(ctx).toMutableList()
        for (e in entries) {
            val key = ShopText.fold(e.name)
            val i = list.indexOfFirst { ShopText.fold(it.name) == key }
            if (i >= 0 && !list[i].done) {
                if (e.qty.isNotEmpty()) list[i] = list[i].copy(qty = e.qty)
                continue
            }
            if (i >= 0) list.removeAt(i)
            list += ShopItem((list.maxOfOrNull { it.id } ?: 0).coerceAtLeast(sp(ctx).getLong("lastId", 0)) + 1, e.name, e.qty)
            sp(ctx).edit().putLong("lastId", list.last().id).apply()
            val old = past.firstOrNull { ShopText.fold(it.name) == key }
            if (old != null) past.remove(old)
            past += Past(e.name, (old?.count ?: 0) + 1, System.currentTimeMillis())
        }
        save(ctx, list)
        saveHistory(ctx, past)
        return entries.map { it.name }
    }

    @Synchronized
    fun toggle(ctx: Context, id: Long) {
        sp(ctx).edit().putLong("tickedAt", System.currentTimeMillis()).apply()
        save(ctx, load(ctx).map { if (it.id == id) it.copy(done = !it.done) else it })
    }

    /** Moves bought items down and items ticked by mistake back up. */
    @Synchronized
    fun settle(ctx: Context) = save(ctx, settled(load(ctx)))

    private fun settled(list: List<ShopItem>) = list.map { it.copy(parked = it.done) }

    /** Removes everything that has been bought. */
    @Synchronized
    fun clearDone(ctx: Context) = save(ctx, load(ctx).filter { !it.done })

    /** Takes an item off the list. Unless it was bought, it does not count as something usually bought. */
    @Synchronized
    fun remove(ctx: Context, id: Long) {
        val item = load(ctx).firstOrNull { it.id == id } ?: return
        save(ctx, load(ctx).filter { it.id != id })
        if (!item.done) forget(ctx, item.name)
    }

    /** Rewrites an item from [text], e.g. "jogurt 6 ks". Anything after a comma is added as new items. */
    @Synchronized
    fun edit(ctx: Context, id: Long, text: String) {
        val old = load(ctx).firstOrNull { it.id == id } ?: return
        if (text.trim() == old.text) return
        val all = ShopText.parse(text)
        var e = all.firstOrNull() ?: return
        // "7 Days" was read as seven of "Days". Typing it the same way again means it is the name.
        if (all.size == 1 && text.trim().first().isDigit() && e.qty.toIntOrNull() != null && e.qty == old.qty && ShopText.fold(e.name) == ShopText.fold(old.name)) {
            e = ShopEntry(text.trim(), "")
        }
        val key = ShopText.fold(e.name)
        save(ctx, load(ctx).filter { it.id == id || ShopText.fold(it.name) != key }
            .map { if (it.id == id) it.copy(name = e.name, qty = e.qty) else it })
        if (key != ShopText.fold(old.name)) {
            forget(ctx, old.name)
            val past = history(ctx)
            val known = past.firstOrNull { ShopText.fold(it.name) == key }
            saveHistory(ctx, past - setOfNotNull(known) + Past(e.name, (known?.count ?: 0) + 1, System.currentTimeMillis()))
        } else if (e.name != old.name) {
            saveHistory(ctx, history(ctx).map { if (ShopText.fold(it.name) == key) Past(e.name, it.count, it.last) else it })
        }
        add(ctx, all.drop(1))
    }

    /** Puts the items above the bought heading into the order of [ids]. */
    @Synchronized
    fun reorder(ctx: Context, ids: List<Long>) {
        val list = load(ctx)
        save(ctx, list.sortedBy { ids.indexOf(it.id).let { i -> if (i < 0) Int.MAX_VALUE else i } })
    }

    private fun forget(ctx: Context, name: String) {
        val key = ShopText.fold(name)
        saveHistory(ctx, history(ctx).mapNotNull {
            if (ShopText.fold(it.name) != key) it else if (it.count > 1) Past(it.name, it.count - 1, it.last) else null
        })
    }

    // ---------------------------------------------------------------- the widget

    /** Repaints the widget now, and once more after the bought items have moved. */
    fun showTick(ctx: Context, pending: BroadcastReceiver.PendingResult?) {
        val app = ctx.applicationContext
        Widgets.inBackground(pending) { Widgets.updateAll(app, Kind.SHOPPING) }
        ui.removeCallbacksAndMessages(null)
        ui.postDelayed({ settle(app); Widgets.inBackground(null) { Widgets.updateAll(app, Kind.SHOPPING) } }, SETTLE_MS)
    }

    // ---------------------------------------------------------------- storage

    private fun load(ctx: Context): List<ShopItem> = objects(sp(ctx).getString("items", null)).map {
        ShopItem(it.getLong("id"), it.getString("name"), it.optString("qty"), it.optBoolean("done"), it.optBoolean("parked"))
    }

    private fun save(ctx: Context, list: List<ShopItem>) = sp(ctx).edit().putString("items", JSONArray(list.map {
        JSONObject().put("id", it.id).put("name", it.name).put("qty", it.qty).put("done", it.done).put("parked", it.parked)
    }).toString()).apply()

    private fun history(ctx: Context): List<Past> = objects(sp(ctx).getString("history", null)).map {
        Past(it.getString("name"), it.getInt("count"), it.getLong("last"))
    }

    private fun saveHistory(ctx: Context, past: List<Past>) = sp(ctx).edit().putString("history", JSONArray(
        past.sortedByDescending { it.last }.take(HISTORY_MAX).map { JSONObject().put("name", it.name).put("count", it.count).put("last", it.last) }
    ).toString()).apply()

    private fun objects(json: String?): List<JSONObject> =
        if (json == null) emptyList() else JSONArray(json).let { a -> (0 until a.length()).map(a::getJSONObject) }
}

/** Taps on the rows of the shopping widget. They change the list in place, without opening anything. */
class ShopReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.getStringExtra(EXTRA_DO)) {
            TOGGLE -> Shopping.toggle(ctx, intent.getLongExtra(EXTRA_ITEM, -1))
            CLEAR -> Shopping.clearDone(ctx)
            ADD -> Shopping.addName(ctx, intent.getStringExtra(EXTRA_ITEM) ?: return)
            else -> return
        }
        Shopping.showTick(ctx, goAsync())
    }

    companion object {
        const val EXTRA_DO = "do"
        /** The id of an item to toggle, or the name of one to add. */
        const val EXTRA_ITEM = "item"
        const val TOGGLE = "toggle"
        const val CLEAR = "clear"
        const val ADD = "add"
    }
}
