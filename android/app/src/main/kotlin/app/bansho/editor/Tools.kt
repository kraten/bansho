package app.bansho.editor

import app.bansho.model.BrushKind
import app.bansho.model.BrushSpec
import app.bansho.model.ShapeKind

enum class Tool(val id: String) {
    PEN("pen"),
    BALLPOINT("ballpoint"),
    HIGHLIGHTER("highlighter"),
    ERASER("eraser"),
    LASSO("lasso"),
    SHAPE("shape"),

    /** Typed words: a tap on the page opens a box to type in. */
    TEXT("text"),
    ;

    /** True for the tools that put ink on the page and so have a colour and a width. */
    val hasInk: Boolean get() = this == PEN || this == BALLPOINT || this == HIGHLIGHTER || this == SHAPE

    companion object {
        fun fromId(id: String?): Tool = entries.firstOrNull { it.id == id } ?: PEN
    }
}

enum class EraserMode(val id: String) {
    /** Touching a stroke removes all of it. */
    STROKE("stroke"),

    /** Only the part under the eraser is removed. */
    PRECISE("precise"),
    ;

    companion object {
        fun fromId(id: String?): EraserMode = entries.firstOrNull { it.id == id } ?: STROKE
    }
}

/** What a finger does on the page. */
enum class FingerMode(val id: String) {
    /** Fingers draw until a stylus is used once; from then on they move the page. */
    AUTO("auto"),
    DRAW("draw"),
    NAVIGATE("navigate"),
    ;

    companion object {
        fun fromId(id: String?): FingerMode = entries.firstOrNull { it.id == id } ?: AUTO
    }
}

/** The colours and widths one tool offers, and which of each is picked. */
data class InkPreset(
    val colors: List<Int>,
    val colorIndex: Int,
    val sizes: List<Float>,
    val sizeIndex: Int,
) {
    val color: Int get() = colors[colorIndex.coerceIn(0, colors.lastIndex)]
    val size: Float get() = sizes[sizeIndex.coerceIn(0, sizes.lastIndex)]

    fun withColorAt(index: Int, argb: Int): InkPreset =
        copy(colors = colors.toMutableList().also { it[index] = argb }, colorIndex = index)

    fun withSizeAt(index: Int, size: Float): InkPreset =
        copy(sizes = sizes.toMutableList().also { it[index] = size }, sizeIndex = index)
}

/** Everything about the tools that the user can change. Saved between sessions. */
data class ToolState(
    val tool: Tool = Tool.PEN,
    val pen: InkPreset = Defaults.PEN,
    val ballpoint: InkPreset = Defaults.BALLPOINT,
    val highlighter: InkPreset = Defaults.HIGHLIGHTER,
    val shape: InkPreset = Defaults.SHAPE,
    /** The text tool's colours, and its letter sizes in page points. */
    val text: InkPreset = Defaults.TEXT,
    val shapeKind: ShapeKind = ShapeKind.LINE,
    val eraserMode: EraserMode = EraserMode.STROKE,
    val eraserSizeIndex: Int = 1,
    val fingerMode: FingerMode = FingerMode.AUTO,
    val stylusSeen: Boolean = false,
) {
    /** Whether a finger touching the page draws with the current tool. */
    val fingerDraws: Boolean
        get() = fingerMode == FingerMode.DRAW || (fingerMode == FingerMode.AUTO && !stylusSeen)

    /** Eraser radius in page points. */
    val eraserRadius: Float get() = ERASER_RADII[eraserSizeIndex.coerceIn(0, ERASER_RADII.lastIndex)]

    fun preset(tool: Tool): InkPreset? = when (tool) {
        Tool.PEN -> pen
        Tool.BALLPOINT -> ballpoint
        Tool.HIGHLIGHTER -> highlighter
        Tool.SHAPE -> shape
        Tool.TEXT -> text
        Tool.ERASER, Tool.LASSO -> null
    }

    fun withPreset(tool: Tool, preset: InkPreset): ToolState = when (tool) {
        Tool.PEN -> copy(pen = preset)
        Tool.BALLPOINT -> copy(ballpoint = preset)
        Tool.HIGHLIGHTER -> copy(highlighter = preset)
        Tool.SHAPE -> copy(shape = preset)
        Tool.TEXT -> copy(text = preset)
        Tool.ERASER, Tool.LASSO -> this
    }

    /** The brush the given tool draws with, or null for tools that draw nothing. Text is typed, not drawn. */
    fun brush(tool: Tool = this.tool): BrushSpec? {
        if (tool == Tool.TEXT) return null
        val preset = preset(tool) ?: return null
        val kind = when (tool) {
            Tool.PEN -> BrushKind.PEN
            Tool.HIGHLIGHTER -> BrushKind.HIGHLIGHTER
            else -> BrushKind.BALLPOINT
        }
        return BrushSpec(kind, preset.color, preset.size.coerceIn(BrushSpec.MIN_SIZE, BrushSpec.MAX_SIZE))
    }

    companion object {
        /** Eraser radii in page points: small, medium, large. */
        val ERASER_RADII = listOf(5f, 10f, 20f)
    }
}

