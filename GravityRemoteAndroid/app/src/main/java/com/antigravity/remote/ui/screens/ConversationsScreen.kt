package com.antigravity.remote.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.ListAlt
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import com.antigravity.remote.ui.components.ExpressiveMenu
import com.antigravity.remote.ui.components.ExpressiveMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.antigravity.remote.model.ProjectSummary
import com.antigravity.remote.model.RemoteConversation
import com.antigravity.remote.state.AppState
import com.antigravity.remote.ui.components.AgyGlyph
import com.antigravity.remote.ui.components.AgyIconKind
import com.antigravity.remote.ui.components.WeChatStyleConversationRow
import com.antigravity.remote.ui.components.dismissKeyboardOnScrollOrBlankTap
import com.antigravity.remote.ui.markdown.FilePreviewTarget
import com.antigravity.remote.ui.theme.AmbientCanvasBackground
import com.antigravity.remote.ui.theme.AntigravityColors
import com.antigravity.remote.ui.theme.ExpressiveMotion
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import com.antigravity.remote.ui.theme.SemanticBadgeTone
import com.antigravity.remote.ui.theme.StatusBadgePill
import com.antigravity.remote.ui.theme.groupedShape
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch

enum class ConversationFilterTab(val title: String) {
    ACTIVE("全部"),
    RUNNING("进行中"),
    PINNED("置顶"),
    STARRED("星标"),
    ARCHIVED("归档")
}

private enum class ThreadListViewMode {
    WORKSPACES,
    TIMELINE
}

private sealed interface ConversationProjectScope {
    data object All : ConversationProjectScope
    data object Global : ConversationProjectScope
    data class Project(val id: String) : ConversationProjectScope
}

private data class TimelineSectionBucket(
    val id: String,
    val title: String,
    val titleTone: BucketTitleTone = BucketTitleTone.NORMAL,
    val items: List<RemoteConversation>
)

private enum class BucketTitleTone {
    DANGER,
    SUCCESS,
    NORMAL
}

