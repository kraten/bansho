package app.bansho.ui.editor.tray

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bansho.R
import app.bansho.ink.FontFaces
import app.bansho.model.FontGroup
import app.bansho.model.TextFonts
import app.bansho.ui.components.BanshoMenu
import app.bansho.ui.icons.BanshoIcons
import app.bansho.ui.theme.BanshoType
import app.bansho.ui.theme.Corners
import app.bansho.ui.theme.Tone

/** The face of the font [id] for Compose: its own file, or the platform's plain sans. */
internal fun fontFamily(id: String): FontFamily = families.getOrPut(id) {
    FontFaces.file(id)?.let { FontFamily(Font(it)) } ?: FontFamily.Default
}

private val families = HashMap<String, FontFamily>()

@Composable
private fun FontGroup.label(): String = stringResource(
    when (this) {
        FontGroup.SANS -> R.string.font_group_sans
        FontGroup.SERIF -> R.string.font_group_serif
        FontGroup.MONO -> R.string.font_group_mono
        FontGroup.HANDWRITING -> R.string.font_group_handwriting
        FontGroup.DISPLAY -> R.string.font_group_display
    },
)

/**
 * Every font typed words can be set in, under the name of its group: sans
 * serif, serif, monospace, handwriting and display. Each is shown in its own
 * face, after a sample of its letters, and the one in use is marked: none,
 * when [current] is null, as for boxes in different fonts.
 */
@Composable
internal fun ColumnScope.FontChoices(current: String?, onPick: (String) -> Unit) {
    for (group in FontGroup.entries) {
        Text(
            group.label(),
            style = BanshoType.Note,
            color = Tone.Quiet,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 4.dp),
        )
        for (font in TextFonts.ALL.filter { it.group == group }) {
            val face = fontFamily(font.id)
            val chosen = font.id == current
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .background(if (chosen) Tone.AccentSoft else Color.Transparent)
                    .clickable(role = Role.RadioButton, onClickLabel = font.name) { onPick(font.id) }
                    .semantics {
                        contentDescription = font.name
                        selected = chosen
                    }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // The font's own letters stand where an icon would: what it looks like, at a glance.
                Text("Aa", fontFamily = face, fontSize = 18.sp, color = Tone.Ink, maxLines = 1, modifier = Modifier.width(40.dp))
                Text(
                    font.name,
                    fontFamily = face,
                    fontSize = 16.sp,
                    color = if (chosen) Tone.AccentPressed else Tone.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (chosen) Icon(BanshoIcons.Check, contentDescription = null, tint = Tone.Accent, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/**
 * The font in use, named in its own face, that opens the list of fonts to
 * choose from. [quiet] draws it as the tray's menu draws its words; otherwise
 * it is a field on a card.
 */
@Composable
internal fun FontButton(
    current: String,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
    quiet: Boolean = false,
    width: Dp = 168.dp,
) {
    var open by remember { mutableStateOf(false) }
    val font = TextFonts.find(current) ?: TextFonts.ALL.first()
    val label = stringResource(R.string.text_font)
    Box(modifier) {
        Row(
            Modifier
                .widthIn(max = width)
                .height(if (quiet) 32.dp else 44.dp)
                .clip(Corners.Control)
                .background(if (quiet) (if (open) TrayColors.Hover else Color.Transparent) else Tone.Field)
                .clickable(role = Role.Button, onClickLabel = label) { open = true }
                .semantics { contentDescription = "$label: ${font.name}" }
                .padding(start = if (quiet) 8.dp else 14.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                font.name,
                fontFamily = fontFamily(font.id),
                fontSize = if (quiet) 14.sp else 16.sp,
                color = if (quiet) TrayColors.Text else Tone.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (quiet) Modifier else Modifier.weight(1f),
            )
            Icon(
                BanshoIcons.ChevronDown,
                contentDescription = null,
                tint = if (quiet) TrayColors.Icon else Tone.Quiet,
                modifier = Modifier.size(16.dp),
            )
        }
        BanshoMenu(open, onDismiss = { open = false }, modifier = Modifier.width(280.dp)) {
            FontChoices(current) { id ->
                open = false
                onPick(id)
            }
        }
    }
}
