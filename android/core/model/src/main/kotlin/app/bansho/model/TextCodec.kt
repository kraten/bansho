package app.bansho.model

/** Thrown when stored text or picture bytes are truncated, oversized or not a known version. */
class MalformedElementException(message: String) : IllegalArgumentException(message)

/**
 * Binary encoding of what a [TextElement] stores besides its place on the
 * page and its colour. Specified in `docs/spec/text-and-image-format.md`.
 * Plain words in the default font are written as version 1, as they always
 * were; words with a font, a look or a width that follows them, as version 2.
 *
 * ```
 * byte   version   1, or 2
 * int32  width     the bits of an IEEE 754 single, big-endian; page points
 * int32  height    the same
 * int32  fontSize  the same
 * byte   flags     version 2 only: 1 the width follows the words, 2 bold, 4 italic, 8 underline, 16 strike
 * byte   align     version 2 only: 0 start, 1 centre, 2 end
 * byte   fontLen   version 2 only: the length of the font's id, 0 to 40
 * bytes  font      version 2 only: the font's id, printable ASCII
 * bytes  text      UTF-8, to the end; at most 20000 bytes
 * ```
 */
object TextCodec {
    const val VERSION = 2
    private const val HEADER = 13
    private const val AUTO_WIDTH = 1
    private const val BOLD = 2
    private const val ITALIC = 4
    private const val UNDERLINE = 8
    private const val STRIKE = 16

    class Decoded(
        val text: String,
        val width: Float,
        val height: Float,
        val fontSize: Float,
        val font: String = TextFonts.DEFAULT,
        val look: TextLook = TextLook.PLAIN,
        val autoWidth: Boolean = false,
    )

    fun encode(
        text: String,
        width: Float,
        height: Float,
        fontSize: Float,
        font: String = TextFonts.DEFAULT,
        look: TextLook = TextLook.PLAIN,
        autoWidth: Boolean = false,
    ): ByteArray {
        val words = text.toByteArray(Charsets.UTF_8)
        require(words.size <= TextElement.MAX_TEXT_BYTES) { "text of ${words.size} bytes" }
        val name = font.toByteArray(Charsets.US_ASCII)
        require(name.size <= TextFonts.MAX_ID && name.all { it in 0x21..0x7E }) { "font id $font" }
        var flags = 0
        if (autoWidth) flags = flags or AUTO_WIDTH
        if (look.bold) flags = flags or BOLD
        if (look.italic) flags = flags or ITALIC
        if (look.underline) flags = flags or UNDERLINE
        if (look.strike) flags = flags or STRIKE
        val plain = name.isEmpty() && flags == 0 && look.align == TextAlign.START
        val start = if (plain) HEADER else HEADER + 3 + name.size
        val bytes = ByteArray(start + words.size)
        bytes[0] = (if (plain) 1 else 2).toByte()
        Bytes.putInt(bytes, 1, width.toRawBits())
        Bytes.putInt(bytes, 5, height.toRawBits())
        Bytes.putInt(bytes, 9, fontSize.toRawBits())
        if (!plain) {
            bytes[HEADER] = flags.toByte()
            bytes[HEADER + 1] = look.align.id.toByte()
            bytes[HEADER + 2] = name.size.toByte()
            name.copyInto(bytes, HEADER + 3)
        }
        words.copyInto(bytes, start)
        return bytes
    }

