package com.antigravity.remote.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.Hexagon
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.antigravity.remote.model.OrchestratorPlannerModel
import com.antigravity.remote.ui.theme.AntigravityColors
import com.antigravity.remote.ui.theme.LocalSurfaceTokens

/**
 * 蜂群编排器（Orchestrator）规划核 Material 3 分段胶囊按钮组（对应 iOS OrchestratorPlannerGlassButtonGroup）
 */
@Composable
fun OrchestratorPlannerButtonGroup(
    selectedPlanner: OrchestratorPlannerModel,
    availablePlanners: List<OrchestratorPlannerModel> = OrchestratorPlannerModel.entries,
    onSelectPlanner: (OrchestratorPlannerModel) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalSurfaceTokens.current
    val haptic = LocalHapticFeedback.current
    val planners = if (availablePlanners.isEmpty()) OrchestratorPlannerModel.entries else availablePlanners
    val selectedIndex = planners.indexOf(selectedPlanner).coerceAtLeast(0)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(CircleShape)
                .background(tokens.subtleFill)
                .border(0.7.dp, tokens.cardBorder, CircleShape)
                .padding(4.dp)
        ) {
            val slotWidth = maxWidth / planners.size
            val offsetX by animateDpAsState(
                targetValue = slotWidth * selectedIndex,
                animationSpec = spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMediumLow),
                label = "planner_pill_offset"
            )

            Box(
                modifier = Modifier
                    .offset(x = offsetX)
                    .width(slotWidth)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(tokens.primaryActionBg)
            )

            Row(modifier = Modifier.fillMaxSize()) {
                planners.forEach { planner ->
                    val isSelected = planner == selectedPlanner
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) tokens.primaryActionContent else tokens.primaryText,
                        label = "planner_text"
                    )
                    val iconColor by animateColorAsState(
                        targetValue = if (isSelected) tokens.primaryActionContent else tokens.accentColor,
                        label = "planner_icon"
                    )

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                if (!isSelected) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectPlanner(planner)
                                }
                            },
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = plannerIcon(planner),
                            contentDescription = null,
                            tint = iconColor,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = planner.shortTitle,
                            fontSize = 13.5.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = textColor,
                            modifier = Modifier.padding(start = 5.dp),
                            maxLines = 1
                        )
                    }
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Hub,
                contentDescription = null,
                tint = tokens.accentColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = "${selectedPlanner.subtitle} · 日常步骤协同 1H 执行",
                fontSize = 12.sp,
                color = tokens.secondaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun plannerIcon(planner: OrchestratorPlannerModel): ImageVector = when (planner) {
    OrchestratorPlannerModel.NEON -> Icons.Rounded.AutoAwesome
    OrchestratorPlannerModel.CARBON -> Icons.Rounded.Diamond
    OrchestratorPlannerModel.ARGON -> Icons.Rounded.Hexagon
}
