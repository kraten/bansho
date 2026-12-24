package app.bansho.ui.components

import android.graphics.BlurMaskFilter
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.bansho.ui.icons.BanshoIcons
import app.bansho.ui.theme.BanshoType
import app.bansho.ui.theme.Corners
import app.bansho.ui.theme.Tone

/**
 * The shadow a floating thing casts: straight down, soft, and faint. Drawn
 * behind the surface, which must paint its own background on top of it.
 *
 * @param corner the corner radius of the surface casting it; a large value gives a pill.
 */
fun Modifier.floatShadow(corner: Dp, drop: Dp = 4.dp, blur: Dp = 14.dp, color: Color = Tone.Shadow): Modifier =
    drawBehind {
        drawIntoCanvas { canvas ->
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            paint.color = android.graphics.Color.argb(
                (color.alpha * 255).toInt(),
                (color.red * 255).toInt(),
                (color.green * 255).toInt(),
                (color.blue * 255).toInt(),
            )
            paint.maskFilter = BlurMaskFilter(blur.toPx(), BlurMaskFilter.Blur.NORMAL)
            val radius = corner.toPx().coerceAtMost(size.minDimension / 2f)
            val down = drop.toPx()
            canvas.nativeCanvas.drawRoundRect(0f, down, size.width, size.height + down, radius, radius, paint)
        }
    }


/** How much a button asks for attention. */
enum class ButtonWeight {
    /** The one action a screen is for. Filled with the accent. */
    PRIMARY,

    /** An ordinary action. A quiet grey fill. */
    PLAIN,

    /** An action that destroys something. */
    DANGER,
}

/** A button. It answers a press by changing tone, never by moving. */
@Composable
fun BanshoButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    weight: ButtonWeight = ButtonWeight.PLAIN,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val rest = when (weight) {
        ButtonWeight.PRIMARY -> Tone.Accent
        ButtonWeight.PLAIN -> Tone.Field
        ButtonWeight.DANGER -> Tone.Danger
    }
    val down = when (weight) {
        ButtonWeight.PRIMARY -> Tone.AccentPressed
        ButtonWeight.PLAIN -> Tone.Pressed
        ButtonWeight.DANGER -> Tone.DangerPressed
    }
    val fill by animateColorAsState(
        targetValue = when {
            !enabled -> Tone.Field
            pressed -> down
            else -> rest
        },
        animationSpec = tween(90),
        label = "button fill",
    )
    val ink = when {
        !enabled -> Tone.Quiet.copy(alpha = 0.7f)
        weight == ButtonWeight.PLAIN -> Tone.Ink
        else -> Tone.OnAccent
    }
    Row(
        modifier = modifier
            .defaultMinSize(minWidth = 64.dp, minHeight = 44.dp)
            .background(fill, Corners.Control)
            .then(if (focused) Modifier.border(2.dp, Tone.Ink, Corners.Control) else Modifier)
            .clip(Corners.Control)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = BanshoType.Action, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A quiet action written straight on the surface, for "Cancel" and the like. */
@Composable
fun TextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Tone.Body,
    enabled: Boolean = true,
    /** Shown before the words, in their colour, when the action has a mark of its own. */
    icon: ImageVector? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 44.dp)
            .background(if (pressed) Tone.Field else Color.Transparent, Corners.Control)
            .then(if (focused) Modifier.border(2.dp, Tone.Ink, Corners.Control) else Modifier)
            .clip(Corners.Control)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        val ink = if (enabled) color else Tone.Quiet.copy(alpha = 0.6f)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
            }
            Text(text, style = BanshoType.Action, color = ink, maxLines = 1)
        }
    }
}

/**
 * An icon that acts as a button. The icon is bare; only one that is switched
 * on, or under a finger, sits on a round patch of tone.
 */
@Composable
fun IconAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
    tint: Color = Tone.Ink,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val color by animateColorAsState(
        targetValue = when {
            !enabled -> Tone.Quiet.copy(alpha = 0.45f)
            active -> Tone.Accent
            else -> tint
        },
        animationSpec = tween(90),
        label = "icon tint",
    )
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(44.dp)
            .background(
                when {
                    active -> Tone.AccentSoft
                    pressed -> Tone.Field
                    else -> Color.Transparent
                },
                CircleShape,
            )
            .then(if (focused) Modifier.border(2.dp, Tone.Ink, CircleShape) else Modifier)
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClickLabel = label,
                onClick = onClick,
            )
            .semantics {
                contentDescription = label
                if (active) selected = true
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
    }
}

