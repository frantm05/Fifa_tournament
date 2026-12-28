package dev.glass.widgets.core

import java.text.Normalizer
import java.util.Locale

/** A typed or dictated item: "jogurt 4 ks" is the name "jogurt" and the quantity "4 KS". */
data class ShopEntry(val name: String, val qty: String)

/** Reads shopping items out of free text. Pure Kotlin so it can be unit-tested off-device. */
object ShopText {
    /** Long enough for a whole dictated sentence without commas, so that none of it is lost. */
    const val MAX_NAME = 300

    /** Units as people type or say them, to how the list writes them. */
    private val UNITS = buildMap {
        fun unit(shown: String, vararg forms: String) = forms.forEach { put(it, shown) }
        unit("X", "x", "×", "krát")
        unit("KS", "ks", "kus", "kusy", "kusů", "kusu", "pcs")
        unit("L", "l", "litr", "litry", "litrů", "litru")
        unit("ML", "ml", "mililitr", "mililitry", "mililitrů", "mililitru")
        unit("DL", "dl", "dcl", "deci", "decilitr", "decilitry", "decilitrů", "decilitru")
        unit("G", "g", "gr", "gram", "gramy", "gramů", "gramu")
        unit("DKG", "dkg", "dag", "deka", "dek")
        unit("KG", "kg", "kilo", "kila", "kil", "kilogram", "kilogramy", "kilogramů", "kilogramu")
        unit("BAL", "bal", "balení", "balíček", "balíčky", "balíčků", "balík", "balíky", "balíků")
        unit("PCK", "pck", "pack", "packs")
    }
    private const val NUMBER = """\d{1,4}(?:[.,]\d{1,2})?"""
    private val UNIT = UNITS.keys.sortedByDescending { it.length }.joinToString("|")
    private val TRAILING = Regex("""^(.+?)[\s:]+($NUMBER)\s*($UNIT)?\.?$""", RegexOption.IGNORE_CASE)
    private val LEADING_UNIT = Regex("""^($NUMBER)\s*($UNIT)\.?\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val LEADING_COUNT = Regex("""^(\d{1,4})\s+(\p{L}{3,}.*)$""")
    /** "káva 3 v 1" is a kind of coffee, not one coffee. */
    private val N_IN_ONE = Regex("""^(.*\s)?\d+\s*v\s*\d+$""", RegexOption.IGNORE_CASE)
    /** New line, semicolon, or a comma that is not a decimal one ("1,5 l"). */
    private val SEPARATOR = Regex("""[\n;]|,(?!\d)|(?<!\d),""")

    fun parse(text: String): List<ShopEntry> = text.split(SEPARATOR).mapNotNull(::one)

    private fun one(raw: String): ShopEntry? {
        val s = raw.trim().trimEnd('.').replace(Regex("""\s+"""), " ")
        if (s.none { it.isLetterOrDigit() }) return null
        if (N_IN_ONE.matches(s)) return entry(s, "", "")
        TRAILING.matchEntire(s)?.let { m -> return entry(m.groupValues[1], m.groupValues[2], m.groupValues[3]) }
        LEADING_UNIT.matchEntire(s)?.let { m -> return entry(m.groupValues[3], m.groupValues[1], m.groupValues[2]) }
        LEADING_COUNT.matchEntire(s)?.let { m -> return entry(m.groupValues[2], m.groupValues[1], "") }
        return entry(s, "", "")
    }

    private fun entry(name: String, number: String, unit: String) =
        ShopEntry(name.trim().take(MAX_NAME).trim(), listOf(number, UNITS[unit.lowercase(Locale.ROOT)].orEmpty()).filter { it.isNotEmpty() }.joinToString(" "))

    /** The form names are compared in: "Máslo", "maslo" and "MÁSLO " are the same thing. */
    fun fold(name: String): String =
        Normalizer.normalize(name.trim().lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(Regex("""\p{Mn}+"""), "")
}
