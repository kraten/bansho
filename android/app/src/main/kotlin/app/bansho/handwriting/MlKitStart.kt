package app.bansho.handwriting

import android.content.Context
import com.google.mlkit.common.MlKit

/**
 * Starts Google's ML Kit, which the app does not do at launch: its starting
 * provider is taken out of the manifest. Only something the person has
 * agreed to (writing to type, taking a picture's background out) calls this.
 */
internal object MlKitStart {
    @Volatile
    private var started = false

    fun ensure(context: Context) {
        if (started) return
        synchronized(this) {
            if (started) return
            // Already started is not a failure: it is what this call wants.
            runCatching { MlKit.initialize(context.applicationContext) }
            started = true
        }
    }
}
