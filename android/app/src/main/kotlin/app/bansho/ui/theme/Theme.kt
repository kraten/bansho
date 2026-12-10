package app.bansho.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

/** One set of the interface's own colours: the light or the dark. */
class Tones(
    val dark: Boolean,
    val surface: Color,
    val canvas: Color,
    val field: Color,
    val pressed: Color,
    val line: Color,
    val ink: Color,
    val body: Color,
    val quiet: Color,
    val accent: Color,
    val accentPressed: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val danger: Color,
    val dangerPressed: Color,
    val scrim: Color,
    val dashes: Color,
    val swatchEdge: Color,
    val shadow: Color,
)

/** Clean paper: white surfaces, near-black ink, one blue. */
val LightTones = Tones(
    dark = false,
    surface = Color(0xFFFFFFFF),
    canvas = Color(0xFFF1F1F3),
    field = Color(0xFFF2F3F7),
    pressed = Color(0xFFE3E5EC),
    line = Color(0xFFE3E4E9),
    ink = Color(0xFF1B1C20),
    body = Color(0xFF3F424A),
    quiet = Color(0xFF666A75),
    accent = Color(0xFF2F6FED),
    accentPressed = Color(0xFF2459C9),
    accentSoft = Color(0xFFDDE8FF),
    onAccent = Color(0xFFFFFFFF),
    danger = Color(0xFFD03A2F),
    dangerPressed = Color(0xFFAE2E25),
    scrim = Color(0x66101114),
    dashes = Color(0xFFC3C7D1),
    swatchEdge = Color(0x1F000000),
    shadow = Color(0x26101828),
)

/**
 * The same paper by lamplight: a warm charcoal rather than the usual blue
 * slate, so the white of a page and the colours of ink read true against it,
 * with warm off-white ink and the blue lifted until it reads on the dark.
 */
val DarkTones = Tones(
    dark = true,
    surface = Color(0xFF1E1D1B),
    canvas = Color(0xFF141413),
    field = Color(0xFF2A2926),
    pressed = Color(0xFF383733),
    line = Color(0xFF393835),
    ink = Color(0xFFF1EFEA),
    body = Color(0xFFD2CEC7),
    quiet = Color(0xFFA29E97),
    accent = Color(0xFF7AA5FF),
    accentPressed = Color(0xFF6390F0),
    accentSoft = Color(0xFF263552),
    onAccent = Color(0xFF0D1830),
    danger = Color(0xFFFF8F80),
    dangerPressed = Color(0xFFEC7A6B),
    scrim = Color(0x99000000),
    dashes = Color(0xFF57554F),
    swatchEdge = Color(0x40FFFFFF),
    shadow = Color(0x73000000),
)

/**
 * The interface's own colours, from the palette in force: [BanshoTheme] sets
 * it, and anything that reads these while composing or drawing follows a
 * change. Colours on pens and notebook covers are the user's content.
 */
object Tone {
    /** The palette in force. Set by [BanshoTheme] only. */
    internal var current: Tones by mutableStateOf(LightTones)

    /** True while the dark palette is in force. */
    val isDark: Boolean get() = current.dark

    /** The library, and every card, bar, sheet and menu. */
    val Surface: Color get() = current.surface

    /** Behind the pages in the editor. */
    val Canvas: Color get() = current.canvas

    /** The resting fill of a field, a value, a quiet tile. */
    val Field: Color get() = current.field

    /** A control under a finger, or one step stronger than a field. */
    val Pressed: Color get() = current.pressed

    /** Hairlines: the edge of a card, a divider. */
    val Line: Color get() = current.line

    /** Text and icons. */
    val Ink: Color get() = current.ink

    /** Running text, one step quieter than ink. */
    val Body: Color get() = current.body

    /** Dates, counts and hints. Still clear enough to read with ease on the surface. */
    val Quiet: Color get() = current.quiet

    /** The one accent: what is chosen, and the action a screen is for. */
    val Accent: Color get() = current.accent
    val AccentPressed: Color get() = current.accentPressed

    /** The tint that sits behind something chosen. */
    val AccentSoft: Color get() = current.accentSoft

    /** Text and icons set on the accent or on the danger colour. */
    val OnAccent: Color get() = current.onAccent

    /** Destructive actions and warnings. */
    val Danger: Color get() = current.danger
    val DangerPressed: Color get() = current.dangerPressed

    /** The veil drawn over a screen behind a dialog or a notice. */
    val Scrim: Color get() = current.scrim

    /** A dashed outline, which has less ink in it than a solid one: a step stronger than a hairline. */
    val Dashes: Color get() = current.dashes

    /** A hair of edge round a colour swatch, so white and pale colours do not vanish into the surface. */
    val SwatchEdge: Color get() = current.swatchEdge

    /** The one shadow floating things cast. */
    val Shadow: Color get() = current.shadow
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

/** Material's own colours, taken from the palette, for the few Material parts the app uses. */
private fun colorScheme(t: Tones): ColorScheme = if (t.dark) {
    darkColorScheme(
        primary = t.accent,
        onPrimary = t.onAccent,
        primaryContainer = t.accentSoft,
        onPrimaryContainer = t.ink,
        secondary = t.body,
        onSecondary = t.surface,
        background = t.surface,
        onBackground = t.ink,
        surface = t.surface,
        onSurface = t.ink,
        surfaceVariant = t.field,
        onSurfaceVariant = t.body,
        surfaceContainerLowest = t.surface,
        surfaceContainerLow = t.surface,
        surfaceContainer = t.surface,
        surfaceContainerHigh = t.field,
        surfaceContainerHighest = t.pressed,
        inverseSurface = t.ink,
        inverseOnSurface = t.surface,
        outline = t.line,
        outlineVariant = t.line,
        error = t.danger,
        onError = t.onAccent,
        scrim = t.scrim,
    )
} else {
    lightColorScheme(
        primary = t.accent,
        onPrimary = t.onAccent,
        primaryContainer = t.accentSoft,
        onPrimaryContainer = t.ink,
        secondary = t.body,
        onSecondary = t.surface,
        background = t.surface,
        onBackground = t.ink,
        surface = t.surface,
        onSurface = t.ink,
        surfaceVariant = t.field,
        onSurfaceVariant = t.body,
        surfaceContainerLowest = t.surface,
        surfaceContainerLow = t.surface,
        surfaceContainer = t.surface,
        surfaceContainerHigh = t.field,
        surfaceContainerHighest = t.pressed,
        inverseSurface = t.ink,
        inverseOnSurface = t.surface,
        outline = t.line,
        outlineVariant = t.line,
        error = t.danger,
        onError = t.onAccent,
        scrim = t.scrim,
    )
}

private val Type = Typography(
    headlineLarge = BanshoType.Display,
    headlineSmall = BanshoType.Title,
    titleMedium = BanshoType.Name,
    bodyLarge = BanshoType.Body,
    bodyMedium = BanshoType.Body,
    labelLarge = BanshoType.Action,
    bodySmall = BanshoType.Note,
)

/**
 * The app's look. The palette is put in force here, before anything under it
 * reads a colour, so the first frame is already in the right one.
 *
 * @param dark the dark palette, or the light; by default whichever the system is in.
 */
@Composable
fun BanshoTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val tones = if (dark) DarkTones else LightTones
    if (Tone.current !== tones) Tone.current = tones
    val scheme = remember(tones) { colorScheme(tones) }
    MaterialTheme(colorScheme = scheme, typography = Type) {
        CompositionLocalProvider(LocalContentColor provides tones.ink, content = content)
    }
}
