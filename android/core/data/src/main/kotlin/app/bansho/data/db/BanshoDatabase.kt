package app.bansho.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * The single on-device database. Schema history is exported to
 * `core/data/schemas` and every version bump must ship with a migration and a
 * migration test: a note-taking app may never lose a user's notes on update.
 *
 * Versions:
 * 1. Folders, notebooks, pages, elements, blobs.
 * 2. Folders get a colour of their own (`folders.colour`, -1 for the one their id picks).
 * 3. Anything on a page can lead somewhere (`elements.link`: a web address or a page).
 */
@Database(
    entities = [
        FolderRow::class,
        NotebookRow::class,
        PageRow::class,
        ElementRow::class,
        BlobRow::class,
    ],
    version = 3,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
abstract class BanshoDatabase : RoomDatabase() {
    abstract fun folders(): FolderDao
    abstract fun notebooks(): NotebookDao
    abstract fun pages(): PageDao
    abstract fun elements(): ElementDao
    abstract fun blobs(): BlobDao
    abstract fun linked(): LinkedDao

    companion object {
        const val FILE_NAME = "bansho.db"

        fun open(context: Context): BanshoDatabase =
            Room.databaseBuilder(context.applicationContext, BanshoDatabase::class.java, FILE_NAME)
                .build()

        /** For tests: lives in memory and vanishes when closed. */
        fun inMemory(context: Context): BanshoDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, BanshoDatabase::class.java)
                .build()
    }
}
