package com.antigravity.remote.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Functions
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.CircularProgressIndicator
import com.antigravity.remote.ui.components.ExpressiveMenu
import com.antigravity.remote.ui.components.ExpressiveMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.antigravity.remote.model.ConnectionHealth
import com.antigravity.remote.model.PendingComposerAttachment
import com.antigravity.remote.model.RemoteConversation
import com.antigravity.remote.model.StudioColorPalette
import com.antigravity.remote.model.StudioETAFormatter
import com.antigravity.remote.model.StudioHeatCell
import com.antigravity.remote.model.StudioModelUsageItem
import com.antigravity.remote.model.StudioOverview
import com.antigravity.remote.model.StudioQuotaGroup
import com.antigravity.remote.model.StudioTab
import com.antigravity.remote.model.StudioTimeRange
import com.antigravity.remote.model.TokenNumberFormatter
import com.antigravity.remote.state.AppState
import com.antigravity.remote.ui.components.LivePulseDot
import com.antigravity.remote.ui.components.MorphingComposerBar
import com.antigravity.remote.ui.components.WorkspaceHeaderBar
import com.antigravity.remote.ui.components.dismissKeyboardOnScrollOrBlankTap
import com.antigravity.remote.ui.theme.AmbientCanvasBackground
import com.antigravity.remote.ui.theme.AntigravityColors
import com.antigravity.remote.ui.theme.ExpressiveMotion
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import com.antigravity.remote.ui.theme.SemanticAmber
import com.antigravity.remote.ui.theme.SemanticBlue
import com.antigravity.remote.ui.theme.SemanticGreen
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 首页工作台：Antigravity Studio 实时数据看台 + 底部极简快捷对话输入岛
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceScreen(
    appState: AppState,
    bottomNavClearance: Dp = 88.dp,
    onOpenRunningConversations: () -> Unit,
    onNavigateToConversation: (RemoteConversation) -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val navBarInsets = WindowInsets.navigationBars
    // 数学保证：底部偏移始终等于 max(imeBottom, navBarBottom + reservedBottomBarDp)
    // 1. 静止/收起过渡期间绝不跌破胶囊上方 18dp 黄金净空；2. 软键盘抬起首帧起无缝托举输入框，永不遮挡且零重组风暴
    val reservedBottomBarDp = maxOf(bottomNavClearance - 2.dp, 86.dp)
    val composerBottomInsets = remember(imeInsets, navBarInsets, reservedBottomBarDp) {
        imeInsets.union(navBarInsets.add(WindowInsets(bottom = reservedBottomBarDp)))
    }
    var composerHeightDp by remember { mutableStateOf(124.dp) }
    val headerScrimTarget by remember {
        derivedStateOf {
            ((scrollState.value - 10f) / 72f).coerceIn(0f, 1f)
        }
    }
    val headerScrimAlpha by animateFloatAsState(
        targetValue = headerScrimTarget,
        animationSpec = ExpressiveMotion.effects(),
        label = "workspace_header_scrim"
    )

    var showConnectionSwitcher by remember { mutableStateOf(false) }
    var editingHostFromSwitcher by remember { mutableStateOf<com.antigravity.remote.model.HostProfile?>(null) }
    var showAddHostFromSwitcher by remember { mutableStateOf(false) }
    var showQuickProjectPicker by remember { mutableStateOf(false) }
    var selectedHeatCell by remember { mutableStateOf<StudioHeatCell?>(null) }
    var modelsExpanded by remember { mutableStateOf(false) }
    var isPullRefreshing by remember { mutableStateOf(false) }

    // 首页底部快捷对话输入岛状态
    var quickPromptText by remember { mutableStateOf("") }
    var quickAttachments by remember { mutableStateOf<List<PendingComposerAttachment>>(emptyList()) }
    var quickModel by remember { mutableStateOf(appState.preferences.defaultModel) }
    var quickPlanner by remember { mutableStateOf(appState.preferences.defaultOrchestratorPlanner) }
    var quickEffort by remember {
        mutableStateOf(
            appState.preferences.defaultModel.clampedEffort(
                appState.preferences.defaultEffort,
                appState.preferences.defaultOrchestratorPlanner
            )
        )
    }
    var isCreatingQuickChat by remember { mutableStateOf(false) }

    val quickProjectName = remember(appState.selectedQuickProjectId, appState.projects) {
        val pid = appState.selectedQuickProjectId
        if (pid.isNullOrBlank() || pid == RemoteConversation.GLOBAL_PROJECT_ID) "全局工作区"
        else appState.projectDisplayName(pid)
    }

    fun launchQuickConversation() {
        val prompt = quickPromptText.trim()
        val files = quickAttachments
        if ((prompt.isEmpty() && files.isEmpty()) || isCreatingQuickChat) return
        val targetProjectId = appState.selectedQuickProjectId
        quickPromptText = ""
        quickAttachments = emptyList()
        isCreatingQuickChat = true
        scope.launch {
            val created = appState.createConversation(
                title = null,
                projectId = targetProjectId,
                model = quickModel,
                effort = quickModel.clampedEffort(quickEffort, quickPlanner),
                orchestratorPlanner = quickPlanner,
                initialPrompt = prompt,
                initialAttachments = files
            )
            isCreatingQuickChat = false
            if (created != null) {
                onNavigateToConversation(created)
            } else {
                // 失败时恢复草稿和附件防止内容丢失
                if (quickPromptText.isEmpty()) quickPromptText = prompt
                if (quickAttachments.isEmpty()) quickAttachments = files
            }
        }
    }

    // 切换标签、时间范围或项目筛选时清空热力图已选格子
    LaunchedEffect(appState.studioTab, appState.studioRange, appState.studioWorkspace, appState.studioIncludeArchived) {
        selectedHeatCell = null
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AmbientCanvasBackground()

        Box(modifier = Modifier.fillMaxSize()) {
            PullToRefreshBox(
                isRefreshing = isPullRefreshing,
                onRefresh = {
                    scope.launch {
                        isPullRefreshing = true
                        appState.connectActiveHost()
                        isPullRefreshing = false
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
            ) {
                // 向下滚动时仅对滚入顶栏区的内容做柔和顶部渐隐，在最顶部时保持完全通透不变
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (headerScrimAlpha > 0.005f) {
                                Modifier
                                    .graphicsLayer {
                                        compositingStrategy = CompositingStrategy.Offscreen
                                    }
                                    .drawWithContent {
                                        drawContent()
                                        if (size.height > 0f) {
                                            val topFrac = (28.dp.toPx() / size.height).coerceIn(0f, 0.25f)
                                            val fadeEndFrac = (78.dp.toPx() / size.height).coerceIn(topFrac + 0.01f, 0.35f)
                                            drawRect(
                                                brush = Brush.verticalGradient(
                                                    0.0f to Color.Black.copy(alpha = 1f - 0.92f * headerScrimAlpha),
                                                    topFrac to Color.Black.copy(alpha = 1f - 0.85f * headerScrimAlpha),
                                                    fadeEndFrac to Color.Black,
                                                    1.0f to Color.Black
                                                ),
                                                blendMode = BlendMode.DstIn
                                            )
                                        }
                                    }
                            } else {
                                Modifier
                            }
                        )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .dismissKeyboardOnScrollOrBlankTap()
                            .verticalScroll(scrollState)
                            .windowInsetsPadding(composerBottomInsets)
                            .padding(horizontal = 16.dp)
                            .padding(top = 76.dp, bottom = composerHeightDp + 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // 1. 主机连接与桌面程序在线态主卡 + 进行中对话入口
                        HostStatusCard(
                            appState = appState,
                            onTapConnection = { showConnectionSwitcher = true },
                            onTapRunning = onOpenRunningConversations
                        )

                        // 2. Studio 三标签导航栏 + 筛选器
                        StudioControlBar(appState = appState)

                        // 3. 看台内容区
                        when (appState.studioTab) {
                            StudioTab.OVERVIEW -> StudioOverviewSection(
                                appState = appState,
                                selectedHeatCell = selectedHeatCell,
                                onSelectHeatCell = { selectedHeatCell = it }
                            )

                            StudioTab.MODELS -> StudioModelsSection(
                                appState = appState,
                                modelsExpanded = modelsExpanded,
                                onToggleExpanded = { modelsExpanded = !modelsExpanded }
                            )

                            StudioTab.QUOTAS -> StudioQuotasSection(appState = appState)
                        }
                    }
                }
            }

            // 顶部滚动渐变雾面遮罩（最顶部时隐去，向下滑动后自动保护 Antigravity 品牌标识不被内容透出遮挡）
            if (headerScrimAlpha > 0.005f) {
                val topMaskColor = tokens.canvasBackground
                val topGlowTint = MaterialTheme.colorScheme.surface
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                0.00f to topMaskColor.copy(alpha = 0.94f * headerScrimAlpha),
                                0.52f to topGlowTint.copy(alpha = 0.84f * headerScrimAlpha),
                                0.78f to topGlowTint.copy(alpha = 0.42f * headerScrimAlpha),
                                1.00f to Color.Transparent
                            )
                        )
                        .statusBarsPadding()
                        .height(84.dp)
                )
            }

            // 顶部悬浮品牌与状态栏
            WorkspaceHeaderBar(
                health = appState.activeConnectionHealth,
                hostLabel = appState.activeHostDisplayName,
                isLoading = appState.isLoadingStudio || appState.directHealth is ConnectionHealth.Connecting,
                onTapConnection = { showConnectionSwitcher = true },
                onTapReconnect = { scope.launch { appState.connectActiveHost() } },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
            )

            // 底部常驻极简快捷对话输入岛：通过纯 Layout Phase 连续 Insets 恒等式常驻锚定，零拆装、零贴死、键盘弹出无缝顶起
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(composerBottomInsets)
            ) {
                MorphingComposerBar(
                    text = quickPromptText,
                    onTextChange = { quickPromptText = it },
                    selectedModel = quickModel,
                    onSelectModel = { m ->
                        quickModel = m
                        quickEffort = m.clampedEffort(quickEffort, quickPlanner)
                    },
                    selectedEffort = quickEffort,
                    onSelectEffort = { quickEffort = it },
                    selectedOrchestratorPlanner = quickPlanner,
                    onSelectOrchestratorPlanner = { p ->
                        quickPlanner = p
                        quickEffort = p.clampedEffort(quickEffort)
                    },
                    placeholder = "输入信息",
                    isStreaming = isCreatingQuickChat,
                    showContextButton = false,
                    availablePlanners = appState.availableOrchestratorPlanners,
                    attachments = quickAttachments,
                    onAttachmentsChange = { quickAttachments = it },
                    selectedProjectName = quickProjectName,
                    onTapProjectSelector = { showQuickProjectPicker = true },
                    onSend = { launchQuickConversation() },
                    onStop = {},
                    modifier = Modifier.onSizeChanged { size ->
                        if (size.height > 0) {
                            val measured = with(density) { size.height.toDp() }
                            if (kotlin.math.abs((measured - composerHeightDp).value) > 2f) {
                                composerHeightDp = measured
                            }
                        }
                    }
                )
            }
        }
    }

    if (showQuickProjectPicker) {
        QuickProjectPickerSheet(
            appState = appState,
            selectedProjectId = appState.selectedQuickProjectId,
            onSelectProject = { pid ->
                appState.selectedQuickProjectId = pid
                showQuickProjectPicker = false
            },
            onDismiss = { showQuickProjectPicker = false }
        )
    }

    if (showConnectionSwitcher) {
        ConnectionSwitcherSheet(
            appState = appState,
            onAddHost = {
                showConnectionSwitcher = false
                showAddHostFromSwitcher = true
            },
            onEditHost = { host ->
                showConnectionSwitcher = false
                editingHostFromSwitcher = host
            },
            onDismiss = { showConnectionSwitcher = false }
        )
    }

    if (showAddHostFromSwitcher) {
        AddHostPairingSheet(
            appState = appState,
            onDismiss = { showAddHostFromSwitcher = false }
        )
    }

    editingHostFromSwitcher?.let { host ->
        HostEditorSheet(
            appState = appState,
            existingHost = host,
            onDismiss = { editingHostFromSwitcher = null }
        )
    }
}

