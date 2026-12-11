package app.bansho.ui

import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import app.bansho.AppContainer
import app.bansho.settings.Appearance
import app.bansho.ui.editor.EditorRoute
import app.bansho.ui.editor.EditorViewModel
import app.bansho.ui.library.LibraryRoute
import app.bansho.ui.library.LibraryViewModel
import app.bansho.ui.theme.BanshoTheme

/**
 * The whole app: the library, and on top of it one open notebook.
 *
 * With two places to be, a navigation library would be more machinery than
 * the job needs. The open notebook's id is the entire navigation state, and it
 * is saved, so the app returns to the same notebook after the system reclaims it.
 */
/**
 * The app draws under the system bars, so their icons are set to read on it:
 * dark icons over the light palette, light ones over the dark.
 */
@Composable
private fun SystemBarsFor(dark: Boolean) {
    val activity = LocalActivity.current as? ComponentActivity ?: return
    LaunchedEffect(activity, dark) {
        val style = if (dark) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
}

@Composable
fun BanshoRoot(container: AppContainer) {
    val appearance by container.settings.appearance.collectAsState(initial = Appearance.SYSTEM)
    val dark = when (appearance) {
        Appearance.SYSTEM -> isSystemInDarkTheme()
        Appearance.LIGHT -> false
        Appearance.DARK -> true
    }
    SystemBarsFor(dark)
    BanshoTheme(dark = dark) {
        var openNotebook by rememberSaveable { mutableStateOf<String?>(null) }
        val stores: ScreenStores = viewModel()

        AnimatedContent(
            targetState = openNotebook,
            transitionSpec = {
                // The incoming screen is opaque from its first frame and only
                // settles into place, so content never depends on a fade to exist.
                slideInVertically(tween(DURATION)) { height -> height / SETTLE_FRACTION } togetherWith
                    fadeOut(tween(DURATION / 2))
            },
            label = "screen",
        ) { notebookId ->
            if (notebookId == null) {
                val library: LibraryViewModel = viewModel(factory = LibraryViewModel.factory(container))
                LibraryRoute(library, container.covers, onOpenNotebook = { openNotebook = it })
            } else {
                OpenNotebook(notebookId, stores) {
                    val editor: EditorViewModel = viewModel(
                        factory = EditorViewModel.factory(container, notebookId),
                    )
                    BackHandler { openNotebook = null }
                    EditorRoute(editor, container.pdfPages, container.stickers, container.writeToType, container.cutouts, onBack = { openNotebook = null })
                }
            }
        }
    }
}

/**
 * Gives an open notebook its own lifetime.
 *
 * Everything the editor holds (the pages in memory, undo history, the save
 * queue) lives exactly as long as the notebook is open: it survives the
 * activity being rebuilt for a settings change, and is released the moment the
 * notebook is closed instead of lingering until the app exits.
 */
@Composable
private fun OpenNotebook(notebookId: String, stores: ScreenStores, content: @Composable () -> Unit) {
    val activity = LocalActivity.current
    val owner = remember(notebookId) {
        object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = stores.storeFor(notebookId)
        }
    }
    DisposableEffect(notebookId) {
        onDispose {
            // Leaving the screen for good, as opposed to the activity being rebuilt.
            if (activity?.isChangingConfigurations != true) stores.release(notebookId)
        }
    }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner, content = content)
}

/** Holds one view model store per open screen, across activity rebuilds. */
internal class ScreenStores : ViewModel() {
    private val stores = HashMap<String, ViewModelStore>()

    fun storeFor(key: String): ViewModelStore = stores.getOrPut(key, ::ViewModelStore)

    fun release(key: String) {
        stores.remove(key)?.clear()
    }

    override fun onCleared() {
        stores.values.forEach { it.clear() }
        stores.clear()
    }
}

private const val DURATION = 220
private const val SETTLE_FRACTION = 28
