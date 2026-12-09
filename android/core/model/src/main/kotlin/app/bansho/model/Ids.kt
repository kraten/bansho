package app.bansho.model

import java.security.SecureRandom

/**
 * Identifier generation.
 *
 * Every row in Bansho is keyed by a UUID version 7: 48 bits of Unix time in
 * milliseconds followed by random bits. Ids created on different devices never
 * collide, which is what lets two offline devices merge later without a server
 * handing out keys, and the time prefix keeps database indexes append-friendly.
 */
object Ids {
    private val random = SecureRandom()
    private const val HEX = "0123456789abcdef"

    /** A new UUIDv7 in canonical lower-case text form. */
    fun next(nowMillis: Long = System.currentTimeMillis()): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return format(nowMillis, bytes)
    }

    /**
     * Builds the UUIDv7 text for a timestamp and 16 bytes of entropy. Exposed so
     * tests can pin both inputs.
     */
    internal fun format(nowMillis: Long, entropy: ByteArray): String {
        require(entropy.size == 16) { "entropy must be 16 bytes" }
        val bytes = entropy.copyOf()
        bytes[0] = (nowMillis ushr 40).toByte()
        bytes[1] = (nowMillis ushr 32).toByte()
        bytes[2] = (nowMillis ushr 24).toByte()
        bytes[3] = (nowMillis ushr 16).toByte()
        bytes[4] = (nowMillis ushr 8).toByte()
        bytes[5] = nowMillis.toByte()
        bytes[6] = ((bytes[6].toInt() and 0x0f) or 0x70).toByte() // version 7
        bytes[8] = ((bytes[8].toInt() and 0x3f) or 0x80).toByte() // RFC 9562 variant
        val out = StringBuilder(36)
        for (i in bytes.indices) {
            if (i == 4 || i == 6 || i == 8 || i == 10) out.append('-')
            val v = bytes[i].toInt() and 0xff
            out.append(HEX[v ushr 4]).append(HEX[v and 0x0f])
        }
        return out.toString()
    }

    /** True when [value] is a well-formed lower-case UUID of any version. */
    fun isValid(value: String): Boolean {
        if (value.length != 36) return false
        for (i in value.indices) {
            val c = value[i]
            val dash = i == 8 || i == 13 || i == 18 || i == 23
            if (dash) {
                if (c != '-') return false
            } else if (c !in '0'..'9' && c !in 'a'..'f') {
                return false
            }
        }
        return true
    }
}
