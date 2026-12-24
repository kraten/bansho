package app.bansho

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import app.bansho.data.BanshoData
import app.bansho.data.linked.LinkedFolder
import app.bansho.data.sync.CloudSync
import app.bansho.cutout.Cutouts
import app.bansho.data.sync.RemoteStore
import app.bansho.data.sync.drive.DriveStore
import app.bansho.export.CoverStore
import app.bansho.export.PageRasterizer
import app.bansho.export.PdfExporter
import app.bansho.handwriting.WriteToType
import app.bansho.ink.PageItems
import app.bansho.ink.PdfPageCache
import app.bansho.pictures.PictureShelf
import app.bansho.settings.SettingsStore
import app.bansho.stickers.StickerMarks
import app.bansho.stickers.StickerShelf
import app.bansho.sync.GoogleDrive
import app.bansho.sync.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The app's long-lived objects, built once and handed to whoever needs them.
 *
 * Bansho wires its dependencies by hand. There are few enough of them that a
 * plain class is easier to read, debug and audit than a generated graph.
 *
 * @param reach the store of a connected account, Google Drive's unless given: tests hand in one in memory.
 */
class AppContainer(context: Context, reach: ((account: String) -> RemoteStore)? = null) {
    private val appContext = context.applicationContext

    /** Outlives every screen. Saves that are in flight finish even after the editor closes. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val data = BanshoData(appContext)
    val settings = SettingsStore(appContext, data.syncedSettings)

    /** The stickers that come with the app. */
    val stickers = StickerShelf(appContext.assets)
    /** Pictures placed on pages, read from the blob store. */
    val pictures = PictureShelf(data.blobs)
    internal val items = PageItems(stickers, pictures)

    internal val pdfPages = PdfPageCache(data.blobs)
    internal val rasterizer = PageRasterizer(pdfPages)
    internal val covers = CoverStore(appContext, data.documents, rasterizer, items, data.blobs)
    internal val exporter = PdfExporter(appContext, data.documents, pdfPages, items)

    /** The folder the library is copied to, for Claude and other tools to read and add to. */
    val linkedFolder = LinkedFolder(appContext, data.database, data.folderSync, scope).also { it.start() }

    /** The person's own Google Drive, once they connect it. */
    val drive = GoogleDrive(appContext)

    /** Writing beside a box of words typed into it: off, and ML Kit not started, until the person turns it on. */
    val writeToType = WriteToType(appContext, settings, scope)

    /** Taking the background out of a picture: ML Kit is not started until the person agrees. */
    val cutouts = Cutouts(appContext, settings, data.blobs, pictures, scope)

    /** Sync with the connected account. Started before housekeeping, which asks it what it may remove. */
    val cloudSync: CloudSync = data.cloudSync(
        scope = scope,
        open = reach ?: { account -> DriveStore(drive.tokens(account)) },
        seed = { settings.seedValues() },
        metered = {
            val connectivity = appContext.getSystemService(ConnectivityManager::class.java)
            connectivity?.isActiveNetworkMetered ?: true
        },
    ).also { it.start() }

    init {
        // What another device sent: its settings are taken in, covers made without its files are made
        // again, and the linked folder copies it.
        scope.launch {
            cloudSync.incoming.collect { incoming ->
                if (incoming.settings.isNotEmpty()) {
                    settings.applySynced(data.syncedSettings.values(incoming.settings))
                }
                if (incoming.files.isNotEmpty()) covers.filesArrived(incoming.allFiles)
                linkedFolder.include(incoming)
            }
        }
        // Background syncs run only while an account is connected.
        scope.launch {
            var wasConnected = false
            cloudSync.status.map { it.connected }.distinctUntilChanged().collect { connected ->
                if (connected) SyncWorker.schedule(appContext) else if (wasConnected) SyncWorker.cancel(appContext)
                wasConnected = connected
            }
        }
        // The ink engine loads its native code the first time it draws. Do that now and off
        // the main thread, so the first notebook does not wait on the disk to open.
        scope.launch(Dispatchers.IO) {
            try {
                CanvasStrokeRenderer.create()
            } catch (failure: LinkageError) {
                // The editor will report the same failure, properly, when it is opened.
                Log.w("Bansho", "Could not warm up the ink engine", failure)
            }
        }
        // The list of sticker packs is read here, so the tray never waits for it.
        scope.launch(Dispatchers.IO) {
            val packs = stickers.packs
            // The two drawings that stand on the tray, so they are there with its first frame.
            stickers.art(StickerMarks.FACE)
            stickers.art(StickerMarks.ARROW)
            // And the cover of each pack, so the sticker card opens with its pack tiles drawn.
            for (pack in packs) pack.cover?.let { stickers.art(it.key) }
        }
        scope.launch {
            try {
                data.library.expireTrash()
                data.library.purge()
            } catch (failure: Exception) {
                // Housekeeping can always wait for the next launch.
                Log.w("Bansho", "Housekeeping failed", failure)
            }
        }
    }
}