/** Starting colours and widths. Colours are opaque ARGB. */
object Defaults {
    const val INK_BLACK = 0xFF1C2120.toInt()
    const val INK_BLUE = 0xFF27479B.toInt()
    const val INK_RED = 0xFFC2382E.toInt()
    const val INK_GREEN = 0xFF1F7A54.toInt()
    const val CHALK_WHITE = 0xFFF6F4EA.toInt()

    const val INK_ORANGE = 0xFFE2742B.toInt()
    const val INK_YELLOW = 0xFFF2C94C.toInt()
    const val INK_PURPLE = 0xFF6E52DF.toInt()
    const val INK_MAGENTA = 0xFFCF4A8F.toInt()
    const val INK_GREY = 0xFF929292.toInt()
    const val INK_WHITE = 0xFFFFFFFF.toInt()

    /**
     * The ten inks a pen keeps at hand, in the order the tray shows them:
     * the warm colours, the cool ones, then grey, black and white.
     */
    private val INKS = listOf(
        INK_RED, INK_ORANGE, INK_YELLOW, INK_GREEN, INK_BLUE,
        INK_PURPLE, INK_MAGENTA, INK_GREY, INK_BLACK, INK_WHITE,
    )
    private const val BLUE = 4
    private const val BLACK = 8

    val PEN = InkPreset(
        colors = INKS,
        colorIndex = BLACK,
        sizes = listOf(0.6f, 1.0f, 1.4f, 2.0f, 2.8f, 4.0f),
        sizeIndex = 2,
    )
    val BALLPOINT = InkPreset(
        colors = INKS,
        colorIndex = BLUE,
        sizes = listOf(0.4f, 0.7f, 1.0f, 1.4f, 2.0f, 2.8f),
        sizeIndex = 2,
    )
    val HIGHLIGHTER = InkPreset(
        colors = listOf(
            0xFFFF9C7A.toInt(),
            0xFFFFC25C.toInt(),
            0xFFFFDF3D.toInt(),
            0xFF8EE06C.toInt(),
            0xFF7CC8FF.toInt(),
            0xFFE7A3F0.toInt(),
            0xFFFF93B8.toInt(),
            0xFFB9C4D0.toInt(),
            0xFFC9E86A.toInt(),
            0xFF7BE0C3.toInt(),
        ),
        colorIndex = 2,
        sizes = listOf(8f, 12f, 16f, 20f, 26f, 32f),
        sizeIndex = 2,
    )
    val SHAPE = InkPreset(
        colors = INKS,
        colorIndex = BLACK,
        sizes = listOf(0.6f, 1.0f, 1.8f, 2.6f, 3.6f, 5.0f),
        sizeIndex = 2,
    )

    /** Letter sizes in page points: from a small note to a heading. */
    val TEXT = InkPreset(
        colors = INKS,
        colorIndex = BLACK,
        sizes = listOf(12f, 16f, 20f, 26f, 34f, 44f),
        sizeIndex = 1,
    )

    /** The wider palette offered when a colour slot is edited, as rows of five. */
    val PALETTE: List<Int> = listOf(
        INK_BLACK, 0xFF55605C.toInt(), 0xFF8D9893.toInt(), 0xFFC9D0CB.toInt(), CHALK_WHITE,
        0xFF7A1F1A.toInt(), INK_RED, 0xFFE2674B.toInt(), 0xFFF09A3E.toInt(), 0xFFF2C94C.toInt(),
        0xFF14523A.toInt(), INK_GREEN, 0xFF4FA56B.toInt(), 0xFF8EC26A.toInt(), 0xFFC6D96B.toInt(),
        0xFF16305F.toInt(), INK_BLUE, 0xFF3F7FC4.toInt(), 0xFF5FB3D9.toInt(), 0xFF8AD3D0.toInt(),
        0xFF5A2A4A.toInt(), 0xFF9C3B6B.toInt(), 0xFFD0608F.toInt(), 0xFF8A5A3C.toInt(), 0xFFB98A5E.toInt(),
    )

    /** Palette for highlighters: light, clear colours that multiply well over text. */
    val HIGHLIGHT_PALETTE: List<Int> = listOf(
        0xFFFFDF3D.toInt(), 0xFFFFC25C.toInt(), 0xFFFF9C7A.toInt(), 0xFFFF93B8.toInt(), 0xFFE7A3F0.toInt(),
        0xFFC9E86A.toInt(), 0xFF8EE06C.toInt(), 0xFF7BE0C3.toInt(), 0xFF7CC8FF.toInt(), 0xFFB9C4D0.toInt(),
    )
}
