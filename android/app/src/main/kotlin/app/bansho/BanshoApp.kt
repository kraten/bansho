package app.bansho

import android.app.Application
import android.os.StrictMode
import app.bansho.ink.FontFaces

class BanshoApp : Application() {
    /** Built on first use, so tests that never touch storage never open it. */
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            // In debug builds, log anything slow or leaky done on the main thread.
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().build(),
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder()
                    .detectLeakedClosableObjects()
                    .detectLeakedSqlLiteObjects()
                    .detectActivityLeaks()
                    .penaltyLog()
                    .build(),
            )
        }
        // The fonts for typed words are read once, off the main thread, before any page needs one.
        FontFaces.attach(this)
        Thread({ FontFaces.preload() }, "fonts").apply { priority = Thread.MIN_PRIORITY }.start()
    }
}
