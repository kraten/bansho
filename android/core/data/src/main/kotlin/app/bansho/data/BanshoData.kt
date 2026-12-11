package app.bansho.data

import android.content.Context
import android.os.Build
import android.provider.Settings
import app.bansho.data.db.BanshoDatabase
import app.bansho.data.linked.FolderSync
import app.bansho.data.sync.CloudSync
import app.bansho.data.sync.DeviceInfo
import app.bansho.data.sync.RemoteStore
import app.bansho.data.sync.SyncEngine
import app.bansho.data.sync.SyncedSettings
import app.bansho.data.web.WebPreviews
import java.io.File
import kotlinx.coroutines.CoroutineScope

/**
 * The data layer, assembled. One instance lives for the life of the process.
 *
 * Everything is stored inside the app's private directory, which other apps
 * cannot read on a non-rooted device.
 */
class BanshoData(
    private val context: Context,
    val database: BanshoDatabase = BanshoDatabase.open(context),
) {
    val blobs = BlobStore { File(context.filesDir, BLOB_DIRECTORY) }
    val stamps = Stamps(database)
    private var cloud: CloudSync? = null
    val library = LibraryRepository(database, stamps, blobs, shared = { cloud?.isShared() ?: false })
    val documents = DocumentRepository(database, stamps)
    val pdfImporter = PdfImporter(context.applicationContext, database, stamps, blobs)
    val pictureImporter = PictureImporter(context.applicationContext, database, stamps, blobs)
    val folderSync = FolderSync(database, stamps, blobs)
    val webPreviews = WebPreviews(database, blobs)
    val syncedSettings = SyncedSettings(database, stamps)

    /**
     * Sync with an account's storage, once the person connects one. Made
     * once, by the app, which knows how to reach the account.
     */
    fun cloudSync(
        scope: CoroutineScope,
        open: (account: String) -> RemoteStore,
        seed: suspend () -> Map<String, String>,
        metered: () -> Boolean,
    ): CloudSync {
        val engine = SyncEngine(database, stamps, blobs, deviceInfo(), scratch = { File(context.cacheDir, "sync") })
        return CloudSync(database, engine, syncedSettings, scope, File(context.filesDir, CloudSync.STATE_FILE), open, seed, metered)
            .also { cloud = it }
    }

    /** How this device names itself to the person's other devices: the name they gave it, or its model. */
    private fun deviceInfo(): DeviceInfo {
        val name = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() }
            ?: listOf(Build.MANUFACTURER.replaceFirstChar { it.uppercase() }, Build.MODEL).joinToString(" ")
        val pkg = try {
            context.packageManager.getPackageInfo(context.packageName, 0)
        } catch (missing: android.content.pm.PackageManager.NameNotFoundException) {
            null
        }
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkg?.longVersionCode?.toInt() else @Suppress("DEPRECATION") pkg?.versionCode
        return DeviceInfo(name.take(80), "android", pkg?.versionName.orEmpty(), code ?: 0)
    }

    companion object {
        /** Also named in the backup rules: keep the two in step. */
        const val BLOB_DIRECTORY = "blobs"
    }
}