    /** @throws MalformedElementException when the bytes are not text this version can read. */
    fun decode(bytes: ByteArray): Decoded {
        if (bytes.size < HEADER) throw MalformedElementException("truncated: ${bytes.size} bytes")
        val version = bytes[0].toInt()
        if (version != 1 && version != 2) throw MalformedElementException("unknown version ${bytes[0]}")
        val width = Float.fromBits(Bytes.getInt(bytes, 1))
        val height = Float.fromBits(Bytes.getInt(bytes, 5))
        val fontSize = Float.fromBits(Bytes.getInt(bytes, 9))
        if (!width.isFinite() || !height.isFinite() || !fontSize.isFinite() || width <= 0f || height <= 0f || fontSize <= 0f) {
            throw MalformedElementException("a box of $width by $height at $fontSize")
        }
        var start = HEADER
        var font = TextFonts.DEFAULT
        var look = TextLook.PLAIN
        var autoWidth = false
        if (version == 2) {
            if (bytes.size < HEADER + 3) throw MalformedElementException("truncated: ${bytes.size} bytes")
            val flags = bytes[HEADER].toInt() and 0xFF
            val length = bytes[HEADER + 2].toInt() and 0xFF
            if (length > TextFonts.MAX_ID || bytes.size < HEADER + 3 + length) throw MalformedElementException("a font of $length bytes")
            val name = bytes.copyOfRange(HEADER + 3, HEADER + 3 + length)
            if (!name.all { it in 0x21..0x7E }) throw MalformedElementException("a font that is not ASCII")
            font = String(name, Charsets.US_ASCII)
            // Flags a newer app adds are passed over: the words are still read.
            autoWidth = flags and AUTO_WIDTH != 0
            look = TextLook(
                bold = flags and BOLD != 0,
                italic = flags and ITALIC != 0,
                underline = flags and UNDERLINE != 0,
                strike = flags and STRIKE != 0,
                align = TextAlign.fromId(bytes[HEADER + 1].toInt() and 0xFF),
            )
            start = HEADER + 3 + length
        }
        if (bytes.size > start + TextElement.MAX_TEXT_BYTES) throw MalformedElementException("oversized: ${bytes.size} bytes")
        val text = String(bytes, start, bytes.size - start, Charsets.UTF_8)
        return Decoded(text, width, height, fontSize, font, look, autoWidth)
    }
}

/**
 * Binary encoding of what an [ImageElement] stores besides its place on the
 * page. Specified in `docs/spec/text-and-image-format.md`. A picture nothing
 * has been erased from is written as version 1, as it always was; one with
 * erasures, as version 2.
 *
 * ```
 * byte   version   1, or 2
 * int32  width     the bits of an IEEE 754 single, big-endian; page points
 * int32  height    the same
 * bytes  blob      ASCII: 64 lower case hex digits
 * int32  count     version 2 only: how many erasures follow
 *   int32  radius  the bits of a single; in the picture's own units
 *   int32  points  how many points
 *   int32 x, int32 y per point, the bits of singles
 * ```
 */
object ImageCodec {
    const val VERSION = 2
    private const val HEADER = 9
    private const val HASH_LENGTH = 64

    class Decoded(val blob: String, val width: Float, val height: Float, val erased: List<Erasure> = emptyList())

    fun encode(blob: String, width: Float, height: Float, erased: List<Erasure> = emptyList()): ByteArray {
        require(ImageElement.isValidHash(blob)) { "not a picture hash" }
        require(erased.sumOf { it.pointCount } <= ImageElement.MAX_ERASED_POINTS) { "too much erasing" }
        val out = Bytes.Writer()
        out.byte(if (erased.isEmpty()) 1 else 2)
        out.float(width)
        out.float(height)
        for (c in blob) out.byte(c.code)
        if (erased.isNotEmpty()) {
            out.int(erased.size)
            for (erasure in erased) {
                out.float(erasure.radius)
                out.int(erasure.pointCount)
                for (value in erasure.points) out.float(value)
            }
        }
        return out.toByteArray()
    }

