package app.bansho.model

/** Thrown when stored sticker bytes are truncated, oversized or not a known version. */
class MalformedStickerException(message: String) : IllegalArgumentException(message)

/**
 * Binary encoding of what a [StickerElement] stores besides its place on the
 * page, version 1.
 *
 * The format is specified in `docs/spec/sticker-format.md` and is implemented
 * identically on every platform:
 *
 * ```
 * byte   version   always 1
 * int32  width     the bits of an IEEE 754 single, big-endian; page points
 * int32  height    the same
 * bytes  name      ASCII, to the end: `<pack>/<name>`
 * ```
 */
object StickerCodec {
    const val VERSION = 1

    private const val HEADER = 9

    class Decoded(val sticker: String, val width: Float, val height: Float)

    fun encode(sticker: String, width: Float, height: Float): ByteArray {
        require(StickerElement.isValidKey(sticker)) { "not a sticker name: $sticker" }
        val bytes = ByteArray(HEADER + sticker.length)
        bytes[0] = VERSION.toByte()
        putInt(bytes, 1, width.toRawBits())
        putInt(bytes, 5, height.toRawBits())
        // A valid name is ASCII, so one character is one byte.
        for (i in sticker.indices) bytes[HEADER + i] = sticker[i].code.toByte()
        return bytes
    }

    /** @throws MalformedStickerException when the bytes are not a sticker this version can read. */
    fun decode(bytes: ByteArray): Decoded {
        if (bytes.size <= HEADER) throw MalformedStickerException("truncated: ${bytes.size} bytes")
        if (bytes.size > HEADER + StickerElement.MAX_KEY_LENGTH) throw MalformedStickerException("oversized: ${bytes.size} bytes")
        if (bytes[0].toInt() != VERSION) throw MalformedStickerException("unknown version ${bytes[0]}")
        val width = Float.fromBits(getInt(bytes, 1))
        val height = Float.fromBits(getInt(bytes, 5))
        if (!width.isFinite() || !height.isFinite() || width <= 0f || height <= 0f) {
            throw MalformedStickerException("a box of $width by $height")
        }
        val name = String(CharArray(bytes.size - HEADER) { (bytes[HEADER + it].toInt() and 0xFF).toChar() })
        if (!StickerElement.isValidKey(name)) throw MalformedStickerException("not a sticker name")
        return Decoded(name, width, height)
    }

    private fun putInt(into: ByteArray, at: Int, value: Int) {
        into[at] = (value ushr 24).toByte()
        into[at + 1] = (value ushr 16).toByte()
        into[at + 2] = (value ushr 8).toByte()
        into[at + 3] = value.toByte()
    }

    private fun getInt(from: ByteArray, at: Int): Int =
        ((from[at].toInt() and 0xFF) shl 24) or
            ((from[at + 1].toInt() and 0xFF) shl 16) or
            ((from[at + 2].toInt() and 0xFF) shl 8) or
            (from[at + 3].toInt() and 0xFF)
}