/** A single-line text field: a quiet filled shape that takes a blue edge while it has the cursor. */
@Composable
fun BanshoField(
    state: TextFieldState,
    placeholder: String,
    modifier: Modifier = Modifier,
    onDone: (() -> Unit)? = null,
    maxLength: Int = 120,
    textStyle: TextStyle = BanshoType.Body,
    shape: androidx.compose.ui.graphics.Shape = Corners.Control,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    BasicTextField(
        state = state,
        modifier = modifier,
        inputTransformation = InputTransformation.maxLengthTrim(maxLength),
        textStyle = textStyle.copy(color = Tone.Ink),
        cursorBrush = SolidColor(Tone.Accent),
        interactionSource = interaction,
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default,
        ),
        onKeyboardAction = { performDefault -> if (onDone != null) onDone() else performDefault() },
        decorator = { field ->
            Row(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .background(Tone.Field, shape)
                    .then(if (focused) Modifier.border(2.dp, Tone.Accent, shape) else Modifier)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (leading != null) {
                    leading()
                    Spacer(Modifier.width(10.dp))
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (state.text.isEmpty()) {
                        Text(placeholder, style = textStyle, color = Tone.Quiet, maxLines = 1)
                    }
                    field()
                }
                if (trailing != null) {
                    Spacer(Modifier.width(6.dp))
                    trailing()
                }
            }
        },
    )
}

/**
 * A colour to pick. The chosen one wears a blue ring set off by a gap, so the
 * mark reads on any colour, including white and black.
 */
@Composable
fun Swatch(
    color: Color,
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    diameter: Dp = 24.dp,
    /** Drawn crossed through, standing for no colour at all. */
    crossed: Boolean = false,
) {
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(role = Role.RadioButton, onClickLabel = label, onClick = onClick)
            .semantics {
                contentDescription = label
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(Modifier.size(diameter + 10.dp).border(2.dp, Tone.Accent, CircleShape))
        }
        Box(
            Modifier
                .size(diameter)
                .background(color, CircleShape)
                // A hair of edge keeps white and other pale colours from vanishing into the surface.
                .border(1.dp, Tone.SwatchEdge, CircleShape)
                .drawWithContent {
                    drawContent()
                    if (crossed) {
                        val reach = size.minDimension * 0.32f
                        drawLine(
                            Tone.Quiet,
                            center + Offset(-reach, reach),
                            center + Offset(reach, -reach),
                            strokeWidth = 1.5.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                },
        )
    }
}

/** Scrolls what a dialog holds where the screen is too short for it, fading towards an edge that has more past it. */
fun Modifier.dialogScroll(state: ScrollState): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fade = 28.dp.toPx()
        if (state.canScrollBackward) {
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), endY = fade), size = size.copy(height = fade), blendMode = BlendMode.DstIn)
        }
        if (state.canScrollForward) {
            drawRect(
                Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - fade, endY = size.height),
                topLeft = Offset(0f, size.height - fade),
                size = size.copy(height = fade),
                blendMode = BlendMode.DstIn,
            )
        }
    }
    .verticalScroll(state)

/** A dialog: a white sheet with round corners, floating over a veil. */
@Composable
fun BanshoDialog(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 440.dp,
    actions: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    // Sized here rather than by the system, whose dialogs run to the very edge of some phones and are cramped on others.
    val screen = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.toSize().toDpSize() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = modifier
                .widthIn(max = minOf(maxWidth, screen.width - 32.dp))
                .heightIn(max = screen.height - 48.dp)
                .fillMaxWidth()
                .background(Tone.Surface, Corners.Sheet)
                .padding(start = 28.dp, end = 28.dp, top = 26.dp, bottom = 18.dp),
        ) {
            Text(title, style = BanshoType.Title, color = Tone.Ink)
            Spacer(Modifier.height(18.dp))
            // The buttons are given their room first; on a short screen what is over them scrolls in the rest.
            Column(Modifier.weight(1f, fill = false), content = content)
            Spacer(Modifier.height(22.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }
    }
}

