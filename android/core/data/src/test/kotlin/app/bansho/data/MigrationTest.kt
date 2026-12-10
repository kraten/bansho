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

    private companion object {
        const val NAME = "migration-test.db"
    }
}