@Composable
private fun HostStatusCard(
    appState: AppState,
    onTapConnection: () -> Unit,
    onTapRunning: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val attentionCount = appState.attentionBadgeCount
    val waitingDecisionCount = appState.waitingDecisionCount
    val runningCount = appState.studioOverview?.runningConversations
        ?: appState.conversations.count { it.runState.isActive }
    val standbyCount = appState.standbyCount
    val agOnline = appState.isAntigravityOnline
    val iconAccentColor = when {
        appState.directHealth.isConnected && agOnline -> tokens.accentColor
        appState.directHealth.isConnected -> AntigravityColors.WarningAmber
        appState.directHealth is ConnectionHealth.Offline -> AntigravityColors.DangerRed
        else -> tokens.secondaryText
    }
    val primaryStatusTitle = if (appState.directHealth.isConnected) {
        if (agOnline) "桌面端在线" else "桌面端未运行"
    } else {
        appState.directHealth.label
    }

    val cardShape = MaterialTheme.shapes.extraLarge
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp).clickable(onClick = onTapConnection),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Computer,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.5.dp)) {
                Text(
                    text = primaryStatusTitle,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                val channelLabel = if (appState.activeEndpointKind == "外网远程") "远程加密连接" else "局域网直连"
                val subText: String
                val subColor: Color
                val offline = appState.directHealth as? ConnectionHealth.Offline
                if (appState.directHealth.isConnected) {
                    subText = if (agOnline) channelLabel else "桌面端待机中"
                    subColor = tokens.secondaryText
                } else if (offline != null) {
                    subText = "暂未连接电脑"
                    subColor = AntigravityColors.DangerRed
                } else if (appState.hosts.isEmpty()) {
                    subText = "轻点添加并配对电脑"
                    subColor = tokens.accentText
                } else {
                    subText = "正在连接电脑…"
                    subColor = tokens.secondaryText
                }

                Text(
                    text = subText,
                    fontSize = 12.sp,
                    color = subColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // 右侧主次分明的状态胶囊：柔和清透蓝待处理/未查看 > 绿底运行中 > 琥珀待命 > 0 进行中
        when {
            attentionCount > 0 -> {
                val badgeText = if (waitingDecisionCount > 0) {
                    "$attentionCount 待处理"
                } else {
                    "$attentionCount 未查看"
                }
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(tokens.infoBg)
                        .heightIn(min = 48.dp).clickable(onClick = onTapRunning)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (waitingDecisionCount > 0) {
                        LivePulseDot(color = SemanticBlue, size = 5.5.dp)
                    } else {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(SemanticBlue)
                        )
                    }
                    Text(
                        text = badgeText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.infoText
                    )
                }
            }

            runningCount > 0 -> {
                val runLabel = if (standbyCount > 0) "$runningCount 运行 · $standbyCount 待命" else "$runningCount 进行中"
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(tokens.successBg)
                        .heightIn(min = 48.dp).clickable(onClick = onTapRunning)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    LivePulseDot(color = SemanticGreen, size = 5.5.dp)
                    Text(
                        text = runLabel,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.successText
                    )
                }
            }

            standbyCount > 0 -> {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(tokens.warningBg)
                        .heightIn(min = 48.dp).clickable(onClick = onTapRunning)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(SemanticAmber)
                    )
                    Text(
                        text = "$standbyCount 待命",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.warningText
                    )
                }
            }

            else -> {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(tokens.primaryText.copy(alpha = 0.08f))
                        .heightIn(min = 48.dp).clickable(onClick = onTapRunning)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = tokens.secondaryText,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "0 进行中",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.secondaryText
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioControlBar(appState: AppState) {
    val tokens = LocalSurfaceTokens.current
    val overview = appState.studioOverview
    val tabs = StudioTab.entries
    val selectedIdx = tabs.indexOf(appState.studioTab).coerceAtLeast(0)
    var showWorkspaceMenu by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 三标签分段滑动胶囊
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(4.dp)
        ) {
            val slotW = maxWidth / tabs.size
            val offsetX by animateDpAsState(
                targetValue = slotW * selectedIdx,
                animationSpec = ExpressiveMotion.spatial(),
                label = "studio_tab_offset"
            )
            Box(
                modifier = Modifier
                    .offset(x = offsetX)
                    .width(slotW)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(tokens.accentSolidFill)
            )
            Row(modifier = Modifier.fillMaxSize().selectableGroup()) {
                tabs.forEach { tab ->
                    val isSelected = appState.studioTab == tab
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .selectable(selected = isSelected, role = Role.Tab) { appState.selectStudioTab(tab) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tab.title,
                            fontSize = 13.5.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isSelected) tokens.accentSolidContent else tokens.primaryText
                        )
                    }
                }
            }
        }

        // 在总览 / 模型页显示时间范围、工作区和归档范围筛选器
        if (appState.studioTab != StudioTab.QUOTAS) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 1.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(tokens.cardSurface)
                        .border(0.6.dp, tokens.cardBorder, CircleShape)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    StudioTimeRange.entries.forEach { range ->
                        val active = appState.studioRange == range
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (active) tokens.accentSubtleBg else Color.Transparent
                                )
                                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .selectable(selected = active, role = Role.RadioButton) { appState.updateStudioRange(range) }
                                .padding(horizontal = 8.dp), contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = range.title,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else tokens.secondaryText
                            )
                        }
                    }
                }

                val workspaces = overview?.workspaces.orEmpty()
                if (workspaces.isNotEmpty()) {
                    Box {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(tokens.cardSurface)
                                .border(0.6.dp, tokens.cardBorder, CircleShape)
                                .heightIn(min = 48.dp).clickable { showWorkspaceMenu = true }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Folder,
                                contentDescription = null,
                                tint = if (appState.studioWorkspace == "all") tokens.primaryText else tokens.accentText,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = if (appState.studioWorkspace == "all") "全部项目" else appState.studioWorkspace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (appState.studioWorkspace == "all") tokens.primaryText else tokens.accentText,
                                maxLines = 1
                            )
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = tokens.secondaryText,
                                modifier = Modifier.size(14.dp)
                            )
                        }

                        ExpressiveMenu(
                            expanded = showWorkspaceMenu,
                            onDismissRequest = { showWorkspaceMenu = false }
                        ) {
                            ExpressiveMenuItem(
                                text = { Text("全部项目") },
                                trailingIcon = {
                                    if (appState.studioWorkspace == "all") {
                                        Icon(Icons.Rounded.Check, contentDescription = null, tint = tokens.accentColor)
                                    }
                                },
                                onClick = {
                                    appState.updateStudioWorkspace("all")
                                    showWorkspaceMenu = false
                                }
                            )
                            workspaces.forEach { ws ->
                                ExpressiveMenuItem(
                                    text = {
                                        Text("${if (ws.isCurrent) "● " else ""}${ws.id} (${TokenNumberFormatter.chinese(ws.tokens)})")
                                    },
                                    trailingIcon = {
                                        if (appState.studioWorkspace == ws.id) {
                                            Icon(Icons.Rounded.Check, contentDescription = null, tint = tokens.accentColor)
                                        }
                                    },
                                    onClick = {
                                        appState.updateStudioWorkspace(ws.id)
                                        showWorkspaceMenu = false
                                    }
                                )
                            }
                        }
                    }
                }

                if ((overview?.hasArchived == true) || !appState.studioIncludeArchived) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (appState.studioIncludeArchived) tokens.cardSurface
                                else tokens.accentSubtleBg
                            )
                            .border(0.6.dp, tokens.cardBorder, CircleShape)
                            .heightIn(min = 48.dp).clickable { appState.toggleStudioIncludeArchived() }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            tint = if (appState.studioIncludeArchived) tokens.secondaryText else tokens.accentText,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (appState.studioIncludeArchived) "含归档" else "仅当前",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (appState.studioIncludeArchived) tokens.secondaryText else tokens.accentText
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioOverviewSection(
    appState: AppState,
    selectedHeatCell: StudioHeatCell?,
    onSelectHeatCell: (StudioHeatCell?) -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val overview = appState.studioOverview
    if (overview == null) {
        EmptyStudioPlaceholder(isLoading = appState.isLoadingStudio)
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (overview.quotaGroups.isNotEmpty()) {
            QuotaQuickStrip(
                groups = overview.quotaGroups,
                showPaceBadges = appState.preferences.showQuotaPaceBadges,
                onTap = { appState.selectStudioTab(StudioTab.QUOTAS) }
            )
        }

        if (overview.heatCells.isNotEmpty()) {
            ActivityHeatmapCard(
                overview = overview,
                selectedCell = selectedHeatCell,
                onSelectCell = onSelectHeatCell
            )
        }

        val funBook = overview.funBook
        if (!funBook.isNullOrEmpty()) {
            val shape = RoundedCornerShape(16.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(tokens.cardSurface)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.LibraryBooks,
                    contentDescription = null,
                    tint = AntigravityColors.BrandCyan,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = funBook,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = tokens.primaryText
                )
            }
        }

        StudioKpiGrid(overview = overview)
    }
}

