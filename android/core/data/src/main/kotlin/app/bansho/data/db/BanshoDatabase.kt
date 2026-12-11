package app.bansho.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * The single on-device database. Schema history is exported to
 * `core/data/schemas` and every version bump must ship with a migration and a
 * migration test: a note-taking app may never lose a user's notes on update.
 *
 * Versions:
 * 1. Folders, notebooks, pages, elements, blobs.
 * 2. Folders get a colour of their own (`folders.colour`, -1 for the one their id picks).
 * 3. Anything on a page can lead somewhere (`elements.link`: a web address or a page).
 * 4. Sync: every synced row records the device that made its version (`origin`),
 *    and settings that sync get a table of their own (`settings`).
 */
@Database(
    entities = [
        FolderRow::class,
        NotebookRow::class,
        PageRow::class,
        ElementRow::class,
        BlobRow::class,
        SettingRow::class,
    ],
    version = 4,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
    ],
)
abstract class BanshoDatabase : RoomDatabase() {
    abstract fun folders(): FolderDao
    abstract fun notebooks(): NotebookDao
    abstract fun pages(): PageDao
    abstract fun elements(): ElementDao
    abstract fun blobs(): BlobDao
    abstract fun linked(): LinkedDao
    abstract fun sync(): SyncDao

    companion object {
        const val FILE_NAME = "bansho.db"

        fun open(context: Context): BanshoDatabase =
            Room.databaseBuilder(context.applicationContext, BanshoDatabase::class.java, FILE_NAME)
                .addCallback(Triggers)
                .build()

        /** For tests: lives in memory and vanishes when closed. */
        fun inMemory(context: Context): BanshoDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, BanshoDatabase::class.java)
                .addCallback(Triggers)
                .build()

        /** The synced tables and the column each is keyed by. */
        private val SYNCED = listOf(
            "folders" to "id",
            "notebooks" to "id",
            "pages" to "id",
            "elements" to "id",
            "settings" to "name",
        )

        /**
         * Two rules every write must keep, held by the database itself so that
         * no writer, today's or a later one, can forget them:
         *
         * - `synced` never goes back to 0. A row the server has seen stays
         *   known to it, and its deletion must not be thrown away unsent.
         * - A change made on this device (it is dirty and its stamp moved) is
         *   this device's version: its `origin` is emptied, whatever row it
         *   was copied from. The sync engine writes what it brings in clean,
         *   so its rows keep the origin they arrived with.
         */
        internal val TRIGGER_SQL: List<String> = SYNCED.flatMap { (table, key) ->
            listOf(
                """
                CREATE TRIGGER IF NOT EXISTS ${table}_keep_sync AFTER UPDATE ON $table
                WHEN (OLD.synced = 1 AND NEW.synced = 0)
                    OR (NEW.dirty = 1 AND NEW.stamp <> OLD.stamp AND NEW.origin <> '')
                BEGIN
                    UPDATE $table SET
                        synced = MAX(OLD.synced, NEW.synced),
                        origin = CASE WHEN NEW.dirty = 1 AND NEW.stamp <> OLD.stamp THEN '' ELSE NEW.origin END
                    WHERE $key = NEW.$key;
                END
                """.trimIndent(),
                """
                CREATE TRIGGER IF NOT EXISTS ${table}_local_insert AFTER INSERT ON $table
                WHEN NEW.dirty = 1 AND NEW.origin <> ''
                BEGIN
                    UPDATE $table SET origin = '' WHERE $key = NEW.$key;
                END
                """.trimIndent(),
            )
        }

        private object Triggers : Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) {
                for (sql in TRIGGER_SQL) db.execSQL(sql)
            }
        }
    }
}
