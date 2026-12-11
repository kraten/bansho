package app.bansho.data.sync

import androidx.room.withTransaction
import app.bansho.data.Stamps
import app.bansho.data.db.BanshoDatabase
import app.bansho.data.db.SettingRow

/**
 * The settings that sync, as stamped rows. The app's settings store keeps
 * the values it reads; it tells this one what the person changed, and is told
 * what changed on another device. Names and values are in
 * `docs/spec/sync-format.md`.
 */
class SyncedSettings(
    private val db: BanshoDatabase,
    private val stamps: Stamps,
) {
    private val dao get() = db.sync()

    /**
     * Records settings the person just changed on this device, null meaning
     * back to the default. A value that is already recorded is left alone.
     */
    suspend fun record(changes: Map<String, String?>) {
        if (changes.isEmpty()) return
        db.withTransaction {
            for ((name, value) in changes) {
                val existing = dao.setting(name)
                if (existing == null && value == null) continue
                if (existing != null && existing.deleted == (value == null) && existing.value == value) continue
                dao.upsertSetting(SettingRow(name, value, stamps.next(), deleted = value == null))
            }
        }
    }

    /**
     * Records settings this device had chosen before it synced, so they reach
     * other devices too, but stamped below any change made anywhere since: a
     * setting another device changed keeps its value. Names already recorded
     * are left alone.
     */
    suspend fun seed(values: Map<String, String>) {
        if (values.isEmpty()) return
        db.withTransaction {
            val known = dao.settings(values.keys.toList()).mapTo(HashSet()) { it.name }
            for ((name, value) in values) {
                if (name !in known) dao.upsertSetting(SettingRow(name, value, SEED_STAMP))
            }
        }
    }

    /** The values of [names] as recorded, null for one gone back to its default or never recorded. */
    suspend fun values(names: Collection<String>): Map<String, String?> {
        if (names.isEmpty()) return emptyMap()
        val rows = names.chunked(CHUNK).flatMap { dao.settings(it) }.associateBy { it.name }
        return names.associateWith { name -> rows[name]?.takeIf { !it.deleted }?.value }
    }

    private companion object {
        /** The smallest stamp there is: anything stamped by a clock beats it. */
        const val SEED_STAMP = 1L
        const val CHUNK = 500
    }
}
