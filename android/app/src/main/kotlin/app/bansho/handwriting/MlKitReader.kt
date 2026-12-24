package app.bansho.handwriting

import android.content.Context
import app.bansho.ink.Scribble
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink
import com.google.mlkit.vision.digitalink.recognition.RecognitionContext
import com.google.mlkit.vision.digitalink.recognition.WritingArea
import java.io.File
import java.util.Locale

/**
 * Google's ML Kit reading handwriting on this device, in one language. The
 * reader for that language is fetched once, about 15 MB; the writing itself
 * is read here and not sent anywhere. ML Kit does send Google usage
 * diagnostics, which is why it is only ever started after the person agrees.
 */
internal class MlKitReader private constructor(private val model: DigitalInkRecognitionModel) : LanguageReader {
    private var recognizer: DigitalInkRecognizer? = null

    override fun prepare(onDownloading: () -> Unit, onDone: (Boolean) -> Unit) {
        val manager = RemoteModelManager.getInstance()
        manager.isModelDownloaded(model)
            .addOnSuccessListener { here ->
                if (here) {
                    onDone(open())
                } else {
                    onDownloading()
                    manager.download(model, DownloadConditions.Builder().build())
                        .addOnSuccessListener { onDone(open()) }
                        .addOnFailureListener { onDone(false) }
                }
            }
            .addOnFailureListener { onDone(false) }
    }

    private fun open(): Boolean = runCatching {
        recognizer = DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(model).build())
    }.isSuccess

    override fun read(strokes: List<Scribble>, before: String, width: Float, height: Float, onRead: (String?) -> Unit) {
        val reader = recognizer
        if (reader == null || strokes.isEmpty()) {
            onRead(null)
            return
        }
        val ink = Ink.builder().apply {
            for (scribble in strokes) {
                val stroke = Ink.Stroke.builder()
                for (i in scribble.x.indices) stroke.addPoint(Ink.Point.create(scribble.x[i], scribble.y[i], scribble.t[i]))
                addStroke(stroke.build())
            }
        }.build()
        val context = RecognitionContext.builder()
            .setPreContext(before.takeLast(PRE_CONTEXT))
            .setWritingArea(WritingArea(width.coerceAtLeast(1f), height.coerceAtLeast(1f)))
            .build()
        reader.recognize(ink, context)
            .addOnSuccessListener { result -> onRead(result.candidates.firstOrNull()?.text) }
            .addOnFailureListener { onRead(null) }
    }

    override fun close() {
        recognizer?.close()
        recognizer = null
    }

    companion object {
        /** ML Kit reads best with the last few words before the cursor. */
        private const val PRE_CONTEXT = 20

        /** Where ML Kit's downloader keeps what it fetches, each piece growing there as it comes. */
        suspend fun fetched(context: Context): Long = File(context.filesDir, "mlkit_digital_ink_recognition").contentSize()

        /**
         * Starts ML Kit, which the app does not do at launch, and makes a
         * reader for [locale], or the nearest language ML Kit reads, or
         * English. Null when ML Kit has no reader at all.
         */
        fun open(context: Context, locale: Locale): MlKitReader? {
            MlKitStart.ensure(context)
            val identifier = listOf(locale.toLanguageTag(), locale.language, "en-US").firstNotNullOfOrNull { tag ->
                runCatching { DigitalInkRecognitionModelIdentifier.fromLanguageTag(tag) }.getOrNull()
            } ?: return null
            return MlKitReader(DigitalInkRecognitionModel.builder(identifier).build())
        }
    }
}
