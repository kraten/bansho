package app.bansho.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import app.bansho.data.db.BanshoDatabase
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Every step between two versions of the database, run against a database
 * made exactly as the older version made it, with a user's things already in it.
 */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), BanshoDatabase::class.java)

    @Test
    fun `version 2 gives folders a colour and keeps the one their id picked`() {
        helper.createDatabase(NAME, 1).use { db ->
            db.execSQL(
                "INSERT INTO folders (id, parent_id, name, created_at, stamp, deleted, dirty, synced) " +
                    "VALUES ('f1', NULL, 'Physics', 1, 1, 0, 1, 0)",
            )
            db.execSQL(
                "INSERT INTO folders (id, parent_id, name, created_at, stamp, deleted, dirty, synced) " +
                    "VALUES ('f2', 'f1', 'Optics', 2, 2, 0, 1, 0)",
            )
        }

        helper.runMigrationsAndValidate(NAME, 2, true).use { db ->
            db.query("SELECT id, parent_id, name, colour FROM folders ORDER BY id").use { rows ->
                assertThat(rows.count).isEqualTo(2)
                rows.moveToFirst()
                assertThat(rows.getString(2)).isEqualTo("Physics")
                assertThat(rows.getInt(3)).isEqualTo(-1)
                rows.moveToNext()
                assertThat(rows.getString(1)).isEqualTo("f1")
                assertThat(rows.getInt(3)).isEqualTo(-1)
            }
        }
    }

    @Test
    fun `version 3 lets anything on a page lead somewhere and keeps what was there`() {
        helper.createDatabase(NAME, 2).use { db ->
            db.execSQL(
                "INSERT INTO elements (id, page_id, kind, z, brush_kind, color, size, shape, ta, tb, tc, td, te, tf, " +
                    "payload, stamp, deleted, dirty, synced) " +
                    "VALUES ('e1', 'p1', 1, 5, 1, -16777216, 1.4, NULL, 1, 0, 0, 1, 0, 0, X'01', 7, 0, 1, 0)",
            )
        }

        helper.runMigrationsAndValidate(NAME, 3, true).use { db ->
            db.query("SELECT id, z, link FROM elements").use { rows ->
                assertThat(rows.count).isEqualTo(1)
                rows.moveToFirst()
                assertThat(rows.getString(0)).isEqualTo("e1")
                assertThat(rows.getLong(1)).isEqualTo(5L)
                assertThat(rows.isNull(2)).isTrue()
            }
        }
    }

    @Test
    fun `version 4 makes rows ready to sync and keeps what was there`() {
        helper.createDatabase(NAME, 3).use { db ->
            db.execSQL(
                "INSERT INTO notebooks (id, folder_id, title, cover, template, tone, page_width, page_height, favorite, " +
                    "created_at, opened_at, content_at, trashed_at, stamp, deleted, dirty, synced) " +
                    "VALUES ('n1', NULL, 'Biology', 1, 'ruled', 'white', 595, 842, 0, 1, 2, 3, NULL, 9, 0, 1, 0)",
            )
        }

        helper.runMigrationsAndValidate(NAME, 4, true).use { db ->
            db.query("SELECT title, stamp, origin FROM notebooks").use { rows ->
                assertThat(rows.count).isEqualTo(1)
                rows.moveToFirst()
                assertThat(rows.getString(0)).isEqualTo("Biology")
                assertThat(rows.getLong(1)).isEqualTo(9L)
                assertThat(rows.getString(2)).isEmpty()
            }
            db.query("SELECT COUNT(*) FROM settings").use { rows ->
                rows.moveToFirst()
                assertThat(rows.getInt(0)).isEqualTo(0)
            }
        }
    }

    @Test
    fun `the database keeps a row synced and makes a change here this device's own`() {
        helper.createDatabase(NAME, 4).use { db ->
            for (sql in BanshoDatabase.TRIGGER_SQL) db.execSQL(sql)
            db.execSQL(
                "INSERT INTO folders (id, parent_id, name, created_at, colour, stamp, deleted, dirty, synced, origin) " +
                    "VALUES ('f1', NULL, 'Physics', 1, -1, 5, 0, 0, 1, 'other-device')",
            )
            // A write from this device, as a repository makes it: a fresh row object, dirty and unsynced.
            db.execSQL("UPDATE folders SET name = 'Optics', stamp = 6, dirty = 1, synced = 0 WHERE id = 'f1'")
            db.query("SELECT synced, origin FROM folders").use { rows ->
                rows.moveToFirst()
                assertThat(rows.getInt(0)).isEqualTo(1)
                assertThat(rows.getString(1)).isEmpty()
            }
            // A row brought in by sync: clean, so it keeps the device it came from.
            db.execSQL("UPDATE folders SET name = 'Waves', stamp = 7, dirty = 0, origin = 'third-device' WHERE id = 'f1'")
            db.query("SELECT origin FROM folders").use { rows ->
                rows.moveToFirst()
                assertThat(rows.getString(0)).isEqualTo("third-device")
            }
        }
    }

    private companion object {
        const val NAME = "migration-test.db"
    }
}