@Composable
private fun QuotaQuickStrip(
    groups: List<StudioQuotaGroup>,
    showPaceBadges: Boolean = true,
    onTap: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val shape = MaterialTheme.shapes.extraLarge

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.cardSurface)
            .clickable(onClick = onTap)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Speed,
                contentDescription = null,
                tint = tokens.primaryText,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "模型配额池",
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = tokens.primaryText,
                modifier = Modifier.padding(start = 6.dp)
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "查看详情",
                fontSize = 12.sp,
                color = tokens.accentText
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = tokens.accentText,
                modifier = Modifier.size(15.dp)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            groups.take(2).forEach { grp ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(tokens.subtleFill)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = grp.name,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.primaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (showPaceBadges) {
                            PaceBadge(status = grp.paceStatus, label = grp.paceLabel)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        grp.fiveHour?.remaining?.let { rem5h ->
                            MiniQuotaBar("5h", rem5h, Modifier.weight(1f))
                        }
                        grp.weekly?.remaining?.let { remWk ->
                            MiniQuotaBar("周", remWk, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniQuotaBar(label: String, remaining: Double, modifier: Modifier = Modifier) {
    val tokens = LocalSurfaceTokens.current
    val clamped = remaining.coerceIn(0.0, 1.0)
    val pct = (clamped * 100.0).roundToInt()
    val tint = quotaColor(clamped)

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(label, fontSize = 10.sp, color = tokens.secondaryText)
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "$pct%",
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = tint
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(CircleShape)
                .background(tokens.subtleFill)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(max(0.04f, clamped.toFloat()))
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(tint)
            )
        }
    }
}

@Composable
private fun ActivityHeatmapCard(
    overview: StudioOverview,
    selectedCell: StudioHeatCell?,
    onSelectCell: (StudioHeatCell?) -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val haptic = LocalHapticFeedback.current
    val columns = remember(overview.heatCells) { overview.heatCells.chunked(7) }
    val listState = rememberLazyListState()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val heatScale = with(MaterialTheme.colorScheme) {
        List(6) { level -> androidx.compose.ui.graphics.lerp(surfaceContainerHighest, primary, level / 5f) }
    }

    LaunchedEffect(columns.size, expanded) {
        if (expanded && columns.isNotEmpty()) {
            listState.scrollToItem(columns.lastIndex)
        }
    }

    val shape = MaterialTheme.shapes.extraLarge
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.cardSurface)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.GridOn,
                contentDescription = null,
                tint = tokens.primaryText,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "近 26 周活动热力图",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = tokens.primaryText,
                modifier = Modifier.padding(start = 6.dp)
            )
            Spacer(modifier = Modifier.weight(1f))
            if (selectedCell != null) {
                Text(
                    text = "${StudioETAFormatter.shortMonthDay(selectedCell.date)} · ${TokenNumberFormatter.chinese(selectedCell.tokens)}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = tokens.accentText
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text("少", fontSize = 10.sp, color = tokens.tertiaryText)
                    for (lv in 0..5) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(heatScale[lv])
                        )
                    }
                    Text("多", fontSize = 10.sp, color = tokens.tertiaryText)
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                .clickable(role = Role.Button) { expanded = !expanded }
        ) {
            Canvas(Modifier.fillMaxWidth().height(84.dp)) {
                val pitchX = size.width / columns.size.coerceAtLeast(1)
                val pitchY = size.height / 7
                columns.forEachIndexed { x, week ->
                    week.forEachIndexed { y, cell ->
                        drawRoundRect(
                            color = heatScale[cell.level.coerceIn(0, 5)],
                            topLeft = androidx.compose.ui.geometry.Offset(x * pitchX, y * pitchY),
                            size = androidx.compose.ui.geometry.Size(pitchX * 0.84f, pitchY * 0.84f),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx())
                        )
                    }
                }
            }
            Text(
                if (expanded) "收起每日用量" else "查看每日用量",
                style = MaterialTheme.typography.labelLarge,
                color = tokens.accentText,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        }
        AnimatedVisibility(visible = expanded) {
            LazyRow(
                state = listState,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                itemsIndexed(columns) { _, colCells ->
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        colCells.forEach { cell ->
                            val isChosen = selectedCell?.date == cell.date
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .selectable(selected = isChosen, role = Role.RadioButton) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSelectCell(if (isChosen) null else cell)
                                    }
                                    .semantics { contentDescription = "${cell.date}，${cell.tokens} tokens" }
                                    .padding(2.dp)
                                    .clip(MaterialTheme.shapes.medium)
                                    .background(heatScale[cell.level.coerceIn(0, 5)])
                                    .then(
                                        if (isChosen) {
                                            Modifier.border(2.dp, tokens.primaryText, MaterialTheme.shapes.medium)
                                        } else Modifier
                                    )

                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioKpiGrid(overview: StudioOverview) {
    val tokens = LocalSurfaceTokens.current
    val sessionSub = buildList {
        if (overview.subagentSessions > 0) add("+${overview.subagentSessions} 子代理")
        if (overview.archivedSessions > 0) add("当前 ${overview.activeSessions} · 归档 ${overview.archivedSessions}")
    }.joinToString(" · ").ifEmpty { "已统计主会话" }

    val tokenSub = if (overview.totalTokens > 0 && overview.subagentTokens > 0) {
        val subPct = ((overview.subagentTokens.toDouble() / overview.totalTokens.toDouble()) * 100.0).roundToInt()
        "主代理 ${100 - subPct}% · 蜂群 $subPct%"
    } else "仅本地统计"

    val favModel = overview.favoriteModel ?: "—"
    val favColor = StudioColorPalette.color(favModel)
    val shape = RoundedCornerShape(16.dp)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KpiCard(
                title = "会话数",
                icon = Icons.Rounded.ChatBubbleOutline,
                iconColor = MaterialTheme.colorScheme.primary,
                value = "%,d".format(overview.sessions),
                subtitle = sessionSub,
                modifier = Modifier.weight(1f)
            )
            KpiCard(
                title = "模型调用",
                icon = Icons.Rounded.Sync,
                iconColor = MaterialTheme.colorScheme.tertiary,
                value = "%,d".format(overview.calls),
                subtitle = String.format(Locale.US, "均 %.1f 次 / 会话", overview.avgTurnsPerConversation),
                modifier = Modifier.weight(1f)
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KpiCard(
                title = "Token 总量",
                icon = Icons.Rounded.Functions,
                iconColor = MaterialTheme.colorScheme.secondary,
                value = TokenNumberFormatter.chinese(overview.totalTokens),
                subtitle = tokenSub,
                modifier = Modifier.weight(1f)
            )
            KpiCard(
                title = "活跃天数",
                icon = Icons.Rounded.CalendarMonth,
                iconColor = MaterialTheme.colorScheme.primary,
                value = "${overview.activeDays} 天",
                subtitle = "近 24 小时 ${TokenNumberFormatter.chinese(overview.last24hTokens)}",
                modifier = Modifier.weight(1f)
            )
        }

        // 第 3 行：缓存命中率 + 最常用模型（6 张 KPI 与 iOS 1:1 对齐）
        val cachePct = (overview.cacheHitRate.coerceIn(0.0, 1.0) * 100.0)
        val cacheValStr = if (overview.cacheReadTokens > 0L) String.format(Locale.US, "%.1f%%", cachePct) else "—"
        val cacheSub = if (overview.cacheReadTokens > 0L) {
            "复用 ${TokenNumberFormatter.chinese(overview.cacheReadTokens)}"
        } else "暂无缓存统计"

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KpiCard(
                title = "缓存命中率",
                icon = Icons.Rounded.Bolt,
                iconColor = MaterialTheme.colorScheme.tertiary,
                value = cacheValStr,
                subtitle = cacheSub,
                modifier = Modifier.weight(1f)
            )
            KpiCard(
                title = "最常用模型",
                icon = Icons.Rounded.Memory,
                iconColor = favColor,
                value = favModel,
                subtitle = overview.peakHour?.let { "高峰 $it" } ?: "按用量排序",
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun KpiCard(
    title: String,
    icon: ImageVector,
    iconColor: Color,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    val tokens = LocalSurfaceTokens.current
    val shape = MaterialTheme.shapes.large
    Column(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(20.dp))
            Text(text = title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium, color = tokens.secondaryText)
        }
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = tokens.primaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = tokens.secondaryText,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun StudioModelsSection(
    appState: AppState,
    modelsExpanded: Boolean,
    onToggleExpanded: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val overview = appState.studioOverview
    if (overview == null) {
        EmptyStudioPlaceholder(isLoading = appState.isLoadingStudio)
        return
    }
    val colorByModel = remember(overview.models) { StudioColorPalette.colorMap(overview.models) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (overview.modelDays.isNotEmpty()) {
            DailyModelStackedChart(
                overview = overview,
                isDays7 = appState.studioRange == StudioTimeRange.DAYS_7,
                colorByModel = colorByModel
            )
        }

        if (overview.models.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Memory, contentDescription = null, tint = tokens.secondaryText, modifier = Modifier.size(32.dp))
                Text("暂无模型用量数据", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = tokens.primaryText)
                Text("尝试切换时间范围或开启「含归档」查看历史会话。", fontSize = 12.5.sp, color = tokens.secondaryText)
            }
        } else {
            ModelBreakdownCard(
                models = overview.models,
                colorByModel = colorByModel,
                expanded = modelsExpanded,
                onToggleExpanded = onToggleExpanded
            )
        }
    }
}

@Composable
private fun DailyModelStackedChart(
    overview: StudioOverview,
    isDays7: Boolean,
    colorByModel: Map<String, Color>
) {
    val tokens = LocalSurfaceTokens.current
    val days = overview.modelDays
    val topDay = remember(days) { days.maxByOrNull { it.totalTokens } }
    val maxTokens = remember(days) { max(1, days.maxOfOrNull { it.totalTokens } ?: 1) }

    val shape = MaterialTheme.shapes.extraLarge
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.cardSurface)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.AutoGraph,
                contentDescription = null,
                tint = tokens.primaryText,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = if (isDays7) "近 7 天分模型趋势" else "近 30 天分模型趋势",
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = tokens.primaryText,
                modifier = Modifier.padding(start = 6.dp)
            )
            Spacer(modifier = Modifier.weight(1f))
            if (topDay != null && topDay.totalTokens > 0) {
                Text(
                    text = "峰值 ${topDay.label} · ${TokenNumberFormatter.chinese(topDay.totalTokens)}",
                    fontSize = 12.sp,
                    color = tokens.secondaryText
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(175.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // 左侧 Y 轴刻度
            Column(
                modifier = Modifier.fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                Text(TokenNumberFormatter.axisLabel(maxTokens), fontSize = 10.sp, color = tokens.tertiaryText)
                Text(TokenNumberFormatter.axisLabel(maxTokens / 2), fontSize = 10.sp, color = tokens.tertiaryText)
                Text("0", fontSize = 10.sp, color = tokens.tertiaryText)
            }

            // 堆叠柱状图 + 总量趋势折线
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(vertical = 4.dp)
            ) {
                val h = size.height
                val w = size.width
                val n = days.size
                if (n <= 0) return@Canvas

                // 3 条网格线
                val gridColor = tokens.primaryText.copy(alpha = 0.06f)
                listOf(0f, 0.5f, 1f).forEach { frac ->
                    val y = h * frac
                    drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1.dp.toPx())
                }

                val slotW = w / n.toFloat()
                val barW = (slotW * 0.56f).coerceIn(3.dp.toPx(), 18.dp.toPx())
                val linePoints = mutableListOf<Offset>()

                days.forEachIndexed { idx, day ->
                    val centerX = idx * slotW + slotW * 0.5f
                    val barLeft = centerX - barW * 0.5f
                    var curTop = h
                    val sortedMods = day.models.entries.filter { it.value > 0 }.sortedByDescending { it.value }
                    for ((mId, tok) in sortedMods) {
                        val segH = (tok.toFloat() / maxTokens.toFloat()) * h
                        val nextTop = max(0f, curTop - segH)
                        val barColor = colorByModel[mId] ?: StudioColorPalette.color(mId)
                        drawRect(
                            color = barColor,
                            topLeft = Offset(barLeft, nextTop),
                            size = Size(barW, curTop - nextTop)
                        )
                        curTop = nextTop
                    }
                    val totalY = (h - (day.totalTokens.toFloat() / maxTokens.toFloat()) * h).coerceIn(0f, h)
                    linePoints.add(Offset(centerX, totalY))
                }

                if (linePoints.size >= 2) {
                    val path = Path().apply {
                        moveTo(linePoints[0].x, linePoints[0].y)
                        for (i in 0 until linePoints.size - 1) {
                            val p0 = linePoints[i]
                            val p1 = linePoints[i + 1]
                            val midX = (p0.x + p1.x) * 0.5f
                            cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                        }
                    }
                    drawPath(
                        path = path,
                        color = AntigravityColors.BrandBlue.copy(alpha = 0.85f),
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }
        }

        // X 轴稀疏日期标签
        if (days.isNotEmpty()) {
            val step = max(1, days.size / 5)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 32.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                days.forEachIndexed { idx, day ->
                    if (idx == 0 || idx == days.lastIndex || (idx % step == 0 && days.lastIndex - idx >= step / 2)) {
                        Text(day.label, fontSize = 10.sp, color = tokens.tertiaryText)
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelBreakdownCard(
    models: List<StudioModelUsageItem>,
    colorByModel: Map<String, Color>,
    expanded: Boolean,
    onToggleExpanded: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val cap = 6
    val shown = if (expanded) models else models.take(cap)
    val shape = MaterialTheme.shapes.extraLarge

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.cardSurface)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Layers,
                contentDescription = null,
                tint = tokens.primaryText,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "模型用量分布",
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = tokens.primaryText,
                modifier = Modifier.padding(start = 6.dp)
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "共 ${models.size} 个模型",
                fontSize = 12.sp,
                color = tokens.secondaryText
            )
        }

        shown.forEachIndexed { idx, item ->
            val swatch = colorByModel[item.id] ?: StudioColorPalette.color(item.id, item.camp)
            val sharePct = String.format(Locale.US, "%.1f%%", item.share * 100.0)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(swatch)
                        )
                        Text(
                            text = item.id,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.primaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        item.subagentPercent?.let { subPct ->
                            Text(
                                text = "蜂群 $subPct%",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AntigravityColors.BrandCyan,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(AntigravityColors.BrandCyan.copy(alpha = 0.12f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = sharePct,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = tokens.primaryText
                    )
                }

                Row(modifier = Modifier.fillMaxWidth()) {
                    val effectiveCacheHitRate = item.cacheHitRate
                        ?: if (item.totalInputTokens > 0L) item.cacheRead.toDouble() / item.totalInputTokens.toDouble() else 0.0
                    val cacheLabel = if (item.cacheRead > 0L) {
                        " · 缓存 ${(effectiveCacheHitRate.coerceIn(0.0, 1.0) * 100.0).roundToInt()}%"
                    } else ""
                    Text(
                        text = "${TokenNumberFormatter.chinese(item.totalInputTokens)} 入 · ${TokenNumberFormatter.chinese(item.output)} 出$cacheLabel",
                        fontSize = 12.sp,
                        color = tokens.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${item.sessions} 会话",
                        fontSize = 11.sp,
                        color = tokens.tertiaryText
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(tokens.subtleFill)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(max(0.03f, item.share.toFloat().coerceIn(0f, 1f)))
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(swatch)
                    )
                }
            }

            if (idx < shown.lastIndex) {
                HorizontalDivider(color = tokens.cardBorder)
            }
        }

        if (models.size > cap) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .heightIn(min = 48.dp).clickable(onClick = onToggleExpanded)
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (expanded) "收起" else "展开其余 ${models.size - cap} 个模型",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = tokens.accentText
                )
            }
        }
    }
}

@Composable
private fun StudioQuotasSection(appState: AppState) {
    val tokens = LocalSurfaceTokens.current
    val scope = rememberCoroutineScope()
    val groups = appState.studioOverview?.quotaGroups.orEmpty()
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(groups.isNotEmpty()) {
        if (groups.isNotEmpty()) {
            while (true) {
                delay(30_000L)
                nowMs = System.currentTimeMillis()
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.PieChart,
                contentDescription = null,
                tint = tokens.primaryText,
                modifier = Modifier.size(17.dp)
            )
            Text(
                text = "模型配额池剩余",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = tokens.primaryText,
                modifier = Modifier.padding(start = 6.dp)
            )
            Spacer(modifier = Modifier.weight(1f))

            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(tokens.cardSurface)
                    .border(0.6.dp, tokens.cardBorder, CircleShape)
                    .heightIn(min = 48.dp).clickable(enabled = !appState.isRefreshingQuotas) {
                        scope.launch { appState.refreshStudioQuotasManually() }
                    }
                    .padding(horizontal = 11.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (appState.isRefreshingQuotas) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 1.8.dp,
                        color = tokens.accentText
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = tokens.primaryText,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Text(
                    text = if (appState.isRefreshingQuotas) "刷新中" else "刷新配额",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.primaryText
                )
            }
        }

        if (groups.isEmpty()) {
            val shape = MaterialTheme.shapes.extraLarge
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(tokens.cardSurface)
                    .padding(horizontal = 18.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (appState.isAntigravityOnline) Icons.Rounded.HourglassEmpty else Icons.Rounded.Computer,
                    contentDescription = null,
                    tint = tokens.secondaryText,
                    modifier = Modifier.size(30.dp)
                )
                Text(
                    text = if (appState.isAntigravityOnline) "正在同步实时模型配额池…" else "Antigravity 桌面端未在线",
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = tokens.primaryText
                )
                Text(
                    text = "在电脑上打开 Antigravity 后，此处将自动显示 Gemini 与 Claude / GPT 的 5 小时及周额度剩余比例。",
                    fontSize = 12.sp,
                    color = tokens.secondaryText,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            groups.forEach { grp ->
                QuotaPoolCard(
                    grp = grp,
                    nowMs = nowMs,
                    showPaceBadges = appState.preferences.showQuotaPaceBadges
                )
            }
        }
    }
}

@Composable
private fun QuotaPoolCard(grp: StudioQuotaGroup, nowMs: Long, showPaceBadges: Boolean = true) {
    val tokens = LocalSurfaceTokens.current
    val shape = MaterialTheme.shapes.extraLarge

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.cardSurface)
            .padding(15.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = grp.name,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = tokens.primaryText
            )
            Spacer(modifier = Modifier.weight(1f))
            if (showPaceBadges) {
                PaceBadge(status = grp.paceStatus, label = grp.paceLabel)
            }
        }

        grp.fiveHour?.let { five ->
            if (five.available && !five.disabled && five.remaining != null) {
                QuotaWindowRow("5 小时窗口 (5h)", five.remaining, five.resetAt, nowMs)
            }
        }

        grp.weekly?.let { wk ->
            if (wk.available && !wk.disabled && wk.remaining != null) {
                QuotaWindowRow("每周额度 (Weekly)", wk.remaining, wk.resetAt, nowMs)
            }
        }

        grp.paceDetail?.takeIf { it.isNotEmpty() }?.let { detail ->
            Text(detail, fontSize = 12.sp, color = tokens.secondaryText)
        }
    }
}

