package app.bansho.data

import app.bansho.data.db.BanshoDatabase
import app.bansho.model.HlcClock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Issues change stamps for database writes.
 *
 * The clock is seeded from the largest stamp already stored, so stamps keep
 * rising across app restarts even if the device clock was set back in between.
 */
class Stamps(
    private val db: BanshoDatabase,
    private val wallClock: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()
    private var clock: HlcClock? = null

    suspend fun next(): Long = clock().tick()

    /** Folds in a stamp that came from elsewhere, so every stamp issued after it is larger. */
    suspend fun observe(stamp: Long) {
        clock().observe(stamp)
    }

    /** Wall-clock milliseconds, from the same source the stamps use. */
    fun now(): Long = wallClock()

    private suspend fun clock(): HlcClock {
        clock?.let { return it }
        return mutex.withLock {
            clock ?: HlcClock(initial = largestStoredStamp(), wallClock = wallClock).also { clock = it }
        }
    }

    private suspend fun largestStoredStamp(): Long = listOfNotNull(
        db.folders().maxStamp(),
        db.notebooks().maxStamp(),
        db.pages().maxStamp(),
        db.elements().maxStamp(),
        db.sync().maxSettingStamp(),
    ).maxOrNull() ?: 0L
}
