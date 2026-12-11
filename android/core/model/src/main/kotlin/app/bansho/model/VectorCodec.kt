package app.bansho.model

/**
 * Binary encoding of what a [VectorElement] stores besides its place on the
 * page, version 1. Specified in `docs/spec/shape-format.md`. Integers are
 * big-endian; a float is the bits of an IEEE 754 single.
 *
 * ```
 * byte   version      always 1
 * byte   kind         VectorKind id
 * byte   flags        bit 0: round edges
 * byte   strokeStyle  StrokeStyle id
 * byte   roughness    0 to 2
 * byte   fillStyle    FillStyle id
 * byte   opacity      0 to 100
 * byte   lineType     LineType id
 * byte   startHead    LineHead id
 * byte   endHead      LineHead id
 * int32  strokeColor  ARGB
 * int32  fillColor    ARGB, transparent for none
 * float  strokeWidth  page points
 * int32  seed
 * float  width        the box, for a shape; 0 for a line
 * float  height
 * int16  count        points, for a line; 0 for a shape
 * float  x, y         each point, in turn
 * ```
 */
object VectorCodec {
    const val VERSION = 1

    private const val HEADER = 36

    fun encode(element: VectorElement): ByteArray {
        val count = element.pointCount
        val bytes = ByteArray(HEADER + count * 8)
        val style = element.style
        bytes[0] = VERSION.toByte()
        bytes[1] = element.kind.id.toByte()
        bytes[2] = (if (style.roundEdges) 1 else 0).toByte()
        bytes[3] = style.strokeStyle.id.toByte()
        bytes[4] = style.roughness.toByte()
        bytes[5] = style.fillStyle.id.toByte()
        bytes[6] = style.opacity.toByte()
        bytes[7] = element.lineType.id.toByte()
        bytes[8] = element.startHead.id.toByte()
        bytes[9] = element.endHead.id.toByte()
        Bytes.putInt(bytes, 10, style.strokeColor)
        Bytes.putInt(bytes, 14, style.fillColor)
        Bytes.putInt(bytes, 18, style.strokeWidth.toRawBits())
        Bytes.putInt(bytes, 22, element.seed)
        Bytes.putInt(bytes, 26, element.width.toRawBits())
        Bytes.putInt(bytes, 30, element.height.toRawBits())
        bytes[34] = (count ushr 8).toByte()
        bytes[35] = count.toByte()
        for (i in 0 until count * 2) Bytes.putInt(bytes, HEADER + i * 4, element.points[i].toRawBits())
        return bytes
    }

    /**
     * The element the bytes describe, with the given identity, place and stacking.
     *
     * @throws MalformedElementException when the bytes are not a shape this version can read.
     */
    fun decode(bytes: ByteArray, id: String, pageId: String, z: Long, transform: Affine): VectorElement {
        if (bytes.size < HEADER) throw MalformedElementException("truncated: ${bytes.size} bytes")
        if (bytes[0].toInt() != VERSION) throw MalformedElementException("unknown version ${bytes[0]}")
        val kind = VectorKind.fromId(bytes[1].toInt()) ?: throw MalformedElementException("unknown kind ${bytes[1]}")
        val count = ((bytes[34].toInt() and 0xFF) shl 8) or (bytes[35].toInt() and 0xFF)
        if (count > VectorElement.MAX_POINTS) throw MalformedElementException("$count points")
        if (bytes.size != HEADER + count * 8) throw MalformedElementException("${bytes.size} bytes for $count points")
        val width = Float.fromBits(Bytes.getInt(bytes, 26))
        val height = Float.fromBits(Bytes.getInt(bytes, 30))
        val points = FloatArray(count * 2) { Float.fromBits(Bytes.getInt(bytes, HEADER + it * 4)) }
        if (points.any { !it.isFinite() } || !width.isFinite() || !height.isFinite()) {
            throw MalformedElementException("a size or point that is not a number")
        }
        if (kind.isBox && (width <= 0f || height <= 0f)) throw MalformedElementException("a box of $width by $height")
        if (kind == VectorKind.LINE && count < 2) throw MalformedElementException("a line of $count points")
        val style = VectorStyle(
            strokeColor = Bytes.getInt(bytes, 10),
            fillColor = Bytes.getInt(bytes, 14),
            fillStyle = FillStyle.fromId(bytes[5].toInt()),
            strokeWidth = Float.fromBits(Bytes.getInt(bytes, 18)),
            strokeStyle = StrokeStyle.fromId(bytes[3].toInt()),
            roughness = bytes[4].toInt(),
            roundEdges = bytes[2].toInt() and 1 != 0,
            opacity = bytes[6].toInt(),
        ).sane()
        return VectorElement(
            id = id,
            pageId = pageId,
            z = z,
            kind = kind,
            style = style,
            seed = Bytes.getInt(bytes, 22),
            width = width.coerceIn(0f, VectorElement.MAX_SIDE),
            height = height.coerceIn(0f, VectorElement.MAX_SIDE),
            points = points,
            lineType = LineType.fromId(bytes[7].toInt()),
            startHead = LineHead.fromId(bytes[8].toInt()),
            endHead = LineHead.fromId(bytes[9].toInt()),
            transform = transform,
        )
    }
}
