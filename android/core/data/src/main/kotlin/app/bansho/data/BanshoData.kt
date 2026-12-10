package app.bansho.data

import android.content.Context
import app.bansho.data.db.BanshoDatabase
import app.bansho.data.linked.FolderSync
import app.bansho.data.web.WebPreviews
import java.io.File

/**
 * The data layer, assembled. One instance lives for the life of the process.
 *
 * Everything is stored inside the app's private directory, which other apps
 * cannot read on a non-rooted device.
 */
class BanshoData(
    context: Context,
    val database: BanshoDatabase = BanshoDatabase.open(context),
) {
    val blobs = BlobStore { File(context.filesDir, BLOB_DIRECTORY) }
    val stamps = Stamps(database)
    val library = LibraryRepository(database, stamps, blobs)
    val documents = DocumentRepository(database, stamps)
    val pdfImporter = PdfImporter(context.applicationContext, database, stamps, blobs)
    val pictureImporter = PictureImporter(context.applicationContext, database, stamps, blobs)
    val folderSync = FolderSync(database, stamps, blobs)
    val webPreviews = WebPreviews(database, blobs)

    companion object {
        /** Also named in the backup rules: keep the two in step. */
        const val BLOB_DIRECTORY = "blobs"
    }
}
