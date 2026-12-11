package app.bansho.ui

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import app.bansho.ui.library.LibraryCallbacks
import app.bansho.ui.library.LibraryScreen
import app.bansho.ui.library.LocalWashHeld
import app.bansho.ui.theme.BanshoTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The wash of colour at the head of the library, held at points of its drift. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = TABLET)
class HeadWashTest {
    @get:Rule
    val compose = createComposeRule()

    private val none = LibraryCallbacks(
        showSection = {}, openFolder = {}, search = {}, setSort = {}, open = {},
        createNotebook = { _, _, _, _, _ -> }, importPdf = {}, rename = { _, _ -> },
        setFavourite = { _, _ -> }, setCover = { _, _ -> }, duplicate = { _, _ -> },
        move = { _, _ -> }, trash = {}, restore = {}, deleteForever = {}, emptyTrash = {},
        createFolder = {}, renameFolder = { _, _ -> }, deleteFolder = {}, moveFolder = { _, _ -> },
        setFolderColour = { _, _ -> }, dismissImportFailure = {},
    )

    private var held by mutableFloatStateOf(0f)

    private fun show(at: Float, dark: Boolean = false) {
        held = at
        compose.setContent {
            BanshoTheme(dark = dark) {
                CompositionLocalProvider(LocalWashHeld provides held) {
                    LibraryScreen(Fixtures.populated, Fixtures.covers, none)
                }
            }
        }
    }

    @Test
    fun theWashDriftsThroughItsLoop() {
        show(0f)
        for ((name, at) in listOf("0" to 0f, "1" to 0.25f, "2" to 0.5f, "3" to 0.75f)) {
            held = at
            compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/outputs/roborazzi/library-wash-$name.png")
        }
    }

    @Test
    fun theWashDriftsByNightToo() {
        show(0.5f, dark = true)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/library-wash-dark.png")
    }
}
