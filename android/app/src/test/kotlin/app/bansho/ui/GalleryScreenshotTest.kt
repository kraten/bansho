package app.bansho.ui

import android.app.Application
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clipToBounds
import app.bansho.R
import app.bansho.editor.Defaults
import app.bansho.ui.components.ButtonWeight
import app.bansho.ui.components.IconAction
import app.bansho.ui.components.BanshoButton
import app.bansho.ui.components.BanshoField
import app.bansho.ui.components.Swatch
import app.bansho.ui.components.TextAction
import app.bansho.ui.icons.BanshoIcons
import app.bansho.ui.editor.tray.BallpointArt
import app.bansho.ui.editor.tray.EraserArt
import app.bansho.ui.editor.tray.HighlighterArt
import app.bansho.ui.editor.tray.PaperCardsArt
import app.bansho.ui.editor.tray.PencilArt
import app.bansho.ui.editor.tray.ShapesArt
import app.bansho.ui.editor.tray.TrayColors
import app.bansho.ui.theme.BanshoTheme
import app.bansho.ui.theme.BanshoType
import app.bansho.ui.theme.Tone
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the design system on one sheet so that icons, glyphs and controls
 * can be reviewed by eye whenever they change.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w1000dp-h700dp-xhdpi")
class GalleryScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun designSystemSheet() {
        compose.setContent { BanshoTheme { Gallery() } }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/gallery.png")
    }
}

/** The launcher mark under the two masks launchers use most, to check it stays inside both. */
@Composable
private fun LauncherMark() {
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
        val masks = listOf(CircleShape, RoundedCornerShape(28))
        for (mask in masks) {
            Box(Modifier.size(108.dp).clip(mask)) {
                Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.fillMaxSize())
                Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize())
            }
        }
        Box(Modifier.size(108.dp).clip(CircleShape).background(Color(0xFFDDE5DD))) {
            Image(
                painterResource(R.drawable.ic_launcher_monochrome),
                null,
                Modifier.fillMaxSize(),
                colorFilter = ColorFilter.tint(Color(0xFF1E3A78)),
            )
        }
    }
}

@Composable
private fun Gallery() {
    Box(Modifier.fillMaxSize().background(Tone.Surface)) {
        Column(Modifier.padding(40.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(40.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Bansho", style = BanshoType.Display)
                LauncherMark()
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                val icons = listOf(
                    BanshoIcons.Back, BanshoIcons.ChevronRight, BanshoIcons.ChevronDown, BanshoIcons.Undo,
                    BanshoIcons.Redo, BanshoIcons.Plus, BanshoIcons.Close, BanshoIcons.Check, BanshoIcons.More,
                    BanshoIcons.Search, BanshoIcons.Pages, BanshoIcons.Star, BanshoIcons.StarFilled,
                    BanshoIcons.Share, BanshoIcons.Trash, BanshoIcons.Folder, BanshoIcons.Notebook,
                    BanshoIcons.Grid, BanshoIcons.AddPage, BanshoIcons.Tune, BanshoIcons.Minus, BanshoIcons.Edit,
                    BanshoIcons.FitWidth,
                )
                for (icon in icons) Icon(icon, null, Modifier.size(36.dp), tint = Tone.Ink)
            }

            // The tray's tools at four times their size, on the tray's own colour.
            Row(
                Modifier.background(TrayColors.Panel).padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(28.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                PencilArt(Color(Defaults.INK_BLACK), Modifier.size(72.dp, 120.dp))
                BallpointArt(Color(Defaults.INK_BLUE), Modifier.size(72.dp, 120.dp))
                HighlighterArt(Color(0xFFFFDF3D), Modifier.size(58.dp, 126.dp))
                EraserArt(Modifier.size(88.dp, 98.dp))
                Box(Modifier.size(96.dp, 64.dp).clipToBounds()) { ShapesArt(0f, Modifier.fillMaxSize()) }
                Box(Modifier.size(96.dp, 64.dp).clipToBounds()) { ShapesArt(1f, Modifier.fillMaxSize()) }
                Box(Modifier.size(96.dp, 64.dp).clipToBounds()) { PaperCardsArt(0f, Modifier.fillMaxSize()) }
                Box(Modifier.size(96.dp, 64.dp).clipToBounds()) { PaperCardsArt(1f, Modifier.fillMaxSize()) }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                BanshoButton("New notebook", {}, weight = ButtonWeight.PRIMARY, icon = BanshoIcons.Plus)
                BanshoButton("Import a PDF", {})
                BanshoButton("Delete forever", {}, weight = ButtonWeight.DANGER)
                BanshoButton("Disabled", {}, enabled = false)
                TextAction("Cancel", {})
                IconAction(BanshoIcons.Undo, "Undo", {})
                IconAction(BanshoIcons.Pages, "Pages", {}, active = true)
                IconAction(BanshoIcons.Redo, "Redo", {}, enabled = false)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                BanshoField(rememberTextFieldState(), "Search notebooks", Modifier.width(280.dp))
                BanshoField(rememberTextFieldState("Physics 101"), "Title", Modifier.width(220.dp))
                Defaults.PEN.colors.forEachIndexed { i, argb ->
                    Swatch(Color(argb), selected = i == 0, label = "colour", onClick = {})
                }
                Swatch(Color(Defaults.CHALK_WHITE), selected = true, label = "white", onClick = {})
            }
        }
    }
}
