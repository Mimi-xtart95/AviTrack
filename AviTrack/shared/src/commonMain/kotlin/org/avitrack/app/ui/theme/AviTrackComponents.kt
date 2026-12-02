package org.avitrack.app.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val ControlShape = RoundedCornerShape(12.dp)
private val CardShape = RoundedCornerShape(16.dp)
private val BORDER_WIDTH = 1.dp
private val BUTTON_SHADOW = 2.dp
private val CARD_SHADOW = 2.dp
private val HOVERED_CARD_SHADOW = 5.dp
private val CARD_PADDING = 16.dp
private val BADGE_HORIZONTAL_PADDING = 10.dp
private val BADGE_VERTICAL_PADDING = 4.dp
private val BADGE_DOT_SIZE = 8.dp
private val BADGE_ITEM_SPACING = 6.dp
private val BUTTON_ICON_SIZE = 18.dp
private val BUTTON_ITEM_SPACING = 8.dp
private val DANGER_HOVER = Color(0xFFB91C1C)
private const val SECONDARY_BORDER_ALPHA = 0.3f
private const val BADGE_BACKGROUND_ALPHA = 0.2f
private const val BADGE_BORDER_ALPHA = 0.4f

@Composable
fun AviTrackPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val colors = LocalAviTrackColors.current
    AviTrackButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        icon = icon,
        backgroundColor = colors.yolkPrimary,
        hoveredColor = colors.yolkHover,
        textColor = colors.mahoganyPrimary,
        fontWeight = FontWeight.Bold,
        hasShadow = true,
    )
}

@Composable
fun AviTrackSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val colors = LocalAviTrackColors.current
    AviTrackButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        icon = icon,
        backgroundColor = colors.cinnamonBorder,
        hoveredColor = colors.mahoganyPrimary,
        textColor = colors.eggshellCanvas,
        fontWeight = FontWeight.Medium,
        border = BorderStroke(BORDER_WIDTH, colors.ochreAccent.copy(alpha = SECONDARY_BORDER_ALPHA)),
    )
}

@Composable
fun AviTrackDangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    AviTrackButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        icon = icon,
        backgroundColor = LocalAviTrackColors.current.combCrimson,
        hoveredColor = DANGER_HOVER,
        textColor = Color.White,
        fontWeight = FontWeight.Bold,
        hasShadow = true,
    )
}

@Composable
fun AviTrackCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val shadowElevation by animateDpAsState(
        targetValue = if (hovered) HOVERED_CARD_SHADOW else CARD_SHADOW,
        label = "AviTrack card shadow",
    )
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .shadow(shadowElevation, CardShape, clip = false)
            .hoverable(interactionSource),
        shape = CardShape,
        color = scheme.surface,
        contentColor = scheme.onSurface,
        border = BorderStroke(BORDER_WIDTH, scheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(CARD_PADDING), content = content)
    }
}

@Composable
fun AviTrackStatusBadge(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = color.copy(alpha = BADGE_BACKGROUND_ALPHA),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(BORDER_WIDTH, color.copy(alpha = BADGE_BORDER_ALPHA)),
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = BADGE_HORIZONTAL_PADDING,
                vertical = BADGE_VERTICAL_PADDING,
            ),
            horizontalArrangement = Arrangement.spacedBy(BADGE_ITEM_SPACING),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(BADGE_DOT_SIZE).background(color, CircleShape))
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
fun AviTrackTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isError: Boolean = false,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    val colors = LocalAviTrackColors.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = { Text(label) },
        enabled = enabled,
        isError = isError,
        singleLine = singleLine,
        keyboardOptions = keyboardOptions,
        shape = ControlShape,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = colors.yolkPrimary,
            unfocusedBorderColor = colors.cinnamonBorder,
            focusedLabelColor = MaterialTheme.colorScheme.onSurface,
            cursorColor = colors.yolkPrimary,
        ),
    )
}

@Composable
private fun AviTrackButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    icon: ImageVector?,
    backgroundColor: Color,
    hoveredColor: Color,
    textColor: Color,
    fontWeight: FontWeight,
    border: BorderStroke? = null,
    hasShadow: Boolean = false,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val containerColor by animateColorAsState(
        targetValue = if (enabled && hovered) hoveredColor else backgroundColor,
        label = "AviTrack button color",
    )
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = ControlShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = textColor,
        ),
        elevation = if (hasShadow) {
            ButtonDefaults.buttonElevation(
                defaultElevation = BUTTON_SHADOW,
                pressedElevation = BUTTON_SHADOW,
                focusedElevation = BUTTON_SHADOW,
                hoveredElevation = BUTTON_SHADOW,
            )
        } else {
            null
        },
        border = border,
        interactionSource = interactionSource,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(BUTTON_ICON_SIZE),
            )
        }
        Text(
            text = text,
            modifier = if (icon != null) Modifier.padding(start = BUTTON_ITEM_SPACING) else Modifier,
            fontWeight = fontWeight,
        )
    }
}
