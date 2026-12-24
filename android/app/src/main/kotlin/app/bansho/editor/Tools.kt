package app.bansho.editor

import app.bansho.model.BrushKind
import app.bansho.model.BrushSpec
import app.bansho.model.LineHead
import app.bansho.model.LineType
import app.bansho.model.ShapeKind
import app.bansho.model.VectorStyle

enum class Tool(val id: String) {
    PEN("pen"),
    BALLPOINT("ballpoint"),
    HIGHLIGHTER("highlighter"),
    ERASER("eraser"),
    LASSO("lasso"),
    SHAPE("shape"),

    /** Typed words: a tap on the page opens a box to type in. */
    TEXT("text"),

    /** Lines and arrows that stretch and bend, picked from the arrows card. */
    ARROW("arrow"),

    /**
     * Nothing held: a finger, a pen and a mouse all move the page. Every
     * notebook opens this way. It has no place in the tray; touching the tool
     * in hand puts it down and leaves this.
     */
    HAND("hand"),
    ;

    /** True for the tools that put ink on the page and so have a colour and a width. */
    val hasInk: Boolean get() = this == PEN || this == BALLPOINT || this == HIGHLIGHTER || this == SHAPE || this == ARROW

    /** True for the tools that draw shapes and lines with a style rather than ink. */
    val drawsVectors: Boolean get() = this == SHAPE || this == ARROW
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

/** Everything about the tools that the user can change. Saved between sessions, all but the tool in hand. */
data class ToolState(
    /** A notebook opens with nothing in hand, to be read and moved about in before anything is written. */
    val tool: Tool = Tool.HAND,
    val pen: InkPreset = Defaults.PEN,
    val ballpoint: InkPreset = Defaults.BALLPOINT,
    val highlighter: InkPreset = Defaults.HIGHLIGHTER,
    val shape: InkPreset = Defaults.SHAPE,
    /** The text tool's colours, and its letter sizes in page points. */
    val text: InkPreset = Defaults.TEXT,
    val shapeKind: ShapeKind = ShapeKind.RECTANGLE,
    /** Arrows and lines from the arrows card: their colours and widths. */
    val arrow: InkPreset = Defaults.ARROW,
    /** How new shapes look, beyond their colour and width. */
    val shapeLook: VectorStyle = Defaults.SHAPE_LOOK,
    /** How new arrows look, beyond their colour and width. */
    val arrowLook: VectorStyle = Defaults.ARROW_LOOK,
    val arrowType: LineType = LineType.STRAIGHT,
    val arrowStart: LineHead = LineHead.NONE,
    val arrowEnd: LineHead = LineHead.ARROW,
    val eraserMode: EraserMode = EraserMode.STROKE,
    val eraserSizeIndex: Int = 1,
    val fingerMode: FingerMode = FingerMode.AUTO,
    val stylusSeen: Boolean = false,
    /** The font new boxes of words are set in: an id from [app.bansho.model.TextFonts]. */
    val textFont: String = "",
) {
    /** Whether a finger touching the page does what the tool in hand does, rather than moving the page. */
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
        Tool.ARROW -> arrow
        Tool.ERASER, Tool.LASSO, Tool.HAND -> null
    }

    fun withPreset(tool: Tool, preset: InkPreset): ToolState = when (tool) {
        Tool.PEN -> copy(pen = preset)
        Tool.BALLPOINT -> copy(ballpoint = preset)
        Tool.HIGHLIGHTER -> copy(highlighter = preset)
        Tool.SHAPE -> copy(shape = preset)
        Tool.TEXT -> copy(text = preset)
        Tool.ARROW -> copy(arrow = preset)
        Tool.ERASER, Tool.LASSO, Tool.HAND -> this
    }

    /** The whole look of what the shape tool or the arrow tool draws next. */
    fun vectorStyle(tool: Tool): VectorStyle = when (tool) {
        Tool.ARROW -> arrowLook.copy(strokeColor = arrow.color, strokeWidth = arrow.size).sane()
        else -> shapeLook.copy(strokeColor = shape.color, strokeWidth = shape.size).sane()
    }

    /** The look of one of the two vector tools, changed. */
    fun withLook(tool: Tool, change: (VectorStyle) -> VectorStyle): ToolState = when (tool) {
        Tool.ARROW -> copy(arrowLook = change(arrowLook))
        else -> copy(shapeLook = change(shapeLook))
    }

    /** The brush the given tool draws with, or null for tools that draw nothing. Text is typed, not drawn. */
    fun brush(tool: Tool = this.tool): BrushSpec? {
        if (tool == Tool.TEXT || tool.drawsVectors) return null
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
    /** Thin, bold and extra bold, in page points. */
    val VECTOR_WIDTHS = listOf(1f, 2f, 4f)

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
    /** Shapes come in three widths, as on a whiteboard: thin, bold and extra bold. */
    val SHAPE = InkPreset(
        colors = INKS,
        colorIndex = BLACK,
        sizes = VECTOR_WIDTHS,
        sizeIndex = 1,
    )
    val ARROW = SHAPE

    /** How new shapes and arrows look at first: sketched by a steady hand, shapes with round corners. */
    val SHAPE_LOOK = VectorStyle(strokeColor = INK_BLACK, roughness = 1, roundEdges = true)
    val ARROW_LOOK = VectorStyle(strokeColor = INK_BLACK, roughness = 1)

    /** The backgrounds a shape can have: none, and five light washes. */
    val BACKGROUNDS: List<Int> = listOf(
        0,
        0xFFFFC9C9.toInt(),
        0xFFB2F2BB.toInt(),
        0xFFA5D8FF.toInt(),
        0xFFFFEC99.toInt(),
        0xFFD0BFFF.toInt(),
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
