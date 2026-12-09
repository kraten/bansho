package app.bansho.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/**
 * The few corner roundings the interface uses. Everything is a rounded
 * rectangle; the larger the surface, the rounder its corners.
 */
object Corners {
    /** Small marks inside a control. */
    val Small = RoundedCornerShape(8.dp)

    /** Buttons, fields and segmented choices. */
    val Control = RoundedCornerShape(12.dp)

    /** Notebook cards and menus. */
    val Card = RoundedCornerShape(16.dp)

    /** Dialogs, sheets and tool panels. */
    val Sheet = RoundedCornerShape(28.dp)

    /** Floating bars, chips and round buttons. */
    val Pill = CircleShape
}
