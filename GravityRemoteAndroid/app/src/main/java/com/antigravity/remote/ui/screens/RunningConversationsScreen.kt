package com.antigravity.remote.ui.screens

import com.antigravity.remote.ui.conversationBounds
import com.antigravity.remote.ui.CardAnchor
import com.antigravity.remote.ui.rememberCardClick

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.antigravity.remote.island.IslandContent
import com.antigravity.remote.model.ConversationAnnotations
import com.antigravity.remote.model.ConversationRunState
import com.antigravity.remote.model.ConversationState
import com.antigravity.remote.model.RemoteConversation
import com.antigravity.remote.state.AppState
import com.antigravity.remote.ui.components.WeChatStyleConversationRow
import com.antigravity.remote.ui.theme.AmbientCanvasBackground
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import com.antigravity.remote.ui.theme.groupedShape
import kotlinx.coroutines.launch

/**
 * 动态与提醒二级页（1:1 对齐 iOS RunningConversationsView）：
 * 严格按信息主次去重分组：等待你的决策 → 未查看的新汇报 → 正在运行 → 后台待命中。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RunningConversationsScreen(
    appState: AppState,
    onBack: () -> Unit,
    onOpenConversation: (RemoteConversation) -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }

    val attentionAll = appState.attentionConversations
    val decisionList = remember(attentionAll) { attentionAll.filter { it.needsDecision } }
    val unreadList = remember(attentionAll) { attentionAll.filterNot { it.needsDecision } }
    val attentionIds = remember(attentionAll) { attentionAll.map { it.id }.toSet() }

    val runningList = remember(appState.conversations, appState.studioOverview, attentionIds) {
        val studioRunning = appState.studioOverview?.runningItems.orEmpty()
        val runningIds = studioRunning.map { it.id }.toSet()
        val matched = appState.conversations
            .filter { conv -> !conv.isArchived && (conv.runState.isActive || runningIds.contains(conv.id)) && !attentionIds.contains(conv.id) }
            .sortedByDescending { it.updatedEpochMs ?: Long.MIN_VALUE }
        val matchedIds = matched.map { it.id }.toSet()
        val unmatchedFallback = studioRunning
            .filterNot { matchedIds.contains(it.id) || attentionIds.contains(it.id) }
            .map { item ->
                RemoteConversation(
                    id = item.id,
                    annotations = ConversationAnnotations(title = item.title),
                    state = ConversationState(
                        summary = "任务执行中",
                        runState = ConversationRunState.RUNNING,
                        activityMode = item.activityMode ?: "running"
                    )
                )
            }
        matched + unmatchedFallback
    }
    val runningOrAttentionIds = remember(attentionIds, runningList) {
        attentionIds + runningList.map { it.id }
    }
    val standbyList = remember(appState.standbyConversations, runningOrAttentionIds) {
        appState.standbyConversations.filterNot { runningOrAttentionIds.contains(it.id) }
    }

    val isAllEmpty = decisionList.isEmpty() && unreadList.isEmpty() && runningList.isEmpty() && standbyList.isEmpty()

    Box(modifier = Modifier.fillMaxSize()) {
        AmbientCanvasBackground()

        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                Column {
                    TopAppBar(
                        windowInsets = TopAppBarDefaults.windowInsets,
                        title = {
                            Text(
                                text = "动态与提醒",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.primaryText
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "返回",
                                    tint = tokens.primaryText
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                        )
                    )

                }
            }
        ) { padding ->
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = {
                    scope.launch {
                        isRefreshing = true
                        appState.connectActiveHost()
                        isRefreshing = false
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding).consumeWindowInsets(padding)
            ) {
                if (appState.island.testing) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("模拟 · " + IslandContent.demo.title, color = tokens.primaryText, fontWeight = FontWeight.Bold)
                        Text(IslandContent.demo.body, color = tokens.secondaryText, lineHeight = 26.sp)
                        androidx.compose.material3.TextButton(onClick = { appState.island.test(false) }) {
                            Text("停止测试")
                        }
                    }
                } else if (isAllEmpty) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircleOutline,
                            contentDescription = null,
                            tint = tokens.secondaryText,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = "全部已处理完毕",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.primaryText,
                            modifier = Modifier.padding(top = 12.dp)
                        )
                        Text(
                            text = "当前没有待决策、未查看或正在执行的任务。",
                            fontSize = 13.sp,
                            color = tokens.secondaryText,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        if (decisionList.isNotEmpty()) {
                            item(key = "sec_decision") {
                                ActivitySectionCard(
                                    title = "等待你的决策",
                                    count = decisionList.size,
                                    titleColor = tokens.infoText,
                                    items = decisionList,
                                    appState = appState,
                                    onOpenConversation = onOpenConversation
                                )
                            }
                        }
                        if (unreadList.isNotEmpty()) {
                            item(key = "sec_unread") {
                                ActivitySectionCard(
                                    title = "未查看的新汇报",
                                    count = unreadList.size,
                                    titleColor = tokens.infoText,
                                    items = unreadList,
                                    appState = appState,
                                    onOpenConversation = onOpenConversation
                                )
                            }
                        }
                        if (runningList.isNotEmpty()) {
                            item(key = "sec_running") {
                                ActivitySectionCard(
                                    title = "正在运行",
                                    count = runningList.size,
                                    titleColor = tokens.successText,
                                    items = runningList,
                                    appState = appState,
                                    onOpenConversation = onOpenConversation
                                )
                            }
                        }
                        if (standbyList.isNotEmpty()) {
                            item(key = "sec_standby") {
                                ActivitySectionCard(
                                    title = "后台待命中",
                                    count = standbyList.size,
                                    titleColor = tokens.warningText,
                                    items = standbyList,
                                    appState = appState,
                                    onOpenConversation = onOpenConversation
                                )
                            }
                        }
                        item(key = "bottom_pad") {
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivitySectionCard(
    title: String,
    count: Int,
    titleColor: Color,
    items: List<RemoteConversation>,
    appState: AppState,
    onOpenConversation: (RemoteConversation) -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val shape = groupedShape(true, true)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = titleColor
            )
            Text(
                text = "· $count",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = tokens.tertiaryText
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            items.forEachIndexed { idx, conv ->
                key(conv.id) {
                    val card = remember(conv.id) { CardAnchor(conv.id) }
                    WeChatStyleConversationRow(
                        conversation = conv,
                        projectName = appState.projectDisplayName(conv),
                        needsAttentionOverride = appState.isConversationNeedingAttention(conv),
                        containerColor = tokens.cardSurface,
                        modifier = Modifier.conversationBounds(card)
                            .clip(groupedShape(idx == 0, idx == items.lastIndex))
                            .clickable(onClick = rememberCardClick(card) { onOpenConversation(conv) })
                    )
                }
            }
        }
    }
}
