package app.bansho.model

/**
 * The family of mark a stroke makes. The numeric [id] is what gets stored, so
 * ids are never reused or renumbered.
 */
enum class BrushKind(val id: Int) {
    /** Pressure-sensitive pen: thin when light, full width when pressed. */
    PEN(1),

    /** Constant-width line, like a ballpoint or fineliner. Also used for shapes. */
    BALLPOINT(2),

    /** Wide translucent marker that sits behind ink. */
    HIGHLIGHTER(3),
    ;

    companion object {
        fun fromId(id: Int): BrushKind? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Everything needed, together with the samples, to redraw a stroke.
 *
 * @property colorArgb opaque sRGB colour. Translucency (the highlighter) is a
 *   property of the brush kind, not of the stored colour.
 * @property size full stroke width in page points at full pressure.
 */
data class BrushSpec(
    val kind: BrushKind,
    val colorArgb: Int,
    val size: Float,
) {
    init {
        require(size > 0f && size.isFinite()) { "brush size must be a positive number" }
    }

    companion object {
        const val MIN_SIZE = 0.3f
        const val MAX_SIZE = 40f
    }
}

/** A geometric shape a stroke was created as, kept so it can be re-edited later. */
enum class ShapeKind(val id: Int) {
    LINE(1),
    ARROW(2),
    RECTANGLE(3),
    ELLIPSE(4),
    TRIANGLE(5),

    /** Only ever drawn as a styled shape: no stroke is stored as one. */
    DIAMOND(6),
    ;

    companion object {
        fun fromId(id: Int): ShapeKind? = entries.firstOrNull { it.id == id }
    }
}
