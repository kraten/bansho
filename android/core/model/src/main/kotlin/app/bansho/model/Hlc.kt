package app.bansho.model

import kotlin.math.max

/**
 * Hybrid logical clock.
 *
 * Every change to a row is stamped with a value from this clock. When two
 * devices edit the same row, the larger stamp wins. Unlike a plain wall clock,
 * the stamps a device issues never go backwards (even if its clock is adjusted)
 * and they always move past any stamp the device has already seen from another
 * device, so "later" keeps meaning later across the whole account.
 *
 * A stamp packs 48 bits of Unix milliseconds and a 16-bit counter into one
 * positive Long, so it sorts correctly as a plain number in the database.
 */
class HlcClock(
    initial: Long = 0L,
    private val wallClock: () -> Long = System::currentTimeMillis,
) {
    private var last: Long = initial

    /** The most recent stamp issued or observed. Persist this across launches. */
    val latest: Long
        @Synchronized get() = last

    /** A new stamp, strictly greater than every stamp issued or observed so far. */
    @Synchronized
    fun tick(): Long {
        val wall = wallClock().coerceIn(0L, MAX_MILLIS)
        val next = if (wall > millisOf(last)) {
            pack(wall, 0)
        } else {
            increment(last)
        }
        last = next
        return next
    }

    /** Folds in a stamp received from another device. */
    @Synchronized
    fun observe(remote: Long) {
        last = max(last, remote)
    }

    companion object {
        private const val COUNTER_BITS = 16
        private const val COUNTER_MASK = (1L shl COUNTER_BITS) - 1
        private const val MAX_MILLIS = (1L shl 47) - 1

        fun pack(millis: Long, counter: Int): Long =
            (millis shl COUNTER_BITS) or (counter.toLong() and COUNTER_MASK)

        fun millisOf(stamp: Long): Long = stamp ushr COUNTER_BITS

        fun counterOf(stamp: Long): Int = (stamp and COUNTER_MASK).toInt()

        /**
         * The next stamp after [stamp]. When the counter is exhausted the
         * millisecond part is advanced instead, which keeps ordering intact.
         */
        private fun increment(stamp: Long): Long = stamp + 1
    }
}
