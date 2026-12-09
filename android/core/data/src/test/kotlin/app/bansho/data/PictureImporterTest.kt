package app.bansho.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.bansho.data.db.BanshoDatabase
import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PictureImporterTest {
    private lateinit var context: Context
    private lateinit var db: BanshoDatabase
    private lateinit var blobs: BlobStore
    private lateinit var importer: PictureImporter

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = BanshoDatabase.inMemory(context)
        blobs = BlobStore(File(context.filesDir, "blobs-test"))
        importer = PictureImporter(context, db, Stamps(db), blobs)
    }

    private fun file(name: String, bytes: ByteArray): Uri {
        val file = File(context.cacheDir, name)
        file.writeBytes(bytes)
        return Uri.fromFile(file)
    }

    @Test
    fun `a picture comes in with its size and is kept in the store`() = runTest {
        val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF27479B.toInt()) }
        val png = java.io.ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

        val result = importer.import(file("blue.png", png))

        assertThat(result).isInstanceOf(PictureImporter.Result.Imported::class.java)
        val imported = result as PictureImporter.Result.Imported
        assertThat(imported.width).isEqualTo(64)
        assertThat(imported.height).isEqualTo(48)
        assertThat(blobs.exists(imported.hash)).isTrue()
        assertThat(db.blobs().find(imported.hash)?.mime).isEqualTo("image/png")
    }

    @Test
    fun `something that is not a picture is turned away and leaves nothing behind`() = runTest {
        val result = importer.import(file("notes.txt", "these are not pixels".toByteArray()))

        assertThat(result).isEqualTo(PictureImporter.Result.Failed(PictureImporter.Failure.NOT_A_PICTURE))
        assertThat(db.blobs().allHashes()).isEmpty()
        assertThat(File(context.filesDir, "blobs-test").walk().filter { it.isFile && it.parentFile?.name != "incoming" }.toList()).isEmpty()
    }

    @Test
    fun `a picture that cannot be opened is reported as unreadable`() = runTest {
        val result = importer.import(Uri.fromFile(File(context.cacheDir, "missing.png")))
        assertThat(result).isEqualTo(PictureImporter.Result.Failed(PictureImporter.Failure.UNREADABLE))
    }
}