    /** @throws MalformedElementException when the bytes are not a picture this version can read. */
    fun decode(bytes: ByteArray): Decoded {
        val read = Bytes.Reader(bytes)
        val version = read.byte()
        if (version != 1 && version != 2) throw MalformedElementException("unknown version $version")
        val width = read.float()
        val height = read.float()
        if (!width.isFinite() || !height.isFinite() || width <= 0f || height <= 0f) {
            throw MalformedElementException("a box of $width by $height")
        }
        val blob = String(CharArray(HASH_LENGTH) { read.byte().toChar() })
        if (!ImageElement.isValidHash(blob)) throw MalformedElementException("not a picture hash")
        val erased = ArrayList<Erasure>()
        if (version == 2) {
            val count = read.int()
            if (count < 1 || count > ImageElement.MAX_ERASED_POINTS) throw MalformedElementException("$count erasures")
            var total = 0
            repeat(count) {
                val radius = read.float()
                val points = read.int()
                total += points
                if (points < 1 || total > ImageElement.MAX_ERASED_POINTS) throw MalformedElementException("$total points erased")
                if (!radius.isFinite() || radius <= 0f) throw MalformedElementException("an erasure $radius wide")
                val values = FloatArray(points * 2) { read.float() }
                if (!values.all { it.isFinite() }) throw MalformedElementException("an erasure off the page")
                erased += Erasure(values, radius)
            }
        }
        read.end()
        return Decoded(blob, width, height, erased)
    }
}

/** Big-endian 32-bit integers in byte arrays, as every stored format here writes them. */
internal object Bytes {
    /** Writes bytes, big-endian, growing as it goes. */
    class Writer {
        private var buffer = ByteArray(64)
        private var length = 0

        private fun room(n: Int) {
            if (length + n > buffer.size) buffer = buffer.copyOf(maxOf(buffer.size * 2, length + n))
        }

        fun byte(value: Int) {
            room(1)
            buffer[length++] = value.toByte()
        }

        fun int(value: Int) {
            room(4)
            putInt(buffer, length, value)
            length += 4
        }

        fun float(value: Float) = int(value.toRawBits())

        /** A 16-bit length, then the UTF-8 bytes; cut to what that length can say. */
        fun string(value: String) {
            var bytes = value.toByteArray(Charsets.UTF_8)
            if (bytes.size > MAX_STRING) bytes = bytes.copyOf(MAX_STRING)
            room(2 + bytes.size)
            buffer[length++] = (bytes.size ushr 8).toByte()
            buffer[length++] = bytes.size.toByte()
            bytes.copyInto(buffer, length)
            length += bytes.size
        }

        fun toByteArray(): ByteArray = buffer.copyOf(length)
    }

    /** Reads what a [Writer] wrote, refusing to read past the end. */
    class Reader(private val bytes: ByteArray) {
        private var at = 0

        private fun need(n: Int) {
            if (at + n > bytes.size) throw MalformedElementException("truncated")
        }

        fun byte(): Int {
            need(1)
            return bytes[at++].toInt() and 0xFF
        }

        fun int(): Int {
            need(4)
            val value = getInt(bytes, at)
            at += 4
            return value
        }

        fun float(): Float = Float.fromBits(int())

        fun string(): String {
            need(2)
            val length = ((bytes[at].toInt() and 0xFF) shl 8) or (bytes[at + 1].toInt() and 0xFF)
            at += 2
            need(length)
            val value = String(bytes, at, length, Charsets.UTF_8)
            at += length
            return value
        }

        /** The bytes must end here. */
        fun end() {
            if (at != bytes.size) throw MalformedElementException("${bytes.size - at} bytes left over")
        }
    }

    const val MAX_STRING = 0xFFFF

    fun putInt(into: ByteArray, at: Int, value: Int) {
        into[at] = (value ushr 24).toByte()
        into[at + 1] = (value ushr 16).toByte()
        into[at + 2] = (value ushr 8).toByte()
        into[at + 3] = value.toByte()
    }

    fun getInt(from: ByteArray, at: Int): Int =
        ((from[at].toInt() and 0xFF) shl 24) or
            ((from[at + 1].toInt() and 0xFF) shl 16) or
            ((from[at + 2].toInt() and 0xFF) shl 8) or
            (from[at + 3].toInt() and 0xFF)
}
