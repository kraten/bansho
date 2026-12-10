package app.bansho.model

/** Thrown when stored text or picture bytes are truncated, oversized or not a known version. */
class MalformedElementException(message: String) : IllegalArgumentException(message)

/**
 * Binary encoding of what a [TextElement] stores besides its place on the
 * page and its colour, version 1. Specified in `docs/spec/text-and-image-format.md`.
 *
 * ```
 * byte   version   always 1
 * int32  width     the bits of an IEEE 754 single, big-endian; page points
 * int32  height    the same
 * int32  fontSize  the same
 * bytes  text      UTF-8, to the end; at most 20000 bytes
 * ```
 */
object TextCodec {
    const val VERSION = 1
    private const val HEADER = 13

    class Decoded(val text: String, val width: Float, val height: Float, val fontSize: Float)

    fun encode(text: String, width: Float, height: Float, fontSize: Float): ByteArray {
        val words = text.toByteArray(Charsets.UTF_8)
        require(words.size <= TextElement.MAX_TEXT_BYTES) { "text of ${words.size} bytes" }
        val bytes = ByteArray(HEADER + words.size)
        bytes[0] = VERSION.toByte()
        Bytes.putInt(bytes, 1, width.toRawBits())
        Bytes.putInt(bytes, 5, height.toRawBits())
        Bytes.putInt(bytes, 9, fontSize.toRawBits())
        words.copyInto(bytes, HEADER)
        return bytes
    }

    /** @throws MalformedElementException when the bytes are not text this version can read. */
    fun decode(bytes: ByteArray): Decoded {
        if (bytes.size < HEADER) throw MalformedElementException("truncated: ${bytes.size} bytes")
        if (bytes.size > HEADER + TextElement.MAX_TEXT_BYTES) throw MalformedElementException("oversized: ${bytes.size} bytes")
        if (bytes[0].toInt() != VERSION) throw MalformedElementException("unknown version ${bytes[0]}")
        val width = Float.fromBits(Bytes.getInt(bytes, 1))
        val height = Float.fromBits(Bytes.getInt(bytes, 5))
        val fontSize = Float.fromBits(Bytes.getInt(bytes, 9))
        if (!width.isFinite() || !height.isFinite() || !fontSize.isFinite() || width <= 0f || height <= 0f || fontSize <= 0f) {
            throw MalformedElementException("a box of $width by $height at $fontSize")
        }
        val text = String(bytes, HEADER, bytes.size - HEADER, Charsets.UTF_8)
        return Decoded(text, width, height, fontSize)
    }
}

/**
 * Binary encoding of what an [ImageElement] stores besides its place on the
 * page, version 1. Specified in `docs/spec/text-and-image-format.md`.
 *
 * ```
 * byte   version   always 1
 * int32  width     the bits of an IEEE 754 single, big-endian; page points
 * int32  height    the same
 * bytes  blob      ASCII, to the end: 64 lower case hex digits
 * ```
 */
object ImageCodec {
    const val VERSION = 1
    private const val HEADER = 9
    private const val HASH_LENGTH = 64

    class Decoded(val blob: String, val width: Float, val height: Float)

    fun encode(blob: String, width: Float, height: Float): ByteArray {
        require(ImageElement.isValidHash(blob)) { "not a picture hash" }
        val bytes = ByteArray(HEADER + HASH_LENGTH)
        bytes[0] = VERSION.toByte()
        Bytes.putInt(bytes, 1, width.toRawBits())
        Bytes.putInt(bytes, 5, height.toRawBits())
        for (i in blob.indices) bytes[HEADER + i] = blob[i].code.toByte()
        return bytes
    }

    /** @throws MalformedElementException when the bytes are not a picture this version can read. */
    fun decode(bytes: ByteArray): Decoded {
        if (bytes.size != HEADER + HASH_LENGTH) throw MalformedElementException("${bytes.size} bytes")
        if (bytes[0].toInt() != VERSION) throw MalformedElementException("unknown version ${bytes[0]}")
        val width = Float.fromBits(Bytes.getInt(bytes, 1))
        val height = Float.fromBits(Bytes.getInt(bytes, 5))
        if (!width.isFinite() || !height.isFinite() || width <= 0f || height <= 0f) {
            throw MalformedElementException("a box of $width by $height")
        }
        val blob = String(CharArray(HASH_LENGTH) { (bytes[HEADER + it].toInt() and 0xFF).toChar() })
        if (!ImageElement.isValidHash(blob)) throw MalformedElementException("not a picture hash")
        return Decoded(blob, width, height)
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
