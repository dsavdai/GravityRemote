package com.antigravity.remote.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.antigravity.remote.model.PendingComposerAttachment
import com.antigravity.remote.model.RemoteConversation
import com.antigravity.remote.state.AppState
import com.antigravity.remote.ui.components.MorphingComposerBar
import com.antigravity.remote.ui.components.dismissKeyboardOnScrollOrBlankTap
import com.antigravity.remote.ui.theme.AmbientCanvasBackground
import com.antigravity.remote.ui.theme.AntigravityAppIconBadge
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import kotlinx.coroutines.launch

/**
 * 原生直接发信息式「新对话」全屏界面：
 * 彻底取消表单与标题填写，进入即准备输入，发送瞬间自动创建会话并无缝衔接至实时对话。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewChatScreen(
    appState: AppState,
    initialProjectId: String? = null,
    onBack: () -> Unit,
    onCreated: (RemoteConversation) -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val scope = rememberCoroutineScope()

    var draft by remember { mutableStateOf("") }
    var pendingAttachments by remember { mutableStateOf<List<PendingComposerAttachment>>(emptyList()) }
    var selectedProjectId by remember(initialProjectId) {
        mutableStateOf(
            initialProjectId
                ?.takeIf { it.isNotBlank() && it != RemoteConversation.GLOBAL_PROJECT_ID }
                ?: appState.selectedConversationProjectFilter?.takeIf { it != RemoteConversation.GLOBAL_PROJECT_ID }
        )
    }
    var selectedModel by remember { mutableStateOf(appState.preferences.defaultModel) }
    var selectedPlanner by remember { mutableStateOf(appState.preferences.defaultOrchestratorPlanner) }
    var selectedEffort by remember {
        mutableStateOf(
            appState.preferences.defaultModel.clampedEffort(
                appState.preferences.defaultEffort,
                appState.preferences.defaultOrchestratorPlanner
            )
        )
    }
    var isSending by remember { mutableStateOf(false) }
    var showProjectPicker by remember { mutableStateOf(false) }
    var showCreateProjectSheet by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (appState.projects.isEmpty()) {
            appState.refreshProjects(force = false)
        }
    }

    val isGlobal = selectedProjectId.isNullOrBlank() || selectedProjectId == RemoteConversation.GLOBAL_PROJECT_ID
    val selectedProjectName = remember(selectedProjectId, appState.projects) {
        if (isGlobal) "全局工作区" else appState.projectDisplayName(selectedProjectId)
    }

    fun sendToCreateConversation() {
        val prompt = draft.trim()
        val files = pendingAttachments
        if ((prompt.isEmpty() && files.isEmpty()) || isSending) return
        draft = ""
        pendingAttachments = emptyList()
        isSending = true
        scope.launch {
            val created = appState.createConversation(
                title = null,
                projectId = selectedProjectId,
                model = selectedModel,
                effort = selectedModel.clampedEffort(selectedEffort, selectedPlanner),
                orchestratorPlanner = selectedPlanner,
                initialPrompt = prompt,
                initialAttachments = files
            )
            isSending = false
            if (created != null) {
                onCreated(created)
            } else {
                if (draft.isEmpty()) draft = prompt
                if (pendingAttachments.isEmpty()) pendingAttachments = files
            }
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            Column {
                TopAppBar(
                    windowInsets = TopAppBarDefaults.windowInsets,
                    title = {
                        Column(
                            modifier = Modifier.heightIn(min = 48.dp).clickable { showProjectPicker = true }
                        ) {
                            Text(
                                text = "新对话",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.primaryText,
                                maxLines = 1
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = if (isGlobal) Icons.Rounded.Public else Icons.Rounded.Folder,
                                    contentDescription = null,
                                    tint = if (isGlobal) tokens.tertiaryText else tokens.accentText,
                                    modifier = Modifier.size(11.5.dp)
                                )
                                Text(
                                    text = selectedProjectName,
                                    fontSize = 11.5.sp,
                                    color = tokens.secondaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = null,
                                    tint = tokens.tertiaryText,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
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
                HorizontalDivider(thickness = 0.6.dp, color = tokens.cardBorder)
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
            AmbientCanvasBackground()

            var composerCardHeight by remember { mutableStateOf(124.dp) }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding())
                    .consumeWindowInsets(PaddingValues(top = innerPadding.calculateTopPadding()))
                    .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
            ) {
                // 纯净空白对话区（零表单、零冗余说教文案），滑动或轻点空白处自动收起输入法
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = composerCardHeight)
                        .dismissKeyboardOnScrollOrBlankTap(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.padding(horizontal = 28.dp)
                    ) {
                        AntigravityAppIconBadge(size = 50.dp)

                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(tokens.cardSurface)
                                .border(0.7.dp, tokens.cardBorder, CircleShape)
                                .heightIn(min = 48.dp).clickable { showProjectPicker = true }
                                .padding(horizontal = 13.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (isGlobal) Icons.Rounded.Public else Icons.Rounded.Folder,
                                contentDescription = null,
                                tint = if (isGlobal) tokens.secondaryText else tokens.accentText,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = selectedProjectName,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = tokens.primaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = tokens.tertiaryText,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }

                // 底部完全一致的聊天输入岛：直接输入信息发送即开聊
                MorphingComposerBar(
                    modifier = Modifier.align(Alignment.BottomCenter),
                    onComposerCardHeightChanged = { composerCardHeight = it },
                    text = draft,
                    onTextChange = { draft = it },
                    selectedModel = selectedModel,
                    onSelectModel = { m ->
                        selectedModel = m
                        selectedEffort = m.clampedEffort(selectedEffort, selectedPlanner)
                    },
                    selectedEffort = selectedEffort,
                    onSelectEffort = { selectedEffort = it },
                    selectedOrchestratorPlanner = selectedPlanner,
                    onSelectOrchestratorPlanner = { p ->
                        selectedPlanner = p
                        selectedEffort = p.clampedEffort(selectedEffort)
                    },
                    placeholder = "输入信息",
                    isStreaming = isSending,
                    showContextButton = false,
                    autoFocus = true,
                    availablePlanners = appState.availableOrchestratorPlanners,
                    attachments = pendingAttachments,
                    onAttachmentsChange = { pendingAttachments = it },
                    selectedProjectName = selectedProjectName,
                    onTapProjectSelector = { showProjectPicker = true },
                    onSend = { sendToCreateConversation() },
                    onStop = {}
                )
            }
        }
    }

    if (showProjectPicker) {
        QuickProjectPickerSheet(
            appState = appState,
            selectedProjectId = selectedProjectId,
            onSelectProject = { pid ->
                selectedProjectId = pid
                showProjectPicker = false
            },
            onCreateProject = {
                showProjectPicker = false
                showCreateProjectSheet = true
            },
            onDismiss = { showProjectPicker = false }
        )
    }

    if (showCreateProjectSheet) {
        ProjectEditorSheet(
            appState = appState,
            existingProject = null,
            onDismiss = { showCreateProjectSheet = false },
            onSaved = { created ->
                selectedProjectId = created.id
                showCreateProjectSheet = false
            }
        )
    }
}
