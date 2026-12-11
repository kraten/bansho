package app.bansho

import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.bansho.sync.SyncWorker
import app.bansho.ui.BanshoRoot
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // The window opened on the splash screen's theme; the app itself wears the plain one.
        setTheme(R.style.Theme_Bansho)
        // The app draws under the system bars. Until it knows the appearance chosen in it, their
        // icons follow the system's; the app then sets them to read on its own palette.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val container = (application as BanshoApp).container
        setContent { BanshoRoot(container) }
        // Changes waiting in a linked folder are looked for only while the app is on screen.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { container.linkedFolder.watch() }
        }
        // Other devices' changes are looked for every minute while the app is on screen. What is
        // still unsent when it is left goes from the background, as soon as there is a network.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { container.cloudSync.watch() }
        }
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) {
                    container.scope.launch { if (container.cloudSync.hasUnsent()) SyncWorker.soon(applicationContext) }
                }
            },
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) holdSplashUntilWritten()
    }

    /**
     * On Android 12 and later the splash screen's pencil writes a line. On a
     * fresh start the app is often ready before it has finished; the first
     * frame then waits, so the line is never cut off half written. A start
     * that takes longer than the line waits for nothing, and neither does any
     * later one, such as the screen turning.
     */
    private fun holdSplashUntilWritten() {
        val content = findViewById<View>(android.R.id.content) ?: return
        val written = Process.getStartUptimeMillis() + SPLASH_MILLIS
        if (SystemClock.uptimeMillis() >= written) return
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (SystemClock.uptimeMillis() < written) return false
                content.viewTreeObserver.removeOnPreDrawListener(this)
                return true
            }
        })
    }

    private companion object {
        /** How long the splash's pencil takes to write its line, from the moment the app starts: see splash_mark_animated.xml. */
        const val SPLASH_MILLIS = 880L
    }
}
