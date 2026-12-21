package com.antigravity.remote.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SubdirectoryArrowLeft
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import com.antigravity.remote.ui.components.ExpressiveMenu
import com.antigravity.remote.ui.components.ExpressiveMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.antigravity.remote.ui.components.PredictiveBackFullscreenDialog
import com.antigravity.remote.model.FsBrowseResponse
import com.antigravity.remote.model.ProjectSummary
import com.antigravity.remote.model.RemoteConversation
import com.antigravity.remote.model.TokenNumberFormatter
import com.antigravity.remote.state.AppState
import com.antigravity.remote.ui.components.dismissKeyboardOnScrollOrBlankTap
import com.antigravity.remote.ui.markdown.FilePreviewTarget
import com.antigravity.remote.ui.markdown.FileReferenceCodec
import com.antigravity.remote.ui.markdown.FileTypeMicroIcon
import com.antigravity.remote.ui.theme.AmbientCanvasBackground
import com.antigravity.remote.ui.theme.AntigravityColors
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import com.antigravity.remote.ui.theme.groupedShape
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 「项目」一等公民主页面（列表 + 详情 + 新建/编辑 + Mac / Win 远程目录浏览器 + 代码文件树浏览）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectsScreen(
    appState: AppState,
    onOpenProjectDetail: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalSurfaceTokens.current
    val scope = rememberCoroutineScope()
    var searchQuery by remember { mutableStateOf("") }
    var isRefreshing by remember { mutableStateOf(false) }
    var showCreateSheet by remember { mutableStateOf(false) }
    var editingProject by remember { mutableStateOf<ProjectSummary?>(null) }
    var deletingProject by remember { mutableStateOf<ProjectSummary?>(null) }
    var showSidecars by remember { mutableStateOf(false) }
    var sidecarProjects by remember { mutableStateOf<List<ProjectSummary>>(emptyList()) }

    LaunchedEffect(appState.selectedHostId, appState.directHealth.isConnected) {
        if (appState.directHealth.isConnected) {
            appState.refreshProjects(force = false)
        }
    }

    // 处理从对话页跳来的目标项目
    LaunchedEffect(appState.pendingNavigationProjectId) {
        val targetId = appState.pendingNavigationProjectId
        if (!targetId.isNullOrBlank()) {
            appState.pendingNavigationProjectId = null
            onOpenProjectDetail(targetId)
        }
    }

    val query = searchQuery.trim().lowercase(Locale.US)
    val globalProj = appState.globalProject
    val filteredUserProjects = remember(appState.userProjects, query) {
        if (query.isEmpty()) appState.userProjects
        else appState.userProjects.filter { p ->
            p.name.lowercase(Locale.US).contains(query) ||
                p.primaryDisplayPath.lowercase(Locale.US).contains(query)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        AmbientCanvasBackground()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
        ) {
            // 顶栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "项目",
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = tokens.primaryText
                    )
                    Text(
                        text = "${appState.userProjects.size} 个本地项目 · 与桌面端实时同步",
                        fontSize = 12.5.sp,
                        color = tokens.secondaryText
                    )
                }

                IconButton(
                    onClick = {
                        scope.launch {
                            isRefreshing = true
                            appState.refreshProjects(force = true)
                            appState.refreshConversations(includeArchived = true, silent = true)
                            isRefreshing = false
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新项目",
                        tint = tokens.secondaryText
                    )
                }

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(tokens.primaryActionBg)
                        .clickable { showCreateSheet = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "新建项目",
                        tint = tokens.primaryActionContent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // 搜索栏（与会话页统一圆角卡面搜索样式）
            val projectSearchShape = RoundedCornerShape(14.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(projectSearchShape)
                    .background(tokens.cardSurface)
                    .border(0.7.dp, tokens.cardBorder, projectSearchShape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = tokens.tertiaryText,
                    modifier = Modifier.size(18.dp)
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text("搜索项目名称或路径", fontSize = 14.sp, color = tokens.tertiaryText)
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = TextStyle(color = tokens.primaryText, fontSize = 14.sp),
                        cursorBrush = SolidColor(tokens.accentColor),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "清空",
                        tint = tokens.secondaryText,
                        modifier = Modifier
                            .size(48.dp)
                            .clickable { searchQuery = "" }.padding(13.dp)
                    )
                }
            }

            PullToRefreshBox(
                isRefreshing = isRefreshing || (appState.isLoadingProjects && appState.projects.isEmpty()),
                onRefresh = {
                    scope.launch {
                        isRefreshing = true
                        appState.refreshProjects(force = true)
                        appState.refreshConversations(includeArchived = true, silent = true)
                        isRefreshing = false
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .dismissKeyboardOnScrollOrBlankTap()
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 10.dp,
                        bottom = 112.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    // 置顶全局工作区
                    if (globalProj != null && (query.isEmpty() || "全局工作区".contains(query))) {
                        item(key = globalProj.id) {
                            ProjectSummaryCard(
                                project = globalProj,
                                onClick = { onOpenProjectDetail(globalProj.id) },
                                onEdit = null,
                                onDelete = null
                            )
                        }
                    }

                    if (filteredUserProjects.isNotEmpty()) {
                        item(key = "section_user_projects") {
                            Text(
                                text = "本地工作区项目",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.secondaryText,
                                modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp)
                            )
                        }
                        itemsIndexed(filteredUserProjects, key = { _, project -> project.id }) { index, proj ->
                            ProjectSummaryCard(
                                project = proj,
                            first = index == 0,
                            last = index == filteredUserProjects.lastIndex,
                                onClick = { onOpenProjectDetail(proj.id) },
                                onEdit = { editingProject = proj },
                                onDelete = { deletingProject = proj }
                            )
                        }
                    } else if (!appState.isLoadingProjects) {
                        item(key = "empty_projects") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(tokens.cardSurface)
                                    .border(0.75.dp, tokens.cardBorder, RoundedCornerShape(18.dp))
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FolderOpen,
                                    contentDescription = null,
                                    tint = tokens.tertiaryText,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = if (query.isNotEmpty()) "没有匹配的项目" else "暂未发现本地项目",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = tokens.primaryText
                                )
                                Text(
                                    text = appState.projectsError ?: "你可以直接关联 Mac / Win 上的现有代码目录或新建项目目录。",
                                    fontSize = 13.sp,
                                    color = tokens.secondaryText
                                )
                                if (query.isEmpty()) {
                                    Button(
                                        onClick = { showCreateSheet = true },
                                        shape = CircleShape,
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                                    ) {
                                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("新建项目", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }

                    // 折叠的系统/自动化 Sidecar 项目区
                    item(key = "sidecar_toggle") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .heightIn(min = 48.dp).clickable {
                                    showSidecars = !showSidecars
                                    if (showSidecars && sidecarProjects.isEmpty()) {
                                        scope.launch {
                                            try {
                                                // 复用 AppState 单例客户端拉取含 sidecar 列表
                                                sidecarProjects = appState.fetchSidecarProjects()
                                            } catch (e: Exception) {
                                                if (e is CancellationException) throw e
                                            }
                                        }
                                    }
                                }
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "系统与自动化项目",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = tokens.tertiaryText
                            )
                            Icon(
                                imageVector = if (showSidecars) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = tokens.tertiaryText,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    if (showSidecars && sidecarProjects.isNotEmpty()) {
                        items(sidecarProjects, key = { "sc_${it.id}" }) { sc ->
                            ProjectSummaryCard(
                                project = sc,
                                onClick = { onOpenProjectDetail(sc.id) },
                                onEdit = null,
                                onDelete = null
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateSheet) {
        ProjectEditorSheet(
            appState = appState,
            existingProject = null,
            onDismiss = { showCreateSheet = false },
            onSaved = { created ->
                showCreateSheet = false
                onOpenProjectDetail(created.id)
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

    deletingProject?.let { proj ->
        AlertDialog(
            onDismissRequest = { deletingProject = null },
            title = { Text("移除项目「${proj.name}」？") },
            text = {
                Text("仅会从 Antigravity 移除该项目配置记录，不会删除 Mac / Win 上的任何本地代码或文件。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = proj.id
                        deletingProject = null
                        scope.launch { appState.deleteProject(id) }
                    }
                ) {
                    Text("移除记录", color = AntigravityColors.DangerRed, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingProject = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun ProjectSummaryCard(
    project: ProjectSummary,
    onClick: () -> Unit,
    onEdit: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    first: Boolean = true,
    last: Boolean = true
) {
    val tokens = LocalSurfaceTokens.current
    var showMenu by remember { mutableStateOf(false) }
    val shape = groupedShape(first, last)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (onEdit == null) MaterialTheme.colorScheme.surfaceContainer else tokens.cardSurface)
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        when {
                            project.isGlobal -> if (tokens.isDark) tokens.accentSubtleBg else AntigravityColors.BrandCyan.copy(alpha = 0.14f)
                            project.isSidecar -> tokens.subtleFill
                            else -> tokens.accentSubtleBg
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (project.isGlobal) Icons.Rounded.Public else Icons.Rounded.Folder,
                    contentDescription = null,
                    tint = when {
                        project.isGlobal -> if (tokens.isDark) tokens.accentColor else AntigravityColors.BrandCyan
                        project.isSidecar -> tokens.secondaryText
                        else -> tokens.accentColor
                    },
                    modifier = Modifier.size(21.dp)
                )
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = project.name,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.primaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (project.runningConversationCount > 0) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(AntigravityColors.OnlineGreen.copy(alpha = 0.15f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(AntigravityColors.OnlineGreen)
                            )
                            Text(
                                text = "${project.runningConversationCount} 运行中",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AntigravityColors.OnlineGreen
                            )
                        }
                    }
                }
                if (project.primaryDisplayPath.isNotBlank()) {
                    Text(
                        text = project.primaryDisplayPath,
                        fontSize = 12.sp,
                        fontFamily = if (project.isGlobal) FontFamily.Default else FontFamily.Monospace,
                        color = tokens.tertiaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (onEdit != null || onDelete != null) {
                Box {
                    IconButton(onClick = { showMenu = true }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "更多", tint = tokens.tertiaryText, modifier = Modifier.size(18.dp))
                    }
                    ExpressiveMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        onEdit?.let {
                            ExpressiveMenuItem(
                                text = { Text("编辑项目") },
                                leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    it()
                                }
                            )
                        }
                        onDelete?.let {
                            ExpressiveMenuItem(
                                destructive = true,
                                text = { Text("移除项目记录") },
                                leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    it()
                                }
                            )
                        }
                    }
                }
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = tokens.tertiaryText,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // 指标行：对话数、Token 用量、Git 分支
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ProjectMetaChip(text = "${project.activeConversationCount} 活跃 / ${project.conversationCount} 会话")
            if (project.totalTokens > 0L) {
                ProjectMetaChip(text = "${TokenNumberFormatter.chinese(project.totalTokens)} Token")
            }
            project.primaryGitBranch?.let { branch ->
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.11f))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AccountTree,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = branch,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun ProjectMetaChip(text: String) {
    val tokens = LocalSurfaceTokens.current
    Text(
        text = text,
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        color = tokens.secondaryText,
        modifier = Modifier
            .clip(CircleShape)
            .background(tokens.subtleFill)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

// MARK: - 项目详情页

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectDetailScreen(
    appState: AppState,
    projectId: String,
    onBack: () -> Unit,
    onOpenConversation: (RemoteConversation) -> Unit,
    onNewConversation: (String?) -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val scope = rememberCoroutineScope()
    val menu = remember(projectId) { ConversationMenuState() }
    val project = appState.project(projectId)
    var showFileBrowser by remember { mutableStateOf(false) }
    var showEditSheet by remember { mutableStateOf(false) }
    var previewFileTarget by remember { mutableStateOf<FilePreviewTarget?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var showArchived by remember { mutableStateOf(false) }

    val projectConversations = remember(appState.conversations, projectId, searchQuery, showArchived) {
        val q = searchQuery.trim().lowercase(Locale.US)
        appState.conversations
            .filter { conv ->
                conv.projectIdOrGlobal == projectId && (showArchived || !conv.isArchived)
            }
            .filter { conv ->
                q.isEmpty() || conv.displayTitle.lowercase(Locale.US).contains(q)
            }
            .sortedWith(
                compareByDescending<RemoteConversation> { it.needsDecision }
                    .thenByDescending { it.isLiveOrStandby }
                    .thenByDescending { it.isPinned }
                    .thenByDescending { it.updatedEpochMs ?: 0L }
            )
    }

    LaunchedEffect(projectId) {
        appState.refreshProjects(force = false)
        appState.refreshConversations(includeArchived = true, silent = true)
    }

    Scaffold(
        containerColor = tokens.canvasBackground,
        topBar = {
            TopAppBar(
                windowInsets = TopAppBarDefaults.windowInsets,
                title = {
                    Text(
                        text = project?.name ?: appState.projectDisplayName(projectId),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (project != null && !project.isGlobal && !project.isSidecar) {
                        IconButton(onClick = { showEditSheet = true }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "编辑项目")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding).consumeWindowInsets(innerPadding).imePadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            // 头部项目信息卡
            item(key = "project_header") {
                val shape = RoundedCornerShape(18.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(tokens.cardSurface)
                        .border(0.75.dp, tokens.cardBorder, shape)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (project != null) {
                        if (project.folders.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                project.folders.forEach { folder ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Folder,
                                            contentDescription = null,
                                            tint = if (folder.exists) MaterialTheme.colorScheme.primary else AntigravityColors.WarningAmber,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = folder.displayPath,
                                            fontSize = 12.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = tokens.secondaryText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        folder.gitBranch?.let { br ->
                                            Text(
                                                text = br,
                                                fontSize = 11.sp,
                                                fontFamily = FontFamily.Monospace,
                                                color = tokens.accentColor
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = "全局工作区 · 存放未绑定本地文件夹的通用会话",
                                fontSize = 13.sp,
                                color = tokens.secondaryText
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ProjectMetaChip("${projectConversations.size} 个会话")
                            if (project.totalTokens > 0L) {
                                ProjectMetaChip("${TokenNumberFormatter.chinese(project.totalTokens)} Token")
                            }
                            if (project.runningConversationCount > 0) {
                                ProjectMetaChip("${project.runningConversationCount} 运行中")
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            Text(
                                text = if (showArchived) "隐藏归档" else "含归档",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (showArchived) tokens.accentText else tokens.secondaryText,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (showArchived) tokens.accentSubtleBg else tokens.subtleFill)
                                    .heightIn(min = 48.dp).clickable { showArchived = !showArchived }
                                    .padding(horizontal = 8.dp, vertical = 14.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { onNewConversation(projectId) },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = tokens.primaryActionBg,
                                contentColor = tokens.primaryActionContent
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("新建对话", fontWeight = FontWeight.SemiBold)
                        }

                        if (project?.hasValidFolder == true) {
                            FilledTonalButton(
                                onClick = { showFileBrowser = true },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("浏览文件", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // 项目内搜索（统一圆角卡面搜索样式）
            item(key = "project_search") {
                val detailSearchShape = RoundedCornerShape(14.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(detailSearchShape)
                        .background(tokens.cardSurface)
                        .border(0.7.dp, tokens.cardBorder, detailSearchShape)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = tokens.tertiaryText,
                        modifier = Modifier.size(18.dp)
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text("搜索该项目下的对话", fontSize = 14.sp, color = tokens.tertiaryText)
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = TextStyle(color = tokens.primaryText, fontSize = 14.sp),
                            cursorBrush = SolidColor(tokens.accentColor),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "清空",
                            tint = tokens.secondaryText,
                            modifier = Modifier
                                .size(48.dp)
                                .clickable { searchQuery = "" }.padding(13.dp)
                        )
                    }
                }
            }

            if (projectConversations.isEmpty()) {
                item(key = "empty_conv") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (searchQuery.isNotBlank()) "未找到匹配的对话" else "该项目下暂无对话，点击上方「新建对话」开始",
                            fontSize = 13.5.sp,
                            color = tokens.secondaryText
                        )
                    }
                }
            } else {
                itemsIndexed(projectConversations, key = { _, conversation -> conversation.id }) { index, conv ->
                    val cardShape = groupedShape(index == 0, index == projectConversations.lastIndex)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(cardShape)
                    ) {
                        SwipeableConversationItem(
                            conv = conv,
                            appState = appState,
                            showProjectBadge = false,
                            section = "detail:$projectId",
                            menu = menu,
                            onOpenConversation = { onOpenConversation(conv) }
                        )
                    }
                }
            }
        }
    }

    ConversationActionDialogs(appState, menu)

    if (showFileBrowser && project?.primaryPath != null) {
        ProjectFileBrowserSheet(
            appState = appState,
            projectTitle = project.name,
            rootPath = project.primaryPath,
            onOpenFile = { target ->
                previewFileTarget = target
            },
            onDismiss = { showFileBrowser = false }
        )
    }

    previewFileTarget?.let { target ->
        FilePreviewSheet(
            target = target,
            appState = appState,
            onOpenNestedFile = { nested -> previewFileTarget = nested },
            onDismiss = { previewFileTarget = null }
        )
    }

    if (showEditSheet && project != null) {
        ProjectEditorSheet(
            appState = appState,
            existingProject = project,
            onDismiss = { showEditSheet = false },
            onSaved = { showEditSheet = false }
        )
    }
}

// MARK: - 新建 / 编辑项目 Sheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectEditorSheet(
    appState: AppState,
    existingProject: ProjectSummary?,
    onDismiss: () -> Unit,
    onSaved: (ProjectSummary) -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var name by remember { mutableStateOf(existingProject?.name.orEmpty()) }
    var folderPath by remember {
        mutableStateOf(
            existingProject?.primaryPath ?: appState.defaultProjectDir
        )
    }
    var createDirIfMissing by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var showDirectoryPicker by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tokens.cardSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = if (existingProject == null) "新建项目" else "编辑项目",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = tokens.primaryText
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("项目名称") },
                placeholder = { Text("例如：Anti Gravity Remote") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = folderPath,
                    onValueChange = { folderPath = it },
                    label = { Text("Mac / Win 本地项目目录") },
                    placeholder = { Text("/Users/.../MyProject") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = { showDirectoryPicker = true },
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("浏览 Mac / Win 文件夹并选择…")
                }
            }

            if (existingProject == null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("若目录不存在则自动创建", fontSize = 14.sp, color = tokens.primaryText)
                        Text("将在 Mac / Win 上自动创建目标文件夹", fontSize = 12.sp, color = tokens.secondaryText)
                    }
                    Switch(checked = createDirIfMissing, onCheckedChange = { createDirIfMissing = it })
                }
            }

            if (!errorMsg.isNullOrBlank()) {
                Text(errorMsg!!, fontSize = 13.sp, color = AntigravityColors.DangerRed)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("取消")
                }
                Button(
                    enabled = !submitting && name.trim().isNotEmpty() && folderPath.trim().isNotEmpty(),
                    onClick = {
                        submitting = true
                        errorMsg = null
                        scope.launch {
                            val res = if (existingProject == null) {
                                appState.createProject(
                                    name = name.trim(),
                                    folderPaths = listOf(folderPath.trim()),
                                    createDirectory = createDirIfMissing
                                )
                            } else {
                                appState.updateProject(
                                    projectId = existingProject.id,
                                    name = name.trim(),
                                    folderPaths = listOf(folderPath.trim())
                                )
                            }
                            submitting = false
                            res.onSuccess { onSaved(it) }
                                .onFailure { errorMsg = it.message ?: "保存项目失败" }
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.primaryActionBg,
                        contentColor = tokens.primaryActionContent
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    if (submitting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = tokens.primaryActionContent)
                    } else {
                        Text(if (existingProject == null) "创建项目" else "保存修改", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    if (showDirectoryPicker) {
        RemoteDirectoryPickerSheet(
            appState = appState,
            initialPath = folderPath.ifBlank { null },
            onSelectDirectory = { pickedPath ->
                folderPath = pickedPath
                if (name.isBlank()) {
                    name = pickedPath.trimEnd('/').substringAfterLast('/')
                }
                showDirectoryPicker = false
            },
            onDismiss = { showDirectoryPicker = false }
        )
    }
}

// MARK: - Mac / Win 远程目录选择器（新建/编辑项目用）

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteDirectoryPickerSheet(
    appState: AppState,
    initialPath: String? = null,
    onSelectDirectory: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val scope = rememberCoroutineScope()
    var currentPath by remember { mutableStateOf(initialPath) }
    var browseState by remember { mutableStateOf<FsBrowseResponse?>(null) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var showMkdirDialog by remember { mutableStateOf(false) }
    var newDirName by remember { mutableStateOf("") }
    var requestSeq by remember { mutableLongStateOf(0L) }
    var activeLoadJob by remember { mutableStateOf<Job?>(null) }

    fun loadDir(path: String?) {
        activeLoadJob?.cancel()
        val mySeq = ++requestSeq
        activeLoadJob = scope.launch {
            loading = true
            errorMsg = null
            try {
                val res = appState.browseRemoteDirectory(path = path, dirsOnly = true, showHidden = false)
                if (mySeq != requestSeq) return@launch
                browseState = res
                currentPath = res.currentPath
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (mySeq == requestSeq) {
                    errorMsg = e.message ?: "读取目录失败"
                }
            } finally {
                if (mySeq == requestSeq) {
                    loading = false
                }
            }
        }
    }

    LaunchedEffect(Unit) { loadDir(initialPath) }

    PredictiveBackFullscreenDialog(
        onDismissRequest = onDismiss
    ) {
        Scaffold(
            containerColor = tokens.canvasBackground,
            topBar = {
                TopAppBar(
                    windowInsets = TopAppBarDefaults.windowInsets,
                    title = { Text("选择 Mac / Win 目录", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, contentDescription = "关闭") }
                    },
                    actions = {
                        IconButton(
                            enabled = !currentPath.isNullOrBlank(),
                            onClick = {
                                newDirName = ""
                                showMkdirDialog = true
                            }
                        ) {
                            Icon(Icons.Rounded.CreateNewFolder, contentDescription = "新建文件夹")
                        }
                        TextButton(
                            enabled = !currentPath.isNullOrBlank(),
                            onClick = { currentPath?.let(onSelectDirectory) }
                        ) {
                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("选定当前", fontWeight = FontWeight.SemiBold)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding).consumeWindowInsets(innerPadding)
            ) {
                // 快捷根目录条
                browseState?.quickRoots?.takeIf { it.isNotEmpty() }?.let { roots ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        roots.forEach { root ->
                            val selected = root.path == currentPath
                            Text(
                                text = root.label,
                                fontSize = 12.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) MaterialTheme.colorScheme.primary else tokens.primaryText,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else tokens.subtleFill)
                                    .heightIn(min = 48.dp).clickable { loadDir(root.path) }
                                    .padding(horizontal = 12.dp, vertical = 14.dp)
                            )
                        }
                    }
                }

                // 可点击横向面包屑路径条 + 返回上级
                PathBreadcrumbBar(
                    fullPath = browseState?.currentPath ?: currentPath.orEmpty(),
                    parentPath = browseState?.parentPath,
                    stopAtRoot = null,
                    onNavigate = { target -> loadDir(target) }
                )
                HorizontalDivider(color = tokens.cardBorder)

                when {
                    loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }

                    errorMsg != null -> Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(errorMsg!!, fontSize = 14.sp, color = AntigravityColors.DangerRed)
                    }

                    else -> {
                        val entries = browseState?.entries.orEmpty()
                        if (entries.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("该目录下暂无子文件夹", fontSize = 13.5.sp, color = tokens.secondaryText)
                            }
                        } else {
                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                items(entries, key = { "${it.name}|${it.path}" }) { entry ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp).clickable { loadDir(entry.path) }
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Folder,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = entry.name,
                                            fontSize = 14.5.sp,
                                            color = tokens.primaryText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = tokens.tertiaryText,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.5f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMkdirDialog && !currentPath.isNullOrBlank()) {
        AlertDialog(
            onDismissRequest = { showMkdirDialog = false },
            title = { Text("新建文件夹") },
            text = {
                OutlinedTextField(
                    value = newDirName,
                    onValueChange = { newDirName = it },
                    placeholder = { Text("输入文件夹名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newDirName.trim().isNotEmpty(),
                    onClick = {
                        val parent = currentPath!!
                        val folderName = newDirName.trim()
                        showMkdirDialog = false
                        scope.launch {
                            try {
                                val created = appState.createRemoteDirectory(parent, folderName)
                                loadDir(created.path)
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                appState.showBanner("创建文件夹失败：${e.message ?: "网络异常"}")
                            }
                        }
                    }
                ) {
                    Text("创建并进入", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showMkdirDialog = false }) { Text("取消") }
            }
        )
    }
}

// MARK: - 项目代码文件树浏览器（点击直达 FilePreviewSheet）

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectFileBrowserSheet(
    appState: AppState,
    projectTitle: String,
    rootPath: String,
    onOpenFile: (FilePreviewTarget) -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val scope = rememberCoroutineScope()
    var currentPath by remember(rootPath) { mutableStateOf(rootPath) }
    var showHidden by remember { mutableStateOf(false) }
    var browseState by remember { mutableStateOf<FsBrowseResponse?>(null) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var requestSeq by remember { mutableLongStateOf(0L) }
    var activeLoadJob by remember { mutableStateOf<Job?>(null) }

    fun load(path: String, hidden: Boolean) {
        activeLoadJob?.cancel()
        val mySeq = ++requestSeq
        activeLoadJob = scope.launch {
            loading = true
            errorMsg = null
            try {
                val res = appState.browseRemoteDirectory(path = path, dirsOnly = false, showHidden = hidden)
                if (mySeq != requestSeq) return@launch
                browseState = res
                currentPath = res.currentPath
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (mySeq == requestSeq) {
                    errorMsg = e.message ?: "读取项目文件失败"
                }
            } finally {
                if (mySeq == requestSeq) {
                    loading = false
                }
            }
        }
    }

    LaunchedEffect(rootPath) { load(rootPath, showHidden) }

    PredictiveBackFullscreenDialog(
        onDismissRequest = {
            val parent = browseState?.parentPath
            if (!parent.isNullOrBlank() && currentPath.trimEnd('/') != rootPath.trimEnd('/')) {
                load(parent, showHidden)
            } else {
                onDismiss()
            }
        }
    ) {
        Scaffold(
            containerColor = tokens.canvasBackground,
            topBar = {
                TopAppBar(
                    windowInsets = TopAppBarDefaults.windowInsets,
                    title = {
                        Text(
                            text = "$projectTitle · 文件",
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, contentDescription = "关闭") }
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                val next = !showHidden
                                showHidden = next
                                load(currentPath, next)
                            }
                        ) {
                            Icon(
                                imageVector = if (showHidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                contentDescription = "显示隐藏文件",
                                tint = if (showHidden) MaterialTheme.colorScheme.primary else tokens.secondaryText
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding).consumeWindowInsets(innerPadding)
            ) {
                PathBreadcrumbBar(
                    fullPath = browseState?.currentPath ?: currentPath,
                    parentPath = browseState?.parentPath,
                    stopAtRoot = rootPath,
                    onNavigate = { target -> load(target, showHidden) }
                )
                HorizontalDivider(color = tokens.cardBorder)

                when {
                    loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }

                    errorMsg != null -> Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(errorMsg!!, fontSize = 14.sp, color = AntigravityColors.DangerRed)
                    }

                    else -> {
                        val entries = browseState?.entries.orEmpty()
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(entries, key = { "${it.name}|${it.path}" }) { entry ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp).clickable {
                                            if (entry.isDir) {
                                                load(entry.path, showHidden)
                                            } else {
                                                val ref = FileReferenceCodec.parseFileURI(entry.uri.ifBlank { entry.path })
                                                onOpenFile(
                                                    FilePreviewTarget(
                                                        uri = ref.cleanUri,
                                                        displayName = entry.name
                                                    )
                                                )
                                            }
                                        }
                                        .padding(horizontal = 16.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    if (entry.isDir) {
                                        Icon(
                                            imageVector = Icons.Rounded.Folder,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    } else {
                                        FileTypeMicroIcon(fileName = entry.name, size = 18.dp)
                                    }

                                    Text(
                                        text = entry.name,
                                        fontSize = 14.sp,
                                        color = tokens.primaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )

                                    if (entry.isDir) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = tokens.tertiaryText,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    } else if (entry.sizeBytes > 0L) {
                                        val sz = when {
                                            entry.sizeBytes >= 1024L * 1024L -> String.format(Locale.US, "%.1fM", entry.sizeBytes / (1024.0 * 1024.0))
                                            entry.sizeBytes >= 1024L -> String.format(Locale.US, "%.0fK", entry.sizeBytes / 1024.0)
                                            else -> "${entry.sizeBytes}B"
                                        }
                                        Text(sz, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace, color = tokens.tertiaryText)
                                    }
                                }
                                HorizontalDivider(color = tokens.cardBorder.copy(alpha = 0.45f))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 横向可点击路径面包屑条（与 iOS 目录浏览器 1:1 对齐） */
@Composable
private fun PathBreadcrumbBar(
    fullPath: String,
    parentPath: String?,
    stopAtRoot: String?,
    onNavigate: (String) -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val normalized = fullPath.trimEnd('/')
    val normalizedRoot = stopAtRoot?.trimEnd('/')
    val crumbs = remember(normalized, normalizedRoot) {
        if (normalized.isEmpty()) emptyList()
        else if (!normalizedRoot.isNullOrEmpty() && normalized.startsWith(normalizedRoot)) {
            val rootName = normalizedRoot.substringAfterLast('/').ifBlank { "/" }
            val rel = normalized.removePrefix(normalizedRoot).trimStart('/')
            val list = mutableListOf(rootName to normalizedRoot)
            if (rel.isNotEmpty()) {
                var acc = normalizedRoot
                rel.split('/').filter { it.isNotEmpty() }.forEach { part ->
                    acc = "$acc/$part"
                    list.add(part to acc)
                }
            }
            list
        } else {
            val parts = normalized.split('/').filter { it.isNotEmpty() }
            val list = mutableListOf("/" to "/")
            var acc = ""
            parts.forEach { part ->
                acc = "$acc/$part"
                list.add(part to acc)
            }
            list
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.subtleFill)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val canGoUp = !parentPath.isNullOrBlank() && (normalizedRoot == null || normalized != normalizedRoot)
        if (canGoUp) {
            Icon(
                imageVector = Icons.Rounded.SubdirectoryArrowLeft,
                contentDescription = "上级目录",
                tint = tokens.accentColor,
                modifier = Modifier
                    .size(48.dp)
                    .clickable { onNavigate(parentPath!!) }.padding(13.dp)
            )
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            crumbs.forEachIndexed { idx, (label, path) ->
                val isLast = idx == crumbs.lastIndex
                Text(
                    text = label,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isLast) tokens.primaryText else tokens.accentText,
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .heightIn(min = 48.dp).clickable(enabled = !isLast) { onNavigate(path) }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
                if (!isLast) {
                    Text(
                        text = "/",
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = tokens.tertiaryText
                    )
                }
            }
        }
    }
}