@Composable
private fun QuotaWindowRow(title: String, remaining: Double, resetAt: String?, nowMs: Long) {
    val tokens = LocalSurfaceTokens.current
    val clamped = remaining.coerceIn(0.0, 1.0)
    val pct = (clamped * 100.0).roundToInt()
    val eta = StudioETAFormatter.resetCountdown(resetAt, nowMs)
    val tint = quotaColor(clamped)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = tokens.secondaryText)
            Spacer(modifier = Modifier.weight(1f))
            Text("$pct% · $eta", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tint)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape)
                .background(tokens.subtleFill)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(max(0.03f, clamped.toFloat()))
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(tint)
            )
        }
    }
}

@Composable
private fun PaceBadge(status: String, label: String) {
    val tokens = LocalSurfaceTokens.current
    val color = when (status) {
        "low", "exhaust" -> AntigravityColors.DangerRed
        "tight" -> AntigravityColors.WarningAmber
        "ok" -> AntigravityColors.OnlineGreen
        else -> tokens.secondaryText
    }
    Text(
        text = label,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        color = color,
        modifier = Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.13f))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

private fun quotaColor(remaining: Double): Color = when {
    remaining <= 0.15 -> AntigravityColors.DangerRed
    remaining <= 0.35 -> AntigravityColors.WarningAmber
    else -> AntigravityColors.BrandBlue
}

