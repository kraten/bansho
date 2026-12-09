package app.bansho.model

/**
 * Sort keys for pages.
 *
 * A key is a string that compares with plain byte order. A new key can always
 * be made between any two existing keys without touching either, so inserting
 * or moving a page changes exactly one row. That is what lets two devices
 * reorder pages offline and still merge: neither has to renumber the list.
 *
 * Keys are four base-62 digits (a counter, so appending stays short) followed
 * by an optional fraction that grows only when pages are inserted between two
 * neighbours. Two devices may mint the same key; callers break ties by page id.
 */
object OrderKey {
    private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
    private const val BASE = 62
    private const val HEAD = 4

    /** The key for the first page of a notebook: the middle of the counter range. */
    val FIRST: String = encodeHead(BASE * BASE * BASE * BASE / 2)

    /** A key that sorts after [key]. */
    fun after(key: String?): String {
        if (key == null) return FIRST
        val head = decodeHead(key)
        if (head != null && head < MAX_HEAD) return encodeHead(head + 1)
        return between(key, null)
    }

    /** A key that sorts before [key]. */
    fun before(key: String?): String {
        if (key == null) return FIRST
        val head = decodeHead(key)
        // Stay off head 0: it is the lower bound that `between` bisects against.
        if (head != null && head > 1) return encodeHead(head - 1)
        return between(null, key)
    }

    /**
     * A key strictly between [lower] and [upper]. Null means "no bound on that
     * side". When both are given, [lower] must sort before [upper].
     */
    fun between(lower: String?, upper: String?): String {
        if (lower != null && upper != null) {
            require(lower < upper) { "lower key must sort before upper key" }
        }
        val out = StringBuilder()
        var upperOpen = upper == null
        var i = 0
        while (true) {
            val lo = if (lower != null && i < lower.length) digit(lower[i]) else 0
            val hi = if (!upperOpen && i < upper!!.length) digit(upper[i]) else BASE
            if (hi - lo > 1) {
                out.append(ALPHABET[(lo + hi) / 2])
                return out.toString()
            }
            out.append(ALPHABET[lo])
            // Once the prefix is strictly below the upper key, the rest of the
            // new key only has to stay above what is left of the lower key.
            if (hi - lo == 1) upperOpen = true
            i++
        }
    }

    /** True when [key] only uses the key alphabet and is not empty. */
    fun isValid(key: String): Boolean = key.isNotEmpty() && key.all { it in ALPHABET }

    private val MAX_HEAD = BASE * BASE * BASE * BASE - 1

    private fun digit(c: Char): Int {
        val value = ALPHABET.indexOf(c)
        require(value >= 0) { "'$c' is not an order key character" }
        return value
    }

    /**
     * The counter at the front of [key], or null when the key is too short to
     * have one. Any fraction after the counter is ignored: stepping the counter
     * already moves past every key that shares it.
     */
    private fun decodeHead(key: String): Int? {
        if (key.length < HEAD) return null
        var value = 0
        for (i in 0 until HEAD) value = value * BASE + digit(key[i])
        return value
    }

    private fun encodeHead(value: Int): String {
        val chars = CharArray(HEAD)
        var v = value
        for (i in HEAD - 1 downTo 0) {
            chars[i] = ALPHABET[v % BASE]
            v /= BASE
        }
        return String(chars)
    }
}
