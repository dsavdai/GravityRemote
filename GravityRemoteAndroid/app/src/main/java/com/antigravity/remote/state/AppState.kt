package com.antigravity.remote.state

import com.antigravity.remote.push.PushNotificationManager
import com.antigravity.remote.push.TaskAlert
import com.antigravity.remote.push.TaskAlertNotifier
import com.antigravity.remote.push.TaskTransitions
import com.antigravity.remote.island.LiveIslandController
import com.antigravity.remote.island.islandTasks

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.antigravity.remote.model.AntigravityDateCodec
import com.antigravity.remote.model.AntigravityModel
import com.antigravity.remote.model.AppPreferences
import com.antigravity.remote.model.AskQuestion
import com.antigravity.remote.model.QuestionAnswer
import com.antigravity.remote.model.ApprovalDecision
import com.antigravity.remote.model.ApprovalRequestItem
import com.antigravity.remote.model.ArtifactItem
import com.antigravity.remote.model.BridgeHealthResponse
import com.antigravity.remote.model.BridgeHistoryResponse
import com.antigravity.remote.model.ChatMessage
import com.antigravity.remote.model.ChatRole
import com.antigravity.remote.model.ChatTimelineSegment
import com.antigravity.remote.model.ConnectionHealth
import com.antigravity.remote.model.ConversationActivityMode
import com.antigravity.remote.model.ConversationAnnotations
import com.antigravity.remote.model.ConversationAttentionKind
import com.antigravity.remote.model.ConversationDetectedModel
import com.antigravity.remote.model.ConversationMetadata
import com.antigravity.remote.model.ConversationRunState
import com.antigravity.remote.model.ConversationState
import com.antigravity.remote.model.ConversationTelemetry
import com.antigravity.remote.model.CreateConversationRequest
import com.antigravity.remote.model.CreateProjectRequest
import com.antigravity.remote.model.DiffDocumentResponse
import com.antigravity.remote.model.DiscoveredHost
import com.antigravity.remote.model.FilePreviewResponse
import com.antigravity.remote.model.FsBrowseResponse
import com.antigravity.remote.model.HostProfile
import com.antigravity.remote.model.ListConversationsRequest
import com.antigravity.remote.model.MessageDeliveryStatus
import com.antigravity.remote.model.MkdirResponse
import com.antigravity.remote.model.OrchestratorPlannerModel
import com.antigravity.remote.model.PendingComposerAttachment
import com.antigravity.remote.model.ProjectSummary
import com.antigravity.remote.model.ProjectsResponse
import com.antigravity.remote.model.RemoteConversation
import com.antigravity.remote.model.RemoteModelCatalog
import com.antigravity.remote.model.StreamEventPayload
import com.antigravity.remote.model.StudioOverview
import com.antigravity.remote.model.StudioTab
import com.antigravity.remote.model.StudioTimeRange
import com.antigravity.remote.model.ThinkingEffortLevel
import com.antigravity.remote.model.ToolCallItem
import com.antigravity.remote.model.ToolExecutionStatus
import com.antigravity.remote.model.UpdateProjectRequest
import com.antigravity.remote.model.UploadedAttachmentRef
import com.antigravity.remote.model.UserMediaItem
import com.antigravity.remote.service.AntigravityApiException
import com.antigravity.remote.service.ConversationServiceClient
import com.antigravity.remote.service.HistoryFetchResult
import com.antigravity.remote.service.NetworkMonitor
import com.antigravity.remote.service.NetworkSnapshot
import com.antigravity.remote.service.NsdDiscoveryService
import com.antigravity.remote.service.SecureTokenStore
import com.antigravity.remote.service.StreamingSessionClient
import com.antigravity.remote.service.StudioFetchResult
import com.antigravity.remote.ui.components.ImageDecodeCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.UUID

enum class MainTab(val title: String) {
    WORKSPACE("工作台"),
    CONVERSATIONS("会话"),
    SETTINGS("设置")
}

