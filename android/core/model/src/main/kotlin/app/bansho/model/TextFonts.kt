package app.bansho.model

/** The kinds the fonts for typed words come in, in the order they are offered. */
enum class FontGroup { SANS, SERIF, MONO, HANDWRITING, DISPLAY }

/**
 * A font typed words can be set in. [id] is what a text box keeps; it never
 * changes once a font is offered, so a note keeps its look. [name] is the
 * font's own name, as its makers give it.
 */
data class TextFont(val id: String, val name: String, val group: FontGroup)

/**
 * The fonts the app carries for typed words, grouped as sans serif, serif,
 * monospace, handwriting and display. Every one is under the SIL Open Font
 * Licence. The empty id is the platform's own plain sans, which words were
 * set in before there was a choice.
 */
object TextFonts {
    const val DEFAULT = ""

    /** The longest font id stored; anything longer is not one of these, and is read as the default. */
    const val MAX_ID = 40

    val ALL: List<TextFont> = listOf(
        TextFont(DEFAULT, "System sans", FontGroup.SANS),
        TextFont("open-sans", "Open Sans", FontGroup.SANS),
        TextFont("lato", "Lato", FontGroup.SANS),
        TextFont("montserrat", "Montserrat", FontGroup.SANS),
        TextFont("nunito", "Nunito", FontGroup.SANS),
        TextFont("poppins", "Poppins", FontGroup.SANS),
        TextFont("work-sans", "Work Sans", FontGroup.SANS),
        TextFont("source-sans-3", "Source Sans 3", FontGroup.SANS),
        TextFont("merriweather", "Merriweather", FontGroup.SERIF),
        TextFont("lora", "Lora", FontGroup.SERIF),
        TextFont("playfair-display", "Playfair Display", FontGroup.SERIF),
        TextFont("eb-garamond", "EB Garamond", FontGroup.SERIF),
        TextFont("libre-baskerville", "Libre Baskerville", FontGroup.SERIF),
        TextFont("crimson-pro", "Crimson Pro", FontGroup.SERIF),
        TextFont("roboto-mono", "Roboto Mono", FontGroup.MONO),
        TextFont("source-code-pro", "Source Code Pro", FontGroup.MONO),
        TextFont("ibm-plex-mono", "IBM Plex Mono", FontGroup.MONO),
        TextFont("courier-prime", "Courier Prime", FontGroup.MONO),
        TextFont("space-mono", "Space Mono", FontGroup.MONO),
        TextFont("caveat", "Caveat", FontGroup.HANDWRITING),
        TextFont("patrick-hand", "Patrick Hand", FontGroup.HANDWRITING),
        TextFont("indie-flower", "Indie Flower", FontGroup.HANDWRITING),
        TextFont("shadows-into-light", "Shadows Into Light", FontGroup.HANDWRITING),
        TextFont("kalam", "Kalam", FontGroup.HANDWRITING),
        TextFont("dancing-script", "Dancing Script", FontGroup.HANDWRITING),
        TextFont("gloria-hallelujah", "Gloria Hallelujah", FontGroup.HANDWRITING),
        TextFont("architects-daughter", "Architects Daughter", FontGroup.HANDWRITING),
        TextFont("lobster", "Lobster", FontGroup.DISPLAY),
        TextFont("bebas-neue", "Bebas Neue", FontGroup.DISPLAY),
        TextFont("pacifico", "Pacifico", FontGroup.DISPLAY),
        TextFont("abril-fatface", "Abril Fatface", FontGroup.DISPLAY),
        TextFont("righteous", "Righteous", FontGroup.DISPLAY),
        TextFont("fredoka", "Fredoka", FontGroup.DISPLAY),
    )

    private val byId = ALL.associateBy { it.id }

    /** The font with [id], or null when no font offered has it. */
    fun find(id: String): TextFont? = byId[id]

    /** [id] when it names a font offered, else the default: a box from a newer app keeps its words. */
    fun known(id: String): String = if (id in byId) id else DEFAULT

    /** The font whose name or id matches [name], ignoring case and spaces, or null. Used by the connector. */
    fun named(name: String): TextFont? {
        val wanted = name.lowercase().filter { it.isLetterOrDigit() }
        return ALL.firstOrNull { font ->
            font.name.lowercase().filter { it.isLetterOrDigit() } == wanted ||
                font.id.filter { it.isLetterOrDigit() } == wanted
        }
    }
}