/** A drop-down menu: a white card with a hairline edge and a soft shadow. */
@Composable
fun BanshoMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 6.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = modifier,
        offset = offset,
        shape = Corners.Card,
        containerColor = Tone.Surface,
        tonalElevation = 0.dp,
        shadowElevation = 8.dp,
        border = BorderStroke(1.dp, Tone.Line),
        content = content,
    )
}

/**
 * One option in a menu. Every option has an icon before its words, so a menu
 * can be read at a glance; the option in force is drawn in blue and ticked.
 */
@Composable
fun BanshoMenuItem(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    enabled: Boolean = true,
    checked: Boolean = false,
    trailing: String? = null,
) {
    val ink = when {
        danger -> Tone.Danger
        checked -> Tone.Accent
        else -> Tone.Ink
    }
    DropdownMenuItem(
        text = {
            Text(
                text,
                style = BanshoType.Action,
                fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                color = if (enabled) ink else Tone.Quiet.copy(alpha = 0.6f),
            )
        },
        onClick = onClick,
        modifier = modifier.semantics { if (checked) selected = true },
        enabled = enabled,
        leadingIcon = {
            Icon(
                icon,
                contentDescription = null,
                tint = if (enabled) ink else Tone.Quiet.copy(alpha = 0.6f),
                modifier = Modifier.size(20.dp),
            )
        },
        trailingIcon = when {
            trailing != null -> {
                { Text(trailing, style = BanshoType.Note, color = Tone.Quiet) }
            }
            checked -> {
                { Icon(BanshoIcons.Check, contentDescription = null, tint = Tone.Accent, modifier = Modifier.size(18.dp)) }
            }
            else -> null
        },
        colors = MenuDefaults.itemColors(
            textColor = ink,
            disabledTextColor = Tone.Quiet.copy(alpha = 0.6f),
        ),
    )
}

/**
 * A choice between a few named options, side by side in one quiet well. The
 * chosen option is a white tab lifted out of it.
 */
@Composable
fun ChoiceRow(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .background(Tone.Field, Corners.Control)
            .padding(3.dp),
    ) {
        options.forEachIndexed { index, text ->
            val chosen = index == selected
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 42.dp)
                    .then(if (chosen) Modifier.floatShadow(9.dp, drop = 1.dp, blur = 4.dp) else Modifier)
                    .background(if (chosen) Tone.Surface else Color.Transparent, Corners.Small)
                    .clip(Corners.Small)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.RadioButton,
                    ) { onSelect(index) }
                    .semantics { this.selected = chosen }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text,
                    style = BanshoType.Action,
                    color = if (chosen) Tone.Ink else Tone.Quiet,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** A small heading inside a menu or panel, set apart by weight alone. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, style = BanshoType.Note, color = Tone.Quiet, modifier = modifier)
}

/**
 * A chip that filters a list. The one in force is a tinted pill; the others
 * are plain until they are picked.
 *
 * @param nameOnlyWhenChosen a chip with an icon shows the icon alone while it
 *   waits, and opens out to show its name once it is the one in force.
 */
@Composable
fun FilterChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    nameOnlyWhenChosen: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val named = icon == null || selected || !nameOnlyWhenChosen
    // The chosen chip's blue is a step deeper than the accent, to read on its own tint.
    val ink = when {
        selected -> Tone.AccentPressed
        named -> Tone.Body
        else -> Tone.Quiet
    }
    Row(
        modifier
            .heightIn(min = 40.dp)
            .background(
                when {
                    selected -> Tone.AccentSoft
                    pressed -> Tone.Field
                    else -> Color.Transparent
                },
                Corners.Pill,
            )
            .clip(Corners.Pill)
            .clickable(interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick)
            .semantics {
                this.selected = selected
                if (!named) contentDescription = text
            }
            .animateContentSize(tween(180))
            .padding(horizontal = if (named) 16.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
        }
        if (named) {
            if (icon != null) Spacer(Modifier.width(7.dp))
            Text(
                text,
                style = BanshoType.Action,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = ink,
                maxLines = 1,
            )
        }
    }
}

/** A white bar that floats over a page: round ends, a hairline, a soft shadow. */
@Composable
fun FloatingBar(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier
            .floatShadow(28.dp)
            .background(Tone.Surface, Corners.Pill)
            .border(1.dp, Tone.Line, Corners.Pill)
            .heightIn(min = 48.dp)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}
