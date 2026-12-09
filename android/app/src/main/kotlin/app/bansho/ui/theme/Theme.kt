package app.bansho.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/*
 * Bansho's look is clean paper. Every surface is white, the wall behind a page
 * is one quiet grey, what is written is near-black ink, and a single blue
 * marks what is chosen and what matters most on a screen.
 */

/** The interface's own colours. Colours on pens and notebook covers are the user's content. */
object Tone {
    /** The library, and every card, bar, sheet and menu. */
    val Surface = Color(0xFFFFFFFF)

    /** Behind the pages in the editor. */
    val Canvas = Color(0xFFF1F1F3)

    /** The resting fill of a field, a value, a quiet tile. */
    val Field = Color(0xFFF2F3F7)

    /** A control under a finger, or one step stronger than a field. */
    val Pressed = Color(0xFFE3E5EC)

    /** Hairlines: the edge of a card, a divider. */
    val Line = Color(0xFFE3E4E9)

    /** Text and icons. */
    val Ink = Color(0xFF1B1C20)

    /** Running text, one step quieter than ink. */
    val Body = Color(0xFF3F424A)

    /** Dates, counts and hints. Still dark enough to read with ease on white. */
    val Quiet = Color(0xFF666A75)

    /** The one accent: what is chosen, and the action a screen is for. */
    val Accent = Color(0xFF2F6FED)
    val AccentPressed = Color(0xFF2459C9)

    /** The tint that sits behind something chosen. */
    val AccentSoft = Color(0xFFDDE8FF)

    /** Text and icons set on the accent or on the danger colour. */
    val OnAccent = Color(0xFFFFFFFF)

    /** Destructive actions and warnings. */
    val Danger = Color(0xFFD03A2F)
    val DangerPressed = Color(0xFFAE2E25)

    /** The veil drawn over a screen behind a dialog or a notice. */
    val Scrim = Color(0x66101114)
}

/** Colours a notebook can be marked with. Stored by index, so only ever append. */
val CoverColors: List<Color> = listOf(
    Color(0xFFB4533C), // brick
    Color(0xFFC89B3C), // mustard
    Color(0xFF6E8F6B), // moss
    Color(0xFF4E7A8C), // slate blue
    Color(0xFF8A4B57), // rosewood
    Color(0xFF39444C), // graphite
)

/**
 * The few large titles are set in the system's serif, at a semibold weight:
 * a quiet, bookish voice over the plain system face that carries everything
 * else.
 */
private val DisplayFace = FontFamily.Serif

object BanshoType {
    /** The greeting at the head of the library. */
    val Display = TextStyle(
        fontFamily = DisplayFace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 34.sp,
        lineHeight = 42.sp,
        letterSpacing = (-0.3).sp,
    )

    /** Dialog and sheet titles, empty-state lines. */
    val Title = TextStyle(
        fontFamily = DisplayFace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
    )

    /** The name of a notebook on its card, and the heading of a panel. */
    val Name = TextStyle(fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)

    /** The line under a large title. */
    val Lead = TextStyle(fontSize = 16.sp, lineHeight = 22.sp)

    val Body = TextStyle(fontSize = 15.sp, lineHeight = 21.sp)

    /** Buttons and menu rows. */
    val Action = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)

    /** Counts, dates and other small facts. */
    val Note = TextStyle(fontSize = 13.sp, lineHeight = 17.sp)
}

private val Colors = lightColorScheme(
    primary = Tone.Accent,
    onPrimary = Tone.OnAccent,
    primaryContainer = Tone.AccentSoft,
    onPrimaryContainer = Tone.Ink,
    secondary = Tone.Body,
    onSecondary = Tone.Surface,
    background = Tone.Surface,
    onBackground = Tone.Ink,
    surface = Tone.Surface,
    onSurface = Tone.Ink,
    surfaceVariant = Tone.Field,
    onSurfaceVariant = Tone.Body,
    surfaceContainerLowest = Tone.Surface,
    surfaceContainerLow = Tone.Surface,
    surfaceContainer = Tone.Surface,
    surfaceContainerHigh = Tone.Field,
    surfaceContainerHighest = Tone.Pressed,
    inverseSurface = Tone.Ink,
    inverseOnSurface = Tone.Surface,
    outline = Tone.Line,
    outlineVariant = Tone.Line,
    error = Tone.Danger,
    onError = Tone.OnAccent,
    scrim = Tone.Scrim,
)

private val Type = Typography(
    headlineLarge = BanshoType.Display,
    headlineSmall = BanshoType.Title,
    titleMedium = BanshoType.Name,
    bodyLarge = BanshoType.Body,
    bodyMedium = BanshoType.Body,
    labelLarge = BanshoType.Action,
    bodySmall = BanshoType.Note,
)

@Composable
fun BanshoTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, typography = Type) {
        CompositionLocalProvider(LocalContentColor provides Tone.Ink, content = content)
    }
}
