package app.bansho.model

/** Where the lines of a box of words stand across its width. */
enum class TextAlign(val id: Int) {
    START(0),
    CENTER(1),
    END(2),
    ;

    companion object {
        /** The alignment with [id], or the start for any other: a box from a newer app keeps its words. */
        fun fromId(id: Int): TextAlign = entries.firstOrNull { it.id == id } ?: START
    }
}

/** How the words of a box are set, beyond their font, size and colour: the same for all of its words. */
data class TextLook(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
    val align: TextAlign = TextAlign.START,
) {
    companion object {
        val PLAIN = TextLook()
    }
}