@Composable
private fun EmptyStudioPlaceholder(isLoading: Boolean) {
    val tokens = LocalSurfaceTokens.current
    val shape = MaterialTheme.shapes.extraLarge
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.cardSurface)
            .padding(horizontal = 20.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (isLoading) {
            CircularProgressIndicator(color = AntigravityColors.BrandBlue, modifier = Modifier.size(28.dp))
            Text("正在加载 Studio 数据看台…", fontSize = 13.sp, color = tokens.secondaryText)
        } else {
            Icon(Icons.Rounded.AutoGraph, contentDescription = null, tint = tokens.secondaryText, modifier = Modifier.size(34.dp))
            Text("暂无看台统计数据", fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = tokens.primaryText)
            Text(
                text = "连接运行中的电脑主机后将自动同步全部会话用量与配额信息。",
                fontSize = 12.sp,
                color = tokens.secondaryText,
                textAlign = TextAlign.Center
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConnectionSwitcherSheet(
    appState: AppState,
    onAddHost: () -> Unit,
    onEditHost: (com.antigravity.remote.model.HostProfile) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tokens.canvasBackground,
        contentColor = tokens.primaryText
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()

                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onAddHost) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp), tint = tokens.accentColor)
                    Text("新建设备", fontWeight = FontWeight.SemiBold, color = tokens.accentColor)
                }
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text("连接状态", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = tokens.primaryText)
                }
                TextButton(onClick = onDismiss) {
                    Text("完成", fontWeight = FontWeight.SemiBold, color = tokens.accentColor)
                }
            }

            Text("已配对电脑", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = tokens.secondaryText)
            val cardShape = RoundedCornerShape(16.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(tokens.cardSurface)
                    .border(0.7.dp, tokens.cardBorder, cardShape)
            ) {
                if (appState.hosts.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp).clickable { onAddHost() }
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "尚未配对电脑，点此添加或扫描局域网主机",
                            fontSize = 13.5.sp,
                            color = tokens.accentText
                        )
                    }
                }
                appState.hosts.forEachIndexed { idx, host ->
                    val isSelected = appState.selectedHost?.id == host.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp).clickable {
                                appState.selectHost(host)
                                onDismiss()
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = host.name,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = tokens.primaryText
                            )
                            Text(
                                text = host.baseURLString.ifBlank { host.remoteURLString.orEmpty() },
                                fontSize = 11.5.sp,
                                color = tokens.tertiaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isSelected) {
                            Text(
                                text = appState.directHealth.label,
                                fontSize = 12.sp,
                                color = AntigravityColors.statusColor(appState.directHealth, tokens.secondaryText)
                            )
                        }
                        TextButton(onClick = { onEditHost(host) }) {
                            Text("编辑", fontSize = 12.5.sp, color = tokens.accentText)
                        }
                    }
                    if (idx < appState.hosts.lastIndex) {
                        HorizontalDivider(color = tokens.cardBorder)
                    }
                }
            }

            Text("运行状态", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = tokens.secondaryText)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(tokens.cardSurface)
                    .border(0.7.dp, tokens.cardBorder, cardShape)
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                InfoRow("连接方式", if (appState.activeEndpointKind == "外网远程") "远程加密连接" else "局域网直连")
                HorizontalDivider(color = tokens.cardBorder)
                InfoRow("桌面端状态", if (appState.isAntigravityOnline) "在线" else "待机中")
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    val tokens = LocalSurfaceTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 14.sp, color = tokens.primaryText)
        Spacer(modifier = Modifier.weight(1f))
        Text(value, fontSize = 13.5.sp, color = tokens.secondaryText)
    }
}