class AppState(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefsStore = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val tokenStore = SecureTokenStore(context)
    private val apiClient = ConversationServiceClient()
    private val streamClient = StreamingSessionClient()
    private val json = apiClient.json

    val networkMonitor = NetworkMonitor(context)
    val nsdDiscovery = NsdDiscoveryService(context, scope)

    // MARK: - Navigation & Lifecycle
    var selectedTab by mutableStateOf(MainTab.WORKSPACE)
    var isSceneActive by mutableStateOf(true)
    internal val island = LiveIslandController(context, this, scope)
    private var liveStudioAvailable by mutableStateOf(false)
    internal val liveTasks
        get() = islandTasks(conversations, studioOverview.takeIf { liveStudioAvailable })
    var viewingConversationId by mutableStateOf<String?>(null)
    internal val taskAlerts = TaskAlertNotifier(context, { preferences.taskAlertsEnabled },
        { viewingConversationId.takeIf { isSceneActive } }, island::handlesCompletion)
    private val transitions = TaskTransitions()
    private val pushLock = Mutex()
    private var pushToken by mutableStateOf<String?>(null)
    val fcmReady: Boolean get() = pushToken != null && directHealth.isConnected
    var networkSnapshot by mutableStateOf(networkMonitor.snapshot.value)

    var selectedConversationProjectFilter by mutableStateOf<String?>(null)
    var pendingNavigationProjectId by mutableStateOf<String?>(null)

    // MARK: - Preferences & Hosts
    var preferences by mutableStateOf(AppPreferences())
        private set
    var hosts by mutableStateOf<List<HostProfile>>(emptyList())
        private set
    var selectedHostId by mutableStateOf<String?>(null)
        private set

    // MARK: - Connection, Studio, Projects & Conversations
    var directHealth by mutableStateOf<ConnectionHealth>(ConnectionHealth.Idle)
        private set
    var activeEndpointKind by mutableStateOf("局域网")
        private set
    var resolvedBaseURL by mutableStateOf<String?>(null)
        private set
    var hostHealthSummary by mutableStateOf<BridgeHealthResponse?>(null)
        private set
    var isAntigravityOnline by mutableStateOf(false)
        private set

    var studioTab by mutableStateOf(StudioTab.OVERVIEW)
        private set
    var studioRange by mutableStateOf(StudioTimeRange.ALL)
        private set
    var studioWorkspace by mutableStateOf("all")
        private set
    var studioIncludeArchived by mutableStateOf(true)
        private set
    var studioOverview by mutableStateOf<StudioOverview?>(null)
        private set
    var isLoadingStudio by mutableStateOf(false)
        private set
    var isRefreshingQuotas by mutableStateOf(false)
        private set
    private var lastQuotaManualRefreshAtMs: Long = 0L
    var modelCatalog by mutableStateOf<RemoteModelCatalog?>(null)
        private set

    // 项目管理状态
    var projects by mutableStateOf<List<ProjectSummary>>(emptyList())
        private set
    var isLoadingProjects by mutableStateOf(false)
        private set
    var projectsError by mutableStateOf<String?>(null)
        private set
    var defaultProjectDir by mutableStateOf("")
        private set
    var lastSelectedProjectId by mutableStateOf<String?>(null)
        private set
    var selectedQuickProjectId by mutableStateOf<String?>(null)

    var conversations by mutableStateOf<List<RemoteConversation>>(emptyList())
        private set
    var isLoadingConversations by mutableStateOf(false)
        private set
    var isLoadingMoreConversations by mutableStateOf(false)
        private set
    var hasMoreConversations by mutableStateOf(false)
        private set
    var conversationsError by mutableStateOf<String?>(null)
        private set
    var activeConversationId by mutableStateOf<String?>(null)
    var pendingNavigationConversation by mutableStateOf<RemoteConversation?>(null)

    var messagesByConversation by mutableStateOf<Map<String, List<ChatMessage>>>(emptyMap())
        private set
    var loadingHistoryConversationIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var historyErrorByConversation by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var telemetryByConversation by mutableStateOf<Map<String, ConversationTelemetry>>(emptyMap())
        private set
    var detectedModelByConversation by mutableStateOf<Map<String, ConversationDetectedModel>>(emptyMap())
        private set
    var projectNameByConversation by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var streamingConversationIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var bannerMessage by mutableStateOf<String?>(null)
        private set
    private var locallyViewedAtMsByConversation by mutableStateOf<Map<String, Long>>(emptyMap())

    private sealed interface PendingStreamDeltaOp {
        data class Text(val stepIndex: Int?, val chunk: String) : PendingStreamDeltaOp
        data class Thought(val stepIndex: Int?, val chunk: String) : PendingStreamDeltaOp
    }

    private class StreamDeltaBuffer(
        val assistantMessageId: String,
        val ops: MutableList<PendingStreamDeltaOp> = mutableListOf(),
        var flushJob: Job? = null
    )

    private val streamDeltaBuffers = mutableMapOf<String, StreamDeltaBuffer>()
    private val activeStreamJobs = mutableMapOf<String, Job>()
    private val activeStreamTokens = mutableMapOf<String, String>()
    private val activeAssistantIds = mutableMapOf<String, String>()
    private val activeStreamModelLabels = mutableMapOf<String, String>()
    private val pendingRetryAttachments = mutableMapOf<String, List<PendingComposerAttachment>>()
    private val remoteUserCountBaselineByMessageId = mutableMapOf<String, Int>()
    private val historyEtags = mutableMapOf<String, String>()
    private val inFlightHistoryTokens = mutableMapOf<String, Long>()
    private val historyLoadTokens = mutableMapOf<String, Long>()
    private val lastHistorySyncAtMsByConversation = mutableMapOf<String, Long>()
    private val lastTelemetrySyncAtMsByConversation = mutableMapOf<String, Long>()
    private var historyLoadSeq: Long = 0L

    private val mediaCacheLock = Any()
    private val mediaCache = LinkedHashMap<String, ByteArray>(48, 0.75f, true)
    private var mediaCacheTotalBytes: Long = 0L

    private val diskPersistMutex = Mutex()
    private var liveSyncJob: Job? = null
    private var bannerJob: Job? = null
    private var bannerToken: Long = 0L
    private var connectJob: Job? = null
    private var activeConnectToken: String? = null
    private var studioOverviewJob: Job? = null
    private var studioRequestGeneration: Long = 0L
    private var projectsRequestGeneration: Long = 0L
    private var connectionGeneration: Int = 0
    private var hasBootstrapped: Boolean = false
    private var conversationsNextPageToken: String? = null
    private var loadedExtraConversationPages: Boolean = false
    private var lastKnownStudioRevision: Int? = null
    private var consecutiveOfflineChecks: Int = 0
    private var isConnecting: Boolean = false
    private var lastProjectsSyncAtMs: Long = 0L

    val selectedHost: HostProfile?
        get() = selectedHostId?.let { sid -> hosts.firstOrNull { it.id == sid } } ?: hosts.firstOrNull()

    val activeConnectionHealth: ConnectionHealth
        get() = directHealth

    val activeHostDisplayName: String
        get() = selectedHost?.name ?: "未连接主机"

    val availableOrchestratorPlanners: List<OrchestratorPlannerModel>
        get() {
            val remote = modelCatalog?.orchestratorPlanners.orEmpty()
            if (remote.isEmpty()) return OrchestratorPlannerModel.entries
            val mapped = remote.mapNotNull { opt ->
                OrchestratorPlannerModel.entries.firstOrNull { it.id == opt.id }
            }
            return mapped.ifEmpty { OrchestratorPlannerModel.entries }
        }

    val effectiveBaseURL: String?
        get() = resolvedBaseURL ?: selectedHost?.normalizedBaseUrl ?: selectedHost?.normalizedRemoteUrl

    /** 非 Sidecar 的用户项目列表（不含全局工作区） */
    val userProjects: List<ProjectSummary>
        get() = projects.filter { !it.isGlobal && !it.isSidecar }

    val globalProject: ProjectSummary?
        get() = projects.firstOrNull { it.isGlobal }

    init {
        loadPersistedState()
        loadDiskCachesAsync()
        observeNetworkChanges()
        startLiveSyncLoop()
        island.observe()
    }

    private fun loadPersistedState() {
        val prefRaw = prefsStore.getString(KEY_PREFERENCES, null)
        preferences = if (!prefRaw.isNullOrBlank()) {
            try {
                json.decodeFromString<AppPreferences>(prefRaw)
            } catch (_: Exception) {
                AppPreferences()
            }
        } else {
            AppPreferences()
        }

        if (prefsStore.contains(KEY_STUDIO_INCLUDE_ARCHIVED)) {
            studioIncludeArchived = prefsStore.getBoolean(KEY_STUDIO_INCLUDE_ARCHIVED, true)
        }

        val hostsRaw = prefsStore.getString(KEY_HOSTS, null)
        val decodedHosts = if (!hostsRaw.isNullOrBlank()) {
            try {
                json.decodeFromString<List<HostProfile>>(hostsRaw)
            } catch (_: Exception) {
                emptyList()
            }
        } else {
            emptyList()
        }

        if (decodedHosts.isNotEmpty()) {
            hosts = decodedHosts
        } else {
            hosts = emptyList()
            selectedHostId = null
        }

        if (selectedHostId == null) {
            val savedId = prefsStore.getString(KEY_SELECTED_HOST_ID, null)
            selectedHostId = if (savedId != null && hosts.any { it.id == savedId }) {
                savedId
            } else {
                hosts.firstOrNull()?.id
            }
        }
    }

    private fun loadDiskCachesAsync() {
        scope.launch {
            val (cachedOverview, cachedProjects) = withContext(Dispatchers.IO) {
                val ov = try {
                    val f = studioCacheFile()
                    if (f.exists()) json.decodeFromString<StudioOverview>(f.readText(Charsets.UTF_8)) else null
                } catch (_: Exception) {
                    null
                }
                val pj = try {
                    val f = projectsCacheFile()
                    if (f.exists()) json.decodeFromString<ProjectsResponse>(f.readText(Charsets.UTF_8)) else null
                } catch (_: Exception) {
                    null
                }
                ov to pj
            }
            if (studioOverview == null && cachedOverview != null) {
                studioOverview = cachedOverview
            }
            if (projects.isEmpty() && cachedProjects != null) {
                projects = cachedProjects.projects
                if (!cachedProjects.defaultProjectDir.isNullOrBlank()) {
                    defaultProjectDir = cachedProjects.defaultProjectDir
                }
                if (lastSelectedProjectId == null) {
                    lastSelectedProjectId = cachedProjects.lastSelectedProjectId
                }
            }
        }
    }

    private fun observeNetworkChanges() {
        scope.launch {
            var lastToken = networkMonitor.snapshot.value.changeToken
            networkMonitor.snapshot.collect { snap ->
                networkSnapshot = snap
                if (snap.changeToken != lastToken) {
                    lastToken = snap.changeToken
                    handleNetworkChange(snap)
                }
            }
        }
    }

    // MARK: - Project Helpers & CRUD

    fun project(forId: String?): ProjectSummary? {
        val clean = forId?.trim().orEmpty()
        if (clean.isEmpty() || clean == RemoteConversation.GLOBAL_PROJECT_ID) {
            return projects.firstOrNull { it.isGlobal }
        }
        return projects.firstOrNull { it.id == clean }
    }

    fun projectByWorkspaceLabel(label: String?): ProjectSummary? {
        val clean = label?.trim().orEmpty()
        if (clean.isEmpty() || clean == "all") return null
        return projects.firstOrNull {
            !it.isGlobal && (
                it.workspaceLabel.equals(clean, ignoreCase = true) ||
                    it.name.equals(clean, ignoreCase = true)
                )
        }
    }

    fun projectDisplayName(projectId: String?): String {
        val clean = projectId?.trim().orEmpty()
        if (clean.isEmpty() || clean == RemoteConversation.GLOBAL_PROJECT_ID) return "全局工作区"
        val matched = projects.firstOrNull { it.id == clean }
        if (matched != null) return matched.name
        // 未加载项目表时，避免把 36 位裸 UUID 直接暴露给用户
        if (UUID_REGEX.matches(clean)) return "项目工作区"
        return clean
    }

    fun projectDisplayName(conversation: RemoteConversation): String {
        val pid = conversation.metadata?.projectId?.trim().orEmpty()
        if (pid.isNotEmpty() && pid != RemoteConversation.GLOBAL_PROJECT_ID) {
            projects.firstOrNull { it.id == pid }?.let { return it.name }
        }
        projectNameByConversation[conversation.id]?.takeIf { it.isNotBlank() }?.let { return it }
        return projectDisplayName(pid)
    }

    suspend fun refreshProjects(includeSidecars: Boolean = false, force: Boolean = false) {
        val host = selectedHost ?: return
        val baseURL = effectiveBaseURL ?: return
        val expectedHostId = host.id
        val expectedConnGen = connectionGeneration
        val now = System.currentTimeMillis()
        if (!force && projects.isNotEmpty() && (now - lastProjectsSyncAtMs) < 3_000L) return
        val reqGen = ++projectsRequestGeneration
        if (projects.isEmpty() || force) {
            isLoadingProjects = true
        }
        if (force) projectsError = null
        try {
            val resp = apiClient.fetchProjects(
                baseURL = baseURL,
                token = token(host),
                includeSidecars = includeSidecars,
                includeArchived = true,
                force = force
            )
            if (reqGen != projectsRequestGeneration ||
                selectedHostId != expectedHostId ||
                connectionGeneration != expectedConnGen
            ) return
            projects = resp.projects
            // Only a successful, current response can invalidate the saved selection.
            val validated = preferences.validatedProjectScope(projects.map { it.id })
            if (validated != preferences) updatePreferences { validated }
            if (!resp.defaultProjectDir.isNullOrBlank()) {
                defaultProjectDir = resp.defaultProjectDir
            }
            if (!resp.lastSelectedProjectId.isNullOrBlank()) {
                lastSelectedProjectId = resp.lastSelectedProjectId
            }
            lastProjectsSyncAtMs = System.currentTimeMillis()
            projectsError = null
            persistProjectsCache(resp)
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            if (reqGen != projectsRequestGeneration ||
                selectedHostId != expectedHostId ||
                connectionGeneration != expectedConnGen
            ) return
            if (force || projects.isEmpty()) {
                projectsError = e.message ?: "获取项目列表失败"
            }
        } finally {
            if (reqGen == projectsRequestGeneration &&
                selectedHostId == expectedHostId &&
                connectionGeneration == expectedConnGen
            ) {
                isLoadingProjects = false
            }
        }
    }

    suspend fun fetchSidecarProjects(): List<ProjectSummary> {
        val host = selectedHost ?: return emptyList()
        val baseURL = effectiveBaseURL ?: return emptyList()
        val expectedHostId = host.id
        val expectedConnGen = connectionGeneration
        val resp = apiClient.fetchProjects(
            baseURL = baseURL,
            token = token(host),
            includeSidecars = true,
            includeArchived = true,
            force = false
        )
        if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) return emptyList()
        return resp.projects.filter { it.isSidecar }
    }

    suspend fun createProject(
        name: String,
        folderPaths: List<String>,
        createDirectory: Boolean = false
    ): Result<ProjectSummary> {
        val host = selectedHost
        val baseURL = effectiveBaseURL
        if (host == null || baseURL == null) {
            return Result.failure(AntigravityApiException.NetworkFailure("暂未连接到电脑"))
        }
        val expectedHostId = host.id
        val expectedConnGen = connectionGeneration
        return try {
            val created = apiClient.createProject(
                baseURL = baseURL,
                token = token(host),
                request = CreateProjectRequest(
                    name = name.trim(),
                    folderPaths = folderPaths,
                    createDirectory = createDirectory
                )
            )
            if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) {
                return Result.success(created)
            }
            refreshProjects(force = true)
            showBanner("已创建项目「${created.name}」")
            Result.success(created)
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateProject(
        projectId: String,
        name: String? = null,
        folderPaths: List<String>? = null,
        archived: Boolean? = null
    ): Result<ProjectSummary> {
        val host = selectedHost
        val baseURL = effectiveBaseURL
        if (host == null || baseURL == null) {
            return Result.failure(AntigravityApiException.NetworkFailure("暂未连接到电脑"))
        }
        val expectedHostId = host.id
        val expectedConnGen = connectionGeneration
        return try {
            val updated = apiClient.updateProject(
                baseURL = baseURL,
                token = token(host),
                projectId = projectId,
                request = UpdateProjectRequest(
                    name = name?.trim(),
                    folderPaths = folderPaths,
                    archived = archived
                )
            )
            if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) {
                return Result.success(updated)
            }
            refreshProjects(force = true)
            showBanner("已更新项目「${updated.name}」")
            Result.success(updated)
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteProject(projectId: String): Result<Unit> {
        val host = selectedHost
        val baseURL = effectiveBaseURL
        if (host == null || baseURL == null) {
            return Result.failure(AntigravityApiException.NetworkFailure("暂未连接到电脑"))
        }
        val expectedHostId = host.id
        val expectedConnGen = connectionGeneration
        return try {
            apiClient.deleteProject(baseURL, token(host), projectId)
            if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) {
                return Result.success(Unit)
            }
            if (selectedConversationProjectFilter == projectId) {
                selectedConversationProjectFilter = null
            }
            if (selectedQuickProjectId == projectId) {
                selectedQuickProjectId = null
            }
            if (lastSelectedProjectId == projectId) {
                lastSelectedProjectId = null
            }
            refreshProjects(force = true)
            showBanner("已移除项目记录（本地文件保留）")
            Result.success(Unit)
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            if (selectedHostId == expectedHostId && connectionGeneration == expectedConnGen) {
                showBanner("移除项目失败：${e.message ?: "网络异常"}")
            }
            Result.failure(e)
        }
    }

    suspend fun browseRemoteDirectory(
        path: String? = null,
        dirsOnly: Boolean = false,
        showHidden: Boolean = false
    ): FsBrowseResponse {
        val host = selectedHost ?: throw AntigravityApiException.NetworkFailure("暂未连接到电脑")
        val baseURL = effectiveBaseURL ?: throw AntigravityApiException.NetworkFailure("主机地址不可用")
        return apiClient.browseRemoteDirectory(
            baseURL = baseURL,
            token = token(host),
            path = path,
            dirsOnly = dirsOnly,
            showHidden = showHidden
        )
    }

    suspend fun createRemoteDirectory(parentPath: String, name: String): MkdirResponse {
        val host = selectedHost ?: throw AntigravityApiException.NetworkFailure("暂未连接到电脑")
        val baseURL = effectiveBaseURL ?: throw AntigravityApiException.NetworkFailure("主机地址不可用")
        return apiClient.createRemoteDirectory(
            baseURL = baseURL,
            token = token(host),
            parentPath = parentPath,
            name = name
        )
    }

    fun openProjectInTab(projectId: String) {
        selectedConversationProjectFilter = projectId
        pendingNavigationProjectId = projectId
        selectedTab = MainTab.CONVERSATIONS
    }

    // MARK: - Preferences Update

    fun updatePreferences(transform: (AppPreferences) -> AppPreferences) {
        val alerts = preferences.taskAlertsEnabled
        preferences = transform(preferences)
        persistPreferences()
        if (alerts != preferences.taskAlertsEnabled) {
            pushToken = null
            scope.launch { syncPush() }
        }
    }

    internal suspend fun syncPush(newToken: String? = null) {
        pushLock.withLock {
            val host = selectedHost ?: return
            val base = effectiveBaseURL ?: return
            val enabled = preferences.taskAlertsEnabled
            val deviceToken = try {
                PushNotificationManager.sync(context, apiClient, base, token(host), enabled, newToken)
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                null // Older bridges and devices without Play services still support local alerts.
            }
            if (selectedHostId == host.id && enabled == preferences.taskAlertsEnabled) {
                pushToken = deviceToken
            }
        }
    }

    fun testTaskAlert() {
        scope.launch {
            if (directHealth.isConnected && pushToken == null) syncPush()
            val host = selectedHost
            val base = effectiveBaseURL
            val deviceToken = pushToken
            if (host != null && base != null && deviceToken != null && directHealth.isConnected) {
                try {
                    val result = apiClient.pushRequest(base, token(host), "test",
                        org.json.JSONObject().put("token", deviceToken))
                    if (result.optBoolean("ok")) {
                        showBanner("已发送 FCM 测试推送")
                        return@launch
                    }
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Exception) {
                    // Fall back to the local channel below.
                }
            }
            val posted = taskAlerts.post(TaskAlert("task_test", "", UUID.randomUUID().toString(),
                "🔔 本地通知测试 · ${context.getString(com.antigravity.remote.R.string.app_name)}", "任务通知已开启。本次测试未使用 FCM 远程唤醒。"))
            showBanner(if (posted) "已发送本地测试通知" else "请在系统设置中开启任务通知")
        }
    }

    private fun observeTasks(rows: List<RemoteConversation>) {
        transitions.observe(rows) { taskAlerts.post(it) }
    }

    // MARK: - Studio Filter Controls

    private fun triggerStudioOverviewRefresh(force: Boolean = true, silent: Boolean = true) {
        studioOverviewJob?.cancel()
        studioOverviewJob = scope.launch {
            refreshStudioOverview(force = force, silent = silent)
        }
    }

    fun updateStudioRange(range: StudioTimeRange) {
        if (studioRange == range) return
        studioRange = range
        lastKnownStudioRevision = null
        triggerStudioOverviewRefresh(force = true, silent = true)
    }

    fun updateStudioWorkspace(workspace: String) {
        if (studioWorkspace == workspace) return
        studioWorkspace = workspace
        lastKnownStudioRevision = null
        triggerStudioOverviewRefresh(force = true, silent = true)
    }

    fun toggleStudioIncludeArchived() {
        studioIncludeArchived = !studioIncludeArchived
        prefsStore.edit().putBoolean(KEY_STUDIO_INCLUDE_ARCHIVED, studioIncludeArchived).apply()
        lastKnownStudioRevision = null
        triggerStudioOverviewRefresh(force = true, silent = true)
    }

    fun selectStudioTab(tab: StudioTab) {
        studioTab = tab
        if (tab == StudioTab.QUOTAS && (studioOverview?.quotaGroups.isNullOrEmpty())) {
            scope.launch { refreshStudioQuotasManually(forceCooldownBypass = true) }
        }
    }

    // MARK: - Host Management

    fun token(forHost: HostProfile): String = tokenStore.load(forHost.tokenKeychainAccount).orEmpty()

    private fun resetHostScopedState() {
        liveStudioAvailable = false
        connectionGeneration += 1
        connectJob?.cancel()
        connectJob = null
        activeConnectToken = null
        isConnecting = false
        studioOverviewJob?.cancel()
        studioOverviewJob = null
        studioRequestGeneration += 1
        projectsRequestGeneration += 1

        activeStreamJobs.values.forEach { it.cancel() }
        activeStreamJobs.clear()
        activeStreamTokens.clear()
        activeAssistantIds.clear()
        activeStreamModelLabels.clear()
        clearAllStreamDeltaBuffers()
        pendingRetryAttachments.clear()
        remoteUserCountBaselineByMessageId.clear()
        historyEtags.clear()
        inFlightHistoryTokens.clear()
        historyLoadTokens.clear()
        lastHistorySyncAtMsByConversation.clear()
        lastTelemetrySyncAtMsByConversation.clear()
        clearMediaCacheInternal()
        ImageDecodeCache.clear()

        resolvedBaseURL = null
        hostHealthSummary = null
        isAntigravityOnline = false
        directHealth = ConnectionHealth.Idle
        streamingConversationIds = emptySet()
        loadingHistoryConversationIds = emptySet()
        historyErrorByConversation = emptyMap()
        transitions.reset()
        pushToken = null
        conversations = emptyList()
        isLoadingConversations = false
        conversationsNextPageToken = null
        hasMoreConversations = false
        isLoadingMoreConversations = false
        loadedExtraConversationPages = false
        conversationsError = null
        activeConversationId = null
        pendingNavigationConversation = null
        pendingNavigationProjectId = null
        messagesByConversation = emptyMap()
        telemetryByConversation = emptyMap()
        detectedModelByConversation = emptyMap()
        projectNameByConversation = emptyMap()
        locallyViewedAtMsByConversation = emptyMap()
        studioOverview = null
        studioWorkspace = "all"
        isLoadingStudio = false
        isRefreshingQuotas = false
        lastQuotaManualRefreshAtMs = 0L
        lastKnownStudioRevision = null
        modelCatalog = null
        projects = emptyList()
        isLoadingProjects = false
        projectsError = null
        lastProjectsSyncAtMs = 0L
        defaultProjectDir = ""
        lastSelectedProjectId = null
        selectedQuickProjectId = null
        selectedConversationProjectFilter = null
        consecutiveOfflineChecks = 0
    }

    /** 支持通过系统相机扫码或深链（gravityremote://pair?...）一秒自动配对 */
    fun importPairingUri(uri: android.net.Uri) {
        if (!uri.scheme.equals("gravityremote", ignoreCase = true)) return
        val lan = uri.getQueryParameter("lan")?.trim().orEmpty()
        val remote = uri.getQueryParameter("remote")?.trim().orEmpty()
        if (lan.isEmpty() && remote.isEmpty()) return
        val hostName = uri.getQueryParameter("name")?.trim().orEmpty().ifBlank { "我的 Mac / Win" }
        val token = uri.getQueryParameter("token")?.trim().orEmpty()
        val existing = hosts.firstOrNull { h ->
            (lan.isNotEmpty() && h.baseURLString.equals(lan, ignoreCase = true)) ||
                (remote.isNotEmpty() && h.remoteURLString.equals(remote, ignoreCase = true))
        }
        val profile = HostProfile(
            id = existing?.id ?: UUID.randomUUID().toString(),
            name = hostName,
            baseURLString = lan,
            remoteURLString = remote.ifBlank { null },
            useTLS = lan.startsWith("https://", ignoreCase = true),
            isBonjourDiscovered = true,
            deviceSubtitle = if (remote.isBlank()) "已配对 · 局域网直连" else "已配对 · 局域网 / 外网双通道"
        )
        saveHost(profile, token)
    }

    fun saveHost(profile: HostProfile, token: String) {
        val switching = selectedHostId != profile.id
        tokenStore.save(token.trim(), profile.tokenKeychainAccount)
        val cur = hosts.toMutableList()
        val idx = cur.indexOfFirst { it.id == profile.id }
        if (idx >= 0) cur[idx] = profile else cur.add(profile)
        hosts = cur
        selectedHostId = profile.id
        persistHosts()
        persistSelectedHostId()
        if (switching) {
            resetHostScopedState()
        } else {
            resolvedBaseURL = null
            consecutiveOfflineChecks = 0
        }
        triggerForcedReconnect()
    }

    fun adoptDiscoveredHost(discovered: DiscoveredHost, token: String) {
        val cur = hosts.toMutableList()
        val existingIdx = cur.indexOfFirst { it.baseURLString == discovered.addressString }
        if (existingIdx >= 0) {
            val old = cur[existingIdx]
            val nextRemote = if (old.remoteURLString.isNullOrBlank()) discovered.tailscaleAddress else old.remoteURLString
            val updated = old.copy(name = discovered.name, remoteURLString = nextRemote)
            cur[existingIdx] = updated
            val switching = selectedHostId != updated.id
            hosts = cur
            selectedHostId = updated.id
            if (token.isNotBlank()) {
                tokenStore.save(token.trim(), updated.tokenKeychainAccount)
            }
            persistHosts()
            persistSelectedHostId()
            if (switching) resetHostScopedState() else resolvedBaseURL = null
            triggerForcedReconnect()
        } else {
            val profile = HostProfile(
                name = discovered.name,
                baseURLString = discovered.addressString,
                remoteURLString = discovered.tailscaleAddress,
                useTLS = false,
                isBonjourDiscovered = true,
                deviceSubtitle = discovered.version?.let { "局域网 · $it" } ?: "局域网主机"
            )
            saveHost(profile, token)
        }
    }

    fun deleteHost(profile: HostProfile) {
        val deletingSelected = selectedHostId == profile.id
        tokenStore.delete(profile.tokenKeychainAccount)
        hosts = hosts.filterNot { it.id == profile.id }
        if (deletingSelected) {
            selectedHostId = hosts.firstOrNull()?.id
        }
        persistHosts()
        persistSelectedHostId()
        if (deletingSelected) {
            resetHostScopedState()
            if (hosts.isNotEmpty()) {
                triggerForcedReconnect()
            }
        }
    }

    fun selectHost(profile: HostProfile) {
        if (selectedHostId == profile.id && directHealth.isConnected) return
        selectedHostId = profile.id
        persistSelectedHostId()
        resetHostScopedState()
        triggerForcedReconnect()
    }

    private fun triggerForcedReconnect() {
        connectJob?.cancel()
        activeConnectToken = null
        isConnecting = false
        connectJob = scope.launch {
            connectActiveHost(silent = false, forcePreempt = true)
        }
    }

    // MARK: - Direct Connection & Studio / Projects / Conversations Sync

    private data class ProbeSuccess(
        val url: String,
        val isRemote: Boolean,
        val health: BridgeHealthResponse,
        val latencyMs: Int
    )

    suspend fun connectActiveHost(silent: Boolean = false, forcePreempt: Boolean = false) {
        if (isConnecting && !forcePreempt) return
        val host = selectedHost ?: run {
            if (forcePreempt) {
                activeConnectToken = null
                isConnecting = false
            }
            directHealth = ConnectionHealth.Idle
            resolvedBaseURL = null
            isAntigravityOnline = false
            return
        }
        val endpoints = host.probeEndpoints()
        if (endpoints.isEmpty()) {
            if (forcePreempt) {
                activeConnectToken = null
                isConnecting = false
            }
            directHealth = ConnectionHealth.Idle
            return
        }

        // 仅在显式强制重连（切换/编辑主机）时才推进 connectionGeneration，
        // 严禁在后台静默重连（回前台、切网、心跳抖动）时误递增导致同主机在途请求与 SSE 流全部被误杀。
        if (forcePreempt) {
            connectionGeneration += 1
        }
        val myGen = connectionGeneration
        val connectToken = UUID.randomUUID().toString()
        activeConnectToken = connectToken
        isConnecting = true
        try {
            if (!silent && !directHealth.isConnected) {
                directHealth = ConnectionHealth.Connecting
            }
            val authToken = token(host)

            val winner: ProbeSuccess? = coroutineScope {
                val resultsChannel = Channel<ProbeSuccess?>(endpoints.size)
                val jobs = endpoints.map { ep ->
                    async(Dispatchers.IO) {
                        val res = try {
                            val timeout = if (ep.isRemote) 5.0 else 2.5
                            val (health, ms) = apiClient.checkHealth(ep.url, authToken, timeout)
                            ProbeSuccess(ep.url, ep.isRemote, health, ms)
                        } catch (c: CancellationException) {
                            throw c
                        } catch (_: Exception) {
                            null
                        }
                        resultsChannel.trySend(res)
                        res
                    }
                }

                var remoteCandidate: ProbeSuccess? = null
                var lanHit: ProbeSuccess? = null
                var received = 0
                while (received < endpoints.size) {
                    val item = resultsChannel.receive()
                    received += 1
                    if (item == null) continue
                    if (!item.isRemote) {
                        lanHit = item
                        break
                    }
                    if (remoteCandidate == null) {
                        remoteCandidate = item
                        val windowHit = withTimeoutOrNull(250L) {
                            while (received < endpoints.size) {
                                val nextItem = resultsChannel.receive()
                                received += 1
                                if (nextItem != null && !nextItem.isRemote) {
                                    return@withTimeoutOrNull nextItem
                                }
                            }
                            null
                        }
                        if (windowHit != null) {
                            lanHit = windowHit
                        }
                        break
                    }
                }
                jobs.forEach { it.cancel() }
                lanHit ?: remoteCandidate
            }

            // 校验探测回来时是否已切换到其它主机或被更新一轮连接抢占
            if (activeConnectToken != connectToken || myGen != connectionGeneration || selectedHostId != host.id) {
                return
            }

            if (winner != null) {
                applyConnectedHealth(winner.health, winner.latencyMs, winner.url, winner.isRemote, host.id)
                coroutineScope {
                    val pJob = async { refreshProjects(force = true) }
                    val cJob = async { refreshConversations(includeArchived = true, silent = silent) }
                    val sJob = async { refreshStudioOverview(force = true, silent = silent) }
                    val mJob = async { refreshModelCatalog() }
                    pJob.await()
                    cJob.await()
                    sJob.await()
                    mJob.await()
                }
                return
            }

            consecutiveOfflineChecks += 1
            isAntigravityOnline = false
            directHealth = ConnectionHealth.Offline("局域网与外网通道均暂不可达")
        } finally {
            if (activeConnectToken == connectToken) {
                activeConnectToken = null
                isConnecting = false
            }
        }
    }

    private fun applyConnectedHealth(
        health: BridgeHealthResponse,
        latencyMs: Int,
        baseURL: String,
        isRemote: Boolean,
        hostId: String
    ) {
        resolvedBaseURL = baseURL
        activeEndpointKind = if (isRemote) "外网远程" else "局域网"
        hostHealthSummary = health
        isAntigravityOnline = health.antigravityOnline ?: health.languageServerConnected ?: false
        directHealth = ConnectionHealth.Connected(latencyMs)
        scope.launch { syncPush() }
        consecutiveOfflineChecks = 0

        val cur = hosts.toMutableList()
        val idx = cur.indexOfFirst { it.id == hostId }
        if (idx >= 0) {
            var item = cur[idx].copy(lastConnectedEpochMs = System.currentTimeMillis())
            val tsURL = health.tailscaleURL?.trim()
            if (!tsURL.isNullOrEmpty()) {
                val curRemote = item.remoteURLString?.trim().orEmpty()
                val shouldUpgrade = curRemote.startsWith("http://100.") && tsURL.startsWith("https://")
                if (curRemote.isEmpty() || shouldUpgrade) {
                    item = item.copy(remoteURLString = tsURL)
                }
            }
            val lanURL = health.lanURL?.trim()
            val lanChanged = !lanURL.isNullOrEmpty() &&
                (lanURL.startsWith("http://") || lanURL.startsWith("https://")) &&
                item.baseURLString.trim() != lanURL
            if (lanChanged) {
                item = item.copy(baseURLString = lanURL!!)
            }
            cur[idx] = item
            hosts = cur
            persistHosts()
            if (isRemote && lanChanged) {
                trySilentUpgradeToLan(lanURL!!, hostId, token(item))
            }
        }
    }

    private var isTryingLanUpgrade = false

    private fun trySilentUpgradeToLan(lanURL: String, hostId: String, authToken: String) {
        if (isTryingLanUpgrade) return
        val expectedGen = connectionGeneration
        isTryingLanUpgrade = true
        scope.launch {
            try {
                val (lanHealth, ms) = withContext(Dispatchers.IO) {
                    apiClient.checkHealth(lanURL, authToken, 1.8)
                }
                if (selectedHostId == hostId && connectionGeneration == expectedGen) {
                    resolvedBaseURL = lanURL
                    activeEndpointKind = "局域网"
                    hostHealthSummary = lanHealth
                    isAntigravityOnline = lanHealth.antigravityOnline ?: lanHealth.languageServerConnected ?: false
                    directHealth = ConnectionHealth.Connected(ms)
                }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
            } finally {
                isTryingLanUpgrade = false
            }
        }
    }

    suspend fun refreshStudioOverview(force: Boolean = false, silent: Boolean = false) {
        val host = selectedHost ?: return
        val baseURL = effectiveBaseURL ?: return
        val expectedHostId = host.id
        val expectedConnGen = connectionGeneration
        val reqGen = ++studioRequestGeneration
        val reqRange = studioRange
        val reqWorkspace = studioWorkspace
        val reqIncludeArchived = studioIncludeArchived
        if (!silent && (studioOverview == null || force)) {
            isLoadingStudio = true
        }
        try {
            val rev = if (force) null else lastKnownStudioRevision
            val res = apiClient.fetchStudioOverview(
                baseURL = baseURL,
                token = token(host),
                range = reqRange,
                workspace = reqWorkspace,
                includeArchived = reqIncludeArchived,
                knownRevision = rev
            )
            if (reqGen != studioRequestGeneration ||
                selectedHostId != expectedHostId ||
                connectionGeneration != expectedConnGen
            ) return
            when (res) {
                is StudioFetchResult.NotModified -> Unit
                is StudioFetchResult.Updated -> {
                    val overview = res.overview
                    studioOverview = overview
                    liveStudioAvailable = true
                    lastKnownStudioRevision = overview.revision
                    isAntigravityOnline = overview.antigravityOnline
                    if (studioWorkspace != "all" && overview.workspaces.isNotEmpty() &&
                        overview.workspaces.none { it.id == studioWorkspace }
                    ) {
                        studioWorkspace = "all"
                        lastKnownStudioRevision = null
                        triggerStudioOverviewRefresh(force = true, silent = true)
                        return
                    }
                    persistStudioCache(overview)
                }
            }
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            // 保留缓存
        } finally {
            if (reqGen == studioRequestGeneration &&
                selectedHostId == expectedHostId &&
                connectionGeneration == expectedConnGen
            ) {
                isLoadingStudio = false
            }
        }
    }

    suspend fun refreshStudioQuotasManually(forceCooldownBypass: Boolean = false) {
        val host = selectedHost ?: return
        val baseURL = effectiveBaseURL ?: return
        val expectedHostId = host.id
        val expectedConnGen = connectionGeneration
        val now = System.currentTimeMillis()
        if (!forceCooldownBypass && (now - lastQuotaManualRefreshAtMs) < 5000L) return
        if (isRefreshingQuotas) return

        isRefreshingQuotas = true
        lastQuotaManualRefreshAtMs = now
        try {
            val resp = apiClient.refreshStudioQuotas(baseURL, token(host))
            if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) return
            val cur = studioOverview
            if (cur != null) {
                val online = resp.antigravityOnline ?: cur.antigravityOnline
                isAntigravityOnline = online
                val updated = cur.copy(
                    quotaGroups = resp.quotaGroups,
                    quotaUpdatedAt = resp.quotaUpdatedAt,
                    antigravityOnline = online
                )
                studioOverview = updated
                persistStudioCache(updated)
            } else {
                refreshStudioOverview(force = true, silent = true)
            }
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) return
            if (!forceCooldownBypass) {
                showBanner("刷新配额失败：${e.message ?: "网络异常"}")
            }
        } finally {
            if (selectedHostId == expectedHostId && connectionGeneration == expectedConnGen) {
                isRefreshingQuotas = false
            }
        }
    }

    suspend fun refreshModelCatalog() {
        val host = selectedHost ?: return
        val baseURL = effectiveBaseURL ?: return
        val expectedHostId = host.id
        val expectedConnGen = connectionGeneration
        try {
            val catalog = apiClient.fetchModelCatalog(baseURL, token(host))
            if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) return
            modelCatalog = catalog
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
        }
    }

    fun openConversationInTab(conversationId: String) {
        activeConversationId = conversationId
        val existing = conversations.firstOrNull { it.id == conversationId }
        if (existing != null) {
            pendingNavigationConversation = existing
            selectedTab = MainTab.CONVERSATIONS
            return
        }
        // 不在前 100 条内的深链会话：先立即占位打开，后台异步拉取完整会话元数据
        pendingNavigationConversation = RemoteConversation(id = conversationId)
        selectedTab = MainTab.CONVERSATIONS
        val host = selectedHost ?: return
        val baseURL = effectiveBaseURL ?: return
        val expectedHostId = host.id
        val expectedConnGen = connectionGeneration
        scope.launch {
            try {
                val fetched = apiClient.getConversation(baseURL, token(host), conversationId)
                if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) return@launch
                conversations = if (conversations.any { it.id == fetched.id }) {
                    conversations.map { if (it.id == fetched.id) fetched else it }
                } else {
                    conversations + fetched
                }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
            }
        }
    }

    suspend fun testHostConnection(
        baseURLString: String,
        remoteURLString: String?,
        useTLS: Boolean,
        token: String
    ): Result<Pair<BridgeHealthResponse, Int>> {
        val probe = HostProfile(
            name = "probe",
            baseURLString = baseURLString,
            remoteURLString = remoteURLString,
            useTLS = useTLS
        )
        val endpoints = probe.probeEndpoints()
        if (endpoints.isEmpty()) return Result.failure(AntigravityApiException.InvalidEndpoint())
        var lastErr: Throwable = AntigravityApiException.InvalidEndpoint()
        for (ep in endpoints) {
            try {
                val res = apiClient.checkHealth(ep.url, token, if (ep.isRemote) 5.0 else 2.5)
                return Result.success(res)
            } catch (c: CancellationException) {
                throw c
            } catch (e: Throwable) {
                lastErr = e
            }
        }
        return Result.failure(lastErr)
    }

    suspend fun testSingleEndpoint(
        url: String,
        token: String,
        timeoutSeconds: Double
    ): Result<Pair<BridgeHealthResponse, Int>> {
        return try {
            Result.success(apiClient.checkHealth(url, token, timeoutSeconds))
        } catch (c: CancellationException) {
            throw c
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun refreshConversations(includeArchived: Boolean = true, silent: Boolean = false) {
        val host = selectedHost ?: run {
            conversationsError = null
            return
        }
        val baseURL = effectiveBaseURL ?: run {
            conversationsError = null
            return
        }
        val expectedHostId = host.id
        val expectedConnGen = connectionGeneration
        if (!silent && conversations.isEmpty()) isLoadingConversations = true
        if (!silent) conversationsError = null

        try {
            val resp = apiClient.listConversations(
                baseURL = baseURL,
                token = token(host),
                requestBody = ListConversationsRequest(pageSize = 100, includeArchived = includeArchived)
            )
            if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) return
            val incoming = resp.conversations.orEmpty()
            val nextToken = resp.nextPageToken?.takeIf { it.isNotBlank() }
            val mergedList = if (silent && loadedExtraConversationPages) {
                val incomingIds = incoming.map { it.id }.toSet()
                incoming + conversations.filterNot { incomingIds.contains(it.id) }
            } else {
                loadedExtraConversationPages = false
                conversationsNextPageToken = nextToken
                hasMoreConversations = nextToken != null
                incoming
            }
            observeTasks(incoming)
            if (mergedList != conversations) {
                conversations = mergedList
            }
            if (activeConversationId == null) {
                activeConversationId = (conversations.firstOrNull { !it.isArchived } ?: conversations.firstOrNull())?.id
            }
            if (!directHealth.isConnected) {
                directHealth = ConnectionHealth.Connected(null)
            }
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) return
            if (!silent) {
                conversationsError = e.message ?: "拉取会话列表失败"
            }
        } finally {
            if (selectedHostId == expectedHostId && connectionGeneration == expectedConnGen) {
                isLoadingConversations = false
            }
        }
    }

    suspend fun loadMoreConversations(includeArchived: Boolean = true) {
        val pageToken = conversationsNextPageToken ?: return
        if (isLoadingMoreConversations) return
        val host = selectedHost ?: return
        val baseURL = effectiveBaseURL ?: return
        val expectedHostId = host.id
        val expectedConnGen = connectionGeneration

        isLoadingMoreConversations = true
        try {
            val resp = apiClient.listConversations(
                baseURL = baseURL,
                token = token(host),
                requestBody = ListConversationsRequest(
                    pageSize = 100,
                    pageToken = pageToken,
                    includeArchived = includeArchived
                )
            )
            if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) return
            val incoming = resp.conversations.orEmpty()
            val existingIds = conversations.map { it.id }.toSet()
            val appended = incoming.filterNot { existingIds.contains(it.id) }
            if (appended.isNotEmpty()) {
                transitions.observe(appended, historical = true) { }
                conversations = conversations + appended
                loadedExtraConversationPages = true
            }
            val next = resp.nextPageToken?.takeIf { it.isNotBlank() && it != pageToken }
            conversationsNextPageToken = next
            hasMoreConversations = next != null
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) return
            showBanner("加载更多会话失败：${e.message ?: "网络异常"}")
        } finally {
            if (selectedHostId == expectedHostId && connectionGeneration == expectedConnGen) {
                isLoadingMoreConversations = false
            }
        }
    }

    suspend fun createConversation(
        title: String?,
        projectId: String?,
        model: AntigravityModel,
        effort: ThinkingEffortLevel,
        orchestratorPlanner: OrchestratorPlannerModel = OrchestratorPlannerModel.NEON,
        initialPrompt: String?,
        initialAttachments: List<PendingComposerAttachment> = emptyList()
    ): RemoteConversation? {
        val host = selectedHost
        val baseURL = effectiveBaseURL
        if (host == null || baseURL == null) {
            showBanner("暂未连接到电脑，请确认电脑端服务正在运行")
            return null
        }

        val cleanTitle = title?.trim()?.ifEmpty { null }
        val rawProject = projectId?.trim()?.ifEmpty { null }
        val cleanProject = if (rawProject == RemoteConversation.GLOBAL_PROJECT_ID) null else rawProject
        val cleanPrompt = initialPrompt?.trim()?.ifEmpty { null }
        val resolvedModelId = model.resolvedModelId(effort, orchestratorPlanner)

        val req = CreateConversationRequest(
            projectId = cleanProject,
            title = cleanTitle,
            model = resolvedModelId,
            tags = null,
            prompt = null
        )

        val expectedHostId = host.id
        val expectedConnGen = connectionGeneration
        return try {
            val created = apiClient.createConversation(baseURL, token(host), req)
            if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) return null
            conversations = listOf(created) + conversations
            activeConversationId = created.id
            if (!cleanPrompt.isNullOrEmpty() || initialAttachments.isNotEmpty()) {
                sendNativeMessage(
                    text = cleanPrompt.orEmpty(),
                    conversationId = created.id,
                    model = model,
                    effort = effort,
                    orchestratorPlanner = orchestratorPlanner,
                    attachments = initialAttachments
                )
            }
            scope.launch { refreshProjects(force = true) }
            created
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            if (selectedHostId == expectedHostId && connectionGeneration == expectedConnGen) {
                showBanner(e.message ?: "创建会话失败")
            }
            null
        }
    }

    suspend fun updateConversationAnnotations(
        conversationId: String,
        title: String? = null,
        pinned: Boolean? = null,
        starred: Boolean? = null,
        archived: Boolean? = null
    ) {
        val host = selectedHost ?: return
        val baseURL = effectiveBaseURL ?: return
        val expectedHostId = host.id
        val expectedConnGen = connectionGeneration
        val patch = ConversationAnnotations(
            title = title?.trim()?.ifEmpty { null },
            archived = archived,
            pinned = pinned,
            starred = starred
        )
        try {
            val updated = apiClient.updateConversation(baseURL, token(host), conversationId, patch)
            if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) return
            conversations = conversations.map { if (it.id == conversationId) updated else it }
            if (archived != null) {
                scope.launch { refreshProjects(force = true) }
            }
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            if (selectedHostId == expectedHostId && connectionGeneration == expectedConnGen) {
                showBanner(e.message ?: "更新会话失败")
            }
        }
    }

    suspend fun deleteConversation(conversationId: String) {
        val host = selectedHost ?: return
        val baseURL = effectiveBaseURL ?: return
        val expectedHostId = host.id
        val expectedConnGen = connectionGeneration
        cancelNativeStream(conversationId)
        try {
            apiClient.deleteConversation(baseURL, token(host), conversationId)
            if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) return
            val existingMessageIds = messagesByConversation[conversationId].orEmpty().map { it.id }
            existingMessageIds.forEach { msgId ->
                pendingRetryAttachments.remove(msgId)
                remoteUserCountBaselineByMessageId.remove(msgId)
            }
            historyEtags.remove(conversationId)
            historyLoadTokens.remove(conversationId)
            inFlightHistoryTokens.remove(conversationId)
            lastHistorySyncAtMsByConversation.remove(conversationId)
            lastTelemetrySyncAtMsByConversation.remove(conversationId)
            conversations = conversations.filterNot { it.id == conversationId }
            messagesByConversation = messagesByConversation - conversationId
            telemetryByConversation = telemetryByConversation - conversationId
            detectedModelByConversation = detectedModelByConversation - conversationId
            projectNameByConversation = projectNameByConversation - conversationId
            locallyViewedAtMsByConversation = locallyViewedAtMsByConversation - conversationId
            historyErrorByConversation = historyErrorByConversation - conversationId
            loadingHistoryConversationIds = loadingHistoryConversationIds - conversationId
            if (activeConversationId == conversationId) {
                activeConversationId = conversations.firstOrNull()?.id
            }
            scope.launch { refreshProjects(force = true) }
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            showBanner(e.message ?: "删除会话失败")
        }
    }

    fun isLoadingHistory(conversationId: String): Boolean =
        loadingHistoryConversationIds.contains(conversationId)

    fun historyError(conversationId: String): String? =
        historyErrorByConversation[conversationId]

    suspend fun loadConversationHistory(conversationId: String, force: Boolean = false) {
        val host = selectedHost ?: return
        val baseURL = effectiveBaseURL ?: return
        if (!force && inFlightHistoryTokens.containsKey(conversationId)) return

        val expectedHostId = host.id
        val expectedConnGen = connectionGeneration
        val loadToken = ++historyLoadSeq
        historyLoadTokens[conversationId] = loadToken
        inFlightHistoryTokens[conversationId] = loadToken

        val isFirstLoad = messagesByConversation[conversationId].isNullOrEmpty()
        if (isFirstLoad || force) {
            loadingHistoryConversationIds = loadingHistoryConversationIds + conversationId
        }
        if (force) {
            historyEtags.remove(conversationId)
            historyErrorByConversation = historyErrorByConversation - conversationId
        }
        try {
            val fetchResult = apiClient.fetchHistoryConditional(
                baseURL = baseURL,
                token = token(host),
                conversationId = conversationId,
                ifNoneMatch = if (force) null else historyEtags[conversationId]
            )
            if (selectedHostId != expectedHostId ||
                connectionGeneration != expectedConnGen ||
                historyLoadTokens[conversationId] != loadToken
            ) return

            lastHistorySyncAtMsByConversation[conversationId] = System.currentTimeMillis()

            when (fetchResult) {
                is HistoryFetchResult.NotModified -> {
                    historyErrorByConversation = historyErrorByConversation - conversationId
                    return
                }

                is HistoryFetchResult.Updated -> {
                    val resp = fetchResult.response
                    fetchResult.etag?.let { historyEtags[conversationId] = it }
                    historyErrorByConversation = historyErrorByConversation - conversationId

                    val remoteProjectName = resp.projectName?.trim()
                    if (!remoteProjectName.isNullOrEmpty() && !UUID_REGEX.matches(remoteProjectName)) {
                        if (projectNameByConversation[conversationId] != remoteProjectName) {
                            projectNameByConversation = projectNameByConversation + (conversationId to remoteProjectName)
                        }
                    }

                    // 同步后端自动生成的会话标题、项目 ID 以及四态模式/提醒元数据
                    val cIdx = conversations.indexOfFirst { it.id == conversationId }
                    if (cIdx >= 0) {
                        var cur = conversations[cIdx]
                        var mutated = false
                        val remoteTitle = resp.title?.trim()
                        if (!remoteTitle.isNullOrEmpty() && cur.annotations?.title != remoteTitle) {
                            val updatedAnn = (cur.annotations ?: ConversationAnnotations()).copy(title = remoteTitle)
                            cur = cur.copy(annotations = updatedAnn)
                            mutated = true
                        }
                        val remotePid = resp.projectId?.trim()
                        if (!remotePid.isNullOrEmpty() && cur.metadata?.projectId != remotePid) {
                            val updatedMeta = (cur.metadata ?: ConversationMetadata()).copy(projectId = remotePid)
                            cur = cur.copy(metadata = updatedMeta)
                            mutated = true
                        }
                        var st = cur.state ?: ConversationState()
                        var stChanged = false
                        if (resp.activityMode != null && st.activityMode != resp.activityMode) {
                            st = st.copy(activityMode = resp.activityMode)
                            stChanged = true
                        }
                        if (resp.needsDecision != null && st.needsDecision != resp.needsDecision) {
                            st = st.copy(needsDecision = resp.needsDecision)
                            stChanged = true
                        }
                        if (resp.backgroundTaskCount != null && st.backgroundTaskCount != resp.backgroundTaskCount) {
                            st = st.copy(backgroundTaskCount = resp.backgroundTaskCount)
                            stChanged = true
                        }
                        val nextLabel = resp.attentionLabel ?: resp.standbySummary
                        if (nextLabel != null && st.attentionLabel != nextLabel) {
                            st = st.copy(attentionLabel = nextLabel)
                            stChanged = true
                        }
                        if (resp.attentionKind != null && st.attentionKind != resp.attentionKind) {
                            st = st.copy(attentionKind = resp.attentionKind)
                            stChanged = true
                        }
                        if (stChanged) {
                            cur = cur.copy(state = st)
                            mutated = true
                        }
                        if (mutated) {
                            val mutable = conversations.toMutableList()
                            mutable[cIdx] = cur
                            conversations = mutable
                        }
                    }

                    if (conversationId in streamingConversationIds) {
                        // Recover a missed SSE question without replacing local deltas or message IDs.
                        waitingQuestionEvent(resp.messages)?.let { event ->
                            activeAssistantIds[conversationId]?.let { id ->
                                applyStreamEvent(event, conversationId, id)
                            }
                        }
                    } else {
                        val existing = messagesByConversation[conversationId].orEmpty()
                        val (rawMerged, consumedIds) = mergeHistoryWithPendingLocals(
                            remoteMessages = resp.messages,
                            localMessages = existing,
                            remoteUserBaselines = remoteUserCountBaselineByMessageId
                        )
                        consumedIds.forEach { consumedId ->
                            remoteUserCountBaselineByMessageId.remove(consumedId)
                            pendingRetryAttachments.remove(consumedId)
                        }
                        // 若会话当前并未运行，强制收敛任何残留流式标记，避免历史消息误亮蓝点
                        val merged = if (resp.runState?.isActive != true) {
                            rawMerged.map { m ->
                                val hasActiveSeg = m.timelineSegments.any { it.isActive == true }
                                if (m.isStreaming || m.isThinkingActive || m.isWorkingPlaceholder || hasActiveSeg) {
                                    m.copy(
                                        isStreaming = false,
                                        isThinkingActive = false,
                                        isWorkingPlaceholder = false,
                                        timelineSegments = if (hasActiveSeg) {
                                            m.timelineSegments.map { s -> if (s.isActive == true) s.copy(isActive = false) else s }
                                        } else m.timelineSegments
                                    )
                                } else m
                            }
                        } else rawMerged
                        if (existing != merged) {
                            messagesByConversation = messagesByConversation + (conversationId to merged)
                        }
                    }
                    // 历史轮询不覆写 updateTime，避免旧会话每隔 2 秒跳顶
                    resp.runState?.let {
                        updateConversationRunState(conversationId, it, touchUpdateTime = false)
                    }
                    resolveDetectedModel(resp)?.let { detected ->
                        if (detectedModelByConversation[conversationId] != detected) {
                            detectedModelByConversation = detectedModelByConversation + (conversationId to detected)
                        }
                    }
                }
            }
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            if (selectedHostId != expectedHostId ||
                connectionGeneration != expectedConnGen ||
                historyLoadTokens[conversationId] != loadToken
            ) return
            if (messagesByConversation[conversationId].isNullOrEmpty() || force) {
                historyErrorByConversation = historyErrorByConversation + (
                    conversationId to (e.message ?: "加载对话记录失败")
                    )
            }
        } finally {
            if (inFlightHistoryTokens[conversationId] == loadToken) {
                inFlightHistoryTokens.remove(conversationId)
            }
            if (historyLoadTokens[conversationId] == loadToken) {
                loadingHistoryConversationIds = loadingHistoryConversationIds - conversationId
            }
        }
    }

    fun detectedModel(conversationId: String): ConversationDetectedModel? =
        detectedModelByConversation[conversationId]

    suspend fun loadConversationTelemetry(conversationId: String) {
        val host = selectedHost ?: return
        val baseURL = effectiveBaseURL ?: return
        val expectedHostId = host.id
        val expectedConnGen = connectionGeneration
        try {
            val tel = apiClient.fetchConversationTelemetry(baseURL, token(host), conversationId)
            if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) return
            telemetryByConversation = telemetryByConversation + (conversationId to tel)
            lastTelemetrySyncAtMsByConversation[conversationId] = System.currentTimeMillis()
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
        }
    }

    // MARK: - 代码预览 / Diff / 媒体 / 子代理快照

    suspend fun fetchFilePreview(
        uri: String,
        startLine: Int? = null,
        endLine: Int? = null
    ): FilePreviewResponse {
        val host = selectedHost ?: throw AntigravityApiException.NetworkFailure("暂未连接到电脑")
        val baseURL = effectiveBaseURL ?: throw AntigravityApiException.NetworkFailure("主机地址不可用")
        return apiClient.fetchFilePreview(
            baseURL = baseURL,
            token = token(host),
            uri = uri,
            startLine = startLine,
            endLine = endLine
        )
    }

    suspend fun fetchTurnDiff(
        conversationId: String,
        stepIndex: Int,
        fileUri: String
    ): DiffDocumentResponse {
        val host = selectedHost ?: throw AntigravityApiException.NetworkFailure("暂未连接到电脑")
        val baseURL = effectiveBaseURL ?: throw AntigravityApiException.NetworkFailure("主机地址不可用")
        return apiClient.fetchTurnDiff(
            baseURL = baseURL,
            token = token(host),
            conversationId = conversationId,
            stepIndex = stepIndex,
            fileUri = fileUri
        )
    }

    suspend fun fetchStepDiff(
        conversationId: String,
        stepIndex: Int,
        fileUri: String? = null
    ): DiffDocumentResponse {
        val host = selectedHost ?: throw AntigravityApiException.NetworkFailure("暂未连接到电脑")
        val baseURL = effectiveBaseURL ?: throw AntigravityApiException.NetworkFailure("主机地址不可用")
        return apiClient.fetchStepDiff(
            baseURL = baseURL,
            token = token(host),
            conversationId = conversationId,
            stepIndex = stepIndex,
            fileUri = fileUri
        )
    }

    private fun storeMediaBytes(key: String, bytes: ByteArray) {
        if (bytes.isEmpty() || bytes.size.toLong() > MAX_MEDIA_CACHE_BYTES) return
        synchronized(mediaCacheLock) {
            mediaCache.remove(key)?.let { old ->
                mediaCacheTotalBytes = (mediaCacheTotalBytes - old.size).coerceAtLeast(0L)
            }
            mediaCache[key] = bytes
            mediaCacheTotalBytes += bytes.size
            val iter = mediaCache.entries.iterator()
            while (mediaCacheTotalBytes > MAX_MEDIA_CACHE_BYTES && iter.hasNext()) {
                val eldest = iter.next()
                mediaCacheTotalBytes = (mediaCacheTotalBytes - eldest.value.size).coerceAtLeast(0L)
                iter.remove()
            }
        }
    }

    private fun clearMediaCacheInternal() {
        synchronized(mediaCacheLock) {
            mediaCache.clear()
            mediaCacheTotalBytes = 0L
        }
    }

    suspend fun fetchMediaData(uri: String): ByteArray? {
        synchronized(mediaCacheLock) {
            mediaCache[uri]?.let { return it }
        }
        if (uri.startsWith("pending://")) return null

        return try {
            val bytes = if (uri.startsWith("http://", ignoreCase = true) || uri.startsWith("https://", ignoreCase = true)) {
                apiClient.fetchExternalBytes(uri)
            } else {
                val host = selectedHost ?: return null
                val baseURL = effectiveBaseURL ?: return null
                apiClient.fetchMediaData(baseURL, token(host), uri)
            }
            if (bytes.isNotEmpty()) {
                storeMediaBytes(uri, bytes)
            }
            bytes
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            null
        }
    }

    suspend fun fetchConversationMessagesSnapshot(conversationId: String): List<ChatMessage> {
        val host = selectedHost ?: throw AntigravityApiException.NetworkFailure("暂未连接到电脑")
        val baseURL = effectiveBaseURL ?: throw AntigravityApiException.NetworkFailure("主机地址不可用")
        return apiClient.fetchHistory(baseURL, token(host), conversationId).messages
    }

    private suspend fun uploadPendingAttachments(
        attachments: List<PendingComposerAttachment>,
        conversationId: String,
        baseURL: String,
        authToken: String
    ): List<UploadedAttachmentRef> {
        if (attachments.isEmpty()) return emptyList()
        val uploaded = mutableListOf<UploadedAttachmentRef>()
        for (att in attachments) {
            val ref = apiClient.uploadAttachment(
                baseURL = baseURL,
                token = authToken,
                conversationId = conversationId,
                fileName = att.fileName,
                mimeType = att.mimeType,
                data = att.data
            )
            if (att.isImage) {
                storeMediaBytes(ref.uri, att.data)
            }
            uploaded.add(ref)
        }
        return uploaded
    }

    fun messages(conversationId: String): List<ChatMessage> =
        messagesByConversation[conversationId].orEmpty()

    fun isStreaming(conversationId: String): Boolean =
        streamingConversationIds.contains(conversationId)

    fun telemetry(conversationId: String): ConversationTelemetry? =
        telemetryByConversation[conversationId]

    // MARK: - Native Streaming Chat

    fun sendNativeMessage(
        text: String,
        conversationId: String,
        model: AntigravityModel? = null,
        effort: ThinkingEffortLevel? = null,
        orchestratorPlanner: OrchestratorPlannerModel? = null,
        attachments: List<PendingComposerAttachment> = emptyList()
    ) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() && attachments.isEmpty()) return
        if (selectedHost == null) {
            showBanner("暂未连接到电脑，请确认电脑端服务正在运行")
            return
        }

        val activeModel = model ?: preferences.defaultModel
        val activePlanner = orchestratorPlanner ?: preferences.defaultOrchestratorPlanner
        val activeEffort = activeModel.clampedEffort(effort ?: preferences.defaultEffort, activePlanner)

        detectedModelByConversation = detectedModelByConversation + (
            conversationId to ConversationDetectedModel(
                model = activeModel,
                effort = activeEffort,
                orchestratorPlanner = activePlanner,
                isOrchestrator = activeModel == AntigravityModel.ORCHESTRATOR,
                displayLabel = if (activeModel == AntigravityModel.ORCHESTRATOR) {
                    "Orchestrator (${activePlanner.shortTitle})"
                } else {
                    activeModel.shortTitle
                }
            )
            )

        val optimisticMedia = attachments.map { att ->
            val pendingUri = "pending://${att.id}/${att.fileName}"
            if (att.isImage) {
                storeMediaBytes(pendingUri, att.data)
            }
            UserMediaItem(
                id = att.id,
                uri = pendingUri,
                mimeType = att.mimeType,
                description = att.fileName
            )
        }

        val isLocallyStreaming = streamingConversationIds.contains(conversationId)
        val isRemotelyRunning = conversations.firstOrNull { it.id == conversationId }?.runState?.isActive == true
        if (isLocallyStreaming || isRemotelyRunning) {
            enqueueNativeMessage(
                text = trimmed,
                conversationId = conversationId,
                model = activeModel,
                effort = activeEffort,
                orchestratorPlanner = activePlanner,
                attachments = attachments,
                optimisticMedia = optimisticMedia,
                attachStreamIfNeeded = !isLocallyStreaming
            )
            return
        }

        val userId = UUID.randomUUID().toString()
        val clientMessageId = UUID.randomUUID().toString()
        if (attachments.isNotEmpty()) {
            pendingRetryAttachments[userId] = attachments
        }
        val curList = messagesByConversation[conversationId].orEmpty()
        remoteUserCountBaselineByMessageId[userId] = countConfirmedRemoteUserMessages(curList)
        val userMsg = ChatMessage(
            id = userId,
            role = ChatRole.USER,
            content = trimmed,
            createdAt = System.currentTimeMillis(),
            deliveryStatus = MessageDeliveryStatus.SENDING,
            sendModelId = activeModel.id,
            sendEffortLevel = activeEffort.levelValue,
            sendOrchestratorPlannerId = activePlanner.id,
            clientMessageId = clientMessageId,
            media = optimisticMedia
        )

        messagesByConversation = messagesByConversation + (conversationId to (curList + userMsg))

        dispatchUserMessageStream(
            conversationId = conversationId,
            userMessageId = userId,
            clientMessageId = clientMessageId,
            prompt = trimmed,
            model = activeModel,
            effort = activeEffort,
            orchestratorPlanner = activePlanner,
            attachments = attachments
        )
    }

    private fun countConfirmedRemoteUserMessages(messages: List<ChatMessage>): Int =
        messages.count { m ->
            m.role == ChatRole.USER &&
                m.deliveryStatus != MessageDeliveryStatus.SENDING &&
                m.deliveryStatus != MessageDeliveryStatus.QUEUED &&
                m.deliveryStatus != MessageDeliveryStatus.FAILED
        }

    private fun enqueueNativeMessage(
        text: String,
        conversationId: String,
        model: AntigravityModel,
        effort: ThinkingEffortLevel,
        orchestratorPlanner: OrchestratorPlannerModel,
        attachments: List<PendingComposerAttachment> = emptyList(),
        optimisticMedia: List<UserMediaItem> = emptyList(),
        attachStreamIfNeeded: Boolean
    ) {
        val initialHost = selectedHost ?: return
        val expectedHostId = initialHost.id
        var expectedConnGen = connectionGeneration

        val userId = UUID.randomUUID().toString()
        val clientMessageId = UUID.randomUUID().toString()
        val resolvedModelId = model.resolvedModelId(effort, orchestratorPlanner)
        if (attachments.isNotEmpty()) {
            pendingRetryAttachments[userId] = attachments
        }
        val curList = messagesByConversation[conversationId].orEmpty()
        remoteUserCountBaselineByMessageId[userId] = countConfirmedRemoteUserMessages(curList)
        val userMsg = ChatMessage(
            id = userId,
            role = ChatRole.USER,
            content = text,
            createdAt = System.currentTimeMillis(),
            deliveryStatus = MessageDeliveryStatus.SENDING,
            sendModelId = model.id,
            sendEffortLevel = effort.levelValue,
            sendOrchestratorPlannerId = orchestratorPlanner.id,
            clientMessageId = clientMessageId,
            media = optimisticMedia
        )
        messagesByConversation = messagesByConversation + (conversationId to (curList + userMsg))

        scope.launch {
            if (!directHealth.isConnected || effectiveBaseURL == null) {
                connectActiveHost(silent = true)
                if (selectedHostId != expectedHostId) return@launch
                expectedConnGen = connectionGeneration
            }
            val host = selectedHost
            val baseURL = effectiveBaseURL
            if (host == null || host.id != expectedHostId || connectionGeneration != expectedConnGen || baseURL == null) {
                if (selectedHostId == expectedHostId && connectionGeneration == expectedConnGen) {
                    mutateMessage(conversationId, userId) { it.copy(deliveryStatus = MessageDeliveryStatus.FAILED) }
                    showBanner("主机通道暂不可达，插队发送失败")
                }
                return@launch
            }
            try {
                val authToken = token(host)
                val uploadedRefs = uploadPendingAttachments(attachments, conversationId, baseURL, authToken)
                if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) return@launch
                if (uploadedRefs.isNotEmpty()) {
                    val syncedMedia = uploadedRefs.map { ref ->
                        UserMediaItem(id = ref.id, uri = ref.uri, mimeType = ref.mimeType, description = ref.fileName)
                    }
                    mutateMessage(conversationId, userId) { it.copy(media = syncedMedia) }
                }
                apiClient.queueMessage(
                    baseURL = baseURL,
                    token = authToken,
                    conversationId = conversationId,
                    prompt = text,
                    model = resolvedModelId,
                    permissionPreset = preferences.permissionPreset.rawValue,
                    clientMessageId = clientMessageId,
                    attachments = uploadedRefs
                )
                if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) return@launch
                pendingRetryAttachments.remove(userId)
                mutateMessage(conversationId, userId) {
                    if (it.deliveryStatus == MessageDeliveryStatus.SENT) it
                    else it.copy(deliveryStatus = MessageDeliveryStatus.QUEUED)
                }
                updateConversationRunState(conversationId, ConversationRunState.RUNNING, touchUpdateTime = true)
                if (attachStreamIfNeeded && !streamingConversationIds.contains(conversationId)) {
                    attachToRunningStream(
                        conversationId = conversationId,
                        model = model,
                        effort = effort,
                        orchestratorPlanner = orchestratorPlanner,
                        clientMessageId = clientMessageId
                    )
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) return@launch
                mutateMessage(conversationId, userId) { it.copy(deliveryStatus = MessageDeliveryStatus.FAILED) }
                showBanner("插队发送失败：${e.message ?: "网络异常"}")
            }
        }
    }

    private fun attachToRunningStream(
        conversationId: String,
        model: AntigravityModel,
        effort: ThinkingEffortLevel,
        orchestratorPlanner: OrchestratorPlannerModel,
        clientMessageId: String
    ) {
        val initialHost = selectedHost ?: return
        val expectedHostId = initialHost.id
        val expectedConnGen = connectionGeneration

        val resolvedModelId = model.resolvedModelId(effort, orchestratorPlanner)
        val displayModelLabel = model.displaySummary(effort, orchestratorPlanner)
        val streamToken = UUID.randomUUID().toString()
        val curList = messagesByConversation[conversationId].orEmpty().toMutableList()
        val firstPendingUserIdx = curList.indexOfFirst { m ->
            m.role == ChatRole.USER &&
                (m.deliveryStatus == MessageDeliveryStatus.SENDING || m.deliveryStatus == MessageDeliveryStatus.QUEUED)
        }
        val probeLimit = if (firstPendingUserIdx >= 0) firstPendingUserIdx else curList.size
        val reusableIdx = (probeLimit - 1 downTo 0).firstOrNull { idx ->
            val m = curList[idx]
            m.role == ChatRole.ASSISTANT && (m.isStreaming || m.isThinkingActive || m.isWorkingPlaceholder)
        }
        val assistantId: String
        if (reusableIdx != null) {
            val reused = curList[reusableIdx].copy(isStreaming = true)
            curList[reusableIdx] = reused
            assistantId = reused.id
        } else {
            assistantId = UUID.randomUUID().toString()
            val assistantMsg = ChatMessage(
                id = assistantId,
                role = ChatRole.ASSISTANT,
                isStreaming = true,
                isThinkingActive = false,
                isWorkingPlaceholder = true,
                createdAt = System.currentTimeMillis(),
                modelLabel = displayModelLabel
            )
            // 为正在运行的旧轮次插入助手占位气泡时，插在待发送/排队用户气泡之前，保证时间线顺序正确
            if (firstPendingUserIdx >= 0) {
                curList.add(firstPendingUserIdx, assistantMsg)
            } else {
                curList.add(assistantMsg)
            }
        }
        messagesByConversation = messagesByConversation + (conversationId to curList)

        activeStreamJobs[conversationId]?.cancel()
        activeStreamTokens[conversationId] = streamToken
        activeAssistantIds[conversationId] = assistantId
        activeStreamModelLabels[conversationId] = displayModelLabel
        streamingConversationIds = streamingConversationIds + conversationId
        updateConversationRunState(conversationId, ConversationRunState.RUNNING, touchUpdateTime = true)

        activeStreamJobs[conversationId] = scope.launch {
            val host = selectedHost
            val baseURL = effectiveBaseURL
            var lastError: Throwable? = null
            if (host != null && host.id == expectedHostId && baseURL != null) {
                try {
                    streamClient.streamMessage(
                        baseURL = baseURL,
                        token = token(host),
                        conversationId = conversationId,
                        prompt = "",
                        model = resolvedModelId,
                        permissionPreset = preferences.permissionPreset.rawValue,
                        clientMessageId = clientMessageId,
                        resumeOnly = true
                    ).collect { event ->
                        if (activeStreamTokens[conversationId] != streamToken ||
                            selectedHostId != expectedHostId ||
                            connectionGeneration != expectedConnGen
                        ) return@collect
                        if (event.type != "stream_connected") {
                            val currentTargetId = activeAssistantIds[conversationId] ?: assistantId
                            applyStreamEvent(event, conversationId, currentTargetId)
                        }
                    }
                } catch (c: CancellationException) {
                    lastError = c
                } catch (e: Throwable) {
                    lastError = e
                }
            }

            val isStillOwner = activeStreamTokens[conversationId] == streamToken &&
                selectedHostId == expectedHostId &&
                connectionGeneration == expectedConnGen
            if (!isStillOwner) {
                if (selectedHostId == expectedHostId && connectionGeneration == expectedConnGen) {
                    finalizeAssistantMessage(conversationId, assistantId, null)
                }
                return@launch
            }

            val finalTargetId = activeAssistantIds.remove(conversationId) ?: assistantId
            activeStreamTokens.remove(conversationId)
            activeStreamModelLabels.remove(conversationId)
            activeStreamJobs.remove(conversationId)
            streamingConversationIds = streamingConversationIds - conversationId

            if (lastError != null && lastError !is CancellationException) {
                finalizeAssistantMessage(conversationId, finalTargetId, lastError.message ?: "流式附着中断")
            } else {
                finalizeAssistantMessage(conversationId, finalTargetId, null)
            }
            closeDanglingCompaction(conversationId)
            updateConversationRunState(conversationId, ConversationRunState.IDLE, touchUpdateTime = false)
            loadConversationHistory(conversationId, force = true)
            loadConversationTelemetry(conversationId)
            refreshConversations(includeArchived = true, silent = true)
            refreshStudioOverview(force = false, silent = true)
        }
    }

    fun retryFailedMessage(conversationId: String, userMessageId: String) {
        val curList = messagesByConversation[conversationId]?.toMutableList() ?: return
        val idx = curList.indexOfFirst { it.id == userMessageId }
        if (idx < 0) return

        val target = curList.removeAt(idx)
        val savedAttachments = pendingRetryAttachments.remove(userMessageId).orEmpty()
        val activeModel = target.sendModelId?.let { AntigravityModel.fromRaw(it) } ?: preferences.defaultModel
        val activePlanner = target.sendOrchestratorPlannerId?.let { OrchestratorPlannerModel.fromId(it) }
            ?: preferences.defaultOrchestratorPlanner
        val activeEffort = activeModel.clampedEffort(
            target.sendEffortLevel?.let { ThinkingEffortLevel.fromLevelValue(it) } ?: preferences.defaultEffort,
            activePlanner
        )

        val isBusy = streamingConversationIds.contains(conversationId) ||
            conversations.firstOrNull { it.id == conversationId }?.runState?.isActive == true
        if (isBusy) {
            messagesByConversation = messagesByConversation + (conversationId to curList)
            enqueueNativeMessage(
                text = target.content,
                conversationId = conversationId,
                model = activeModel,
                effort = activeEffort,
                orchestratorPlanner = activePlanner,
                attachments = savedAttachments,
                optimisticMedia = target.media,
                attachStreamIfNeeded = !streamingConversationIds.contains(conversationId)
            )
            return
        }

        val cmid = UUID.randomUUID().toString()
        val retried = target.copy(
            deliveryStatus = MessageDeliveryStatus.SENDING,
            createdAt = System.currentTimeMillis(),
            clientMessageId = cmid
        )
        if (savedAttachments.isNotEmpty()) {
            pendingRetryAttachments[retried.id] = savedAttachments
        }
        remoteUserCountBaselineByMessageId[retried.id] = countConfirmedRemoteUserMessages(curList)
        curList.add(retried)
        messagesByConversation = messagesByConversation + (conversationId to curList)

        dispatchUserMessageStream(
            conversationId = conversationId,
            userMessageId = retried.id,
            clientMessageId = cmid,
            prompt = retried.content,
            model = activeModel,
            effort = activeEffort,
            orchestratorPlanner = activePlanner,
            attachments = savedAttachments
        )
    }

    private fun dispatchUserMessageStream(
        conversationId: String,
        userMessageId: String,
        clientMessageId: String,
        prompt: String,
        model: AntigravityModel,
        effort: ThinkingEffortLevel,
        orchestratorPlanner: OrchestratorPlannerModel,
        attachments: List<PendingComposerAttachment> = emptyList()
    ) {
        val expectedHostId = selectedHost?.id
        val resolvedModelId = model.resolvedModelId(effort, orchestratorPlanner)
        val displayModelLabel = model.displaySummary(effort, orchestratorPlanner)
        val assistantId = UUID.randomUUID().toString()
        val streamToken = UUID.randomUUID().toString()
        val assistantMsg = ChatMessage(
            id = assistantId,
            role = ChatRole.ASSISTANT,
            isStreaming = true,
            isThinkingActive = false,
            isWorkingPlaceholder = true,
            createdAt = System.currentTimeMillis(),
            modelLabel = displayModelLabel
        )

        val listWithAssistant = messagesByConversation[conversationId].orEmpty() + assistantMsg
        messagesByConversation = messagesByConversation + (conversationId to listWithAssistant)

        activeStreamJobs[conversationId]?.cancel()
        activeStreamTokens[conversationId] = streamToken
        activeAssistantIds[conversationId] = assistantId
        activeStreamModelLabels[conversationId] = displayModelLabel
        streamingConversationIds = streamingConversationIds + conversationId
        updateConversationRunState(conversationId, ConversationRunState.RUNNING, touchUpdateTime = true)

        activeStreamJobs[conversationId] = scope.launch {
            if (!directHealth.isConnected || effectiveBaseURL == null) {
                for (waitAttempt in 0 until 2) {
                    if (!isActive || activeStreamTokens[conversationId] != streamToken || selectedHostId != expectedHostId) break
                    connectActiveHost(silent = true)
                    if (directHealth.isConnected && effectiveBaseURL != null) break
                    if (waitAttempt == 0) delay(1500L)
                }
            }

            var didConfirmDelivery = false
            var lastError: Throwable? = null
            var uploadedRefs: List<UploadedAttachmentRef>? = null

            for (dispatchAttempt in 0 until 2) {
                if (!isActive || activeStreamTokens[conversationId] != streamToken || selectedHostId != expectedHostId) break
                val host = selectedHost
                val baseURL = effectiveBaseURL
                if (host == null || host.id != expectedHostId || baseURL == null) {
                    lastError = AntigravityApiException.NetworkFailure("主机通道暂不可达")
                    if (dispatchAttempt == 0 && selectedHostId == expectedHostId) {
                        delay(1800L)
                        connectActiveHost(silent = true)
                        continue
                    }
                    break
                }

                try {
                    val authToken = token(host)
                    if (uploadedRefs == null) {
                        uploadedRefs = uploadPendingAttachments(attachments, conversationId, baseURL, authToken)
                        if (activeStreamTokens[conversationId] != streamToken || selectedHostId != expectedHostId) break
                        if (!uploadedRefs.isNullOrEmpty()) {
                            val syncedMedia = uploadedRefs.orEmpty().map { ref ->
                                UserMediaItem(
                                    id = ref.id,
                                    uri = ref.uri,
                                    mimeType = ref.mimeType,
                                    description = ref.fileName
                                )
                            }
                            mutateMessage(conversationId, userMessageId) { it.copy(media = syncedMedia) }
                        }
                    }

                    streamClient.streamMessage(
                        baseURL = baseURL,
                        token = authToken,
                        conversationId = conversationId,
                        prompt = prompt,
                        model = resolvedModelId,
                        permissionPreset = preferences.permissionPreset.rawValue,
                        clientMessageId = clientMessageId,
                        attachments = uploadedRefs.orEmpty()
                    ).collect { event ->
                        if (activeStreamTokens[conversationId] != streamToken || selectedHostId != expectedHostId) return@collect
                        if (!didConfirmDelivery) {
                            didConfirmDelivery = true
                            pendingRetryAttachments.remove(userMessageId)
                            mutateMessage(conversationId, userMessageId) {
                                it.copy(deliveryStatus = MessageDeliveryStatus.SENT)
                            }
                        }
                        if (event.type != "stream_connected") {
                            val currentTargetId = activeAssistantIds[conversationId] ?: assistantId
                            applyStreamEvent(event, conversationId, currentTargetId)
                        }
                    }
                    lastError = null
                    break
                } catch (c: CancellationException) {
                    lastError = c
                    break
                } catch (e: Throwable) {
                    lastError = e
                    if (!didConfirmDelivery && dispatchAttempt == 0 && selectedHostId == expectedHostId) {
                        delay(2000L)
                        connectActiveHost(silent = true)
                        continue
                    }
                    break
                }
            }

            val isStillOwner = activeStreamTokens[conversationId] == streamToken && selectedHostId == expectedHostId
            if (!isStillOwner) {
                if (selectedHostId == expectedHostId) {
                    finalizeAssistantMessage(conversationId, assistantId, null)
                }
                return@launch
            }

            val finalTargetId = activeAssistantIds.remove(conversationId) ?: assistantId
            activeStreamTokens.remove(conversationId)
            activeStreamModelLabels.remove(conversationId)
            activeStreamJobs.remove(conversationId)
            streamingConversationIds = streamingConversationIds - conversationId

            if (lastError is CancellationException) {
                if (!didConfirmDelivery) {
                    mutateMessage(conversationId, userMessageId) {
                        if (it.deliveryStatus == MessageDeliveryStatus.SENDING) {
                            it.copy(deliveryStatus = MessageDeliveryStatus.FAILED)
                        } else it
                    }
                    removeEmptyAssistantPlaceholder(conversationId, finalTargetId)
                } else {
                    finalizeAssistantMessage(conversationId, finalTargetId, null)
                }
            } else if (lastError != null && !didConfirmDelivery) {
                mutateMessage(conversationId, userMessageId) {
                    it.copy(deliveryStatus = MessageDeliveryStatus.FAILED)
                }
                removeEmptyAssistantPlaceholder(conversationId, finalTargetId)
            } else if (lastError != null) {
                finalizeAssistantMessage(conversationId, finalTargetId, lastError.message ?: "流式传输失败")
            } else {
                finalizeAssistantMessage(conversationId, finalTargetId, null)
            }

            closeDanglingCompaction(conversationId)
            updateConversationRunState(conversationId, ConversationRunState.IDLE, touchUpdateTime = false)
            if (didConfirmDelivery) {
                loadConversationHistory(conversationId, force = true)
                loadConversationTelemetry(conversationId)
                refreshConversations(includeArchived = true, silent = true)
                refreshStudioOverview(force = false, silent = true)
            }
        }
    }

    private fun removeEmptyAssistantPlaceholder(conversationId: String, assistantMessageId: String) {
        val list = messagesByConversation[conversationId] ?: return
        val target = list.firstOrNull { it.id == assistantMessageId } ?: return
        val isEmpty = target.content.isEmpty() &&
            target.thinking.isEmpty() &&
            target.toolCalls.isEmpty() &&
            target.timelineSegments.isEmpty() &&
            target.planSteps.isEmpty() &&
            target.approvals.isEmpty() &&
            target.artifacts.isEmpty() &&
            target.turnDiff == null &&
            target.errorMessage.isNullOrEmpty()
        if (isEmpty) {
            messagesByConversation = messagesByConversation + (conversationId to list.filterNot { it.id == assistantMessageId })
        }
    }

    fun cancelNativeStream(conversationId: String) {
        flushStreamDeltaBuffer(conversationId)
        activeStreamTokens.remove(conversationId)
        activeStreamJobs.remove(conversationId)?.cancel()
        val targetAid = activeAssistantIds.remove(conversationId)
        activeStreamModelLabels.remove(conversationId)

        // 取消时将当前会话所有 SENDING / QUEUED 本地用户气泡转为 FAILED（支持一键重试）
        messagesByConversation[conversationId]?.let { existing ->
            var changed = false
            val nextList = existing.map { m ->
                if (m.role == ChatRole.USER &&
                    (m.deliveryStatus == MessageDeliveryStatus.SENDING || m.deliveryStatus == MessageDeliveryStatus.QUEUED)
                ) {
                    changed = true
                    m.copy(deliveryStatus = MessageDeliveryStatus.FAILED)
                } else m
            }
            if (changed) {
                messagesByConversation = messagesByConversation + (conversationId to nextList)
            }
        }

        if (targetAid != null) {
            finalizeAssistantMessage(conversationId, targetAid, null)
            removeEmptyAssistantPlaceholder(conversationId, targetAid)
        }
        closeDanglingCompaction(conversationId)
        streamingConversationIds = streamingConversationIds - conversationId

        val host = selectedHost
        val baseURL = effectiveBaseURL
        if (host != null && baseURL != null) {
            val expectedHostId = host.id
            val expectedConnGen = connectionGeneration
            updateConversationRunState(conversationId, ConversationRunState.CANCELLING, touchUpdateTime = false)
            scope.launch {
                try {
                    apiClient.cancelRun(baseURL, token(host), conversationId)
                    if (selectedHostId == expectedHostId &&
                        connectionGeneration == expectedConnGen &&
                        !streamingConversationIds.contains(conversationId)
                    ) {
                        updateConversationRunState(conversationId, ConversationRunState.IDLE, touchUpdateTime = false)
                    }
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Exception) {
                    if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) return@launch
                    showBanner("停止请求未送达桌面端，正在同步真实状态…")
                    refreshConversations(includeArchived = true, silent = true)
                    loadConversationHistory(conversationId, force = true)
                }
            }
        } else {
            // 离线取消时立即复位 IDLE，避免永久卡在 CANCELLING
            updateConversationRunState(conversationId, ConversationRunState.IDLE, touchUpdateTime = false)
        }
    }

    fun submitQuestionAnswers(conversationId: String, tool: ToolCallItem, draft: List<QuestionAnswer>, cancel: Boolean) {
        val host = selectedHost ?: return
        val baseURL = effectiveBaseURL ?: return
        val generation = connectionGeneration
        val original = tool.askQuestion ?: return
        val submission = original.submission(draft, cancel)
        val pending = original.copy(
            status = if (cancel) "cancelled" else "answered", answers = submission.answers, submitting = true
        )

        // History reloads can replace the message ID. Only settle our own in-flight snapshot.
        fun replace(expected: AskQuestion, next: AskQuestion): Boolean {
            if (selectedHostId != host.id || connectionGeneration != generation) return false
            val messages = messagesByConversation[conversationId] ?: return false
            val message = messages.firstOrNull { msg ->
                msg.toolCalls.any { it.id == tool.id && it.askQuestion == expected }
            } ?: return false
            val current = message.toolCalls.first { it.id == tool.id }
            mutateMessage(conversationId, message.id) { withQuestion(it, current, next) }
            return true
        }

        if (!replace(original, pending)) return
        scope.launch {
            try {
                apiClient.submitQuestionAnswers(baseURL, token(host), conversationId, submission)
                replace(pending, pending.copy(submitting = false))
            } catch (e: CancellationException) {
                replace(pending, original)
                throw e
            } catch (e: Exception) {
                if (replace(pending, original)) {
                    showBanner(if (e is AntigravityApiException.HttpStatus && e.code == 409)
                        "提问已变化，正在刷新会话" else "提交回答失败，已保留填写内容，请重试")
                }
            }
            if (selectedHostId == host.id && connectionGeneration == generation &&
                conversationId !in streamingConversationIds
            ) loadConversationHistory(conversationId, force = true)
        }
    }

    fun resolveApproval(
        conversationId: String,
        messageId: String,
        approvalId: String,
        decision: ApprovalDecision
    ) {
        val host = selectedHost ?: return
        val baseURL = effectiveBaseURL ?: return
        val expectedHostId = host.id
        val expectedConnGen = connectionGeneration
        mutateMessage(conversationId, messageId) { msg ->
            msg.copy(
                approvals = msg.approvals.map {
                    if (it.id == approvalId) it.copy(decision = decision) else it
                }
            )
        }
        scope.launch {
            fun rollbackApprovalDecision() {
                val list = messagesByConversation[conversationId] ?: return
                var mutated = false
                val updated = list.map { m ->
                    if (m.approvals.any { it.id == approvalId }) {
                        mutated = true
                        m.copy(
                            approvals = m.approvals.map {
                                if (it.id == approvalId) it.copy(decision = null) else it
                            }
                        )
                    } else m
                }
                if (mutated) {
                    messagesByConversation = messagesByConversation + (conversationId to updated)
                }
            }

            try {
                val resp = apiClient.submitApproval(baseURL, token(host), conversationId, approvalId, decision)
                if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) return@launch
                if (resp.applied == false || resp.desktopRequired == true) {
                    rollbackApprovalDecision()
                    showBanner(resp.message ?: "当前操作需在 Mac / Win 桌面端完成确认")
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) return@launch
                rollbackApprovalDecision()
                showBanner("提交审批失败：${e.message ?: "网络异常"}")
            }
        }
    }

    private fun closeActiveThinkingSegments(
        segments: List<ChatTimelineSegment>,
        fallbackDuration: Double? = null,
        nowMs: Long = System.currentTimeMillis()
    ): List<ChatTimelineSegment> {
        var changed = false
        val updated = segments.map { seg ->
            if (seg.kind == "thinking" && seg.isActive == true) {
                changed = true
                val computed = seg.durationSeconds
                    ?: seg.createdAt?.let { maxOf(0.1, (nowMs - it) / 1000.0) }
                    ?: fallbackDuration
                seg.copy(isActive = false, completedAt = seg.completedAt ?: nowMs, durationSeconds = computed)
            } else seg
        }
        return if (changed) updated else segments
    }

    private fun closeDanglingCompaction(conversationId: String) {
        val list = messagesByConversation[conversationId] ?: return
        if (list.none { it.role == ChatRole.SYSTEM && it.systemKind == "compaction" && it.isStreaming }) return
        val updated = list.map { m ->
            if (m.role == ChatRole.SYSTEM && m.systemKind == "compaction" && m.isStreaming) {
                m.copy(isStreaming = false)
            } else m
        }
        messagesByConversation = messagesByConversation + (conversationId to updated)
    }

    // MARK: - Stream Delta Coalescing Buffer (50ms Batching)

    private fun enqueueStreamDelta(
        conversationId: String,
        assistantMessageId: String,
        op: PendingStreamDeltaOp
    ) {
        val existing = streamDeltaBuffers[conversationId]
        if (existing != null && existing.assistantMessageId != assistantMessageId) {
            flushStreamDeltaBuffer(conversationId)
        }
        val buffer = streamDeltaBuffers.getOrPut(conversationId) { StreamDeltaBuffer(assistantMessageId) }
        val last = buffer.ops.lastOrNull()
        when {
            last is PendingStreamDeltaOp.Text && op is PendingStreamDeltaOp.Text && last.stepIndex == op.stepIndex -> {
                buffer.ops[buffer.ops.lastIndex] = PendingStreamDeltaOp.Text(last.stepIndex, last.chunk + op.chunk)
            }
            last is PendingStreamDeltaOp.Thought && op is PendingStreamDeltaOp.Thought && last.stepIndex == op.stepIndex -> {
                buffer.ops[buffer.ops.lastIndex] = PendingStreamDeltaOp.Thought(last.stepIndex, last.chunk + op.chunk)
            }
            else -> buffer.ops.add(op)
        }
        if (buffer.flushJob == null) {
            val expectedGen = connectionGeneration
            val expectedTok = activeStreamTokens[conversationId]
            buffer.flushJob = scope.launch {
                delay(50L)
                if (connectionGeneration != expectedGen || activeStreamTokens[conversationId] != expectedTok) return@launch
                flushStreamDeltaBuffer(conversationId)
            }
        }
    }

    private fun flushStreamDeltaBuffer(conversationId: String) {
        val buffer = streamDeltaBuffers.remove(conversationId) ?: return
        buffer.flushJob?.cancel()
        if (buffer.ops.isEmpty()) return
        val now = System.currentTimeMillis()
        mutateMessage(conversationId, buffer.assistantMessageId) { initial ->
            var msg = initial
            for (op in buffer.ops) {
                when (op) {
                    is PendingStreamDeltaOp.Thought -> {
                        val chunk = op.chunk
                        if (chunk.isEmpty()) continue
                        val segs = msg.timelineSegments.toMutableList()
                        val stepIdx = op.stepIndex
                        if (stepIdx != null) {
                            val segId = "live-think-$stepIdx"
                            val idx = segs.indexOfFirst { it.id == segId }
                            if (idx >= 0) {
                                val old = segs[idx]
                                segs[idx] = old.copy(text = old.text.orEmpty() + chunk, isActive = true)
                            } else {
                                val closed = closeActiveThinkingSegments(segs, nowMs = now)
                                segs.clear()
                                segs.addAll(closed)
                                segs.add(
                                    ChatTimelineSegment(
                                        id = segId,
                                        kind = "thinking",
                                        text = chunk,
                                        isActive = true,
                                        stepIndex = stepIdx,
                                        createdAt = now
                                    )
                                )
                            }
                        } else if (segs.lastOrNull()?.kind == "thinking") {
                            val lastIdx = segs.lastIndex
                            val old = segs[lastIdx]
                            segs[lastIdx] = old.copy(text = old.text.orEmpty() + chunk, isActive = true)
                        } else {
                            val closed = closeActiveThinkingSegments(segs, nowMs = now)
                            segs.clear()
                            segs.addAll(closed)
                            segs.add(
                                ChatTimelineSegment(
                                    id = "live-think-u-${segs.size}",
                                    kind = "thinking",
                                    text = chunk,
                                    isActive = true,
                                    stepIndex = null,
                                    createdAt = now
                                )
                            )
                        }
                        msg = msg.copy(
                            isWorkingPlaceholder = false,
                            thinkingStartedAt = msg.thinkingStartedAt ?: now,
                            isThinkingActive = true,
                            thinking = msg.thinking + chunk,
                            timelineSegments = segs
                        )
                    }

                    is PendingStreamDeltaOp.Text -> {
                        val chunk = op.chunk
                        if (chunk.isEmpty()) continue
                        val closedDur = if (msg.isThinkingActive && msg.thinking.isNotEmpty() && msg.thinkingDurationSeconds == null) {
                            msg.thinkingStartedAt?.let { maxOf(0.1, (now - it) / 1000.0) }
                        } else msg.thinkingDurationSeconds
                        val segs = closeActiveThinkingSegments(msg.timelineSegments, closedDur, now).toMutableList()
                        val stepIdx = op.stepIndex
                        if (stepIdx != null) {
                            val segId = "live-text-$stepIdx"
                            val idx = segs.indexOfFirst { it.id == segId }
                            if (idx >= 0) {
                                val old = segs[idx]
                                segs[idx] = old.copy(text = old.text.orEmpty() + chunk, completedAt = now)
                            } else {
                                val cleaned = if (chunk.startsWith("\n\n")) chunk.removePrefix("\n\n") else chunk
                                segs.add(
                                    ChatTimelineSegment(
                                        id = segId,
                                        kind = "text",
                                        text = cleaned,
                                        stepIndex = stepIdx,
                                        createdAt = now,
                                        completedAt = now
                                    )
                                )
                            }
                        } else if (segs.lastOrNull()?.kind == "text") {
                            val lastIdx = segs.lastIndex
                            val old = segs[lastIdx]
                            segs[lastIdx] = old.copy(text = old.text.orEmpty() + chunk, completedAt = now)
                        } else {
                            val cleaned = if (chunk.startsWith("\n\n")) chunk.removePrefix("\n\n") else chunk
                            segs.add(
                                ChatTimelineSegment(
                                    id = "live-text-u-${segs.size}",
                                    kind = "text",
                                    text = cleaned,
                                    stepIndex = null,
                                    createdAt = now,
                                    completedAt = now
                                )
                            )
                        }
                        msg = msg.copy(
                            isWorkingPlaceholder = false,
                            isThinkingActive = false,
                            thinkingDurationSeconds = closedDur,
                            content = msg.content + chunk,
                            timelineSegments = segs
                        )
                    }
                }
            }
            msg
        }
    }

    private fun clearAllStreamDeltaBuffers() {
        streamDeltaBuffers.values.forEach { it.flushJob?.cancel() }
        streamDeltaBuffers.clear()
    }

    private fun applyStreamEvent(
        event: StreamEventPayload,
        conversationId: String,
        assistantMessageId: String
    ) {
        if (event.type == "thought_delta") {
            val chunk = event.delta ?: event.text.orEmpty()
            if (chunk.isNotEmpty()) {
                enqueueStreamDelta(
                    conversationId = conversationId,
                    assistantMessageId = assistantMessageId,
                    op = PendingStreamDeltaOp.Thought(event.stepIndex, chunk)
                )
            }
            return
        }
        if (event.type == "text_delta") {
            val chunk = event.delta ?: event.text.orEmpty()
            if (chunk.isNotEmpty()) {
                enqueueStreamDelta(
                    conversationId = conversationId,
                    assistantMessageId = assistantMessageId,
                    op = PendingStreamDeltaOp.Text(event.stepIndex, chunk)
                )
            }
            return
        }

        // 任何非 delta 事件前先同步 flush 50ms 缓冲，保证时间线绝对严格有序
        flushStreamDeltaBuffer(conversationId)

        val now = System.currentTimeMillis()
        if (event.askQuestion?.status == "waiting" || event.type == "approval_request") {
            conversations.firstOrNull { it.id == conversationId }?.let { row ->
                val state = (row.state ?: ConversationState()).copy(needsDecision = true,
                    taskEventEpoch = event.toolId ?: assistantMessageId)
                observeTasks(listOf(row.copy(state = state)))
            }
        }
        if (event.askQuestion != null) {
            val messages = messagesByConversation[conversationId].orEmpty()
            val target = messages.lastOrNull { msg -> msg.toolCalls.any { it.id == event.toolId } }
                ?: messages.lastOrNull { it.id == assistantMessageId }
                ?: messages.lastOrNull { it.role == ChatRole.ASSISTANT && it.isStreaming }
                ?: return
            mutateMessage(conversationId, target.id) { msg ->
                val updated = applyStreamSnapshot(msg, event, now)
                if (updated === msg || !msg.isThinkingActive) updated else updated.copy(
                    timelineSegments = closeActiveThinkingSegments(updated.timelineSegments, msg.thinkingDurationSeconds, now)
                )
            }
            return
        }
        when (event.type) {
            "working" -> {
                mutateMessage(conversationId, assistantMessageId) { msg ->
                    msg.copy(isStreaming = true, isWorkingPlaceholder = true)
                }
                return
            }

            "focus_update", "plan_update", "artifact_update" -> {
                mutateMessage(conversationId, assistantMessageId) { msg ->
                    applyStreamSnapshot(msg, event, now)
                }
                return
            }

            "queued_ack" -> {
                val cmid = event.clientMessageId
                val list = messagesByConversation[conversationId]?.toMutableList() ?: return
                val idx = when {
                    !cmid.isNullOrBlank() -> list.indexOfLast { it.role == ChatRole.USER && it.clientMessageId == cmid }
                    !event.text.isNullOrBlank() -> list.indexOfLast {
                        it.role == ChatRole.USER &&
                            (it.deliveryStatus == MessageDeliveryStatus.SENDING || it.deliveryStatus == MessageDeliveryStatus.QUEUED) &&
                            it.content == event.text
                    }
                    else -> -1
                }
                if (idx >= 0 && list[idx].deliveryStatus != MessageDeliveryStatus.SENT) {
                    list[idx] = list[idx].copy(deliveryStatus = MessageDeliveryStatus.QUEUED, queuedAt = list[idx].queuedAt ?: now)
                    messagesByConversation = messagesByConversation + (conversationId to list)
                }
                return
            }

            "user_message" -> {
                val incomingText = event.text?.trim().orEmpty()
                if (incomingText.isEmpty()) return
                val list = messagesByConversation[conversationId]?.toMutableList() ?: mutableListOf()

                // 1. 闭合上一回合的助手消息
                val prevIdx = list.indexOfFirst { it.id == assistantMessageId }
                if (prevIdx >= 0) {
                    val prev = list[prevIdx]
                    val closedDur = if (prev.thinkingDurationSeconds == null && prev.thinking.isNotEmpty()) {
                        prev.thinkingStartedAt?.let { maxOf(0.1, (now - it) / 1000.0) }
                    } else prev.thinkingDurationSeconds
                    val finalizedPrev = prev.copy(
                        isStreaming = false,
                        isThinkingActive = false,
                        isWorkingPlaceholder = false,
                        focusText = null,
                        completedAt = prev.completedAt ?: now,
                        thinkingDurationSeconds = closedDur,
                        timelineSegments = closeActiveThinkingSegments(prev.timelineSegments, closedDur, now)
                    )
                    if (!finalizedPrev.hasVisibleAssistantContent) {
                        list.removeAt(prevIdx)
                    } else {
                        list[prevIdx] = finalizedPrev
                    }
                }

                // 2. 对齐本地已插队用户消息或新增桌面端插队消息
                val cmid = event.clientMessageId
                val existingUserIdx = list.indexOfLast { m ->
                    m.role == ChatRole.USER && (
                        (!cmid.isNullOrBlank() && m.clientMessageId == cmid) ||
                            ((m.deliveryStatus == MessageDeliveryStatus.QUEUED || m.deliveryStatus == MessageDeliveryStatus.SENDING) &&
                                m.content.trim() == incomingText)
                        )
                }
                val promotedUser = if (existingUserIdx >= 0) {
                    list.removeAt(existingUserIdx).copy(deliveryStatus = MessageDeliveryStatus.SENT)
                } else {
                    val uniqueSuffix = event.seq?.toString() ?: UUID.randomUUID().toString()
                    ChatMessage(
                        id = event.messageId ?: "user-live-${event.stepIndex ?: "na"}-$uniqueSuffix",
                        role = ChatRole.USER,
                        content = incomingText,
                        deliveryStatus = MessageDeliveryStatus.SENT,
                        clientMessageId = cmid,
                        createdAt = now
                    )
                }
                list.add(promotedUser)

                // 3. 立即追加下一回合助手 Working 占位
                val nextAssistantId = UUID.randomUUID().toString()
                list.add(
                    ChatMessage(
                        id = nextAssistantId,
                        role = ChatRole.ASSISTANT,
                        isStreaming = true,
                        isThinkingActive = false,
                        isWorkingPlaceholder = true,
                        createdAt = now,
                        modelLabel = activeStreamModelLabels[conversationId]
                    )
                )
                activeAssistantIds[conversationId] = nextAssistantId
                messagesByConversation = messagesByConversation + (conversationId to list)
                return
            }

            "compaction" -> {
                val isRunning = event.toolStatus == "running"
                val list = messagesByConversation[conversationId]?.toMutableList() ?: mutableListOf()
                val uniqueSuffix = event.seq?.toString() ?: UUID.randomUUID().toString()
                val existingIdx = list.indexOfLast { it.role == ChatRole.SYSTEM && it.systemKind == "compaction" && it.isStreaming }
                if (existingIdx >= 0) {
                    val old = list[existingIdx]
                    list[existingIdx] = old.copy(
                        content = event.text ?: if (isRunning) "正在压缩上下文…" else "上下文已压缩",
                        isStreaming = isRunning,
                        compactionBeforeTokens = event.compactionBeforeTokens ?: old.compactionBeforeTokens,
                        compactionAfterTokens = event.compactionAfterTokens ?: old.compactionAfterTokens
                    )
                    messagesByConversation = messagesByConversation + (conversationId to list)
                } else {
                    val cpMsg = ChatMessage(
                        id = "compaction-live-${event.stepIndex ?: "na"}-$uniqueSuffix",
                        role = ChatRole.SYSTEM,
                        content = event.text ?: if (isRunning) "正在压缩上下文…" else "上下文已压缩",
                        systemKind = "compaction",
                        isStreaming = isRunning,
                        compactionBeforeTokens = event.compactionBeforeTokens,
                        compactionAfterTokens = event.compactionAfterTokens,
                        createdAt = now
                    )
                    val aidIdx = list.indexOfFirst { it.id == assistantMessageId }
                    if (aidIdx >= 0) {
                        val cur = list[aidIdx]
                        val hasSubstantial = cur.content.isNotEmpty() ||
                            cur.thinking.isNotEmpty() ||
                            cur.toolCalls.isNotEmpty() ||
                            cur.timelineSegments.isNotEmpty() ||
                            cur.planSteps.isNotEmpty() ||
                            cur.artifacts.isNotEmpty()
                        if (hasSubstantial) {
                            // 与历史 CHECKPOINT 切分对齐：前半轮定稿，压缩条紧随其后，后续输出进新助手气泡
                            finalizeAssistantMessage(conversationId, assistantMessageId, null)
                            val updatedList = messagesByConversation[conversationId]?.toMutableList() ?: mutableListOf()
                            val newAssistantId = UUID.randomUUID().toString()
                            val newAssistant = ChatMessage(
                                id = newAssistantId,
                                role = ChatRole.ASSISTANT,
                                isStreaming = true,
                                isThinkingActive = false,
                                isWorkingPlaceholder = true,
                                createdAt = now,
                                modelLabel = activeStreamModelLabels[conversationId] ?: cur.modelLabel
                            )
                            val finalizedIdx = updatedList.indexOfFirst { it.id == assistantMessageId }
                            if (finalizedIdx >= 0) {
                                updatedList.add(finalizedIdx + 1, cpMsg)
                                updatedList.add(finalizedIdx + 2, newAssistant)
                            } else {
                                updatedList.add(cpMsg)
                                updatedList.add(newAssistant)
                            }
                            activeAssistantIds[conversationId] = newAssistantId
                            messagesByConversation = messagesByConversation + (conversationId to updatedList)
                        } else {
                            list.add(aidIdx, cpMsg)
                            messagesByConversation = messagesByConversation + (conversationId to list)
                        }
                    } else {
                        list.add(cpMsg)
                        messagesByConversation = messagesByConversation + (conversationId to list)
                    }
                }
                if (!isRunning) {
                    scope.launch { loadConversationTelemetry(conversationId) }
                }
                return
            }
        }

        mutateMessage(conversationId, assistantMessageId) { msg ->
            when (event.type) {
                "thought_done" -> {
                    val dur = event.durationSeconds ?: msg.thinkingStartedAt?.let {
                        maxOf(0.1, (now - it) / 1000.0)
                    }
                    val targetStep = event.stepIndex
                    val segs = msg.timelineSegments.map { seg ->
                        if (seg.kind == "thinking" && (targetStep == null || seg.id == "live-think-$targetStep")) {
                            seg.copy(isActive = false, completedAt = now, durationSeconds = dur ?: seg.durationSeconds)
                        } else seg
                    }
                    msg.copy(
                        isThinkingActive = false,
                        thinkingDurationSeconds = dur,
                        timelineSegments = segs
                    )
                }

                "text_replace" -> {
                    val replacement = event.text ?: event.delta.orEmpty()
                    val closedDur = if (msg.isThinkingActive && msg.thinking.isNotEmpty() && msg.thinkingDurationSeconds == null) {
                        msg.thinkingStartedAt?.let { maxOf(0.1, (now - it) / 1000.0) }
                    } else msg.thinkingDurationSeconds
                    val segs = closeActiveThinkingSegments(msg.timelineSegments, closedDur, now).toMutableList()
                    val cleaned = if (replacement.startsWith("\n\n")) replacement.removePrefix("\n\n") else replacement
                    val stepIdx = event.stepIndex
                    if (stepIdx != null) {
                        val segId = "live-text-$stepIdx"
                        val idx = segs.indexOfFirst { it.id == segId }
                        if (idx >= 0) {
                            segs[idx] = segs[idx].copy(text = cleaned, completedAt = now)
                        } else {
                            segs.add(
                                ChatTimelineSegment(
                                    id = segId,
                                    kind = "text",
                                    text = cleaned,
                                    stepIndex = stepIdx,
                                    createdAt = now,
                                    completedAt = now
                                )
                            )
                        }
                    } else {
                        val lastTextIdx = segs.indexOfLast { it.kind == "text" }
                        if (lastTextIdx >= 0) {
                            segs[lastTextIdx] = segs[lastTextIdx].copy(text = cleaned, completedAt = now)
                        } else {
                            segs.add(
                                ChatTimelineSegment(
                                    id = "live-text-0",
                                    kind = "text",
                                    text = cleaned,
                                    createdAt = now,
                                    completedAt = now
                                )
                            )
                        }
                    }
                    val combinedText = segs.filter { it.kind == "text" }.mapNotNull { it.text }.joinToString("\n\n")
                    msg.copy(
                        isWorkingPlaceholder = false,
                        isThinkingActive = false,
                        thinkingDurationSeconds = closedDur,
                        content = combinedText.ifEmpty { replacement },
                        timelineSegments = segs
                    )
                }

                "tool_call_start" -> {
                    val tid = event.toolId ?: UUID.randomUUID().toString()
                    val item = ToolCallItem(
                        id = tid,
                        name = event.toolName ?: "工具",
                        summary = event.toolSummary ?: event.toolName ?: "执行操作",
                        arguments = event.toolArgs.orEmpty(),
                        output = null,
                        status = ToolExecutionStatus.RUNNING,
                        startedAt = now,
                        finishedAt = null,
                        stepIndex = event.stepIndex,
                        category = event.toolCategory,
                        verb = event.toolVerb,
                        fileUri = event.fileUri,
                        startLine = event.startLine,
                        endLine = event.endLine,
                        diffAdditions = event.diffAdditions,
                        diffDeletions = event.diffDeletions,
                        exitCode = event.exitCode,
                        cwd = event.cwd,
                        resultCount = event.resultCount,
                        subagentConversationId = event.subagentConversationId,
                        isArtifact = event.isArtifact
                    )
                    val list = msg.toolCalls.toMutableList()
                    val idx = list.indexOfFirst { it.id == tid }
                    if (idx >= 0) list[idx] = item else list.add(item)

                    val closedDur = if (msg.isThinkingActive && msg.thinking.isNotEmpty() && msg.thinkingDurationSeconds == null) {
                        msg.thinkingStartedAt?.let { maxOf(0.1, (now - it) / 1000.0) }
                    } else msg.thinkingDurationSeconds

                    val segId = "live-tool-$tid"
                    val segs = closeActiveThinkingSegments(msg.timelineSegments, closedDur, now).toMutableList()
                    val segIdx = segs.indexOfFirst { it.id == segId }
                    val newSeg = ChatTimelineSegment(
                        id = segId,
                        kind = "tool",
                        tool = item,
                        stepIndex = event.stepIndex,
                        createdAt = now
                    )
                    if (segIdx >= 0) segs[segIdx] = newSeg else segs.add(newSeg)

                    msg.copy(
                        isWorkingPlaceholder = false,
                        isThinkingActive = false,
                        thinkingDurationSeconds = closedDur,
                        toolCalls = list,
                        timelineSegments = segs
                    )
                }

                "tool_call_update", "tool_call_result" -> {
                    val tid = event.toolId ?: msg.toolCalls.lastOrNull()?.id ?: UUID.randomUUID().toString()
                    val parsedStatus = if (!event.toolStatus.isNullOrBlank()) {
                        ToolExecutionStatus.fromWire(event.toolStatus)
                    } else if (event.type == "tool_call_result") {
                        ToolExecutionStatus.COMPLETED
                    } else {
                        ToolExecutionStatus.RUNNING
                    }
                    val list = msg.toolCalls.toMutableList()
                    val idx = list.indexOfFirst { it.id == tid }
                    val updatedTool: ToolCallItem
                    if (idx >= 0) {
                        val old = list[idx]
                        val nextOutput = event.toolOutput?.let { out ->
                            if (event.type == "tool_call_update") (old.output.orEmpty() + out) else out
                        } ?: old.output
                        val finished = if (parsedStatus == ToolExecutionStatus.COMPLETED ||
                            parsedStatus == ToolExecutionStatus.FAILED ||
                            parsedStatus == ToolExecutionStatus.REJECTED
                        ) now else old.finishedAt
                        updatedTool = old.copy(
                            summary = event.toolSummary ?: old.summary,
                            verb = event.toolVerb ?: old.verb,
                            category = event.toolCategory ?: old.category,
                            fileUri = event.fileUri ?: old.fileUri,
                            startLine = event.startLine ?: old.startLine,
                            endLine = event.endLine ?: old.endLine,
                            diffAdditions = event.diffAdditions ?: old.diffAdditions,
                            diffDeletions = event.diffDeletions ?: old.diffDeletions,
                            exitCode = event.exitCode ?: old.exitCode,
                            cwd = event.cwd ?: old.cwd,
                            resultCount = event.resultCount ?: old.resultCount,
                            subagentConversationId = event.subagentConversationId ?: old.subagentConversationId,
                            isArtifact = event.isArtifact ?: old.isArtifact,
                            output = nextOutput,
                            status = parsedStatus,
                            finishedAt = finished
                        )
                        list[idx] = updatedTool
                    } else {
                        updatedTool = ToolCallItem(
                            id = tid,
                            name = event.toolName ?: "工具",
                            summary = event.toolSummary ?: event.toolName ?: "工具执行",
                            arguments = event.toolArgs.orEmpty(),
                            output = event.toolOutput,
                            status = parsedStatus,
                            startedAt = now,
                            finishedAt = if (parsedStatus == ToolExecutionStatus.COMPLETED) now else null,
                            stepIndex = event.stepIndex,
                            category = event.toolCategory,
                            verb = event.toolVerb,
                            fileUri = event.fileUri,
                            startLine = event.startLine,
                            endLine = event.endLine,
                            diffAdditions = event.diffAdditions,
                            diffDeletions = event.diffDeletions,
                            exitCode = event.exitCode,
                            cwd = event.cwd,
                            resultCount = event.resultCount,
                            subagentConversationId = event.subagentConversationId,
                            isArtifact = event.isArtifact
                        )
                        list.add(updatedTool)
                    }

                    val segId = "live-tool-$tid"
                    val segs = msg.timelineSegments.toMutableList()
                    val segIdx = segs.indexOfFirst { it.id == segId }
                    if (segIdx >= 0) {
                        segs[segIdx] = segs[segIdx].copy(
                            tool = updatedTool,
                            completedAt = updatedTool.finishedAt ?: segs[segIdx].completedAt
                        )
                    } else {
                        segs.add(
                            ChatTimelineSegment(
                                id = segId,
                                kind = "tool",
                                tool = updatedTool,
                                stepIndex = event.stepIndex,
                                createdAt = updatedTool.startedAt,
                                completedAt = updatedTool.finishedAt
                            )
                        )
                    }

                    msg.copy(
                        isWorkingPlaceholder = false,
                        toolCalls = list,
                        timelineSegments = segs
                    )
                }

                "approval_request" -> {
                    val aid = event.approvalId ?: UUID.randomUUID().toString()
                    if (msg.approvals.any { it.id == aid }) {
                        msg
                    } else {
                        val approval = ApprovalRequestItem(
                            id = aid,
                            title = event.approvalTitle ?: "请求执行权限",
                            detail = event.approvalDetail.orEmpty(),
                            commandOrPath = event.commandOrPath,
                            riskLevel = event.riskLevel ?: "normal",
                            createdAt = now
                        )
                        msg.copy(isWorkingPlaceholder = false, approvals = msg.approvals + approval)
                    }
                }

                "error" -> {
                    val errText = event.error ?: "流式传输发生异常"
                    val segs = if (msg.timelineSegments.any { it.kind == "error" && it.text == errText }) {
                        msg.timelineSegments
                    } else {
                        msg.timelineSegments + ChatTimelineSegment(
                            id = "live-err-${event.stepIndex ?: msg.timelineSegments.size}",
                            kind = "error",
                            text = errText,
                            stepIndex = event.stepIndex,
                            createdAt = now,
                            completedAt = now
                        )
                    }
                    msg.copy(
                        isWorkingPlaceholder = false,
                        errorMessage = errText,
                        timelineSegments = segs
                    )
                }

                "done" -> {
                    val dur = if (msg.thinkingDurationSeconds == null && msg.thinking.isNotEmpty()) {
                        msg.thinkingStartedAt?.let { maxOf(0.1, (now - it) / 1000.0) }
                    } else msg.thinkingDurationSeconds
                    msg.copy(
                        isStreaming = false,
                        isThinkingActive = false,
                        isWorkingPlaceholder = false,
                        focusText = null,
                        completedAt = now,
                        thinkingDurationSeconds = dur,
                        timelineSegments = closeActiveThinkingSegments(msg.timelineSegments, dur, now)
                    )
                }

                else -> msg
            }
        }
    }

    private fun finalizeAssistantMessage(
        conversationId: String,
        assistantMessageId: String,
        error: String?
    ) {
        flushStreamDeltaBuffer(conversationId)
        val now = System.currentTimeMillis()
        val hasError = !error.isNullOrBlank()
        mutateMessage(conversationId, assistantMessageId) { msg ->
            val dur = if (msg.thinkingDurationSeconds == null && msg.thinking.isNotEmpty()) {
                msg.thinkingStartedAt?.let { maxOf(0.1, (now - it) / 1000.0) }
            } else msg.thinkingDurationSeconds
            val nextStatus = if (hasError) ToolExecutionStatus.FAILED else ToolExecutionStatus.COMPLETED
            val closedSegs = msg.timelineSegments.map { seg ->
                when {
                    seg.kind == "thinking" -> seg.copy(
                        isActive = false,
                        completedAt = seg.completedAt ?: now,
                        durationSeconds = seg.durationSeconds ?: dur
                    )
                    seg.kind == "tool" && seg.tool?.status == ToolExecutionStatus.RUNNING -> seg.copy(
                        tool = seg.tool.copy(status = nextStatus, finishedAt = now),
                        completedAt = now
                    )
                    else -> seg
                }
            }
            val closedTools = msg.toolCalls.map { tool ->
                if (tool.status == ToolExecutionStatus.RUNNING) {
                    tool.copy(status = nextStatus, finishedAt = now)
                } else tool
            }
            msg.copy(
                isStreaming = false,
                isThinkingActive = false,
                isWorkingPlaceholder = false,
                focusText = null,
                completedAt = msg.completedAt ?: now,
                thinkingDurationSeconds = dur,
                toolCalls = closedTools,
                timelineSegments = closedSegs,
                errorMessage = if (hasError) error else msg.errorMessage
            )
        }
        closeDanglingCompaction(conversationId)
    }

    private fun mutateMessage(
        conversationId: String,
        messageId: String,
        transform: (ChatMessage) -> ChatMessage
    ) {
        val messages = messagesByConversation[conversationId] ?: return
        val idx = messages.indexOfFirst { it.id == messageId }
        if (idx < 0) return
        val updated = transform(messages[idx])
        if (updated === messages[idx]) return
        val list = messages.toMutableList()
        list[idx] = updated
        messagesByConversation = messagesByConversation + (conversationId to list)
    }

    private fun updateConversationRunState(
        conversationId: String,
        state: ConversationRunState,
        touchUpdateTime: Boolean = false
    ) {
        val idx = conversations.indexOfFirst { it.id == conversationId }
        if (idx < 0) return
        val cur = conversations[idx]
        val prevState = cur.state?.runState
        if (prevState == state && !touchUpdateTime) return
        val nextUpdateTime = if (touchUpdateTime) {
            AntigravityDateCodec.formatIso(System.currentTimeMillis())
        } else {
            cur.state?.updateTime
        }
        val nextState = (cur.state ?: ConversationState()).copy(
            runState = state,
            updateTime = nextUpdateTime
        )
        val mutable = conversations.toMutableList()
        mutable[idx] = cur.copy(state = nextState)
        conversations = mutable
        // The stream may close on error or while waiting. Confirm idle via the server refresh.
        if (state.isActive) observeTasks(listOf(mutable[idx]))
    }

    // MARK: - Lifecycle, Network & Adaptive Live Sync Engine

    fun ensureBootstrapped() {
        if (hasBootstrapped) return
        hasBootstrapped = true
        if (selectedHost != null) {
            scope.launch { connectActiveHost() }
        }
    }

    fun handleForegroundChange(active: Boolean) {
        if (active) island.refreshPermissions()
        val wasActive = isSceneActive
        isSceneActive = active
        if (!wasActive && active && networkSnapshot.isConnected && selectedHost != null) {
            consecutiveOfflineChecks = 0
            scope.launch { connectActiveHost(silent = true) }
        }
    }

    private fun handleNetworkChange(snap: NetworkSnapshot) {
        if (!preferences.autoReconnect) return
        if (snap.isConnected) {
            if (selectedHost != null) {
                consecutiveOfflineChecks = 0
                scope.launch { connectActiveHost(silent = true) }
            }
        } else if (selectedHost != null) {
            isAntigravityOnline = false
            directHealth = ConnectionHealth.Offline("无网络连接")
        }
    }

    private fun nextSyncIntervalMs(): Long {
        if (!directHealth.isConnected) {
            return when (consecutiveOfflineChecks) {
                0, 1 -> 15_000L
                2 -> 30_000L
                else -> 60_000L
            }
        }
        if (!isAntigravityOnline) return 20_000L
        val hasRunning = (studioOverview?.runningConversations ?: 0) > 0 ||
            conversations.any { it.runState.isActive }
        return if (hasRunning || viewingConversationId != null) 2_000L else 4_000L
    }

    internal suspend fun refreshIslandInBackground() {
        if (isSceneActive || !networkSnapshot.isConnected || selectedHost == null) return
        // Share the host-generation checks, conditional requests and cancellation of the UI client.
        coroutineScope {
            launch { refreshStudioOverview(silent = true) }
            launch { refreshConversations(silent = true) }
        }
    }

    private fun startLiveSyncLoop() {
        liveSyncJob?.cancel()
        liveSyncJob = scope.launch {
            while (isActive) {
                delay(nextSyncIntervalMs())
                if (!isActive) break
                val host = selectedHost ?: continue
                if (!isSceneActive || !networkSnapshot.isConnected) continue

                if (!directHealth.isConnected) {
                    if (preferences.autoReconnect) {
                        connectActiveHost(silent = true)
                    }
                    continue
                }

                val baseURL = effectiveBaseURL ?: continue
                val authToken = token(host)
                val expectedHostId = host.id
                val expectedConnGen = connectionGeneration

                try {
                    val timeout = if (activeEndpointKind == "外网远程") 5.0 else 2.5
                    val (health, ms) = apiClient.checkHealth(baseURL, authToken, timeout)
                    if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) continue

                    hostHealthSummary = health
                    directHealth = ConnectionHealth.Connected(ms)
                    consecutiveOfflineChecks = 0

                    val agOnline = health.antigravityOnline ?: health.languageServerConnected ?: false
                    val becameOnline = !isAntigravityOnline && agOnline
                    isAntigravityOnline = agOnline

                    if (agOnline || becameOnline) {
                        val revChanged = health.studioRevision != null &&
                            health.studioRevision != lastKnownStudioRevision
                        if (revChanged || becameOnline || studioOverview == null) {
                            refreshStudioOverview(force = becameOnline, silent = true)
                        }
                        if (becameOnline || projects.isEmpty() || (System.currentTimeMillis() - lastProjectsSyncAtMs) >= 15_000L) {
                            refreshProjects(force = becameOnline)
                        }
                        refreshConversations(includeArchived = true, silent = true)

                        val viewingId = viewingConversationId
                        if (viewingId != null && viewingId in streamingConversationIds) {
                            val viewing = conversations.firstOrNull { it.id == viewingId }
                            val assistant = messagesByConversation[viewingId]?.lastOrNull { it.role == ChatRole.ASSISTANT }
                            if (viewing?.needsDecision == true &&
                                assistant?.toolCalls.orEmpty().none { it.askQuestion?.status == "waiting" }
                            ) loadConversationHistory(viewingId)
                        } else if (viewingId != null) {
                            val nowMs = System.currentTimeMillis()
                            val isViewingActive = conversations.firstOrNull { it.id == viewingId }?.runState?.isActive == true
                            val hasLocalMsgs = !messagesByConversation[viewingId].isNullOrEmpty()
                            val lastHistAge = nowMs - (lastHistorySyncAtMsByConversation[viewingId] ?: 0L)
                            if (!inFlightHistoryTokens.containsKey(viewingId) &&
                                (isViewingActive || revChanged || !hasLocalMsgs || lastHistAge >= 5_000L)
                            ) {
                                loadConversationHistory(viewingId)
                            }
                            val lastTelAge = nowMs - (lastTelemetrySyncAtMsByConversation[viewingId] ?: 0L)
                            if (isViewingActive || revChanged || telemetryByConversation[viewingId] == null || lastTelAge >= 8_000L) {
                                loadConversationTelemetry(viewingId)
                            }
                        }
                    }
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Exception) {
                    if (selectedHostId != expectedHostId) continue
                    if (preferences.autoReconnect) {
                        connectActiveHost(silent = true)
                    } else {
                        consecutiveOfflineChecks += 1
                        isAntigravityOnline = false
                        directHealth = ConnectionHealth.Offline("连接已断开")
                    }
                }
            }
        }
    }

    fun showBanner(message: String) {
        val tok = ++bannerToken
        bannerMessage = message
        bannerJob?.cancel()
        bannerJob = scope.launch {
            delay(3200L)
            if (bannerToken == tok && bannerMessage == message) {
                bannerMessage = null
            }
        }
    }

    // MARK: - Attention, Unread & Standby Synchronization

    /** 判断某条会话是否需要提醒用户（自动结合本地刚刚查看的乐观状态消除延迟） */
    fun isConversationNeedingAttention(conversation: RemoteConversation): Boolean {
        if (conversation.isArchived) return false
        if (conversation.needsDecision) return true
        if (!conversation.hasUnread) return false
        val localViewedMs = locallyViewedAtMsByConversation[conversation.id]
        val updatedMs = conversation.updatedEpochMs
        if (localViewedMs != null && updatedMs != null && localViewedMs >= updatedMs - 1_000L) {
            return false
        }
        return true
    }

    val attentionConversations: List<RemoteConversation>
        get() {
            val result = mutableListOf<RemoteConversation>()
            val seen = mutableSetOf<String>()

            for (conv in conversations) {
                if (isConversationNeedingAttention(conv)) {
                    result.add(conv)
                    seen.add(conv.id)
                }
            }
            for (item in studioOverview?.attentionItems.orEmpty()) {
                if (seen.contains(item.id)) continue
                val isDecision = item.isDecision
                if (!isDecision) {
                    val localViewedMs = locallyViewedAtMsByConversation[item.id]
                    val updatedMs = AntigravityDateCodec.parseEpochMillis(item.updatedAt)
                    if (localViewedMs != null && updatedMs != null && localViewedMs >= updatedMs - 1_000L) {
                        continue
                    }
                }
                val mode = ConversationActivityMode.fromRaw(item.activityMode)
                    ?: if (isDecision) ConversationActivityMode.WAITING else ConversationActivityMode.IDLE
                val synth = RemoteConversation(
                    id = item.id,
                    metadata = null,
                    annotations = ConversationAnnotations(title = item.title),
                    state = ConversationState(
                        summary = item.label,
                        runState = if (mode == ConversationActivityMode.RUNNING) ConversationRunState.RUNNING else ConversationRunState.IDLE,
                        updateTime = item.updatedAt,
                        activityMode = mode.rawValue,
                        hasUnread = !isDecision,
                        needsDecision = isDecision,
                        attentionKind = if (isDecision) ConversationAttentionKind.DECISION.rawValue else ConversationAttentionKind.UNREAD.rawValue,
                        attentionLabel = item.label,
                        backgroundTaskCount = item.backgroundTaskCount
                    )
                )
                result.add(synth)
                seen.add(item.id)
            }

            return result.sortedWith(
                compareByDescending<RemoteConversation> { it.needsDecision }
                    .thenByDescending { it.updatedEpochMs ?: Long.MIN_VALUE }
            )
        }

    val standbyConversations: List<RemoteConversation>
        get() {
            val result = mutableListOf<RemoteConversation>()
            val seen = mutableSetOf<String>()
            for (conv in conversations) {
                if (!conv.isArchived && conv.isStandby) {
                    result.add(conv)
                    seen.add(conv.id)
                }
            }
            for (item in studioOverview?.standbyItems.orEmpty()) {
                if (seen.contains(item.id)) continue
                result.add(
                    RemoteConversation(
                        id = item.id,
                        metadata = null,
                        annotations = ConversationAnnotations(title = item.title),
                        state = ConversationState(
                            summary = item.summary ?: "后台任务待命中",
                            runState = ConversationRunState.IDLE,
                            updateTime = item.updatedAt,
                            activityMode = ConversationActivityMode.STANDBY.rawValue,
                            hasUnread = false,
                            needsDecision = false,
                            attentionLabel = item.summary,
                            backgroundTaskCount = item.backgroundTaskCount
                        )
                    )
                )
                seen.add(item.id)
            }
            return result.sortedByDescending { it.updatedEpochMs ?: Long.MIN_VALUE }
        }

    /** 底部胶囊红底数字角标总数（待决策 + 未查看新汇报） */
    val attentionBadgeCount: Int
        get() {
            val fromLists = attentionConversations.size
            if (fromLists > 0) return fromLists
            if (conversations.isNotEmpty() || studioOverview != null) return 0
            return hostHealthSummary?.attentionCount ?: 0
        }

    val waitingDecisionCount: Int
        get() = attentionConversations.count { it.needsDecision }

    val standbyCount: Int
        get() = standbyConversations.size

    fun markConversationViewed(conversationId: String) {
        val nowMs = System.currentTimeMillis()
        val updatedFloorMs = conversations.firstOrNull { it.id == conversationId }?.updatedEpochMs ?: nowMs
        val effectiveViewedMs = maxOf(nowMs, updatedFloorMs + 2_000L)
        locallyViewedAtMsByConversation = locallyViewedAtMsByConversation + (conversationId to effectiveViewedMs)

        // 乐观即时消除本地未读红点（待决策状态仍由桌面端真实决策状态决定）
        val idx = conversations.indexOfFirst { it.id == conversationId }
        if (idx >= 0) {
            val cur = conversations[idx]
            val st = cur.state ?: ConversationState()
            if (st.hasUnread == true || ConversationAttentionKind.fromRaw(st.attentionKind) == ConversationAttentionKind.UNREAD) {
                val nextKind = if (st.needsDecision != true &&
                    ConversationAttentionKind.fromRaw(st.attentionKind) == ConversationAttentionKind.UNREAD
                ) null else st.attentionKind
                val mutable = conversations.toMutableList()
                mutable[idx] = cur.copy(state = st.copy(hasUnread = false, attentionKind = nextKind))
                conversations = mutable
            }
        }
        studioOverview?.let { ov ->
            val filtered = ov.attentionItems.filterNot { it.id == conversationId && !it.isDecision }
            if (filtered.size != ov.attentionItems.size) {
                studioOverview = ov.copy(
                    attentionItems = filtered,
                    attentionCount = filtered.size,
                    unreadConversations = filtered.count { !it.isDecision }
                )
            }
        }

        val host = selectedHost ?: return
        val baseURL = effectiveBaseURL ?: return
        val expectedHostId = host.id
        val expectedConnGen = connectionGeneration
        scope.launch {
            try {
                apiClient.markConversationViewed(
                    baseURL = baseURL,
                    token = token(host),
                    conversationId = conversationId,
                    viewedAtSeconds = effectiveViewedMs / 1000.0
                )
                if (selectedHostId != expectedHostId || connectionGeneration != expectedConnGen) return@launch
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
            }
        }
    }

    fun clearLocalCache() {
        messagesByConversation = emptyMap()
        telemetryByConversation = emptyMap()
        detectedModelByConversation = emptyMap()
        projectNameByConversation = emptyMap()
        historyErrorByConversation = emptyMap()
        loadingHistoryConversationIds = emptySet()
        locallyViewedAtMsByConversation = emptyMap()
        historyEtags.clear()
        inFlightHistoryTokens.clear()
        historyLoadTokens.clear()
        lastHistorySyncAtMsByConversation.clear()
        lastTelemetrySyncAtMsByConversation.clear()
        pendingRetryAttachments.clear()
        remoteUserCountBaselineByMessageId.clear()
        studioOverview = null
        lastKnownStudioRevision = null
        clearMediaCacheInternal()
        ImageDecodeCache.clear()
        scope.launch(Dispatchers.IO) {
            diskPersistMutex.withLock {
                try {
                    studioCacheFile().delete()
                    projectsCacheFile().delete()
                } catch (_: Exception) {
                }
            }
        }
        showBanner("已清理本地会话、媒体与看台缓存")
    }

    // MARK: - Persistence (Atomic IO)

    private fun studioCacheFile(): File = File(context.cacheDir, STUDIO_CACHE_FILE_NAME)
    private fun projectsCacheFile(): File = File(context.cacheDir, PROJECTS_CACHE_FILE_NAME)

    private fun persistStudioCache(overview: StudioOverview) {
        scope.launch(Dispatchers.IO) {
            diskPersistMutex.withLock {
                val text = try {
                    json.encodeToString(overview)
                } catch (_: Exception) {
                    return@withLock
                }
                atomicWriteText(studioCacheFile(), text)
            }
        }
    }

    private fun persistProjectsCache(resp: ProjectsResponse) {
        scope.launch(Dispatchers.IO) {
            diskPersistMutex.withLock {
                val text = try {
                    json.encodeToString(resp)
                } catch (_: Exception) {
                    return@withLock
                }
                atomicWriteText(projectsCacheFile(), text)
            }
        }
    }

    private fun atomicWriteText(target: File, content: String) {
        val tmp = File(target.parentFile, "${target.name}.${UUID.randomUUID()}.tmp")
        try {
            tmp.writeText(content, Charsets.UTF_8)
            try {
                Files.move(
                    tmp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: Exception) {
                if (!tmp.renameTo(target)) {
                    target.writeText(content, Charsets.UTF_8)
                }
            }
        } catch (_: Exception) {
        } finally {
            if (tmp.exists()) {
                try {
                    tmp.delete()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun persistPreferences() {
        try {
            prefsStore.edit().putString(KEY_PREFERENCES, json.encodeToString(preferences)).apply()
        } catch (_: Exception) {
        }
    }

    private fun persistHosts() {
        try {
            prefsStore.edit().putString(KEY_HOSTS, json.encodeToString(hosts)).apply()
        } catch (_: Exception) {
        }
    }

    private fun persistSelectedHostId() {
        prefsStore.edit().putString(KEY_SELECTED_HOST_ID, selectedHostId).apply()
    }

    companion object {
        internal fun waitingQuestionEvent(messages: List<ChatMessage>): StreamEventPayload? {
            val tail = messages.lastOrNull() ?: return null
            if (tail.role != ChatRole.ASSISTANT) return null
            val tool = tail.toolCalls.lastOrNull { it.askQuestion?.status == "waiting" } ?: return null
            return StreamEventPayload(type = "tool_call_start", toolId = tool.id,
                stepIndex = tool.stepIndex, askQuestion = tool.askQuestion)
        }

        internal fun withQuestion(msg: ChatMessage, tool: ToolCallItem, question: AskQuestion): ChatMessage {
            if (tool.askQuestion == question) return msg
            val updated = tool.copy(
                askQuestion = question,
                status = when (question.status) {
                    "answered" -> ToolExecutionStatus.COMPLETED
                    "cancelled" -> ToolExecutionStatus.REJECTED
                    else -> ToolExecutionStatus.AWAITING_APPROVAL
                },
                verb = when (question.status) {
                    "answered" -> "已回答问题"
                    "cancelled" -> "已取消提问"
                    else -> "等待你回答"
                }
            )
            val exists = msg.toolCalls.any { it.id == tool.id }
            val tools = if (exists) msg.toolCalls.map { if (it.id == tool.id) updated else it }
                else msg.toolCalls + updated
            val segments = if (msg.timelineSegments.any { it.tool?.id == tool.id }) {
                msg.timelineSegments.map { if (it.tool?.id == tool.id) it.copy(tool = updated) else it }
            } else {
                msg.timelineSegments + ChatTimelineSegment(
                    id = "live-tool-${tool.id}", kind = "tool", tool = updated,
                    stepIndex = question.stepIndex, createdAt = tool.startedAt
                )
            }
            return msg.copy(toolCalls = tools, timelineSegments = segments)
        }

        private fun preserveQuestionDecisions(remote: List<ChatMessage>, local: List<ChatMessage>): List<ChatMessage> {
            val decisions = local.flatMap { it.toolCalls }.filter {
                it.askQuestion != null && it.askQuestion.status != "waiting"
            }.associateBy { it.id }
            if (decisions.isEmpty()) return remote
            return remote.map { message ->
                var result = message
                for (tool in message.toolCalls) {
                    val current = tool.askQuestion ?: continue
                    val previous = decisions[tool.id]?.askQuestion ?: continue
                    if (current.status == "waiting" && current.trajectoryId == previous.trajectoryId &&
                        current.stepIndex == previous.stepIndex && current.questions == previous.questions
                    ) result = withQuestion(result, tool, previous)
                }
                result
            }
        }

        // Replayed snapshots must preserve message identity and display timestamps.
        internal fun applyStreamSnapshot(
            msg: ChatMessage,
            event: StreamEventPayload,
            now: Long
        ): ChatMessage {
            event.askQuestion?.let { question ->
                val id = event.toolId ?: return msg
                if (question.questions.isEmpty() || (event.stepIndex != null && event.stepIndex != question.stepIndex)) return msg
                val latest = msg.toolCalls.mapNotNull { it.askQuestion?.stepIndex }.maxOrNull()
                if (latest != null && question.stepIndex < latest) return msg
                val existing = msg.toolCalls.firstOrNull { it.id == id || it.askQuestion?.stepIndex == question.stepIndex }
                val previous = existing?.askQuestion
                if (previous != null && (previous == question || previous.stepIndex != question.stepIndex ||
                        (previous.status != "waiting" && (!previous.submitting || question.status == "waiting")))) {
                    return msg
                }
                val tool = existing ?: ToolCallItem(
                    id = id, stepIndex = question.stepIndex, name = "ask_question",
                    summary = event.toolSummary ?: "交互提问", startedAt = now
                )
                return withQuestion(msg, tool, question).copy(isWorkingPlaceholder = false, isThinkingActive = false)
            }
            return when (event.type) {
                "focus_update" -> {
                    val text = event.text?.trim().orEmpty()
                    if (text.isEmpty() || (msg.focusText == text && msg.isWorkingPlaceholder)) return msg
                    msg.copy(focusText = text, isWorkingPlaceholder = true)
                }

                "plan_update" -> {
                    val steps = event.planSteps
                    if (steps.isNullOrEmpty()) return msg
                    val idx = msg.timelineSegments.indexOfFirst { it.kind == "plan" }
                    val existing = msg.timelineSegments.getOrNull(idx)
                    val previousIndex = existing?.stepIndex
                    if (event.stepIndex != null && previousIndex != null && event.stepIndex < previousIndex) return msg
                    if (msg.planSteps == steps && existing?.planSteps == steps && !msg.isWorkingPlaceholder) return msg

                    val segment = (existing ?: ChatTimelineSegment(
                        id = "seg-plan-live", kind = "plan", createdAt = now
                    )).copy(planSteps = steps, stepIndex = event.stepIndex ?: previousIndex, completedAt = now)
                    val segments = msg.timelineSegments.toMutableList()
                    if (idx >= 0) segments[idx] = segment else segments.add(segment)
                    msg.copy(isWorkingPlaceholder = false, planSteps = steps, timelineSegments = segments)
                }

                "artifact_update" -> {
                    val artId = event.artifactId ?: event.fileUri ?: UUID.randomUUID().toString()
                    val idx = msg.artifacts.indexOfFirst { it.id == artId }
                    val existing = msg.artifacts.getOrNull(idx)
                    val artifact = ArtifactItem(
                        id = artId,
                        title = event.artifactTitle ?: "文档产物",
                        kind = event.artifactKind ?: "markdown",
                        content = event.artifactContent ?: event.text.orEmpty(),
                        summary = event.artifactSummary,
                        fileUri = event.fileUri,
                        userFacing = true,
                        requestFeedback = event.requestFeedback,
                        updatedAt = existing?.updatedAt ?: now
                    )
                    if (artifact == existing) return msg
                    val list = msg.artifacts.toMutableList()
                    if (idx >= 0) list[idx] = artifact.copy(updatedAt = now) else list.add(artifact)
                    msg.copy(isWorkingPlaceholder = false, artifacts = list)
                }

                else -> msg
            }
        }

        private const val PREFS_NAME = "antigravity_remote_prefs_v1"
        private const val KEY_PREFERENCES = "preferences.v3"
        private const val KEY_HOSTS = "hosts.v2"
        private const val KEY_SELECTED_HOST_ID = "selectedHostId.v2"
        private const val KEY_STUDIO_INCLUDE_ARCHIVED = "studioIncludeArchived.v1"
        private const val STUDIO_CACHE_FILE_NAME = "studio_overview_v2.json"
        private const val PROJECTS_CACHE_FILE_NAME = "projects_v1.json"
        private const val MAX_MEDIA_CACHE_BYTES = 48L * 1024L * 1024L

        private val UUID_REGEX = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

        /**
         * 合并远端历史与本地待发/排队/失败气泡：
         * - 优先通过 clientMessageId 精确去重；
         * - 未携带 clientMessageId 时，仅对比“发送基线之后服务端新增的 USER 消息”按次消费配额，
         *   彻底避免连续发送相同短语（如连续发两次“继续”）被误删。
         */
        internal fun mergeHistoryWithPendingLocals(
            remoteMessages: List<ChatMessage>,
            localMessages: List<ChatMessage>,
            remoteUserBaselines: Map<String, Int>
        ): Pair<List<ChatMessage>, Set<String>> {
            val remoteIds = remoteMessages.map { it.id }.toSet()
            val remoteUsers = remoteMessages.filter { it.role == ChatRole.USER }
            val remoteClientIds = remoteUsers.mapNotNull { it.clientMessageId?.takeIf { s -> s.isNotBlank() } }.toSet()

            // 按远端用户索引追踪哪些“基线后新增消息”已被某条本地待发气泡认领，避免多条同文气泡被同一条远端消息重复消掉
            val claimedRemoteUserIndices = mutableSetOf<Int>()
            val consumedLocalIds = mutableSetOf<String>()
            val keptLocals = mutableListOf<ChatMessage>()

            for (localMsg in localMessages) {
                if (localMsg.role != ChatRole.USER) continue
                when (localMsg.deliveryStatus) {
                    MessageDeliveryStatus.FAILED -> {
                        if (!remoteIds.contains(localMsg.id)) {
                            keptLocals.add(localMsg)
                        }
                    }
                    MessageDeliveryStatus.SENDING, MessageDeliveryStatus.QUEUED -> {
                        if (remoteIds.contains(localMsg.id)) {
                            consumedLocalIds.add(localMsg.id)
                            continue
                        }
                        val cmid = localMsg.clientMessageId?.takeIf { it.isNotBlank() }
                        val matchedByCmid = cmid != null && remoteClientIds.contains(cmid)
                        if (matchedByCmid) {
                            val idx = remoteUsers.indexOfFirst { it.clientMessageId == cmid }
                            if (idx >= 0) claimedRemoteUserIndices.add(idx)
                            consumedLocalIds.add(localMsg.id)
                            continue
                        }
                        val baseline = remoteUserBaselines[localMsg.id]
                        val localTrimmed = localMsg.content.trim()
                        val matchedIdx = if (baseline != null && remoteUsers.size > baseline) {
                            if (localTrimmed.isNotEmpty()) {
                                (baseline until remoteUsers.size).firstOrNull { idx ->
                                    !claimedRemoteUserIndices.contains(idx) &&
                                        remoteUsers[idx].content.trim() == localTrimmed
                                }
                            } else if (localMsg.media.isNotEmpty()) {
                                // 纯图片/附件无文本消息：当服务端新增了无文本用户消息时按基线消重，杜绝永久幽灵双份气泡
                                (baseline until remoteUsers.size).firstOrNull { idx ->
                                    !claimedRemoteUserIndices.contains(idx) &&
                                        remoteUsers[idx].content.trim().isEmpty()
                                }
                            } else {
                                null
                            }
                        } else {
                            null
                        }
                        if (matchedIdx != null) {
                            claimedRemoteUserIndices.add(matchedIdx)
                            consumedLocalIds.add(localMsg.id)
                        } else {
                            keptLocals.add(localMsg)
                        }
                    }
                    else -> Unit
                }
            }
            return (preserveQuestionDecisions(remoteMessages, localMessages) + keptLocals) to consumedLocalIds
        }

        fun resolveDetectedModel(response: BridgeHistoryResponse): ConversationDetectedModel? {
            val isOrch = response.isOrchestrator == true || response.activeModel == "orchestrator"
            val rawModel = response.activeModel ?: if (isOrch) "orchestrator" else null
            if (rawModel.isNullOrBlank()) return null

            val normalizedRaw = rawModel.trim().lowercase(Locale.US).let { low ->
                when {
                    low.startsWith("claude-opus-5-5") -> "claude-opus-5-5"
                    low.startsWith("claude-sonnet-5-5") -> "claude-sonnet-5-5"
                    else -> rawModel
                }
            }
            val model = if (isOrch) AntigravityModel.ORCHESTRATOR else AntigravityModel.fromRaw(normalizedRaw)
            val effort = ThinkingEffortLevel.fromApi(response.activeEffort)
            val planner = OrchestratorPlannerModel.fromId(response.orchestratorPlanner)
            return ConversationDetectedModel(
                model = model,
                effort = model.clampedEffort(effort, planner),
                orchestratorPlanner = planner,
                isOrchestrator = isOrch,
                displayLabel = response.activeModelLabel
            )
        }
    }
}
