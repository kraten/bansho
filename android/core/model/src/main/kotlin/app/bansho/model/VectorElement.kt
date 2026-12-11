package app.bansho.model

/** What a drawn shape is. [id] is what gets stored, so ids are never reused or renumbered. */
enum class VectorKind(val id: Int) {
    RECTANGLE(1),
    DIAMOND(2),
    ELLIPSE(3),
    TRIANGLE(4),

    /** A line through [VectorElement.points], with or without heads: a line or an arrow. */
    LINE(5),
    ;

    val isBox: Boolean get() = this != LINE

    companion object {
        fun fromId(id: Int): VectorKind? = entries.firstOrNull { it.id == id }
    }
}

/** How a line is drawn. */
enum class StrokeStyle(val id: Int) {
    SOLID(0),
    DASHED(1),
    DOTTED(2),
    ;

    companion object {
        fun fromId(id: Int): StrokeStyle = entries.firstOrNull { it.id == id } ?: SOLID
    }
}

/** How a shape's inside is filled, when it has a background colour. */
enum class FillStyle(val id: Int) {
    /** Even colour. */
    SOLID(0),

    /** Close parallel strokes, as a pen would shade it. */
    HACHURE(1),

    /** Hachure both ways. */
    CROSS_HATCH(2),
    ;

    companion object {
        fun fromId(id: Int): FillStyle = entries.firstOrNull { it.id == id } ?: SOLID
    }
}

/**
 * How a line runs between its points: straight from point to point, in a
 * smooth curve through them, or in right angles, as a connector would.
 */
enum class LineType(val id: Int) {
    STRAIGHT(0),
    CURVED(1),
    ELBOW(2),
    ;

    companion object {
        fun fromId(id: Int): LineType = entries.firstOrNull { it.id == id } ?: STRAIGHT
    }
}

/** What ends a line. */
enum class LineHead(val id: Int) {
    NONE(0),

    /** Two short strokes: an open arrowhead. */
    ARROW(1),

    /** A solid triangle. */
    TRIANGLE(2),

    /** A solid dot. */
    DOT(3),

    /** A short stroke across the line. */
    BAR(4),
    ;

    companion object {
        fun fromId(id: Int): LineHead = entries.firstOrNull { it.id == id } ?: NONE
    }
}

/**
 * How a shape or a line looks.
 *
 * @property strokeColor ARGB of the outline.
 * @property fillColor ARGB of the inside, or fully transparent for none.
 * @property strokeWidth the outline's width, in page points.
 * @property roughness how hand-drawn it looks: 0 drawn with a ruler, 1 by a
 *   steady hand, 2 by a quick one.
 * @property roundEdges corners rounded, for shapes that have corners.
 * @property opacity 0 to 100, for the whole shape.
 */
data class VectorStyle(
    val strokeColor: Int,
    val fillColor: Int = 0,
    val fillStyle: FillStyle = FillStyle.SOLID,
    val strokeWidth: Float = 2f,
    val strokeStyle: StrokeStyle = StrokeStyle.SOLID,
    val roughness: Int = 1,
    val roundEdges: Boolean = false,
    val opacity: Int = 100,
) {
    val hasFill: Boolean get() = fillColor ushr 24 != 0

    /** The same style with every value kept within what can be stored and drawn. */
    fun sane(): VectorStyle = copy(
        strokeWidth = if (strokeWidth.isFinite()) strokeWidth.coerceIn(MIN_WIDTH, MAX_WIDTH) else DEFAULT_WIDTH,
        roughness = roughness.coerceIn(0, MAX_ROUGHNESS),
        opacity = opacity.coerceIn(0, 100),
    )

    companion object {
        const val MIN_WIDTH = 0.3f
        const val MAX_WIDTH = 40f
        const val DEFAULT_WIDTH = 2f
        const val MAX_ROUGHNESS = 2
    }
}

/**
 * A shape or a line drawn with a style, as a whiteboard draws one: a
 * rectangle, diamond, ellipse or triangle in a box, or a line through points
 * with heads at its ends. Unlike ink it is kept as what it is, so a line can
 * be stretched and bent and its arrowhead keeps its size.
 *
 * Its own space has the box from (0, 0) to ([width], [height]), or the line's
 * [points]; [transform] places it on the page, turned perhaps, but never
 * enlarged: an enlargement is made by changing the box or the points, so the
 * outline keeps its width.
 *
 * @property seed picks the wobble of a hand-drawn outline, so it is drawn the
 *   same every time and on every device.
 */
data class VectorElement(
    override val id: String,
    override val pageId: String,
    override val z: Long,
    val kind: VectorKind,
    val style: VectorStyle,
    val seed: Int,
    val width: Float = 0f,
    val height: Float = 0f,
    /** The line's points, x and y in turn, for [VectorKind.LINE]; empty for a box. */
    val points: FloatArray = FloatArray(0),
    val lineType: LineType = LineType.STRAIGHT,
    val startHead: LineHead = LineHead.NONE,
    val endHead: LineHead = LineHead.NONE,
    override val transform: Affine = Affine.IDENTITY,
    override val link: String? = null,
) : Element {
    val pointCount: Int get() = points.size / 2

    override val bounds: Bounds by lazy(LazyThreadSafetyMode.PUBLICATION) {
        // Room for the outline's width, its wobble and an arrowhead past the last point.
        val pad = style.strokeWidth / 2f + style.roughness * 3f +
            if (kind == VectorKind.LINE && (startHead != LineHead.NONE || endHead != LineHead.NONE)) headLength(style.strokeWidth) else 0f
        localBounds().inflate(pad).transformed(transform)
    }

    /** The box or the line's extent in its own space, without the outline's width. */
    fun localBounds(): Bounds {
        if (kind.isBox) return Bounds(0f, 0f, width, height)
        if (points.isEmpty()) return Bounds.EMPTY
        var left = points[0]
        var right = points[0]
        var top = points[1]
        var bottom = points[1]
        for (i in 0 until pointCount) {
            left = minOf(left, points[2 * i])
            right = maxOf(right, points[2 * i])
            top = minOf(top, points[2 * i + 1])
            bottom = maxOf(bottom, points[2 * i + 1])
        }
        return Bounds(left, top, right, bottom)
    }

    override fun equals(other: Any?): Boolean =
        other is VectorElement && other.id == id && other.pageId == pageId && other.z == z && other.kind == kind &&
            other.style == style && other.seed == seed && other.width == width && other.height == height &&
            other.points.contentEquals(points) && other.lineType == lineType && other.startHead == startHead &&
            other.endHead == endHead && other.transform == transform && other.link == link

    override fun hashCode(): Int = 31 * id.hashCode() + points.contentHashCode()

    companion object {
        const val MIN_SIDE = 1f
        const val MAX_SIDE = 14_400f
        const val MAX_POINTS = 512

        /** How long an arrowhead is for an outline [strokeWidth] wide, in page points. It does not grow with the line. */
        fun headLength(strokeWidth: Float): Float = 9f + 3f * strokeWidth
    }
}