/**
 * 轻量目标项目选择器弹窗（复用于首页快捷输入岛与新对话页面）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuickProjectPickerSheet(
    appState: AppState,
    selectedProjectId: String?,
    onSelectProject: (String?) -> Unit,
    onCreateProject: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val cardShape = RoundedCornerShape(16.dp)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tokens.canvasBackground,
        contentColor = tokens.primaryText
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()

                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "选择目标项目",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.primaryText,
                    modifier = Modifier.weight(1f)
                )
                if (onCreateProject != null) {
                    TextButton(onClick = onCreateProject) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = tokens.accentText, modifier = Modifier.size(16.dp))
                        Text("新建", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tokens.accentText)
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(tokens.cardSurface)
                    .border(0.7.dp, tokens.cardBorder, cardShape)
            ) {
                val isGlobalSelected = selectedProjectId.isNullOrBlank() || selectedProjectId == RemoteConversation.GLOBAL_PROJECT_ID
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp).clickable { onSelectProject(null) }
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = null,
                        tint = if (isGlobalSelected) tokens.accentText else tokens.secondaryText,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "全局工作区",
                            fontSize = 14.5.sp,
                            fontWeight = if (isGlobalSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = tokens.primaryText
                        )
                        Text(
                            text = "不绑定特定本地目录",
                            fontSize = 11.5.sp,
                            color = tokens.tertiaryText
                        )
                    }
                    if (isGlobalSelected) {
                        Icon(Icons.Rounded.Check, contentDescription = null, tint = tokens.accentText, modifier = Modifier.size(18.dp))
                    }
                }

                appState.userProjects.forEach { proj ->
                    HorizontalDivider(color = tokens.cardBorder)
                    val selected = selectedProjectId == proj.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp).clickable { onSelectProject(proj.id) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = if (selected) tokens.accentText else tokens.secondaryText,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = proj.name,
                                fontSize = 14.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = tokens.primaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (proj.primaryDisplayPath.isNotBlank()) {
                                Text(
                                    text = proj.primaryDisplayPath,
                                    fontSize = 11.5.sp,
                                    color = tokens.tertiaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (selected) {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = tokens.accentText, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}
