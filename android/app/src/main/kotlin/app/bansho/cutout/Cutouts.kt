package app.bansho.cutout

import android.content.Context
import android.graphics.Bitmap
import androidx.core.graphics.get
import app.bansho.data.BlobStore
import app.bansho.handwriting.MlKitStart
import app.bansho.pictures.PictureShelf
import app.bansho.settings.SettingsStore
import com.google.android.gms.common.api.OptionalModuleApi
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Taking the background out of a picture: Google's subject finder (ML Kit,
 * through Play services) finds what the picture is of, on this device, and
 * the rest is made clear. The result is a new picture file, so the original
 * stays as it was and the change can be undone. Nothing here runs until the
 * person has agreed, on this device, to what the finder fetches and sends.
 */
class Cutouts(
    private val context: Context,
    private val settings: SettingsStore,
    private val blobs: BlobStore,
    private val pictures: PictureShelf,
    private val scope: CoroutineScope,
) {
    /** Whether the person agreed, on this device. */
    val allowed: Flow<Boolean> = settings.cutoutsAllowed

    fun allow() {
        scope.launch { settings.saveCutoutsAllowed() }
    }

    sealed interface Result {
        /** The picture with its background taken out, kept as a new file. */
        class Cut(val hash: String, val bitmap: Bitmap) : Result

        class Failed(val reason: Failure) : Result
    }

    enum class Failure {
        /** The picture's file is not on this device. */
        MISSING,

        /** Nothing in the picture stood out as its subject. */
        NOTHING_FOUND,

        /** The finder could not be fetched or run: no Play services, no connection, or it failed. */
        UNAVAILABLE,
    }

    suspend fun cutOut(hash: String): Result {
        MlKitStart.ensure(context)
        val picture = withContext(Dispatchers.IO) { pictures.bitmap(hash) } ?: return Result.Failed(Failure.MISSING)
        val source = if (picture.config == Bitmap.Config.ARGB_8888) picture else picture.copy(Bitmap.Config.ARGB_8888, false)
        val options = SubjectSegmenterOptions.Builder().enableForegroundBitmap().build()
        val finder = runCatching { SubjectSegmentation.getClient(options) }.getOrNull() ?: return Result.Failed(Failure.UNAVAILABLE)
        try {
            if (!moduleReady(finder)) return Result.Failed(Failure.UNAVAILABLE)
            val found = runCatching { finder.process(InputImage.fromBitmap(source, 0)).await() }.getOrNull()
                ?: return Result.Failed(Failure.UNAVAILABLE)
            val cut = found.foregroundBitmap ?: return Result.Failed(Failure.NOTHING_FOUND)
            if (!standsOut(cut)) return Result.Failed(Failure.NOTHING_FOUND)
            val stored = withContext(Dispatchers.IO) {
                val bytes = ByteArrayOutputStream().also { cut.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
                blobs.put(ByteArrayInputStream(bytes))
            }
            return Result.Cut(stored.hash, cut)
        } finally {
            finder.close()
        }
    }

    /** The finder's model is on this device, fetching it through Play services first when it is not. */
    private suspend fun moduleReady(api: OptionalModuleApi): Boolean {
        val client = ModuleInstall.getClient(context)
        val here = runCatching { client.areModulesAvailable(api).await().areModulesAvailable() }.getOrDefault(false)
        if (here) return true
        return withTimeoutOrNull(INSTALL_MILLIS) {
            suspendCancellableCoroutine { waiting ->
                val listener = object : InstallStatusListener {
                    override fun onInstallStatusUpdated(update: ModuleInstallStatusUpdate) {
                        val done = when (update.installState) {
                            ModuleInstallStatusUpdate.InstallState.STATE_COMPLETED -> true
                            ModuleInstallStatusUpdate.InstallState.STATE_FAILED,
                            ModuleInstallStatusUpdate.InstallState.STATE_CANCELED,
                            -> false
                            else -> return
                        }
                        client.unregisterListener(this)
                        if (waiting.isActive) waiting.resume(done)
                    }
                }
                val request = ModuleInstallRequest.newBuilder().addApi(api).setListener(listener).build()
                client.installModules(request)
                    .addOnSuccessListener { response ->
                        if (response.areModulesAlreadyInstalled()) {
                            client.unregisterListener(listener)
                            if (waiting.isActive) waiting.resume(true)
                        }
                    }
                    .addOnFailureListener { if (waiting.isActive) waiting.resume(false) }
                waiting.invokeOnCancellation { client.unregisterListener(listener) }
            }
        } ?: false
    }

    /** True when some of the picture was kept: the finder found something. */
    private fun standsOut(cut: Bitmap): Boolean {
        val step = maxOf(1, minOf(cut.width, cut.height) / 64)
        var y = 0
        while (y < cut.height) {
            var x = 0
            while (x < cut.width) {
                if (cut[x, y] ushr 24 > 0) return true
                x += step
            }
            y += step
        }
        return false
    }

    private companion object {
        /** How long to wait for Play services to fetch the finder the first time. */
        const val INSTALL_MILLIS = 120_000L
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { waiting ->
    addOnSuccessListener { if (waiting.isActive) waiting.resume(it) }
    addOnFailureListener { if (waiting.isActive) waiting.resumeWithException(it) }
    addOnCanceledListener { waiting.cancel() }
}