/**
 * 一体化「项目工作区树 × 时间流」融合会话主视图（1:1 同步 iOS ConversationsListView）：
 * - 单行紧凑顶栏：主标 + 融合筛选菜单 + 原创 24×24 几何图标组（搜索 / 工作区树↔时间流 / 新建）
 * - 默认工作区树：置顶「待处理提醒」区 →「进行中与待命」区 → 可折叠本地项目卡片树 → 全局工作区
 * - 支持项目新建、编辑、删除、代码文件直览、以及时间流分组视图与完整滑动/长按操作。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ConversationsScreen(
    appState: AppState,
    bottomClearance: Dp,
    onOpenConversation: (RemoteConversation) -> Unit,
    onOpenProjectDetail: (String) -> Unit,
    onNewConversation: (String?) -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val scope = rememberCoroutineScope()

    var viewMode by remember { mutableStateOf(ThreadListViewMode.WORKSPACES) }
    var searchText by remember { mutableStateOf("") }
    var isSearchVisible by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(ConversationFilterTab.ACTIVE) }
    var projectScope by remember { mutableStateOf<ConversationProjectScope>(ConversationProjectScope.All) }
    var showFilterMenu by remember { mutableStateOf(false) }

    var expandedProjectIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isGlobalExpanded by remember { mutableStateOf(true) }
    var hasSeededExpanded by remember { mutableStateOf(false) }

    var showCreateProject by remember { mutableStateOf(false) }
    var editingProject by remember { mutableStateOf<ProjectSummary?>(null) }
    var deletingProject by remember { mutableStateOf<ProjectSummary?>(null) }
    var browsingFilesProject by remember { mutableStateOf<ProjectSummary?>(null) }
    var previewFileTarget by remember { mutableStateOf<FilePreviewTarget?>(null) }

    var renamingConv by remember { mutableStateOf<RemoteConversation?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var pendingDeleteConv by remember { mutableStateOf<RemoteConversation?>(null) }
    var menuTargetConvId by remember { mutableStateOf<String?>(null) }
    var isRefreshing by remember { mutableStateOf(false) }

    // 响应从其他入口带过来的项目过滤/项目详情跳转
    LaunchedEffect(appState.selectedConversationProjectFilter) {
        val pid = appState.selectedConversationProjectFilter
        if (!pid.isNullOrBlank()) {
            projectScope = if (pid == RemoteConversation.GLOBAL_PROJECT_ID) {
                ConversationProjectScope.Global
            } else {
                ConversationProjectScope.Project(pid)
            }
            appState.selectedConversationProjectFilter = null
        }
    }
    LaunchedEffect(appState.pendingNavigationProjectId) {
        val pid = appState.pendingNavigationProjectId
        if (!pid.isNullOrBlank()) {
            appState.pendingNavigationProjectId = null
            onOpenProjectDetail(pid)
        }
    }
    LaunchedEffect(appState.pendingNavigationConversation) {
        appState.pendingNavigationConversation?.let { pending ->
            appState.pendingNavigationConversation = null
            onOpenConversation(pending)
        }
    }

    fun matchesSearch(conv: RemoteConversation, query: String): Boolean {
        if (query.isEmpty()) return true
        return conv.displayTitle.contains(query, ignoreCase = true) ||
            appState.projectDisplayName(conv).contains(query, ignoreCase = true)
    }

    fun sortConvs(list: List<RemoteConversation>): List<RemoteConversation> =
        list.sortedWith(
            compareByDescending<RemoteConversation> { it.isPinned }
                .thenByDescending { it.updatedEpochMs ?: Long.MIN_VALUE }
        )

    fun convsForProject(projectId: String): List<RemoteConversation> =
        sortConvs(appState.conversations.filter { !it.isArchived && it.metadata?.projectId == projectId })

    fun liveCountForProject(proj: ProjectSummary): Int {
        val fromList = appState.conversations.count {
            !it.isArchived && it.metadata?.projectId == proj.id && it.isLiveOrStandby
        }
        return maxOf(fromList, proj.runningConversationCount)
    }

    fun latestActivityForProject(proj: ProjectSummary): Long {
        val maxConv = appState.conversations
            .asSequence()
            .filter { !it.isArchived && it.metadata?.projectId == proj.id }
            .mapNotNull { it.updatedEpochMs }
            .maxOrNull()
        return maxOf(maxConv ?: Long.MIN_VALUE, proj.lastActiveEpochMs ?: Long.MIN_VALUE)
    }

    val cleanQuery = searchText.trim()

    val sortedRealProjects = remember(appState.projects, appState.conversations, cleanQuery) {
        val list = appState.userProjects.filterNot { it.archived }
        val filtered = if (cleanQuery.isEmpty()) list else list.filter { proj ->
            proj.name.contains(cleanQuery, ignoreCase = true) ||
                proj.primaryDisplayPath.contains(cleanQuery, ignoreCase = true) ||
                (proj.primaryGitBranch?.contains(cleanQuery, ignoreCase = true) == true) ||
                convsForProject(proj.id).any { matchesSearch(it, cleanQuery) }
        }
        filtered.sortedWith(
            compareByDescending<ProjectSummary> { liveCountForProject(it) }
                .thenByDescending { latestActivityForProject(it) }
                .thenBy { it.name.lowercase() }
        )
    }

    // 首次加载项目后默认展开前 2 个最活跃项目
    LaunchedEffect(sortedRealProjects) {
        if (!hasSeededExpanded && sortedRealProjects.isNotEmpty()) {
            expandedProjectIds = sortedRealProjects.take(2).map { it.id }.toSet()
            hasSeededExpanded = true
        }
        if (projectScope is ConversationProjectScope.Project) {
            val pid = (projectScope as ConversationProjectScope.Project).id
            if (appState.projects.isNotEmpty() && appState.projects.none { it.id == pid }) {
                projectScope = ConversationProjectScope.All
            }
        }
    }

    LaunchedEffect(Unit) {
        if (appState.selectedHost != null) {
            if (appState.conversations.isEmpty()) {
                appState.refreshConversations(includeArchived = true)
            }
            if (appState.projects.isEmpty()) {
                appState.refreshProjects(force = false)
            }
        }
    }

    val attentionSpotlight = remember(appState.attentionConversations, filter, projectScope, cleanQuery) {
        if (filter != ConversationFilterTab.ACTIVE || projectScope != ConversationProjectScope.All) emptyList()
        else if (cleanQuery.isEmpty()) appState.attentionConversations
        else appState.attentionConversations.filter { matchesSearch(it, cleanQuery) }
    }

    val runningSpotlight = remember(appState.conversations, attentionSpotlight, filter, projectScope, cleanQuery) {
        if (filter != ConversationFilterTab.ACTIVE || projectScope != ConversationProjectScope.All) emptyList()
        else {
            val attentionIds = attentionSpotlight.map { it.id }.toSet()
            val list = sortConvs(
                appState.conversations.filter { conv ->
                    !conv.isArchived && conv.isLiveOrStandby && !attentionIds.contains(conv.id)
                }
            )
            if (cleanQuery.isEmpty()) list else list.filter { matchesSearch(it, cleanQuery) }
        }
    }

    val globalActiveConvs = remember(appState.conversations, cleanQuery) {
        val base = sortConvs(appState.conversations.filter { it.isGlobalProject && !it.isArchived })
        if (cleanQuery.isEmpty()) base else base.filter { matchesSearch(it, cleanQuery) }
    }

    val filteredConversations = remember(appState.conversations, appState.projects, filter, projectScope, cleanQuery) {
        val base = appState.conversations.filter { conv ->
            val matchTab = when (filter) {
                ConversationFilterTab.ACTIVE -> !conv.isArchived
                ConversationFilterTab.RUNNING -> conv.isLiveOrStandby && !conv.isArchived
                ConversationFilterTab.PINNED -> conv.isPinned && !conv.isArchived
                ConversationFilterTab.STARRED -> conv.isStarred && !conv.isArchived
                ConversationFilterTab.ARCHIVED -> conv.isArchived
            }
            if (!matchTab) return@filter false
            when (val sc = projectScope) {
                ConversationProjectScope.All -> true
                ConversationProjectScope.Global -> conv.isGlobalProject
                is ConversationProjectScope.Project -> conv.metadata?.projectId == sc.id
            }
        }
        val sorted = sortConvs(base)
        if (cleanQuery.isEmpty()) sorted else sorted.filter { matchesSearch(it, cleanQuery) }
    }

    val timelineSections = remember(filteredConversations, filter, appState.attentionConversations) {
        if (filteredConversations.isEmpty()) emptyList()
        else {
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val yesterday = today.minusDays(1)
            val sevenDaysAgo = today.minusDays(7)

            val attentionList = mutableListOf<RemoteConversation>()
            val runningList = mutableListOf<RemoteConversation>()
            val pinnedList = mutableListOf<RemoteConversation>()
            val todayList = mutableListOf<RemoteConversation>()
            val yesterdayList = mutableListOf<RemoteConversation>()
            val weekList = mutableListOf<RemoteConversation>()
            val earlierList = mutableListOf<RemoteConversation>()

            for (conv in filteredConversations) {
                when {
                    appState.isConversationNeedingAttention(conv) && filter == ConversationFilterTab.ACTIVE ->
                        attentionList.add(conv)
                    conv.isLiveOrStandby && filter != ConversationFilterTab.RUNNING ->
                        runningList.add(conv)
                    conv.isPinned && filter == ConversationFilterTab.ACTIVE ->
                        pinnedList.add(conv)
                    else -> {
                        val ms = conv.updatedEpochMs
                        if (ms != null) {
                            val d = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
                            when {
                                d == today -> todayList.add(conv)
                                d == yesterday -> yesterdayList.add(conv)
                                !d.isBefore(sevenDaysAgo) -> weekList.add(conv)
                                else -> earlierList.add(conv)
                            }
                        } else {
                            earlierList.add(conv)
                        }
                    }
                }
            }

            buildList {
                if (attentionList.isNotEmpty()) {
                    val ordered = attentionList.sortedWith(
                        compareByDescending<RemoteConversation> { it.needsDecision }
                            .thenByDescending { it.updatedEpochMs ?: Long.MIN_VALUE }
                    )
                    add(TimelineSectionBucket("sec-attention", "待处理提醒", BucketTitleTone.DANGER, ordered))
                }
                if (runningList.isNotEmpty()) {
                    val title = if (runningList.any { it.isStandby }) "进行中与待命" else "进行中"
                    add(TimelineSectionBucket("sec-running", title, BucketTitleTone.SUCCESS, runningList))
                }
                if (pinnedList.isNotEmpty()) add(TimelineSectionBucket("sec-pinned", "置顶", BucketTitleTone.NORMAL, pinnedList))
                if (todayList.isNotEmpty()) add(TimelineSectionBucket("sec-today", "今天", BucketTitleTone.NORMAL, todayList))
                if (yesterdayList.isNotEmpty()) add(TimelineSectionBucket("sec-yesterday", "昨天", BucketTitleTone.NORMAL, yesterdayList))
                if (weekList.isNotEmpty()) add(TimelineSectionBucket("sec-week", "近 7 天", BucketTitleTone.NORMAL, weekList))
                if (earlierList.isNotEmpty()) add(TimelineSectionBucket("sec-earlier", "更早", BucketTitleTone.NORMAL, earlierList))
            }
        }
    }

    val showsWorkspaceTree = viewMode == ThreadListViewMode.WORKSPACES &&
        filter == ConversationFilterTab.ACTIVE &&
        projectScope == ConversationProjectScope.All

    val hasActiveFilter = filter != ConversationFilterTab.ACTIVE || projectScope != ConversationProjectScope.All
    val scopeButtonTitle = remember(filter, projectScope, appState.projects) {
        val parts = mutableListOf<String>()
        if (filter != ConversationFilterTab.ACTIVE) parts.add(filter.title)
        when (val sc = projectScope) {
            ConversationProjectScope.All -> Unit
            ConversationProjectScope.Global -> parts.add("全局")
            is ConversationProjectScope.Project -> {
                appState.projects.firstOrNull { it.id == sc.id }?.name?.let { parts.add(it) }
            }
        }
        if (parts.isEmpty()) "全部" else parts.joinToString(" · ")
    }
    val initialNewProjectId = (projectScope as? ConversationProjectScope.Project)?.id

    Box(modifier = Modifier.fillMaxSize()) {
        AmbientCanvasBackground()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
        ) {
            // 单行紧凑顶栏（1:1 对齐 iOS：纯文字主标 + 融合筛选菜单 + 原创 24×24 几何图标按钮组）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "会话",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = tokens.primaryText
                )

                // 筛选菜单胶囊
                Box(Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (hasActiveFilter) tokens.accentSubtleBg else tokens.cardSurface)
                            .border(
                                0.7.dp,
                                if (hasActiveFilter) tokens.accentText.copy(alpha = 0.45f) else tokens.cardBorder,
                                CircleShape
                            )
                            .heightIn(min = 48.dp).clickable { showFilterMenu = true }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = scopeButtonTitle,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (hasActiveFilter) tokens.accentText else tokens.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 120.dp)
                        )
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "筛选",
                            tint = if (hasActiveFilter) tokens.accentText else tokens.tertiaryText,
                            modifier = Modifier.size(15.dp)
                        )
                    }

                    ExpressiveMenu(
                        expanded = showFilterMenu,
                        onDismissRequest = { showFilterMenu = false }
                    ) {
                        ConversationFilterTab.entries.forEach { tab ->
                            ExpressiveMenuItem(
                                text = { Text(tab.title, fontWeight = if (filter == tab) FontWeight.SemiBold else FontWeight.Normal) },
                                trailingIcon = if (filter == tab) {
                                    { Icon(Icons.Rounded.Check, null, tint = tokens.accentColor, modifier = Modifier.size(16.dp)) }
                                } else null,
                                onClick = {
                                    filter = tab
                                    showFilterMenu = false
                                }
                            )
                        }
                        if (appState.projects.isNotEmpty()) {
                            HorizontalDivider()
                            ExpressiveMenuItem(
                                text = { Text("全部工作区") },
                                trailingIcon = if (projectScope == ConversationProjectScope.All) {
                                    { Icon(Icons.Rounded.Check, null, tint = tokens.accentColor, modifier = Modifier.size(16.dp)) }
                                } else null,
                                onClick = {
                                    projectScope = ConversationProjectScope.All
                                    showFilterMenu = false
                                }
                            )
                            ExpressiveMenuItem(
                                text = { Text("全局工作区") },
                                leadingIcon = { Icon(Icons.Rounded.Public, null, modifier = Modifier.size(16.dp)) },
                                trailingIcon = if (projectScope == ConversationProjectScope.Global) {
                                    { Icon(Icons.Rounded.Check, null, tint = tokens.accentColor, modifier = Modifier.size(16.dp)) }
                                } else null,
                                onClick = {
                                    projectScope = ConversationProjectScope.Global
                                    showFilterMenu = false
                                }
                            )
                            appState.userProjects.filterNot { it.archived }.forEach { proj ->
                                val isSel = projectScope == ConversationProjectScope.Project(proj.id)
                                ExpressiveMenuItem(
                                    text = { Text(proj.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    leadingIcon = { Icon(Icons.Rounded.Folder, null, modifier = Modifier.size(16.dp)) },
                                    trailingIcon = if (isSel) {
                                        { Icon(Icons.Rounded.Check, null, tint = tokens.accentColor, modifier = Modifier.size(16.dp)) }
                                    } else null,
                                    onClick = {
                                        projectScope = ConversationProjectScope.Project(proj.id)
                                        showFilterMenu = false
                                    }
                                )
                            }
                        }
                        if (appState.selectedHost != null) {
                            HorizontalDivider()
                            ExpressiveMenuItem(
                                text = { Text("新建本地项目") },
                                leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, null, modifier = Modifier.size(17.dp)) },
                                onClick = {
                                    showFilterMenu = false
                                    showCreateProject = true
                                }
                            )
                        }
                    }
                }

                // 搜索开关
                Box(
                    modifier = Modifier
                        .size(48.dp).semantics { contentDescription = if (isSearchVisible) "关闭搜索" else "搜索会话" }
                        .clip(CircleShape)
                        .clickable {
                            if (isSearchVisible) {
                                searchText = ""
                                isSearchVisible = false
                            } else {
                                isSearchVisible = true
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    AgyGlyph(
                        kind = if (isSearchVisible) AgyIconKind.CLOSE else AgyIconKind.SEARCH,
                        size = 19.dp,
                        tint = if (isSearchVisible) tokens.secondaryText else tokens.primaryText,
                        strokeWidth = 1.85f
                    )
                }

                // 视图模式切换（工作区树 ↔ 时间流）
                Box(
                    modifier = Modifier
                        .size(48.dp).semantics { contentDescription = if (viewMode == ThreadListViewMode.WORKSPACES) "切换到时间线" else "切换到工作区" }
                        .clip(CircleShape)
                        .clickable {
                            viewMode = if (viewMode == ThreadListViewMode.WORKSPACES) {
                                ThreadListViewMode.TIMELINE
                            } else {
                                ThreadListViewMode.WORKSPACES
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    AgyGlyph(
                        kind = if (viewMode == ThreadListViewMode.WORKSPACES) AgyIconKind.VIEW_TREE else AgyIconKind.VIEW_TIMELINE,
                        size = 19.dp,
                        tint = if (viewMode == ThreadListViewMode.TIMELINE) tokens.accentColor else tokens.primaryText,
                        strokeWidth = 1.85f
                    )
                }

                // 新建会话
                Box(
                    modifier = Modifier
                        .size(48.dp).semantics { contentDescription = "新建会话" }
                        .clip(CircleShape).background(tokens.primaryActionBg)
                        .clickable(enabled = appState.selectedHost != null) {
                            onNewConversation(initialNewProjectId)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    AgyGlyph(
                        kind = AgyIconKind.COMPOSE,
                        size = 19.dp,
                        tint = tokens.primaryActionContent,
                        strokeWidth = 1.85f
                    )
                }
            }

            // 按需展开的紧凑搜索框
            AnimatedVisibility(
                visible = isSearchVisible,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                val searchShape = CircleShape
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(searchShape)
                        .background(tokens.subtleFill)
                        .heightIn(min = 56.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AgyGlyph(kind = AgyIconKind.SEARCH, size = 16.dp, tint = tokens.tertiaryText, strokeWidth = 1.8f)
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchText.isEmpty()) {
                            Text("搜索项目、分支或会话标题", fontSize = 13.5.sp, color = tokens.tertiaryText)
                        }
                        BasicTextField(
                            value = searchText,
                            onValueChange = { searchText = it },
                            singleLine = true,
                            textStyle = TextStyle(color = tokens.primaryText, fontSize = 13.5.sp),
                            cursorBrush = SolidColor(tokens.accentColor),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (searchText.isNotEmpty()) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "清空",
                            tint = tokens.secondaryText,
                            modifier = Modifier
                                .size(48.dp)
                                .clickable { searchText = "" }.padding(13.dp)
                        )
                    }
                }
            }

            // 内容区
            when {
                appState.selectedHost == null -> {
                    EmptyStatusBox(
                        icon = { Icon(Icons.Rounded.Computer, null, tint = tokens.accentColor, modifier = Modifier.size(42.dp)) },
                        title = "尚未连接电脑",
                        subtitle = "请先在「设置」中配对或选择一台 Mac 主机。",
                        actionText = "重新连接",
                        onAction = { scope.launch { appState.connectActiveHost() } }
                    )
                }

                appState.isLoadingConversations && appState.conversations.isEmpty() && appState.projects.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(color = tokens.accentColor)
                            Text("正在同步电脑工作区与会话…", fontSize = 13.sp, color = tokens.secondaryText)
                        }
                    }
                }

                appState.conversationsError != null && appState.conversations.isEmpty() && appState.projects.isEmpty() -> {
                    EmptyStatusBox(
                        icon = { Icon(Icons.Rounded.WifiOff, null, tint = AntigravityColors.WarningAmber, modifier = Modifier.size(38.dp)) },
                        title = "暂时无法读取电脑会话",
                        subtitle = appState.conversationsError.orEmpty(),
                        actionText = "重试连接",
                        onAction = { scope.launch { appState.connectActiveHost(forcePreempt = true) } }
                    )
                }

                showsWorkspaceTree -> {
                    val emptySearchHit = cleanQuery.isNotEmpty() &&
                        attentionSpotlight.isEmpty() &&
                        runningSpotlight.isEmpty() &&
                        sortedRealProjects.isEmpty() &&
                        globalActiveConvs.isEmpty()

                    if (emptySearchHit) {
                        EmptyStatusBox(
                            icon = { Icon(Icons.Rounded.ChatBubbleOutline, null, tint = tokens.secondaryText, modifier = Modifier.size(38.dp)) },
                            title = "没有匹配的项目或会话",
                            subtitle = "尝试更换关键词或切换筛选条件。",
                            actionText = null,
                            onAction = null
                        )
                    } else {
                        PullToRefreshBox(
                            isRefreshing = isRefreshing,
                            onRefresh = {
                                scope.launch {
                                    isRefreshing = true
                                    appState.refreshProjects(force = true)
                                    appState.refreshConversations(includeArchived = true)
                                    isRefreshing = false
                                }
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .dismissKeyboardOnScrollOrBlankTap()
                        ) {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomClearance + 16.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                // 0. 置顶「待处理提醒」区（待决策 + 未查看新汇报）
                                if (attentionSpotlight.isNotEmpty()) {
                                    item(key = "ws_attention") {
                                        ConversationGroupCard(
                                            title = "待处理提醒",
                                            count = attentionSpotlight.size,
                                            titleColor = tokens.infoText,
                                            conversations = attentionSpotlight,
                                            appState = appState,
                                            showProjectBadge = true,
                                            menuTargetConvId = menuTargetConvId,
                                            onSetMenuTarget = { menuTargetConvId = it },
                                            onOpenConversation = onOpenConversation,
                                            onStartRename = {
                                                renameDraft = it.displayTitle
                                                renamingConv = it
                                            },
                                            onRequestDelete = { pendingDeleteConv = it }
                                        )
                                    }
                                }

                                // 1. 「进行中与待命」焦点区
                                if (runningSpotlight.isNotEmpty()) {
                                    item(key = "ws_running") {
                                        val title = if (runningSpotlight.any { it.isStandby }) "进行中与待命" else "进行中"
                                        ConversationGroupCard(
                                            title = title,
                                            count = runningSpotlight.size,
                                            titleColor = tokens.successText,
                                            conversations = runningSpotlight,
                                            appState = appState,
                                            showProjectBadge = true,
                                            menuTargetConvId = menuTargetConvId,
                                            onSetMenuTarget = { menuTargetConvId = it },
                                            onOpenConversation = onOpenConversation,
                                            onStartRename = {
                                                renameDraft = it.displayTitle
                                                renamingConv = it
                                            },
                                            onRequestDelete = { pendingDeleteConv = it }
                                        )
                                    }
                                }

                                // 2. 本地项目工作区折叠树
                                if (sortedRealProjects.isNotEmpty()) {
                                    item(key = "ws_projects_header") {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "项目工作区 · ${sortedRealProjects.size}",
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = tokens.secondaryText,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Row(
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .heightIn(min = 48.dp).clickable { showCreateProject = true }
                                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                AgyGlyph(kind = AgyIconKind.PLUS, size = 12.dp, tint = tokens.accentText, strokeWidth = 2.0f)
                                                Text("新建项目", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = tokens.accentText)
                                            }
                                        }
                                    }
                                    itemsIndexed(sortedRealProjects, key = { _, p -> "proj_${p.id}" }) { _, project ->
                                        val allConvs = convsForProject(project.id)
                                        val matching = if (cleanQuery.isEmpty()) allConvs else allConvs.filter { matchesSearch(it, cleanQuery) }
                                        val isExpanded = cleanQuery.isNotEmpty() || expandedProjectIds.contains(project.id)
                                        ProjectWorkspaceTreeCard(
                                            project = project,
                                            allConvsCount = maxOf(allConvs.size, project.activeConversationCount),
                                            visibleConvs = matching.take(if (cleanQuery.isEmpty()) 5 else 10),
                                            hasMoreInProject = matching.size > (if (cleanQuery.isEmpty()) 5 else 10),
                                            runningCount = liveCountForProject(project),
                                            isExpanded = isExpanded,
                                            appState = appState,
                                            menuTargetConvId = menuTargetConvId,
                                            onSetMenuTarget = { menuTargetConvId = it },
                                            onToggleExpand = {
                                                expandedProjectIds = if (expandedProjectIds.contains(project.id)) {
                                                    expandedProjectIds - project.id
                                                } else {
                                                    expandedProjectIds + project.id
                                                }
                                            },
                                            onOpenConversation = onOpenConversation,
                                            onNewConversationInProject = { onNewConversation(project.id) },
                                            onOpenProjectDetail = { onOpenProjectDetail(project.id) },
                                            onBrowseProjectFiles = { browsingFilesProject = project },
                                            onEditProject = { editingProject = project },
                                            onDeleteProject = { deletingProject = project },
                                            onStartRenameConv = {
                                                renameDraft = it.displayTitle
                                                renamingConv = it
                                            },
                                            onRequestDeleteConv = { pendingDeleteConv = it }
                                        )
                                    }
                                } else if (cleanQuery.isEmpty()) {
                                    item(key = "ws_add_project_guide") {
                                        val shape = RoundedCornerShape(18.dp)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(shape)
                                                .background(tokens.cardSurface)
                                                .border(0.75.dp, tokens.cardBorder, shape)
                                                .heightIn(min = 48.dp).clickable { showCreateProject = true }
                                                .padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(tokens.accentSubtleBg),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                AgyGlyph(kind = AgyIconKind.NEW_PROJECT, size = 18.dp, tint = tokens.accentColor, strokeWidth = 1.7f)
                                            }
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text("添加本地项目工作区", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = tokens.primaryText)
                                                Text("按代码仓库归类会话，支持分支与远程文件浏览", fontSize = 12.sp, color = tokens.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = tokens.tertiaryText, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }

                                // 3. 全局工作区（独立对话）
                                if (globalActiveConvs.isNotEmpty() || cleanQuery.isEmpty()) {
                                    item(key = "ws_global") {
                                        GlobalWorkspaceCard(
                                            conversations = globalActiveConvs,
                                            isExpanded = cleanQuery.isNotEmpty() || isGlobalExpanded,
                                            appState = appState,
                                            menuTargetConvId = menuTargetConvId,
                                            onSetMenuTarget = { menuTargetConvId = it },
                                            onToggleExpand = { isGlobalExpanded = !isGlobalExpanded },
                                            onOpenConversation = onOpenConversation,
                                            onNewGlobalConversation = { onNewConversation(null) },
                                            onOpenGlobalDetail = { onOpenProjectDetail(RemoteConversation.GLOBAL_PROJECT_ID) },
                                            onStartRenameConv = {
                                                renameDraft = it.displayTitle
                                                renamingConv = it
                                            },
                                            onRequestDeleteConv = { pendingDeleteConv = it }
                                        )
                                    }
                                }

                                if (appState.hasMoreConversations) {
                                    item(key = "ws_load_more") {
                                        LoadMoreConversationsFooter(
                                            isLoading = appState.isLoadingMoreConversations,
                                            onLoadMore = { scope.launch { appState.loadMoreConversations(includeArchived = true) } }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                filteredConversations.isEmpty() -> {
                    EmptyStatusBox(
                        icon = { Icon(Icons.Rounded.ChatBubbleOutline, null, tint = tokens.secondaryText, modifier = Modifier.size(38.dp)) },
                        title = if (cleanQuery.isEmpty()) "暂无会话" else "没有匹配的会话",
                        subtitle = if (cleanQuery.isEmpty()) "点击右上角即可发起新对话。" else "尝试更换关键词或重置筛选条件。",
                        actionText = if (cleanQuery.isEmpty() && filter == ConversationFilterTab.ACTIVE) "新建对话" else null,
                        onAction = { onNewConversation(initialNewProjectId) }
                    )
                }

                else -> {
                    PullToRefreshBox(
                        isRefreshing = isRefreshing,
                        onRefresh = {
                            scope.launch {
                                isRefreshing = true
                                appState.refreshProjects(force = true)
                                appState.refreshConversations(includeArchived = true)
                                isRefreshing = false
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .dismissKeyboardOnScrollOrBlankTap()
                    ) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomClearance + 16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            itemsIndexed(timelineSections, key = { _, sec -> sec.id }) { _, bucket ->
                                val titleColor = when (bucket.titleTone) {
                                    BucketTitleTone.DANGER -> tokens.infoText
                                    BucketTitleTone.SUCCESS -> tokens.successText
                                    BucketTitleTone.NORMAL -> tokens.secondaryText
                                }
                                ConversationGroupCard(
                                    title = bucket.title,
                                    count = bucket.items.size,
                                    titleColor = titleColor,
                                    conversations = bucket.items,
                                    appState = appState,
                                    showProjectBadge = projectScope == ConversationProjectScope.All,
                                    menuTargetConvId = menuTargetConvId,
                                    onSetMenuTarget = { menuTargetConvId = it },
                                    onOpenConversation = onOpenConversation,
                                    onStartRename = {
                                        renameDraft = it.displayTitle
                                        renamingConv = it
                                    },
                                    onRequestDelete = { pendingDeleteConv = it }
                                )
                            }

                            if (appState.hasMoreConversations) {
                                item(key = "tl_load_more") {
                                    LoadMoreConversationsFooter(
                                        isLoading = appState.isLoadingMoreConversations,
                                        onLoadMore = { scope.launch { appState.loadMoreConversations(includeArchived = true) } }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 项目建改删与文件浏览弹窗
    if (showCreateProject) {
        ProjectEditorSheet(
            appState = appState,
            existingProject = null,
            onDismiss = { showCreateProject = false },
            onSaved = { created ->
                showCreateProject = false
                expandedProjectIds = expandedProjectIds + created.id
            }
        )
    }

    editingProject?.let { proj ->
        ProjectEditorSheet(
            appState = appState,
            existingProject = proj,
            onDismiss = { editingProject = null },
            onSaved = { editingProject = null }
        )
    }

    browsingFilesProject?.let { proj ->
        val root = proj.primaryPath
        if (!root.isNullOrBlank()) {
            ProjectFileBrowserSheet(
                appState = appState,
                projectTitle = proj.name,
                rootPath = root,
                onOpenFile = { target ->
                    browsingFilesProject = null
                    previewFileTarget = target
                },
                onDismiss = { browsingFilesProject = null }
            )
        } else {
            browsingFilesProject = null
        }
    }

    previewFileTarget?.let { target ->
        FilePreviewSheet(
            target = target,
            appState = appState,
            onOpenNestedFile = { nested -> previewFileTarget = nested },
            onDismiss = { previewFileTarget = null }
        )
    }

    deletingProject?.let { proj ->
        AlertDialog(
            onDismissRequest = { deletingProject = null },
            title = { Text("移除项目「${proj.name}」？") },
            text = { Text("仅移除项目与目录绑定关系，不会删除 Mac 上的任何本地代码或历史会话。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = proj.id
                        deletingProject = null
                        scope.launch { appState.deleteProject(id) }
                    }
                ) {
                    Text("仅移除项目绑定", color = AntigravityColors.DangerRed, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingProject = null }) { Text("取消") }
            }
        )
    }

    renamingConv?.let { target ->
        AlertDialog(
            onDismissRequest = { renamingConv = null },
            title = { Text("重命名会话") },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    label = { Text("会话标题") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameDraft.trim().isNotEmpty(),
                    onClick = {
                        val title = renameDraft.trim()
                        if (title.isNotEmpty()) {
                            scope.launch { appState.updateConversationAnnotations(target.id, title = title) }
                            renamingConv = null
                        }
                    }
                ) {
                    Text("保存", color = tokens.accentColor)
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingConv = null }) { Text("取消") }
            }
        )
    }

    pendingDeleteConv?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteConv = null },
            title = { Text("确认永久删除该会话？") },
            text = { Text("删除后该会话与记录将从主机永久移除，无法撤销。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch { appState.deleteConversation(target.id) }
                        pendingDeleteConv = null
                    }
                ) {
                    Text("永久删除", color = AntigravityColors.DangerRed, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteConv = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun ProjectWorkspaceTreeCard(
    project: ProjectSummary,
    allConvsCount: Int,
    visibleConvs: List<RemoteConversation>,
    hasMoreInProject: Boolean,
    runningCount: Int,
    isExpanded: Boolean,
    appState: AppState,
    menuTargetConvId: String?,
    onSetMenuTarget: (String?) -> Unit,
    onToggleExpand: () -> Unit,
    onOpenConversation: (RemoteConversation) -> Unit,
    onNewConversationInProject: () -> Unit,
    onOpenProjectDetail: () -> Unit,
    onBrowseProjectFiles: () -> Unit,
    onEditProject: () -> Unit,
    onDeleteProject: () -> Unit,
    onStartRenameConv: (RemoteConversation) -> Unit,
    onRequestDeleteConv: (RemoteConversation) -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val shape = groupedShape(true, true)
    var showProjectMenu by remember { mutableStateOf(false) }
    val chevronRot by animateFloatAsState(
        targetValue = if (isExpanded) 90f else 0f,
        animationSpec = tween(180),
        label = "proj_chevron"
    )
    val hasMissingDir = project.folders.isNotEmpty() && !project.hasValidFolder

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.cardSurface)
    ) {
        // 项目工作区头行
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp).clickable(onClick = onToggleExpand)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (isExpanded) tokens.accentSubtleBg else tokens.subtleFill),
                contentAlignment = Alignment.Center
            ) {
                AgyGlyph(
                    kind = if (isExpanded) AgyIconKind.WORKSPACE_FOLDER_OPEN else AgyIconKind.WORKSPACE_FOLDER,
                    size = 17.dp,
                    tint = if (isExpanded) tokens.accentColor else tokens.secondaryText,
                    strokeWidth = 1.7f
                )
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = project.name,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.primaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (hasMissingDir) {
                        StatusBadgePill(text = "目录缺失", tone = SemanticBadgeTone.WARNING)
                    } else if (!isExpanded && runningCount > 0) {
                        StatusBadgePill(text = "$runningCount 进行中", showPulseDot = true, tone = SemanticBadgeTone.SUCCESS)
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    project.primaryGitBranch?.takeIf { it.isNotBlank() }?.let { branch ->
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(tokens.subtleFill)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            AgyGlyph(kind = AgyIconKind.GIT_BRANCH, size = 10.5.dp, tint = tokens.secondaryText, strokeWidth = 1.75f)
                            Text(
                                text = branch,
                                fontSize = 10.5.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Medium,
                                color = tokens.secondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 90.dp)
                            )
                        }
                    }
                    Text(
                        text = "$allConvsCount 个会话",
                        fontSize = 11.5.sp,
                        color = tokens.tertiaryText
                    )
                }
            }

            // 快捷新建会话
            Box(
                modifier = Modifier
                    .size(48.dp).semantics { contentDescription = "新建项目会话" }
                    .clip(CircleShape)
                    .background(tokens.subtleFill)
                    .clickable(onClick = onNewConversationInProject),
                contentAlignment = Alignment.Center
            ) {
                AgyGlyph(kind = AgyIconKind.COMPOSE, size = 15.dp, tint = tokens.secondaryText, strokeWidth = 1.75f)
            }

            // 项目管理菜单
            Box {
                Box(
                    modifier = Modifier
                        .size(48.dp).semantics { contentDescription = "项目选项" }
                        .clip(CircleShape)
                        .clickable { showProjectMenu = true },
                    contentAlignment = Alignment.Center
                ) {
                    AgyGlyph(kind = AgyIconKind.MORE_DOTS, size = 16.dp, tint = tokens.tertiaryText, strokeWidth = 1.75f)
                }
                ExpressiveMenu(
                    expanded = showProjectMenu,
                    onDismissRequest = { showProjectMenu = false }
                ) {
                    ExpressiveMenuItem(
                        text = { Text("项目详情与全部会话") },
                        leadingIcon = { Icon(Icons.Rounded.ListAlt, null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            showProjectMenu = false
                            onOpenProjectDetail()
                        }
                    )
                    if (project.hasValidFolder) {
                        ExpressiveMenuItem(
                            text = { Text("浏览项目代码文件") },
                            leadingIcon = { Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                showProjectMenu = false
                                onBrowseProjectFiles()
                            }
                        )
                    }
                    ExpressiveMenuItem(
                        text = { Text("在此项目新建会话") },
                        leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            showProjectMenu = false
                            onNewConversationInProject()
                        }
                    )
                    HorizontalDivider()
                    ExpressiveMenuItem(
                        text = { Text("编辑项目设置") },
                        leadingIcon = { Icon(Icons.Rounded.Edit, null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            showProjectMenu = false
                            onEditProject()
                        }
                    )
                    ExpressiveMenuItem(
                        text = { Text("移除项目", color = AntigravityColors.DangerRed) },
                        leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = AntigravityColors.DangerRed, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            showProjectMenu = false
                            onDeleteProject()
                        }
                    )
                }
            }

            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = tokens.tertiaryText,
                modifier = Modifier
                    .size(17.dp)
                    .rotate(chevronRot)
            )
        }

        // 展开后的项目内会话线程列表
        AnimatedVisibility(
            visible = isExpanded,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(thickness = 0.6.dp, color = tokens.cardBorder)
                if (visibleConvs.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp).clickable(onClick = onNewConversationInProject)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AgyGlyph(kind = AgyIconKind.PLUS, size = 13.dp, tint = tokens.accentText, strokeWidth = 1.85f)
                        Text("在此工作区新建第一条会话", fontSize = 13.sp, color = tokens.secondaryText)
                    }
                } else {
                    visibleConvs.forEachIndexed { idx, conv ->
                        SwipeableConversationItem(
                            conv = conv,
                            appState = appState,
                            showProjectBadge = false,
                            menuExpanded = menuTargetConvId == conv.id,
                            onSetMenuExpanded = { open -> onSetMenuTarget(if (open) conv.id else null) },
                            onOpenConversation = { onOpenConversation(conv) },
                            onStartRename = { onStartRenameConv(conv) },
                            onRequestDelete = { onRequestDeleteConv(conv) }
                        )
                        if (idx < visibleConvs.lastIndex || hasMoreInProject) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 15.dp),
                                thickness = 0.6.dp,
                                color = tokens.cardBorder
                            )
                        }
                    }
                    if (hasMoreInProject) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp).clickable(onClick = onOpenProjectDetail)
                                .padding(horizontal = 15.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "查看该项目全部 $allConvsCount 个会话",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = tokens.accentText
                            )
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = tokens.accentText, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalWorkspaceCard(
    conversations: List<RemoteConversation>,
    isExpanded: Boolean,
    appState: AppState,
    menuTargetConvId: String?,
    onSetMenuTarget: (String?) -> Unit,
    onToggleExpand: () -> Unit,
    onOpenConversation: (RemoteConversation) -> Unit,
    onNewGlobalConversation: () -> Unit,
    onOpenGlobalDetail: () -> Unit,
    onStartRenameConv: (RemoteConversation) -> Unit,
    onRequestDeleteConv: (RemoteConversation) -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val shape = groupedShape(true, true)
    val chevronRot by animateFloatAsState(
        targetValue = if (isExpanded) 90f else 0f,
        animationSpec = tween(180),
        label = "global_chevron"
    )
    val preview = conversations.take(6)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.cardSurface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp).clickable(onClick = onToggleExpand)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(tokens.subtleFill),
                contentAlignment = Alignment.Center
            ) {
                AgyGlyph(kind = AgyIconKind.GLOBAL_ORBIT, size = 17.dp, tint = tokens.secondaryText, strokeWidth = 1.7f)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("全局工作区", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = tokens.primaryText)
                Text("${conversations.size} 个独立对话", fontSize = 11.5.sp, color = tokens.tertiaryText)
            }
            Box(
                modifier = Modifier
                    .size(48.dp).semantics { contentDescription = "新建全局会话" }
                    .clip(CircleShape)
                    .background(tokens.subtleFill)
                    .clickable(onClick = onNewGlobalConversation),
                contentAlignment = Alignment.Center
            ) {
                AgyGlyph(kind = AgyIconKind.COMPOSE, size = 15.dp, tint = tokens.secondaryText, strokeWidth = 1.75f)
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = tokens.tertiaryText,
                modifier = Modifier
                    .size(17.dp)
                    .rotate(chevronRot)
            )
        }

        AnimatedVisibility(
            visible = isExpanded,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(thickness = 0.6.dp, color = tokens.cardBorder)
                if (preview.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp).clickable(onClick = onNewGlobalConversation)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AgyGlyph(kind = AgyIconKind.PLUS, size = 13.dp, tint = tokens.accentText, strokeWidth = 1.85f)
                        Text("发起一条不绑定目录的独立对话", fontSize = 13.sp, color = tokens.secondaryText)
                    }
                } else {
                    preview.forEachIndexed { idx, conv ->
                        SwipeableConversationItem(
                            conv = conv,
                            appState = appState,
                            showProjectBadge = false,
                            menuExpanded = menuTargetConvId == conv.id,
                            onSetMenuExpanded = { open -> onSetMenuTarget(if (open) conv.id else null) },
                            onOpenConversation = { onOpenConversation(conv) },
                            onStartRename = { onStartRenameConv(conv) },
                            onRequestDelete = { onRequestDeleteConv(conv) }
                        )
                        if (idx < preview.lastIndex || conversations.size > preview.size) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 15.dp),
                                thickness = 0.6.dp,
                                color = tokens.cardBorder
                            )
                        }
                    }
                    if (conversations.size > preview.size) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp).clickable(onClick = onOpenGlobalDetail)
                                .padding(horizontal = 15.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "查看全部 ${conversations.size} 个全局对话",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = tokens.accentText
                            )
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = tokens.accentText, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConversationGroupCard(
    title: String,
    count: Int,
    titleColor: Color,
    conversations: List<RemoteConversation>,
    appState: AppState,
    showProjectBadge: Boolean,
    menuTargetConvId: String?,
    onSetMenuTarget: (String?) -> Unit,
    onOpenConversation: (RemoteConversation) -> Unit,
    onStartRename: (RemoteConversation) -> Unit,
    onRequestDelete: (RemoteConversation) -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val shape = groupedShape(true, true)
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(text = title, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = titleColor)
            Text(text = "· $count", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = tokens.tertiaryText)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            conversations.forEachIndexed { idx, conv ->
                key(conv.id) {
                    Box(Modifier.clip(groupedShape(idx == 0, idx == conversations.lastIndex))) {
                        SwipeableConversationItem(
                            conv = conv,
                            appState = appState,
                            showProjectBadge = showProjectBadge,
                            menuExpanded = menuTargetConvId == conv.id,
                            onSetMenuExpanded = { open -> onSetMenuTarget(if (open) conv.id else null) },
                            onOpenConversation = { onOpenConversation(conv) },
                            onStartRename = { onStartRename(conv) },
                            onRequestDelete = { onRequestDelete(conv) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun SwipeableConversationItem(
    conv: RemoteConversation,
    appState: AppState,
    showProjectBadge: Boolean,
    menuExpanded: Boolean,
    onSetMenuExpanded: (Boolean) -> Unit,
    onOpenConversation: () -> Unit,
    onStartRename: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val scope = rememberCoroutineScope()
    val latestConv by rememberUpdatedState(conv)
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> {
                    val cur = latestConv
                    scope.launch { appState.updateConversationAnnotations(cur.id, pinned = !cur.isPinned) }
                    false
                }
                SwipeToDismissBoxValue.EndToStart -> {
                    val cur = latestConv
                    scope.launch { appState.updateConversationAnnotations(cur.id, archived = !cur.isArchived) }
                    false
                }
                SwipeToDismissBoxValue.Settled -> false
            }
        }
    )

    Box {
        SwipeToDismissBox(
            state = dismissState,
            backgroundContent = {
                val dir = dismissState.dismissDirection
                val bgColor by animateColorAsState(
                    targetValue = when (dir) {
                        SwipeToDismissBoxValue.StartToEnd -> MaterialTheme.colorScheme.primary
                        SwipeToDismissBoxValue.EndToStart -> MaterialTheme.colorScheme.tertiary
                        else -> tokens.cardSurface
                    },
                    animationSpec = ExpressiveMotion.effects(),
                label = "swipe_bg"
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(bgColor)
                        .padding(horizontal = 18.dp),
                    contentAlignment = if (dir == SwipeToDismissBoxValue.StartToEnd) Alignment.CenterStart else Alignment.CenterEnd
                ) {
                    if (dir == SwipeToDismissBoxValue.StartToEnd) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(Icons.Rounded.PushPin, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
                            Text(if (conv.isPinned) "取消置顶" else "置顶", color = MaterialTheme.colorScheme.onPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    } else if (dir == SwipeToDismissBoxValue.EndToStart) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(
                                imageVector = if (conv.isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(if (conv.isArchived) "恢复" else "归档", color = MaterialTheme.colorScheme.onTertiary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        ) {
            WeChatStyleConversationRow(
                conversation = conv,
                projectName = appState.projectDisplayName(conv),
                needsAttentionOverride = appState.isConversationNeedingAttention(conv),
                showProjectBadge = showProjectBadge,
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.combinedClickable(
                    onClick = onOpenConversation,
                    onLongClickLabel = "会话选项",
                    onLongClick = { onSetMenuExpanded(true) }
                )
            )
        }

        ExpressiveMenu(
            expanded = menuExpanded,
            onDismissRequest = { onSetMenuExpanded(false) }
        ) {
            ExpressiveMenuItem(
                text = { Text("重命名") },
                leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, null) },
                onClick = {
                    onSetMenuExpanded(false)
                    onStartRename()
                }
            )
            ExpressiveMenuItem(
                text = { Text(if (conv.isPinned) "取消置顶" else "置顶会话") },
                leadingIcon = { Icon(Icons.Rounded.PushPin, null) },
                onClick = {
                    onSetMenuExpanded(false)
                    scope.launch { appState.updateConversationAnnotations(conv.id, pinned = !conv.isPinned) }
                }
            )
            ExpressiveMenuItem(
                text = { Text(if (conv.isStarred) "取消星标" else "添加星标") },
                leadingIcon = { Icon(if (conv.isStarred) Icons.Rounded.StarOutline else Icons.Rounded.Star, null) },
                onClick = {
                    onSetMenuExpanded(false)
                    scope.launch { appState.updateConversationAnnotations(conv.id, starred = !conv.isStarred) }
                }
            )
            ExpressiveMenuItem(
                text = { Text(if (conv.isArchived) "取消归档" else "归档会话") },
                leadingIcon = { Icon(Icons.Rounded.Archive, null) },
                onClick = {
                    onSetMenuExpanded(false)
                    scope.launch { appState.updateConversationAnnotations(conv.id, archived = !conv.isArchived) }
                }
            )
            HorizontalDivider()
            ExpressiveMenuItem(
                text = { Text("永久删除", color = AntigravityColors.DangerRed) },
                leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = AntigravityColors.DangerRed) },
                onClick = {
                    onSetMenuExpanded(false)
                    onRequestDelete()
                }
            )
        }
    }
}

@Composable
private fun LoadMoreConversationsFooter(
    isLoading: Boolean,
    onLoadMore: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        if (isLoading) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = tokens.accentColor)
                Text("正在加载更多会话…", fontSize = 13.sp, color = tokens.secondaryText)
            }
        } else {
            TextButton(onClick = onLoadMore) {
                Text("加载更多历史会话", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = tokens.accentColor)
            }
        }
    }
}

@Composable
private fun EmptyStatusBox(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    actionText: String?,
    onAction: (() -> Unit)?
) {
    val tokens = LocalSurfaceTokens.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp)
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        icon()
        Text(
            text = title,
            fontSize = 16.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = tokens.primaryText,
            modifier = Modifier.padding(top = 12.dp)
        )
        Text(
            text = subtitle,
            fontSize = 13.sp,
            color = tokens.secondaryText,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp, bottom = 16.dp)
        )
        if (!actionText.isNullOrBlank() && onAction != null) {
            Button(
                onClick = onAction,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = tokens.primaryActionBg,
                    contentColor = tokens.primaryActionContent
                )
            ) {
                Text(actionText, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
