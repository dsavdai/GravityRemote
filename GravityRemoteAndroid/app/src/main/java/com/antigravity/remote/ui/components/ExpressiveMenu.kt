package com.antigravity.remote.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.window.PopupProperties

internal val MenuShape = RoundedCornerShape(20.dp)
internal val MenuTonalElevation = 3.dp
internal val MenuShadowElevation = 6.dp

@Composable
internal fun menuBorder() =
    BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

@Composable
internal fun ExpressiveMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 4.dp),
    properties: PopupProperties = PopupProperties(focusable = true),
    content: @Composable ColumnScope.() -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier.widthIn(min = 176.dp, max = 280.dp),
        offset = offset,
        properties = properties,
        shape = MenuShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = MenuTonalElevation,
        shadowElevation = MenuShadowElevation,
        border = menuBorder(),
        content = content
    )
}

// Observe down without consuming it, so combinedClickable, swipe actions and scrolling still work.
internal class MenuPressAnchor {
    var position by mutableStateOf<IntOffset?>(null)
        private set

    val observer = Modifier.pointerInput(this) {
        awaitEachGesture {
            position = awaitFirstDown(requireUnconsumed = false).position.round()
        }
    }
}

@Composable
internal fun BoxScope.PressMenu(
    anchor: MenuPressAnchor,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    // A point anchor lets Material choose either side of the finger near a window edge.
    val point = anchor.position
    val placement = if (point == null) Modifier.align(Alignment.Center)
        else Modifier.align(AbsoluteAlignment.TopLeft).absoluteOffset { point }
    Box(placement) {
        ExpressiveMenu(expanded, onDismissRequest, content = content)
    }
}

@Composable
internal fun ExpressiveMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    selected: Boolean = false,
    destructive: Boolean = false,
    enabled: Boolean = true
) {
    val colors = MaterialTheme.colorScheme
    val foreground = when {
        destructive -> colors.error
        selected -> colors.onSecondaryContainer
        else -> colors.onSurface
    }
    val iconColor = if (selected || destructive) foreground else colors.onSurfaceVariant
    DropdownMenuItem(
        text = {
            if (selected) {
                ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), text)
            } else text()
        },
        onClick = onClick,
        enabled = enabled,
        leadingIcon = leadingIcon?.let { icon -> { Box(Modifier.size(20.dp)) { icon() } } },
        trailingIcon = if (selected) {
            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(20.dp)) }
        } else trailingIcon,
        modifier = modifier.padding(horizontal = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) colors.secondaryContainer else Color.Transparent)
            .then(if (selected) Modifier.semantics { this.selected = true } else Modifier)
            .heightIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
        colors = MenuDefaults.itemColors(
            textColor = foreground,
            leadingIconColor = iconColor,
            trailingIconColor = iconColor
        )
    )
}

@Composable
internal fun ExpressiveMenuDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        thickness = 0.75.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    )
}
