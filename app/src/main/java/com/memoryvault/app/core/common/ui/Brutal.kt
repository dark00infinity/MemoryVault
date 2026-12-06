package com.memoryvault.app.core.common.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/**
 * The look of the app: flat, loud colour, thick outlines and a hard offset shadow (neo-brutalism), laid out in tiles of
 * different sizes (a bento grid). Everything that draws a box uses [BrutalSurface], so the look changes in one place.
 */
object Bento {
    val Yellow = Color(0xFFFFD23F)
    val Coral = Color(0xFFFF7A6B)
    val Mint = Color(0xFF7FE0A6)
    val Sky = Color(0xFF7CC4FF)
    val Beige = Color(0xFFF3E1BC)

    /** The text colour on any of the loud colours above, in light and dark. */
    val Ink = Color(0xFF111111)
}

val BrutalShape = RoundedCornerShape(16.dp)

/**
 * A box with a thick outline and a hard shadow that sits to its lower right. Pressing it slides it onto its shadow, like a
 * real button. [color] is its fill; text on a loud colour should use [Bento.Ink], which is the default over those fills.
 */
@Composable
fun BrutalSurface(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surface,
    shape: Shape = BrutalShape,
    contentColor: Color = if (color.isLoud()) Bento.Ink else MaterialTheme.colorScheme.onSurface,
    shadow: Dp = 4.dp,
    border: Dp = 2.dp,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val ink = MaterialTheme.colorScheme.outline
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val shift by animateDpAsState(if (pressed && onClick != null) shadow else 0.dp, label = "press")
    // The minimum size passes on to the box with the outline, so a surface that is told to fill a width really is that wide.
    Box(modifier.padding(end = shadow, bottom = shadow).alpha(if (enabled) 1f else 0.5f), propagateMinConstraints = true) {
        Box(Modifier.matchParentSize().offset(shadow, shadow).background(ink, shape))
        Box(
            Modifier
                .offset(shift, shift)
                .border(BorderStroke(border, ink), shape)
                .background(color, shape)
                .clip(shape)
                .then(
                    if (onClick != null) {
                        Modifier.clickable(interactionSource = source, indication = LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick)
                    } else {
                        Modifier
                    },
                ),
        ) {
            CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
        }
    }
}

/** Whether [this] is one of the loud tile colours, which always carry dark text. */
private fun Color.isLoud(): Boolean = this == Bento.Yellow || this == Bento.Coral || this == Bento.Mint || this == Bento.Sky || this == Bento.Beige

/** A pressable [BrutalSurface] with a label (and usually an icon) in it. */
@Composable
fun BrutalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Bento.Yellow,
    enabled: Boolean = true,
    padding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
    content: @Composable RowScope.() -> Unit,
) {
    BrutalSurface(modifier = modifier, color = color, shape = RoundedCornerShape(14.dp), enabled = enabled, onClick = onClick) {
        Row(
            modifier = Modifier.padding(padding),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** A small label in capitals, like a sticker on a box. */
@Composable
fun Sticker(text: String, modifier: Modifier = Modifier, color: Color = Bento.Yellow) {
    val ink = MaterialTheme.colorScheme.outline
    Text(
        text = text.uppercase(Locale.getDefault()),
        modifier = modifier
            .border(1.5.dp, ink, RoundedCornerShape(8.dp))
            .background(color, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        color = if (color.isLoud()) Bento.Ink else MaterialTheme.colorScheme.onSurface,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        letterSpacing = 0.5.sp,
        maxLines = 1,
    )
}

/** Outlined text fields in the same thick line as the boxes. */
@Composable
fun brutalFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = MaterialTheme.colorScheme.outline,
    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
    focusedContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
    cursorColor = MaterialTheme.colorScheme.outline,
)

/** The loud colour that stands for a kind of saved item, so a list reads at a glance. */
fun accentFor(type: com.memoryvault.app.core.domain.model.MemoryType, isNote: Boolean): Color = when {
    isNote -> Bento.Beige
    type == com.memoryvault.app.core.domain.model.MemoryType.IMAGE -> Bento.Yellow
    type == com.memoryvault.app.core.domain.model.MemoryType.PDF -> Bento.Coral
    type == com.memoryvault.app.core.domain.model.MemoryType.TEXT -> Bento.Mint
    else -> Bento.Sky
}

