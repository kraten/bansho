package app.bansho

import android.content.Context
import android.util.Log
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import app.bansho.data.BanshoData
import app.bansho.data.linked.LinkedFolder
import app.bansho.export.CoverStore
import app.bansho.export.PageRasterizer
import app.bansho.export.PdfExporter
import app.bansho.ink.PageItems
import app.bansho.ink.PdfPageCache
import app.bansho.pictures.PictureShelf
import app.bansho.settings.SettingsStore
import app.bansho.stickers.StickerMarks
import app.bansho.stickers.StickerShelf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The app's long-lived objects, built once and handed to whoever needs them.
 *
 * Bansho wires its dependencies by hand. There are few enough of them that a
 * plain class is easier to read, debug and audit than a generated graph.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    /** Outlives every screen. Saves that are in flight finish even after the editor closes. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val data = BanshoData(appContext)
    val settings = SettingsStore(appContext)

    /** The stickers that come with the app. */
    val stickers = StickerShelf(appContext.assets)
    /** Pictures placed on pages, read from the blob store. */
    val pictures = PictureShelf(data.blobs)
    internal val items = PageItems(stickers, pictures)

    internal val pdfPages = PdfPageCache(data.blobs)
    internal val rasterizer = PageRasterizer(pdfPages)
    internal val covers = CoverStore(appContext, data.documents, rasterizer, items)
    internal val exporter = PdfExporter(appContext, data.documents, pdfPages, items)

    /** The folder the library is copied to, for Claude and other tools to read and add to. */
    val linkedFolder = LinkedFolder(appContext, data.database, data.folderSync, scope).also { it.start() }

    init {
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
