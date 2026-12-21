package com.antigravity.remote.ui.components

import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.MaterialTheme
import com.antigravity.remote.ui.theme.ExpressiveMotion
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.antigravity.remote.model.AntigravityModel
import com.antigravity.remote.model.OrchestratorPlannerModel
import com.antigravity.remote.model.ThinkingEffortLevel
import com.antigravity.remote.ui.theme.AntigravityColors
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import com.antigravity.remote.ui.theme.OfficialModelLogo

/**
 * 官方模型、编排器双模型规划核与思考强度选择弹窗（完全对齐 iOS ModelAndEffortSheet）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelAndEffortSheet(
    selectedModel: AntigravityModel,
    selectedEffort: ThinkingEffortLevel,
    selectedOrchestratorPlanner: OrchestratorPlannerModel,
    availablePlanners: List<OrchestratorPlannerModel>,
    onSelectModel: (AntigravityModel) -> Unit,
    onSelectEffort: (ThinkingEffortLevel) -> Unit,
    onSelectOrchestratorPlanner: (OrchestratorPlannerModel) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val haptic = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var expandedFamilies by remember {
        mutableStateOf(
            when (selectedModel.family) {
                AntigravityModel.ModelFamily.GEMINI -> setOf(AntigravityModel.ModelFamily.GEMINI)
                AntigravityModel.ModelFamily.CLAUDE -> setOf(AntigravityModel.ModelFamily.CLAUDE)
            }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = tokens.primaryText
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()

                .padding(bottom = 24.dp)
        ) {
            // 顶部标题栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(modifier = Modifier.width(56.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        text = "模型与思考强度",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.primaryText
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text(
                        text = "完成",
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.accentText
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 顶部控制卡：双模型展示规划核+滑档；可调单模型展示滑档；固定模型展示提示
                val controlShape = MaterialTheme.shapes.extraLarge
                if (selectedModel == AntigravityModel.ORCHESTRATOR) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(controlShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)

                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Hub,
                                contentDescription = null,
                                tint = AntigravityColors.BrandBlue,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "编排器规划模型",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.primaryText,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            Text(
                                text = selectedOrchestratorPlanner.title,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AntigravityColors.BrandBlue
                            )
                        }

                        OrchestratorPlannerButtonGroup(
                            selectedPlanner = selectedOrchestratorPlanner,
                            availablePlanners = availablePlanners,
                            onSelectPlanner = { newPlanner ->
                                onSelectOrchestratorPlanner(newPlanner)
                                onSelectEffort(newPlanner.clampedEffort(selectedEffort))
                            }
                        )

                        HorizontalDivider(color = tokens.cardBorder)

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "思考强度",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.primaryText
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            Text(
                                text = selectedOrchestratorPlanner.clampedEffort(selectedEffort).fullTitle,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AntigravityColors.BrandBlue
                            )
                        }

                        EffortMaterialSlider(
                            selectedEffort = selectedOrchestratorPlanner.clampedEffort(selectedEffort),
                            supportedEfforts = selectedOrchestratorPlanner.supportedEfforts,
                            onSelectEffort = onSelectEffort
                        )
                    }
                } else if (selectedModel.supportsAdjustableEffort) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(controlShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)

                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "思考强度",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.primaryText
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            Text(
                                text = selectedModel.clampedEffort(selectedEffort).fullTitle,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AntigravityColors.BrandBlue
                            )
                        }

                        EffortMaterialSlider(
                            selectedEffort = selectedModel.clampedEffort(selectedEffort),
                            supportedEfforts = selectedModel.supportedEfforts(),
                            onSelectEffort = onSelectEffort
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)

                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OfficialModelLogo(model = selectedModel, size = 16.dp)
                        Text(
                            text = "${selectedModel.title} 采用固定均衡推理强度",
                            fontSize = 13.sp,
                            color = tokens.secondaryText
                        )
                    }
                }

                // 精简双品牌选择器：Gemini、Claude（与桌面端实时在架模型对齐）
                val listShape = RoundedCornerShape(18.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(listShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)

                ) {
                    ExpandableFamilySection(
                        family = AntigravityModel.ModelFamily.GEMINI,
                        logoModel = AntigravityModel.GEMINI_4_NEON,
                        models = AntigravityModel.geminiModels,
                        isExpanded = expandedFamilies.contains(AntigravityModel.ModelFamily.GEMINI),
                        selectedModel = selectedModel,
                        selectedEffort = selectedEffort,
                        selectedOrchestratorPlanner = selectedOrchestratorPlanner,
                        onToggleExpand = {
                            expandedFamilies = if (expandedFamilies.contains(AntigravityModel.ModelFamily.GEMINI)) {
                                expandedFamilies - AntigravityModel.ModelFamily.GEMINI
                            } else {
                                expandedFamilies + AntigravityModel.ModelFamily.GEMINI
                            }
                        },
                        onSelectModel = { model ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectModel(model)
                            onSelectEffort(model.clampedEffort(selectedEffort, selectedOrchestratorPlanner))
                        }
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(start = 52.dp),
                        color = tokens.cardBorder
                    )

                    ExpandableFamilySection(
                        family = AntigravityModel.ModelFamily.CLAUDE,
                        logoModel = AntigravityModel.CLAUDE_OPUS_55,
                        models = AntigravityModel.claudeModels,
                        isExpanded = expandedFamilies.contains(AntigravityModel.ModelFamily.CLAUDE),
                        selectedModel = selectedModel,
                        selectedEffort = selectedEffort,
                        selectedOrchestratorPlanner = selectedOrchestratorPlanner,
                        onToggleExpand = {
                            expandedFamilies = if (expandedFamilies.contains(AntigravityModel.ModelFamily.CLAUDE)) {
                                expandedFamilies - AntigravityModel.ModelFamily.CLAUDE
                            } else {
                                expandedFamilies + AntigravityModel.ModelFamily.CLAUDE
                            }
                        },
                        onSelectModel = { model ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectModel(model)
                            onSelectEffort(model.clampedEffort(selectedEffort, selectedOrchestratorPlanner))
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpandableFamilySection(
    family: AntigravityModel.ModelFamily,
    logoModel: AntigravityModel,
    models: List<AntigravityModel>,
    isExpanded: Boolean,
    selectedModel: AntigravityModel,
    selectedEffort: ThinkingEffortLevel,
    selectedOrchestratorPlanner: OrchestratorPlannerModel,
    onToggleExpand: () -> Unit,
    onSelectModel: (AntigravityModel) -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val isFamilySelected = selectedModel.family == family
    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 90f else 0f,
        animationSpec = ExpressiveMotion.fastSpatial(),
        label = "chevron_rot"
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp).clickable(onClick = onToggleExpand)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.width(26.dp), contentAlignment = Alignment.Center) {
                OfficialModelLogo(model = logoModel, size = 22.dp)
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = family.displayName,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = tokens.primaryText
            )
            Spacer(modifier = Modifier.weight(1f))
            if (isFamilySelected && !isExpanded) {
                val badgeText = if (selectedModel == AntigravityModel.ORCHESTRATOR) {
                    "编排器 · ${selectedOrchestratorPlanner.shortTitle} · ${selectedOrchestratorPlanner.clampedEffort(selectedEffort).shortTitle}"
                } else {
                    selectedModel.shortTitle
                }
                Text(
                    text = badgeText,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = tokens.secondaryText,
                    modifier = Modifier.padding(end = 6.dp),
                    maxLines = 1
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = tokens.tertiaryText,
                modifier = Modifier
                    .size(18.dp)
                    .rotate(chevronRotation)
            )
        }

        AnimatedVisibility(visible = isExpanded) {
            Column(modifier = Modifier.fillMaxWidth()) {
                models.forEach { model ->
                    val isSelected = model == selectedModel
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 52.dp),
                        color = tokens.cardBorder.copy(alpha = 0.7f)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp).selectable(selected = isSelected, role = Role.RadioButton) { onSelectModel(model) }
                            .padding(start = 52.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = model.title,
                            fontSize = 15.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = tokens.primaryText
                        )
                        if (model == AntigravityModel.ORCHESTRATOR) {
                            Text(
                                text = "${selectedOrchestratorPlanner.shortTitle} · ${selectedOrchestratorPlanner.clampedEffort(selectedEffort).shortTitle}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AntigravityColors.BrandBlue,
                                modifier = Modifier
                                    .padding(start = 8.dp)
                                    .clip(CircleShape)
                                    .background(AntigravityColors.BrandBlue.copy(alpha = 0.12f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "已选中",
                                tint = AntigravityColors.BrandBlue,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
