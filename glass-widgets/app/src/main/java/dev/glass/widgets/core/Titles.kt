package dev.glass.widgets.core

/** Makes names of songs and artists ready for the dot font. */
object Titles {
    private val PLAIN = mapOf(
        '‘' to "'", '’' to "'", '‚' to "'", '´' to "'", '`' to "'", '′' to "'",
        '“' to "\"", '”' to "\"", '„' to "\"", '«' to "\"", '»' to "\"", '″' to "\"",
        '‐' to "-", '‑' to "-", '–' to "-", '—' to "-", '―' to "-", '−' to "-",
        '…' to "...", '×' to "x", '•' to "-", '·' to "-", '\t' to " ", '\n' to " ", '\r' to " ",
        '\u00A0' to " ", '\u2009' to " ", '\u202F' to " ", '\u200B' to "", '\uFEFF' to "", '\u200E' to "", '\u200F' to "",
    )

    /** Typographic marks become the plain ones the font has; anything else it lacks is drawn in the phone's font. */
    fun plain(s: CharSequence?): String =
        s?.map { PLAIN[it] ?: it.toString() }?.joinToString("")?.replace(Regex(" {2,}"), " ")?.trim().orEmpty()
}
