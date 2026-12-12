import Foundation
import Observation
import SwiftUI

/// 手表端快捷一键回复短语
struct WatchQuickPhrase: Identifiable, Codable, Equatable, Sendable {
    let id: UUID
    var label: String
    var prompt: String
    var symbol: String

    init(id: UUID = UUID(), label: String, prompt: String, symbol: String = "bolt.fill") {
        self.id = id
        self.label = label
        self.prompt = prompt
        self.symbol = symbol
    }

    static let defaults: [WatchQuickPhrase] = [
        WatchQuickPhrase(label: "继续推进", prompt: "继续", symbol: "play.fill"),
        WatchQuickPhrase(label: "确认执行", prompt: "确认，按这个方案执行", symbol: "checkmark.circle.fill"),
        WatchQuickPhrase(label: "汇报现状", prompt: "简明汇报一下当前进度、已完成项与下一步计划", symbol: "list.bullet.clipboard"),
        WatchQuickPhrase(label: "总结改动", prompt: "简洁总结这一轮的所有代码改动和关键影响", symbol: "doc.text.magnifyingglass"),
        WatchQuickPhrase(label: "跑测试验证", prompt: "运行相关测试与编译检查，确认没有回归问题", symbol: "checkmark.shield.fill"),
        WatchQuickPhrase(label: "排查隐患", prompt: "顺手复查一遍有没有遗漏的边界条件或潜在 Bug", symbol: "ladybug.fill")
    ]
}

/// 手表端性能与省电专属配置
struct WatchRuntimePreferences: Codable, Equatable, Sendable {
    var dataSaverMode: Bool = true
    var hapticsEnabled: Bool = true
    var defaultTailLimit: Int = 10
    var streamCoalesceMs: Int = 280
    var streamPingInterval: Double = 20.0
    var thumbnailMaxDim: Int = 320
}

/// 专为 Apple Watch 极致性能、低内存与高续航设计的全局状态引擎
@MainActor
@Observable
final class WatchAppState {
    // MARK: - 连接与主机
    var hosts: [HostProfile] = []
    var selectedHostId: UUID?
    var activeEndpointURL: URL?
    var activeConnectionIsRemote: Bool = false
    var health: ConnectionHealth = .idle
    var healthInfo: BridgeHealthResponse?
    var isRefreshing: Bool = false
    var isSyncingFromPhone: Bool = false
    var lastPhoneSyncedAt: Date?

    // MARK: - 核心业务数据（严格内存受控）
    var studioOverview: StudioOverview?
    var remoteModelCatalog: RemoteModelCatalog?
    var projects: [ProjectSummary] = []
    var defaultProjectDir: String = ""
    var conversations: [RemoteConversation] = []
    var nextConversationsPageToken: String?
    var isLoadingMoreConversations: Bool = false

    // 会话消息 LRU（最多保留 3 个会话，杜绝 watchOS OOM）
    var messagesByConversation: [String: [ChatMessage]] = [:]
    var hasMoreMessagesByConversation: [String: Bool] = [:]
    var totalMessagesByConversation: [String: Int] = [:]
    var tailLimitByConversation: [String: Int] = [:]
    var historyErrorByConversation: [String: String] = [:]
    var isLoadingHistoryFor: Set<String> = []

    var telemetryByConversation: [String: ConversationTelemetry] = [:]
    var detectedModelByConversation: [String: (model: AntigravityModel, effort: ThinkingEffortLevel, planner: OrchestratorPlannerModel?)] = [:]
    var streamingConversationIds: Set<String> = []
    var activeViewingConversationId: String?

    // MARK: - 偏好与手表专属配置
    var preferences: AppPreferences = AppPreferences()
    var watchPreferences: WatchRuntimePreferences = WatchRuntimePreferences()
    var quickPhrases: [WatchQuickPhrase] = WatchQuickPhrase.defaults

    // MARK: - Banner 提示
    var bannerMessage: String?
    var bannerIsError: Bool = false

    // MARK: - 服务组件（共享 Core 层）
    let serviceClient = ConversationServiceClient()
    let streamingClient = StreamingSessionClient()
    let bonjourService = BonjourDiscoveryService()
    let networkMonitor = NetworkMonitor()

    // MARK: - 内部并发控制与缓存（不触发视图重绘）
    @ObservationIgnored private let defaults = UserDefaults.standard
    @ObservationIgnored private var connectionGeneration: Int = 0
    @ObservationIgnored private var isConnecting: Bool = false
    @ObservationIgnored private var isForegroundActive: Bool = true
    @ObservationIgnored private var liveSyncTask: Task<Void, Never>?
    @ObservationIgnored private var bonjourStopTask: Task<Void, Never>?
    @ObservationIgnored private var streamTasks: [String: Task<Void, Never>] = [:]
    @ObservationIgnored private var streamTokens: [String: UUID] = [:]
    @ObservationIgnored private var lastEventIds: [String: String] = [:]
    @ObservationIgnored private var historyEtags: [String: String] = [:]
    @ObservationIgnored private var historyLoadTokens: [String: UUID] = [:]
    @ObservationIgnored private var conversationLRUOrder: [String] = []
    @ObservationIgnored private var bannerToken: UUID = UUID()
    @ObservationIgnored private var lastQuotaRefreshAt: Date = .distantPast
    @ObservationIgnored private var lastKnownStudioRevision: Int = -1
    @ObservationIgnored private var lastKnownRunningCount: Int = -1
    @ObservationIgnored private var studioOverviewTask: Task<StudioFetchResult, any Error>?
    @ObservationIgnored private var studioRequestGen: Int = 0

    // 受控 4MB / 16 张缩略图内存缓存
    @ObservationIgnored private var mediaCache: [String: Data] = [:]
    @ObservationIgnored private var mediaCacheOrder: [String] = []
    @ObservationIgnored private var mediaCacheBytes: Int = 0
    @ObservationIgnored private let maxMediaCacheBytes: Int = 4 * 1024 * 1024
    @ObservationIgnored private let maxMediaCacheItems: Int = 16
    @ObservationIgnored private let maxCachedConversations: Int = 3

    // 流式 160ms UI 合并节流缓冲
    @ObservationIgnored private var pendingStreamDeltas: [String: [StreamDeltaBuffer]] = [:]
    @ObservationIgnored private var deltaFlushTasks: [String: Task<Void, Never>] = [:]

    private struct StreamDeltaBuffer {
        var messageId: String
        var stepIndex: Int?
        var textDelta: String = ""
        var thoughtDelta: String = ""
        var textReplacement: String?
    }

    private enum Keys {
        static let hosts = "watch.antigravity.hosts.v1"
        static let selectedHostId = "watch.antigravity.selectedHostId.v1"
        static let preferences = "watch.antigravity.preferences.v1"
        static let watchPreferences = "watch.antigravity.watchPrefs.v1"
        static let quickPhrases = "watch.antigravity.quickPhrases.v1"
    }

    init() {
        loadPersistedState()
        WatchHaptics.isEnabled = watchPreferences.hapticsEnabled
        setupWatchConnectivity()
        setupNetworkMonitoring()
    }

    // MARK: - 计算属性

    var selectedHost: HostProfile? {
        guard let selectedHostId else { return hosts.first }
        return hosts.first(where: { $0.id == selectedHostId }) ?? hosts.first
    }

    var currentBaseURL: URL? {
        activeEndpointURL ?? selectedHost?.normalizedBaseURL ?? selectedHost?.normalizedRemoteURL
    }

    var currentToken: String? {
        guard let host = selectedHost else { return nil }
        return KeychainStore.load(for: host.tokenKeychainAccount)
    }

    var isDesktopAntigravityOnline: Bool {
        if let info = healthInfo {
            return info.antigravityOnline ?? info.languageServerConnected ?? false
        }
        return studioOverview?.antigravityOnline ?? false
    }

    var runningConversations: [RemoteConversation] {
        var result: [RemoteConversation] = []
        var seenIds: Set<String> = []

        for conv in conversations where conv.runState.isActive || streamingConversationIds.contains(conv.id) {
            if seenIds.insert(conv.id).inserted {
                result.append(conv)
            }
        }
        if let items = studioOverview?.runningItems {
            for item in items where seenIds.insert(item.id).inserted {
                result.append(
                    RemoteConversation(
                        id: item.id,
                        metadata: nil,
                        annotations: ConversationAnnotations(title: item.title),
                        state: ConversationState(summary: nil, runState: .running, updateTime: nil)
                    )
                )
            }
        }
        return result
    }

    var runningCount: Int {
        max(
            runningConversations.count,
            healthInfo?.runningConversations ?? studioOverview?.runningConversations ?? 0
        )
    }

    var connectionBadgeTitle: String {
        switch health {
        case .connected(let ms):
            if let ms { return "\(ms)ms" }
            return activeConnectionIsRemote ? "远程" : "局域网"
        case .connecting:
            return "连接中"
        case .reconnecting(let n):
            return "重连(\(n))"
        case .offline:
            return "离线"
        case .idle:
            return hosts.isEmpty ? "待配对" : "未连"
        }
    }

    var availableOrchestratorPlanners: [OrchestratorPlannerModel] {
        let remote = remoteModelCatalog?.orchestratorPlanners.compactMap {
            OrchestratorPlannerModel(rawValue: $0.id.lowercased())
        } ?? []
        return remote.isEmpty ? OrchestratorPlannerModel.allCases : remote
    }

    // MARK: - 生命周期与前台节能调度

    func bootstrap() async {
        // 支持通过环境变量在模拟器调试期间注入测试主机（不写入硬编码私密凭据）
        if hosts.isEmpty,
           let envURL = ProcessInfo.processInfo.environment["ANTIGRAVITY_WATCH_DEBUG_URL"],
           !envURL.isEmpty {
            let envName = ProcessInfo.processInfo.environment["ANTIGRAVITY_WATCH_DEBUG_NAME"] ?? "本机 Mac"
            let envToken = ProcessInfo.processInfo.environment["ANTIGRAVITY_WATCH_DEBUG_TOKEN"] ?? ""
            let debugHost = HostProfile(
                name: envName,
                baseURLString: envURL,
                remoteURLString: nil,
                useTLS: envURL.hasPrefix("https://"),
                deviceSubtitle: "本地联调"
            )
            saveHost(debugHost, token: envToken)
            return
        }

        if hosts.isEmpty {
            startTimedBonjourScan(durationSeconds: 6)
            return
        }
        await connectActiveHost()
    }

    func handleScenePhase(_ phase: ScenePhase) {
        switch phase {
        case .active:
            isForegroundActive = true
            startLiveSyncLoop()
            Task { [weak self] in
                guard let self else { return }
                if !self.health.isConnected, !self.hosts.isEmpty {
                    await self.connectActiveHost(silent: true)
                } else {
                    await self.lightweightPulseCheck()
                    if let activeId = self.activeViewingConversationId,
                       self.isConversationRunning(activeId),
                       !self.streamingConversationIds.contains(activeId) {
                        self.attachToRunningStream(conversationId: activeId)
                    }
                }
            }

        case .inactive, .background:
            isForegroundActive = false
            liveSyncTask?.cancel()
            liveSyncTask = nil
            stopBonjourScan()
            flushAllPendingDeltas()

        @unknown default:
            break
        }
    }

    func isConversationRunning(_ conversationId: String) -> Bool {
        if streamingConversationIds.contains(conversationId) { return true }
        if conversations.first(where: { $0.id == conversationId })?.runState.isActive == true { return true }
        if studioOverview?.runningItems.contains(where: { $0.id == conversationId }) == true { return true }
        return false
    }

    // MARK: - iPhone WatchConnectivity 自动同步

    private func setupWatchConnectivity() {
        WatchConnectivityReceiver.shared.activate { [weak self] payload in
            Task { @MainActor in
                self?.applySyncedPayload(payload)
            }
        }
    }

    func syncFromPhoneManually() {
        isSyncingFromPhone = true
        WatchHaptics.tap()
        WatchConnectivityReceiver.shared.requestSyncFromPhone { [weak self] success, message in
            Task { @MainActor in
                guard let self else { return }
                self.isSyncingFromPhone = false
                if success {
                    WatchHaptics.success()
                } else {
                    WatchHaptics.warning()
                }
                self.showBanner(message, isError: !success)
            }
        }
    }

    private func applySyncedPayload(_ payload: WatchSyncPayload) {
        var didChangeHost = false
        let incomingHosts = payload.hosts.map { $0.toHostProfile() }
        if !incomingHosts.isEmpty {
            if hosts != incomingHosts {
                hosts = incomingHosts
                didChangeHost = true
            }
            for item in payload.hosts {
                if !item.token.isEmpty {
                    KeychainStore.save(token: item.token, for: item.toHostProfile().tokenKeychainAccount)
                }
            }
            if let syncedSelected = payload.selectedHostId,
               hosts.contains(where: { $0.id == syncedSelected }) {
                if selectedHostId != syncedSelected {
                    selectedHostId = syncedSelected
                    didChangeHost = true
                }
            } else if selectedHostId == nil {
                selectedHostId = hosts.first?.id
                didChangeHost = true
            }
        }

        if let model = AntigravityModel.fromBridgeIdentifier(payload.preferences.defaultModel) {
            preferences.defaultModel = model
        }
        if let effort = ThinkingEffortLevel(rawValue: payload.preferences.defaultThinkingEffort) {
            preferences.defaultEffort = effort
        }
        if let planner = OrchestratorPlannerModel(rawValue: payload.preferences.defaultOrchestratorPlanner) {
            preferences.defaultOrchestratorPlanner = planner
        }
        if let preset = ToolPermissionPreset(rawValue: payload.preferences.permissionPreset) {
            preferences.permissionPreset = preset
        }
        if let style = GlassMaterialPreference(rawValue: payload.preferences.glassStyle) {
            preferences.glassMaterial = style
        }

        lastPhoneSyncedAt = Date(timeIntervalSince1970: payload.updatedAt)
        persistState()

        if didChangeHost || !health.isConnected {
            Task { await connectActiveHost(silent: true) }
        }
    }

    // MARK: - 网络与 Bonjour（手表限时省电扫描）

    private func setupNetworkMonitoring() {
        Task { [weak self] in
            var lastToken = self?.networkMonitor.changeToken ?? 0
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(2))
                guard let self else { return }
                let cur = self.networkMonitor.changeToken
                if cur != lastToken {
                    lastToken = cur
                    if self.isForegroundActive, self.preferences.autoReconnect, !self.hosts.isEmpty {
                        await self.connectActiveHost(silent: true)
                    }
                }
            }
        }
    }

    func startTimedBonjourScan(durationSeconds: Int = 8) {
        bonjourStopTask?.cancel()
        bonjourService.startScanning()
        bonjourStopTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(durationSeconds))
            guard !Task.isCancelled else { return }
            self?.bonjourService.stopScanning()
        }
    }

    func stopBonjourScan() {
        bonjourStopTask?.cancel()
        bonjourStopTask = nil
        bonjourService.stopScanning()
    }

    // MARK: - 主机管理

    func saveHost(_ host: HostProfile, token: String?) {
        if let idx = hosts.firstIndex(where: { $0.id == host.id }) {
            hosts[idx] = host
        } else {
            hosts.append(host)
        }
        if let token {
            let clean = token.trimmingCharacters(in: .whitespacesAndNewlines)
            if clean.isEmpty {
                KeychainStore.delete(for: host.tokenKeychainAccount)
            } else {
                KeychainStore.save(token: clean, for: host.tokenKeychainAccount)
            }
        }
        selectedHostId = host.id
        persistState()
        resetHostScopedState()
        Task { await connectActiveHost() }
    }

    func deleteHost(_ host: HostProfile) {
        KeychainStore.delete(for: host.tokenKeychainAccount)
        hosts.removeAll { $0.id == host.id }
        if selectedHostId == host.id {
            selectedHostId = hosts.first?.id
        }
        persistState()
        resetHostScopedState()
        if selectedHost != nil {
            Task { await connectActiveHost() }
        } else {
            health = .idle
        }
    }

    func selectHost(_ host: HostProfile) {
        guard selectedHostId != host.id || !health.isConnected else { return }
        WatchHaptics.tap()
        selectedHostId = host.id
        persistState()
        resetHostScopedState()
        Task { await connectActiveHost() }
    }

    func addDiscoveredHost(_ discovered: DiscoveredHost, token: String) {
        let host = HostProfile(
            name: discovered.name,
            baseURLString: discovered.addressString,
            remoteURLString: discovered.tailscaleAddress,
            useTLS: false,
            isBonjourDiscovered: true,
            deviceSubtitle: "局域网发现"
        )
        saveHost(host, token: token)
    }

    private func resetHostScopedState() {
        connectionGeneration += 1
        isConnecting = false
        cancelAllStreams()
        activeEndpointURL = nil
        activeConnectionIsRemote = false
        healthInfo = nil
        studioOverview = nil
        projects = []
        conversations = []
        nextConversationsPageToken = nil
        messagesByConversation.removeAll()
        hasMoreMessagesByConversation.removeAll()
        totalMessagesByConversation.removeAll()
        tailLimitByConversation.removeAll()
        historyErrorByConversation.removeAll()
        historyEtags.removeAll()
        historyLoadTokens.removeAll()
        conversationLRUOrder.removeAll()
        telemetryByConversation.removeAll()
        detectedModelByConversation.removeAll()
        lastEventIds.removeAll()
        clearMediaCache()
        lastKnownStudioRevision = -1
        lastKnownRunningCount = -1
    }

    // MARK: - 双通道竞速连接

    func connectActiveHost(silent: Bool = false) async {
        guard let host = selectedHost else {
            health = .idle
            return
        }
        if isConnecting && silent { return }

        connectionGeneration += 1
        let myGen = connectionGeneration
        let targetHostId = host.id
        isConnecting = true
        defer {
            if myGen == connectionGeneration {
                isConnecting = false
            }
        }

        if !silent || !health.isConnected {
            health = .connecting
        }

        let token = KeychainStore.load(for: host.tokenKeychainAccount)
        let endpoints = host.probeEndpoints
        guard !endpoints.isEmpty else {
            health = .offline(reason: "主机地址无效")
            return
        }

        struct ProbeHit: Sendable {
            let url: URL
            let isRemote: Bool
            let health: BridgeHealthResponse
            let latencyMs: Int
        }

        var winningHit: ProbeHit?
        var lastErrorMsg = "无法连接主机"

        await withTaskGroup(of: Result<ProbeHit, Error>.self) { group in
            for ep in endpoints {
                group.addTask { [serviceClient] in
                    do {
                        let timeout: TimeInterval = ep.isRemote ? 5.0 : 2.6
                        let (info, ms) = try await serviceClient.checkHealth(baseURL: ep.url, token: token, timeout: timeout)
                        return .success(ProbeHit(url: ep.url, isRemote: ep.isRemote, health: info, latencyMs: ms))
                    } catch {
                        return .failure(error)
                    }
                }
            }

            var remoteCandidate: ProbeHit?
            while let res = await group.next() {
                switch res {
                case .success(let hit):
                    if !hit.isRemote {
                        winningHit = hit
                        group.cancelAll()
                        break
                    } else if remoteCandidate == nil {
                        remoteCandidate = hit
                        let deadline = ContinuousClock.now + .milliseconds(250)
                        while ContinuousClock.now < deadline, let nextRes = await group.next() {
                            if case .success(let secondHit) = nextRes, !secondHit.isRemote {
                                winningHit = secondHit
                                group.cancelAll()
                                break
                            }
                        }
                        if winningHit == nil {
                            winningHit = remoteCandidate
                            group.cancelAll()
                        }
                        break
                    }
                case .failure(let err):
                    lastErrorMsg = err.localizedDescription
                }
                if winningHit != nil { break }
            }
            if winningHit == nil {
                winningHit = remoteCandidate
            }
        }

        guard myGen == connectionGeneration, selectedHostId == targetHostId else { return }

        guard let hit = winningHit else {
            health = .offline(reason: lastErrorMsg)
            if !silent {
                WatchHaptics.failure()
                showBanner("连接失败：\(lastErrorMsg)", isError: true)
            }
            startLiveSyncLoop()
            return
        }

        activeEndpointURL = hit.url
        activeConnectionIsRemote = hit.isRemote
        healthInfo = hit.health
        health = .connected(latencyMs: hit.latencyMs)
        absorbLearnedEndpoints(from: hit.health, for: targetHostId)

        if !silent {
            WatchHaptics.success()
        }

        await refreshCoreDashboard(force: true)
        startLiveSyncLoop()
    }

    private func absorbLearnedEndpoints(from info: BridgeHealthResponse, for hostId: UUID) {
        guard let idx = hosts.firstIndex(where: { $0.id == hostId }) else { return }
        var changed = false
        if let ts = info.tailscaleURL?.trimmingCharacters(in: .whitespacesAndNewlines),
           !ts.isEmpty,
           hosts[idx].remoteURLString?.isEmpty != false {
            hosts[idx].remoteURLString = ts
            changed = true
        }
        if let lan = info.lanURL?.trimmingCharacters(in: .whitespacesAndNewlines),
           !lan.isEmpty,
           hosts[idx].baseURLString.isEmpty {
            hosts[idx].baseURLString = lan
            changed = true
        }
        if changed { persistState() }
    }

    // MARK: - 省电自适应同步循环

    private func startLiveSyncLoop() {
        liveSyncTask?.cancel()
        guard isForegroundActive, selectedHost != nil else { return }

        liveSyncTask = Task { [weak self] in
            var offlineAttempts = 0
            while !Task.isCancelled {
                guard let self, self.isForegroundActive else { break }

                let intervalSeconds: Double
                if !self.health.isConnected {
                    offlineAttempts = min(offlineAttempts + 1, 3)
                    intervalSeconds = [20.0, 45.0, 90.0][offlineAttempts - 1]
                } else {
                    offlineAttempts = 0
                    if !self.isDesktopAntigravityOnline {
                        intervalSeconds = 30.0
                    } else if self.runningCount > 0 || self.activeViewingConversationId != nil {
                        intervalSeconds = 4.0
                    } else {
                        intervalSeconds = 12.0
                    }
                }

                try? await Task.sleep(for: .seconds(intervalSeconds))
                guard !Task.isCancelled, self.isForegroundActive else { break }

                if !self.health.isConnected {
                    await self.connectActiveHost(silent: true)
                } else {
                    await self.lightweightPulseCheck()
                }
            }
        }
    }

    func lightweightPulseCheck() async {
        guard let baseURL = currentBaseURL, let hostId = selectedHostId else { return }
        let myGen = connectionGeneration
        do {
            let (info, ms) = try await serviceClient.checkHealth(baseURL: baseURL, token: currentToken, timeout: 3.5)
            guard myGen == connectionGeneration, selectedHostId == hostId else { return }

            let prevRunning = lastKnownRunningCount
            let curRunning = info.runningConversations ?? 0
            let curRev = info.studioRevision ?? -1

            healthInfo = info
            health = .connected(latencyMs: ms)

            if prevRunning > 0 && curRunning == 0 {
                WatchHaptics.notification()
            }

            let revChanged = curRev >= 0 && curRev != lastKnownStudioRevision
            let runningChanged = curRunning != prevRunning

            lastKnownRunningCount = curRunning
            if curRev >= 0 { lastKnownStudioRevision = curRev }

            if revChanged || runningChanged || studioOverview == nil {
                await refreshStudioOverview(force: false)
                await refreshConversations(reset: true)
            }

            if let viewingId = activeViewingConversationId, !streamingConversationIds.contains(viewingId) {
                await loadConversationHistory(conversationId: viewingId, force: false)
            }
        } catch {
            guard myGen == connectionGeneration, selectedHostId == hostId else { return }
            health = .offline(reason: error.localizedDescription)
        }
    }

    // MARK: - 核心数据拉取（手表省流参数全开）

    func refreshCoreDashboard(force: Bool = false) async {
        guard health.isConnected else {
            await connectActiveHost()
            return
        }
        isRefreshing = true
        defer { isRefreshing = false }

        async let overviewTask: Void = refreshStudioOverview(force: force)
        async let convsTask: Void = refreshConversations(reset: true)
        async let projectsTask: Void = refreshProjects()
        async let modelsTask: Void = refreshModelCatalog()
        _ = await (overviewTask, convsTask, projectsTask, modelsTask)
    }

    func refreshStudioOverview(force: Bool) async {
        guard let baseURL = currentBaseURL, let hostId = selectedHostId else { return }
        let myGen = connectionGeneration
        studioRequestGen += 1
        let reqGen = studioRequestGen
        studioOverviewTask?.cancel()

        let knownRev = force ? nil : studioOverview?.revision
        let liteMode = watchPreferences.dataSaverMode

        let task = Task { [serviceClient, token = currentToken] in
            try await serviceClient.fetchStudioOverview(
                baseURL: baseURL,
                token: token,
                range: .all,
                workspace: "all",
                includeArchived: false,
                knownRevision: knownRev,
                lite: liteMode
            )
        }
        studioOverviewTask = task

        do {
            let result = try await task.value
            guard reqGen == studioRequestGen, myGen == connectionGeneration, selectedHostId == hostId else { return }
            if case .updated(let overview) = result {
                studioOverview = overview
                lastKnownStudioRevision = overview.revision
                lastKnownRunningCount = overview.runningConversations
            }
        } catch {
            // 忽略后台取消或偶发超时
        }
    }

    func refreshQuotasManually() async {
        guard let baseURL = currentBaseURL, let hostId = selectedHostId else { return }
        let elapsed = Date().timeIntervalSince(lastQuotaRefreshAt)
        if elapsed < 5.0 {
            showBanner("请 \(Int(ceil(5.0 - elapsed))) 秒后再刷新配额", isError: false)
            return
        }
        lastQuotaRefreshAt = Date()
        let myGen = connectionGeneration
        WatchHaptics.tap()

        do {
            let resp = try await serviceClient.refreshStudioQuotas(baseURL: baseURL, token: currentToken)
            guard myGen == connectionGeneration, selectedHostId == hostId else { return }
            if var overview = studioOverview {
                overview.quotaGroups = resp.quotaGroups
                overview.quotaUpdatedAt = resp.quotaUpdatedAt
                studioOverview = overview
            } else {
                await refreshStudioOverview(force: true)
            }
            WatchHaptics.success()
            showBanner("配额已更新", isError: false)
        } catch {
            WatchHaptics.failure()
            showBanner("配额刷新失败", isError: true)
        }
    }

    func refreshModelCatalog() async {
        guard let baseURL = currentBaseURL, let hostId = selectedHostId else { return }
        let myGen = connectionGeneration
        if let catalog = try? await serviceClient.fetchModelCatalog(baseURL: baseURL, token: currentToken) {
            guard myGen == connectionGeneration, selectedHostId == hostId else { return }
            remoteModelCatalog = catalog
        }
    }

    func refreshProjects() async {
        guard let baseURL = currentBaseURL, let hostId = selectedHostId else { return }
        let myGen = connectionGeneration
        do {
            let resp = try await serviceClient.fetchProjects(
                baseURL: baseURL,
                token: currentToken,
                includeSidecars: false,
                includeArchived: false
            )
            guard myGen == connectionGeneration, selectedHostId == hostId else { return }
            projects = resp.projects
            defaultProjectDir = resp.defaultProjectDir ?? ""
        } catch {
            // 保留上次成功快照
        }
    }

    func refreshConversations(reset: Bool = true) async {
        guard let baseURL = currentBaseURL, let hostId = selectedHostId else { return }
        let myGen = connectionGeneration
        let pageToken = reset ? nil : nextConversationsPageToken
        if !reset {
            guard pageToken != nil, !isLoadingMoreConversations else { return }
            isLoadingMoreConversations = true
        }
        defer {
            if !reset { isLoadingMoreConversations = false }
        }

        do {
            let resp = try await serviceClient.listConversations(
                baseURL: baseURL,
                token: currentToken,
                request: ListConversationsRequest(pageSize: 25, pageToken: pageToken, includeArchived: false),
                timeout: 8
            )
            guard myGen == connectionGeneration, selectedHostId == hostId else { return }
            let incoming = resp.conversations ?? []
            if reset {
                conversations = incoming
            } else {
                var existingIds = Set(conversations.map(\.id))
                for c in incoming where existingIds.insert(c.id).inserted {
                    conversations.append(c)
                }
            }
            nextConversationsPageToken = resp.nextPageToken?.isEmpty == false ? resp.nextPageToken : nil
        } catch {
            // 保留列表
        }
    }

    // MARK: - 会话历史加载（LRU=3 + profile=watch + tail分页 + ETag 304）

    func loadConversationHistory(conversationId: String, force: Bool = false) async {
        guard let baseURL = currentBaseURL, let hostId = selectedHostId else { return }
        let myGen = connectionGeneration
        let loadToken = UUID()
        historyLoadTokens[conversationId] = loadToken
        touchConversationLRU(conversationId)

        if messagesByConversation[conversationId] == nil || force {
            isLoadingHistoryFor.insert(conversationId)
        }
        defer {
            if historyLoadTokens[conversationId] == loadToken {
                isLoadingHistoryFor.remove(conversationId)
            }
        }

        let currentTail = tailLimitByConversation[conversationId] ?? watchPreferences.defaultTailLimit
        let etag = force ? nil : historyEtags[conversationId]
        let profile = watchPreferences.dataSaverMode ? "watch" : nil

        do {
            let result = try await serviceClient.fetchHistoryConditional(
                baseURL: baseURL,
                token: currentToken,
                conversationId: conversationId,
                knownETag: etag,
                tail: currentTail > 0 ? currentTail : nil,
                profile: profile
            )
            guard historyLoadTokens[conversationId] == loadToken,
                  myGen == connectionGeneration,
                  selectedHostId == hostId else { return }

            historyErrorByConversation.removeValue(forKey: conversationId)

            switch result {
            case .notModified:
                return
            case .updated(let response, let newETag):
                if let newETag { historyEtags[conversationId] = newETag }

                if !streamingConversationIds.contains(conversationId) {
                    messagesByConversation[conversationId] = response.messages
                }
                hasMoreMessagesByConversation[conversationId] = response.hasMore ?? false
                if let total = response.totalMessages {
                    totalMessagesByConversation[conversationId] = total
                }

                if let mRaw = response.activeModel, let model = AntigravityModel.fromBridgeIdentifier(mRaw) {
                    let effort = parseEffort(response.activeEffort) ?? preferences.defaultEffort
                    let planner = response.orchestratorPlanner.flatMap { OrchestratorPlannerModel(rawValue: $0.lowercased()) }
                    detectedModelByConversation[conversationId] = (model, effort, planner)
                }

                let resolvedRunState = response.runState ?? .idle
                updateConversationRunState(conversationId: conversationId, newState: resolvedRunState, touchUpdateTime: false)

                if resolvedRunState.isActive && !streamingConversationIds.contains(conversationId) && activeViewingConversationId == conversationId {
                    attachToRunningStream(conversationId: conversationId)
                }
            }
        } catch {
            guard historyLoadTokens[conversationId] == loadToken,
                  myGen == connectionGeneration,
                  selectedHostId == hostId else { return }
            if (messagesByConversation[conversationId] ?? []).isEmpty {
                historyErrorByConversation[conversationId] = error.localizedDescription
            }
        }
    }

    func loadEarlierMessages(conversationId: String) async {
        let current = tailLimitByConversation[conversationId] ?? watchPreferences.defaultTailLimit
        let nextLimit = current <= 10 ? 25 : (current <= 25 ? 60 : 0)
        tailLimitByConversation[conversationId] = nextLimit
        historyEtags.removeValue(forKey: conversationId)
        WatchHaptics.tap()
        await loadConversationHistory(conversationId: conversationId, force: true)
    }

    func loadConversationTelemetry(conversationId: String) async {
        guard let baseURL = currentBaseURL, let hostId = selectedHostId else { return }
        let myGen = connectionGeneration
        if let telemetry = try? await serviceClient.fetchConversationTelemetry(
            baseURL: baseURL,
            token: currentToken,
            conversationId: conversationId
        ) {
            guard myGen == connectionGeneration, selectedHostId == hostId else { return }
            telemetryByConversation[conversationId] = telemetry
        }
    }

    private func touchConversationLRU(_ conversationId: String) {
        conversationLRUOrder.removeAll { $0 == conversationId }
        conversationLRUOrder.append(conversationId)
        while conversationLRUOrder.count > maxCachedConversations {
            let victim = conversationLRUOrder.removeFirst()
            if victim != activeViewingConversationId && !streamingConversationIds.contains(victim) {
                messagesByConversation.removeValue(forKey: victim)
                historyEtags.removeValue(forKey: victim)
                hasMoreMessagesByConversation.removeValue(forKey: victim)
                totalMessagesByConversation.removeValue(forKey: victim)
                telemetryByConversation.removeValue(forKey: victim)
            }
        }
    }

    // MARK: - 会话创建、发送、插队、实时 SSE 与取消

    func createConversationAndSend(
        prompt: String,
        projectId: String?,
        model: AntigravityModel,
        effort: ThinkingEffortLevel,
        planner: OrchestratorPlannerModel
    ) async -> RemoteConversation? {
        guard let baseURL = currentBaseURL else {
            showBanner("尚未连接主机", isError: true)
            WatchHaptics.failure()
            return nil
        }
        let trimmed = prompt.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }

        let modelId = model.resolvedModelID(effort: effort, orchestratorPlanner: planner)
        do {
            let conv = try await serviceClient.createConversation(
                baseURL: baseURL,
                token: currentToken,
                request: CreateConversationRequest(
                    projectId: projectId,
                    title: nil,
                    model: modelId,
                    tags: nil,
                    prompt: nil
                )
            )
            conversations.insert(conv, at: 0)
            touchConversationLRU(conv.id)
            detectedModelByConversation[conv.id] = (model, effort, model == .orchestrator ? planner : nil)
            sendMessage(
                conversationId: conv.id,
                prompt: trimmed,
                model: model,
                effort: effort,
                planner: planner
            )
            return conv
        } catch {
            WatchHaptics.failure()
            showBanner("创建会话失败：\(error.localizedDescription)", isError: true)
            return nil
        }
    }

    func sendMessage(
        conversationId: String,
        prompt: String,
        model: AntigravityModel,
        effort: ThinkingEffortLevel,
        planner: OrchestratorPlannerModel
    ) {
        let trimmed = prompt.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, let baseURL = currentBaseURL else {
            if currentBaseURL == nil {
                showBanner("主机未连接", isError: true)
                WatchHaptics.failure()
            }
            return
        }

        WatchHaptics.tap()
        touchConversationLRU(conversationId)
        let modelId = model.resolvedModelID(effort: effort, orchestratorPlanner: planner)

        if isConversationRunning(conversationId) {
            enqueueMessage(conversationId: conversationId, prompt: trimmed, modelId: modelId)
            return
        }

        let clientMsgId = UUID().uuidString
        let userMsg = ChatMessage(
            id: "user-\(clientMsgId)",
            role: .user,
            content: trimmed,
            createdAt: Date(),
            deliveryStatus: .sending,
            clientMessageId: clientMsgId
        )
        let assistantId = "assistant-\(clientMsgId)"
        let assistantMsg = ChatMessage(
            id: assistantId,
            role: .assistant,
            content: "",
            isStreaming: true,
            createdAt: Date(),
            modelLabel: model.title,
            focusText: "正在发送指令…",
            isWorkingPlaceholder: true
        )

        var list = messagesByConversation[conversationId] ?? []
        list.append(userMsg)
        list.append(assistantMsg)
        messagesByConversation[conversationId] = list
        updateConversationRunState(conversationId: conversationId, newState: .running, touchUpdateTime: true)

        startStreamTask(
            conversationId: conversationId,
            baseURL: baseURL,
            prompt: trimmed,
            modelId: modelId,
            clientMessageId: clientMsgId,
            assistantMessageId: assistantId,
            resumeOnly: false
        )
    }

    private func enqueueMessage(conversationId: String, prompt: String, modelId: String) {
        guard let baseURL = currentBaseURL, let hostId = selectedHostId else { return }
        let myGen = connectionGeneration
        let clientMsgId = UUID().uuidString
        let queuedMsg = ChatMessage(
            id: "queued-\(clientMsgId)",
            role: .user,
            content: prompt,
            createdAt: Date(),
            deliveryStatus: .queued,
            clientMessageId: clientMsgId
        )
        var list = messagesByConversation[conversationId] ?? []
        list.append(queuedMsg)
        messagesByConversation[conversationId] = list

        Task { [weak self] in
            guard let self else { return }
            do {
                try await self.serviceClient.enqueueMessage(
                    baseURL: baseURL,
                    token: self.currentToken,
                    conversationId: conversationId,
                    prompt: prompt,
                    model: modelId,
                    permissionPreset: self.preferences.permissionPreset.rawValue,
                    clientMessageId: clientMsgId
                )
                guard myGen == self.connectionGeneration, self.selectedHostId == hostId else { return }
                WatchHaptics.success()
                self.showBanner("已插队，本轮完成后自动执行", isError: false)
                if !self.streamingConversationIds.contains(conversationId) {
                    self.attachToRunningStream(conversationId: conversationId)
                }
            } catch {
                guard myGen == self.connectionGeneration, self.selectedHostId == hostId else { return }
                self.markMessageFailed(conversationId: conversationId, messageId: queuedMsg.id)
                WatchHaptics.failure()
                self.showBanner("插队失败：\(error.localizedDescription)", isError: true)
            }
        }
    }

    func retryFailedMessage(conversationId: String, message: ChatMessage, model: AntigravityModel, effort: ThinkingEffortLevel, planner: OrchestratorPlannerModel) {
        var list = messagesByConversation[conversationId] ?? []
        list.removeAll { $0.id == message.id }
        messagesByConversation[conversationId] = list
        sendMessage(conversationId: conversationId, prompt: message.content, model: model, effort: effort, planner: planner)
    }

    func attachToRunningStream(conversationId: String) {
        guard let baseURL = currentBaseURL, !streamingConversationIds.contains(conversationId) else { return }
        var list = messagesByConversation[conversationId] ?? []
        let assistantId: String
        if let lastAssistant = list.last(where: { $0.role == .assistant && $0.isStreaming }) {
            assistantId = lastAssistant.id
        } else {
            assistantId = "attach-\(UUID().uuidString)"
            let placeholder = ChatMessage(
                id: assistantId,
                role: .assistant,
                content: "",
                isStreaming: true,
                createdAt: Date(),
                focusText: "同步执行进度…",
                isWorkingPlaceholder: true
            )
            if let queuedIdx = list.firstIndex(where: { $0.role == .user && ($0.deliveryStatus == .queued || $0.deliveryStatus == .sending) }) {
                list.insert(placeholder, at: queuedIdx)
            } else {
                list.append(placeholder)
            }
            messagesByConversation[conversationId] = list
        }

        let defaultModelId = preferences.defaultModel.resolvedModelID(
            effort: preferences.defaultEffort,
            orchestratorPlanner: preferences.defaultOrchestratorPlanner
        )
        startStreamTask(
            conversationId: conversationId,
            baseURL: baseURL,
            prompt: "",
            modelId: defaultModelId,
            clientMessageId: nil,
            assistantMessageId: assistantId,
            resumeOnly: true
        )
    }

    private func startStreamTask(
        conversationId: String,
        baseURL: URL,
        prompt: String,
        modelId: String,
        clientMessageId: String?,
        assistantMessageId: String,
        resumeOnly: Bool
    ) {
        streamTasks[conversationId]?.cancel()
        let token = UUID()
        streamTokens[conversationId] = token
        streamingConversationIds.insert(conversationId)
        let myGen = connectionGeneration
        let targetHostId = selectedHostId
        let authToken = currentToken
        let permRaw = preferences.permissionPreset.rawValue
        let lastId = resumeOnly ? lastEventIds[conversationId] : nil
        let coalesceMs = watchPreferences.dataSaverMode ? watchPreferences.streamCoalesceMs : 120
        let pingInterval = watchPreferences.dataSaverMode ? watchPreferences.streamPingInterval : 12.0
        let liteMode = watchPreferences.dataSaverMode

        streamTasks[conversationId] = Task { [weak self] in
            guard let self else { return }
            var currentAssistantId = assistantMessageId

            do {
                let stream = self.streamingClient.streamConversation(
                    baseURL: baseURL,
                    token: authToken,
                    conversationId: conversationId,
                    prompt: prompt,
                    model: modelId,
                    permissionPreset: permRaw,
                    clientMessageId: clientMessageId,
                    lastEventId: lastId,
                    resumeOnly: resumeOnly,
                    attachments: [],
                    coalesceMs: coalesceMs,
                    pingInterval: pingInterval,
                    lite: liteMode
                )

                for try await event in stream {
                    guard !Task.isCancelled,
                          self.streamTokens[conversationId] == token,
                          self.connectionGeneration == myGen,
                          self.selectedHostId == targetHostId else { return }

                    if let seq = event.seq {
                        self.lastEventIds[conversationId] = String(seq)
                    }
                    self.applyStreamEvent(
                        event,
                        conversationId: conversationId,
                        assistantMessageId: &currentAssistantId
                    )
                }

                guard self.streamTokens[conversationId] == token else { return }
                self.flushPendingDeltas(for: conversationId)
                self.finishStream(conversationId: conversationId, assistantId: currentAssistantId, failedError: nil)
                WatchHaptics.notification()
                self.historyEtags.removeValue(forKey: conversationId)
                await self.loadConversationHistory(conversationId: conversationId, force: true)
                await self.loadConversationTelemetry(conversationId: conversationId)
            } catch {
                guard self.streamTokens[conversationId] == token else { return }
                self.flushPendingDeltas(for: conversationId)
                if Task.isCancelled { return }
                self.finishStream(conversationId: conversationId, assistantId: currentAssistantId, failedError: error.localizedDescription)
                WatchHaptics.failure()
            }
        }
    }

    func cancelStream(conversationId: String) {
        WatchHaptics.stop()
        streamTasks[conversationId]?.cancel()
        streamTasks.removeValue(forKey: conversationId)
        streamTokens.removeValue(forKey: conversationId)
        streamingConversationIds.remove(conversationId)
        flushPendingDeltas(for: conversationId)

        if var list = messagesByConversation[conversationId] {
            for i in list.indices {
                if list[i].role == .user && list[i].deliveryStatus == .sending {
                    list[i].deliveryStatus = .failed
                }
                if list[i].isStreaming {
                    list[i].isStreaming = false
                    list[i].isThinkingActive = false
                    list[i].focusText = nil
                }
            }
            messagesByConversation[conversationId] = list
        }
        updateConversationRunState(conversationId: conversationId, newState: .idle, touchUpdateTime: false)

        guard let baseURL = currentBaseURL, let hostId = selectedHostId else { return }
        let myGen = connectionGeneration
        Task { [serviceClient, token = currentToken, weak self] in
            try? await serviceClient.cancelRun(baseURL: baseURL, token: token, conversationId: conversationId)
            guard let self,
                  myGen == self.connectionGeneration,
                  self.selectedHostId == hostId,
                  !self.streamingConversationIds.contains(conversationId) else { return }
            self.historyEtags.removeValue(forKey: conversationId)
            await self.loadConversationHistory(conversationId: conversationId, force: true)
        }
    }

    private func cancelAllStreams() {
        for task in streamTasks.values { task.cancel() }
        streamTasks.removeAll()
        streamTokens.removeAll()
        streamingConversationIds.removeAll()
        for task in deltaFlushTasks.values { task.cancel() }
        deltaFlushTasks.removeAll()
        pendingStreamDeltas.removeAll()
    }

    // MARK: - SSE 事件归约（160ms UI 合并节流）

    private func applyStreamEvent(
        _ event: StreamEventPayload,
        conversationId: String,
        assistantMessageId: inout String
    ) {
        switch event.type {
        case "working":
            markUserMessagesSent(conversationId: conversationId)
            updateAssistantMessage(conversationId: conversationId, messageId: assistantMessageId) { msg in
                if msg.focusText == nil || msg.focusText == "正在发送指令…" {
                    msg.focusText = "Antigravity 正在思考…"
                }
            }

        case "queued_ack":
            if let cmid = event.clientMessageId, var list = messagesByConversation[conversationId] {
                if let idx = list.firstIndex(where: { $0.clientMessageId == cmid }) {
                    list[idx].deliveryStatus = .queued
                    messagesByConversation[conversationId] = list
                }
            }

        case "user_message":
            flushPendingDeltas(for: conversationId)
            let text = event.text ?? ""
            var list = messagesByConversation[conversationId] ?? []
            if let idx = list.firstIndex(where: { $0.id == assistantMessageId }) {
                list[idx].isStreaming = false
                list[idx].isThinkingActive = false
            }
            if let cmid = event.clientMessageId, let qIdx = list.firstIndex(where: { $0.clientMessageId == cmid }) {
                list[qIdx].deliveryStatus = .sent
            } else if !text.isEmpty {
                let uid = "user-live-\(event.seq ?? Int(Date().timeIntervalSince1970 * 1000))-\(UUID().uuidString.prefix(6))"
                list.append(ChatMessage(id: uid, role: .user, content: text, createdAt: Date(), deliveryStatus: .sent))
            }
            let nextAssistId = "assistant-turn-\(event.seq ?? 0)-\(UUID().uuidString.prefix(6))"
            list.append(ChatMessage(id: nextAssistId, role: .assistant, content: "", isStreaming: true, createdAt: Date(), focusText: "正在执行新指令…", isWorkingPlaceholder: true))
            assistantMessageId = nextAssistId
            messagesByConversation[conversationId] = list

        case "thought_delta":
            markUserMessagesSent(conversationId: conversationId)
            if let delta = event.delta, !delta.isEmpty {
                enqueueDelta(conversationId: conversationId, messageId: assistantMessageId, stepIndex: event.stepIndex, thoughtDelta: delta)
            }

        case "thought_done":
            flushPendingDeltas(for: conversationId)
            updateAssistantMessage(conversationId: conversationId, messageId: assistantMessageId) { msg in
                msg.isThinkingActive = false
                if let dur = event.durationSeconds {
                    msg.thinkingDurationSeconds = dur
                }
            }

        case "text_delta":
            markUserMessagesSent(conversationId: conversationId)
            if let delta = event.delta, !delta.isEmpty {
                enqueueDelta(conversationId: conversationId, messageId: assistantMessageId, stepIndex: event.stepIndex, textDelta: delta)
            }

        case "text_replace":
            markUserMessagesSent(conversationId: conversationId)
            if let text = event.text ?? event.delta {
                enqueueDelta(conversationId: conversationId, messageId: assistantMessageId, stepIndex: event.stepIndex, textReplacement: text)
            }

        case "focus_update":
            if let text = event.text, !text.isEmpty {
                updateAssistantMessage(conversationId: conversationId, messageId: assistantMessageId) { msg in
                    msg.focusText = text
                }
            }

        case "plan_update":
            if let steps = event.planSteps {
                updateAssistantMessage(conversationId: conversationId, messageId: assistantMessageId) { msg in
                    msg.planSteps = steps
                }
            }

        case "tool_call_start":
            flushPendingDeltas(for: conversationId)
            let toolId = event.toolId ?? "tool-\(event.stepIndex ?? 0)-\(UUID().uuidString.prefix(4))"
            let item = ToolCallItem(
                id: toolId,
                stepIndex: event.stepIndex,
                name: event.toolName ?? "tool",
                category: event.toolCategory,
                verb: event.toolVerb,
                summary: event.toolSummary ?? event.toolName ?? "执行工具",
                arguments: event.toolArgs ?? "",
                output: nil,
                status: .running,
                startedAt: Date(),
                finishedAt: nil,
                fileUri: event.fileUri,
                startLine: event.startLine,
                endLine: event.endLine,
                diffAdditions: event.diffAdditions,
                diffDeletions: event.diffDeletions,
                exitCode: event.exitCode,
                cwd: event.cwd,
                resultCount: event.resultCount,
                subagentConversationId: event.subagentConversationId,
                isArtifact: event.isArtifact
            )
            updateAssistantMessage(conversationId: conversationId, messageId: assistantMessageId) { msg in
                if let existingIdx = msg.toolCalls.firstIndex(where: { $0.id == toolId }) {
                    msg.toolCalls[existingIdx] = item
                } else {
                    msg.toolCalls.append(item)
                }
                msg.focusText = item.summary
                msg.isWorkingPlaceholder = false
            }

        case "tool_call_result":
            flushPendingDeltas(for: conversationId)
            let toolId = event.toolId ?? ""
            let status = ToolExecutionStatus(rawValue: event.toolStatus ?? "completed") ?? .completed
            if status == .awaitingApproval {
                WatchHaptics.warning()
            }
            updateAssistantMessage(conversationId: conversationId, messageId: assistantMessageId) { msg in
                if let idx = msg.toolCalls.firstIndex(where: { $0.id == toolId }) {
                    msg.toolCalls[idx].status = status
                    msg.toolCalls[idx].finishedAt = Date()
                    if let out = event.toolOutput, !out.isEmpty {
                        msg.toolCalls[idx].output = String(out.prefix(400))
                    }
                    if let add = event.diffAdditions { msg.toolCalls[idx].diffAdditions = add }
                    if let del = event.diffDeletions { msg.toolCalls[idx].diffDeletions = del }
                    if let code = event.exitCode { msg.toolCalls[idx].exitCode = code }
                }
            }

        case "approval_request":
            flushPendingDeltas(for: conversationId)
            WatchHaptics.warning()
            let approvalId = event.approvalId ?? UUID().uuidString
            let req = ApprovalRequestItem(
                id: approvalId,
                title: event.approvalTitle ?? event.toolName ?? "敏感操作确认",
                detail: event.approvalDetail ?? event.toolSummary ?? "需要确认后继续执行",
                commandOrPath: event.commandOrPath,
                riskLevel: event.riskLevel ?? "medium",
                decision: nil,
                createdAt: Date()
            )
            updateAssistantMessage(conversationId: conversationId, messageId: assistantMessageId) { msg in
                if !msg.approvals.contains(where: { $0.id == approvalId }) {
                    msg.approvals.append(req)
                }
            }

        case "artifact_update":
            flushPendingDeltas(for: conversationId)
            let aid = event.artifactId ?? UUID().uuidString
            let art = ArtifactItem(
                id: aid,
                title: event.artifactTitle ?? "产物文档",
                kind: event.artifactKind ?? "markdown",
                content: event.artifactContent ?? "",
                summary: event.artifactSummary,
                fileUri: event.fileUri,
                userFacing: true,
                requestFeedback: event.requestFeedback,
                updatedAt: Date()
            )
            updateAssistantMessage(conversationId: conversationId, messageId: assistantMessageId) { msg in
                if let idx = msg.artifacts.firstIndex(where: { $0.id == aid }) {
                    msg.artifacts[idx] = art
                } else {
                    msg.artifacts.append(art)
                }
            }

        case "compaction":
            flushPendingDeltas(for: conversationId)
            let cid = "compaction-\(event.seq ?? Int(Date().timeIntervalSince1970 * 1000))-\(UUID().uuidString.prefix(5))"
            var list = messagesByConversation[conversationId] ?? []
            let msg = ChatMessage(
                id: cid,
                role: .system,
                content: event.text ?? "上下文已压缩",
                createdAt: Date(),
                systemKind: event.toolStatus == "running" ? "compaction_running" : "compaction",
                compactionBeforeTokens: event.compactionBeforeTokens,
                compactionAfterTokens: event.compactionAfterTokens
            )
            list.append(msg)
            messagesByConversation[conversationId] = list

        case "error":
            flushPendingDeltas(for: conversationId)
            WatchHaptics.failure()
            let errText = event.error ?? "生成中断"
            updateAssistantMessage(conversationId: conversationId, messageId: assistantMessageId) { msg in
                msg.errorMessage = errText
                msg.isStreaming = false
                msg.isThinkingActive = false
            }

        case "done":
            flushPendingDeltas(for: conversationId)
            updateAssistantMessage(conversationId: conversationId, messageId: assistantMessageId) { msg in
                msg.isStreaming = false
                msg.isThinkingActive = false
                msg.focusText = nil
                msg.isWorkingPlaceholder = false
            }

        default:
            break
        }
    }

    private func enqueueDelta(
        conversationId: String,
        messageId: String,
        stepIndex: Int?,
        textDelta: String = "",
        thoughtDelta: String = "",
        textReplacement: String? = nil
    ) {
        var queue = pendingStreamDeltas[conversationId] ?? []
        if var last = queue.last, last.messageId == messageId, last.stepIndex == stepIndex, textReplacement == nil, last.textReplacement == nil {
            last.textDelta += textDelta
            last.thoughtDelta += thoughtDelta
            queue[queue.count - 1] = last
        } else {
            queue.append(StreamDeltaBuffer(
                messageId: messageId,
                stepIndex: stepIndex,
                textDelta: textDelta,
                thoughtDelta: thoughtDelta,
                textReplacement: textReplacement
            ))
        }
        pendingStreamDeltas[conversationId] = queue

        if deltaFlushTasks[conversationId] == nil {
            deltaFlushTasks[conversationId] = Task { [weak self] in
                try? await Task.sleep(for: .milliseconds(160))
                guard !Task.isCancelled else { return }
                self?.flushPendingDeltas(for: conversationId)
            }
        }
    }

    private func flushPendingDeltas(for conversationId: String) {
        deltaFlushTasks[conversationId]?.cancel()
        deltaFlushTasks.removeValue(forKey: conversationId)
        guard let queue = pendingStreamDeltas.removeValue(forKey: conversationId), !queue.isEmpty else { return }
        guard var list = messagesByConversation[conversationId] else { return }

        for item in queue {
            guard let idx = list.firstIndex(where: { $0.id == item.messageId }) else { continue }
            if let rep = item.textReplacement {
                list[idx].content = rep
                list[idx].isThinkingActive = false
                list[idx].focusText = nil
                list[idx].isWorkingPlaceholder = false
            } else if !item.textDelta.isEmpty {
                list[idx].content += item.textDelta
                list[idx].isThinkingActive = false
                list[idx].focusText = nil
                list[idx].isWorkingPlaceholder = false
            }
            if !item.thoughtDelta.isEmpty {
                let merged = list[idx].thinking + item.thoughtDelta
                list[idx].thinking = merged.count > 1600 ? "…" + String(merged.suffix(1500)) : merged
                list[idx].isThinkingActive = true
                list[idx].isWorkingPlaceholder = false
                if list[idx].thinkingStartedAt == nil {
                    list[idx].thinkingStartedAt = Date()
                }
            }
        }
        messagesByConversation[conversationId] = list
    }

    private func flushAllPendingDeltas() {
        for convId in Array(pendingStreamDeltas.keys) {
            flushPendingDeltas(for: convId)
        }
    }

    private func finishStream(conversationId: String, assistantId: String, failedError: String?) {
        streamingConversationIds.remove(conversationId)
        streamTasks.removeValue(forKey: conversationId)
        streamTokens.removeValue(forKey: conversationId)

        updateAssistantMessage(conversationId: conversationId, messageId: assistantId) { msg in
            msg.isStreaming = false
            msg.isThinkingActive = false
            msg.focusText = nil
            msg.isWorkingPlaceholder = false
            if let failedError {
                msg.errorMessage = failedError
            }
        }
        if failedError != nil, var list = messagesByConversation[conversationId] {
            for i in list.indices where list[i].role == .user && list[i].deliveryStatus == .sending {
                list[i].deliveryStatus = .failed
            }
            messagesByConversation[conversationId] = list
        }
        updateConversationRunState(conversationId: conversationId, newState: .idle, touchUpdateTime: false)
    }

    private func markUserMessagesSent(conversationId: String) {
        guard var list = messagesByConversation[conversationId] else { return }
        var changed = false
        for i in list.indices where list[i].role == .user && list[i].deliveryStatus == .sending {
            list[i].deliveryStatus = .sent
            changed = true
        }
        if changed { messagesByConversation[conversationId] = list }
    }

    private func markMessageFailed(conversationId: String, messageId: String) {
        guard var list = messagesByConversation[conversationId],
              let idx = list.firstIndex(where: { $0.id == messageId }) else { return }
        list[idx].deliveryStatus = .failed
        messagesByConversation[conversationId] = list
    }

    private func updateAssistantMessage(conversationId: String, messageId: String, mutate: (inout ChatMessage) -> Void) {
        guard var list = messagesByConversation[conversationId],
              let idx = list.firstIndex(where: { $0.id == messageId }) else { return }
        mutate(&list[idx])
        messagesByConversation[conversationId] = list
    }

    private func updateConversationRunState(conversationId: String, newState: ConversationRunState, touchUpdateTime: Bool) {
        guard let idx = conversations.firstIndex(where: { $0.id == conversationId }) else { return }
        let oldState = conversations[idx].runState
        if oldState != newState {
            var st = conversations[idx].state ?? ConversationState()
            st.runState = newState
            if touchUpdateTime {
                st.updateTime = ISO8601DateFormatter().string(from: Date())
            }
            conversations[idx].state = st
        }
    }

    // MARK: - 审批与会话管理动作

    func submitApproval(conversationId: String, messageId: String, approvalId: String, decision: ApprovalDecision) async {
        guard let baseURL = currentBaseURL else { return }
        WatchHaptics.tap()

        updateAssistantMessage(conversationId: conversationId, messageId: messageId) { msg in
            if let idx = msg.approvals.firstIndex(where: { $0.id == approvalId }) {
                msg.approvals[idx].decision = decision
            }
        }

        do {
            try await serviceClient.submitApproval(
                baseURL: baseURL,
                token: currentToken,
                conversationId: conversationId,
                approvalId: approvalId,
                decision: decision
            )
            // MacBridge 已诚实告知桌面确认语义，提示佩戴者确认
            showBanner("已提交，若需权限确认请在桌面端完成", isError: false)
            if decision == .deny {
                WatchHaptics.stop()
            } else {
                WatchHaptics.success()
            }
        } catch {
            updateAssistantMessage(conversationId: conversationId, messageId: messageId) { msg in
                if let idx = msg.approvals.firstIndex(where: { $0.id == approvalId }) {
                    msg.approvals[idx].decision = nil
                }
            }
            WatchHaptics.failure()
            showBanner("审批提交失败：\(error.localizedDescription)", isError: true)
        }
    }

    func togglePin(_ conversation: RemoteConversation) async {
        guard let baseURL = currentBaseURL else { return }
        WatchHaptics.tap()
        var ann = conversation.annotations ?? ConversationAnnotations()
        ann.pinned = !(ann.pinned ?? false)
        if let updated = try? await serviceClient.updateConversation(baseURL: baseURL, token: currentToken, conversationId: conversation.id, annotations: ann) {
            if let idx = conversations.firstIndex(where: { $0.id == conversation.id }) {
                conversations[idx] = updated
            }
        }
    }

    func toggleStar(_ conversation: RemoteConversation) async {
        guard let baseURL = currentBaseURL else { return }
        WatchHaptics.tap()
        var ann = conversation.annotations ?? ConversationAnnotations()
        ann.starred = !(ann.starred ?? false)
        if let updated = try? await serviceClient.updateConversation(baseURL: baseURL, token: currentToken, conversationId: conversation.id, annotations: ann) {
            if let idx = conversations.firstIndex(where: { $0.id == conversation.id }) {
                conversations[idx] = updated
            }
        }
    }

    func archiveConversation(_ conversation: RemoteConversation) async {
        guard let baseURL = currentBaseURL else { return }
        WatchHaptics.tap()
        var ann = conversation.annotations ?? ConversationAnnotations()
        ann.archived = true
        if (try? await serviceClient.updateConversation(baseURL: baseURL, token: currentToken, conversationId: conversation.id, annotations: ann)) != nil {
            conversations.removeAll { $0.id == conversation.id }
            showBanner("已归档会话", isError: false)
        }
    }

    func deleteConversation(_ conversation: RemoteConversation) async {
        guard let baseURL = currentBaseURL else { return }
        WatchHaptics.stop()
        do {
            try await serviceClient.deleteConversation(baseURL: baseURL, token: currentToken, conversationId: conversation.id)
            conversations.removeAll { $0.id == conversation.id }
            messagesByConversation.removeValue(forKey: conversation.id)
            telemetryByConversation.removeValue(forKey: conversation.id)
            detectedModelByConversation.removeValue(forKey: conversation.id)
            historyEtags.removeValue(forKey: conversation.id)
            showBanner("已删除会话", isError: false)
        } catch {
            WatchHaptics.failure()
            showBanner("删除失败", isError: true)
        }
    }

    // MARK: - 远程文件快览与降采样缩略图

    func fetchFilePreview(uri: String, startLine: Int? = nil, endLine: Int? = nil) async throws -> FilePreviewResponse {
        guard let baseURL = currentBaseURL else { throw AntigravityAPIError.invalidEndpoint }
        return try await serviceClient.fetchFilePreview(
            baseURL: baseURL,
            token: currentToken,
            uri: uri,
            startLine: startLine,
            endLine: endLine
        )
    }

    func browseDirectory(path: String?, dirsOnly: Bool = false, showHidden: Bool = false) async throws -> FsBrowseResponse {
        guard let baseURL = currentBaseURL else { throw AntigravityAPIError.invalidEndpoint }
        return try await serviceClient.browseRemoteDirectory(
            baseURL: baseURL,
            token: currentToken,
            path: path,
            dirsOnly: dirsOnly,
            showHidden: showHidden
        )
    }

    func fetchTurnDiff(conversationId: String, stepIndex: Int, fileUri: String) async throws -> DiffDocumentResponse {
        guard let baseURL = currentBaseURL else { throw AntigravityAPIError.invalidEndpoint }
        return try await serviceClient.fetchTurnDiff(
            baseURL: baseURL,
            token: currentToken,
            conversationId: conversationId,
            stepIndex: stepIndex,
            fileUri: fileUri
        )
    }

    func loadThumbnailData(uri: String) async -> Data? {
        if let hit = mediaCache[uri] { return hit }
        guard let baseURL = currentBaseURL else { return nil }
        let maxDim = watchPreferences.thumbnailMaxDim
        guard let data = try? await serviceClient.fetchMedia(
            baseURL: baseURL,
            token: currentToken,
            uri: uri,
            maxDim: maxDim,
            quality: 72
        ) else { return nil }

        guard data.count <= 2 * 1024 * 1024 else { return nil }
        mediaCache[uri] = data
        mediaCacheOrder.removeAll { $0 == uri }
        mediaCacheOrder.append(uri)
        mediaCacheBytes += data.count

        while (mediaCacheBytes > maxMediaCacheBytes || mediaCacheOrder.count > maxMediaCacheItems), !mediaCacheOrder.isEmpty {
            let oldest = mediaCacheOrder.removeFirst()
            if let removed = mediaCache.removeValue(forKey: oldest) {
                mediaCacheBytes = max(0, mediaCacheBytes - removed.count)
            }
        }
        return data
    }

    func clearMediaCache() {
        mediaCache.removeAll()
        mediaCacheOrder.removeAll()
        mediaCacheBytes = 0
    }

    func clearAllLocalCaches() {
        clearMediaCache()
        messagesByConversation.removeAll()
        historyEtags.removeAll()
        telemetryByConversation.removeAll()
        conversationLRUOrder.removeAll()
        studioOverview = nil
        WatchHaptics.success()
        showBanner("已清理手表本地缓存", isError: false)
    }

    // MARK: - 快捷短语管理 & 持久化

    func addQuickPhrase(label: String, prompt: String) {
        let cleanLabel = label.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanPrompt = prompt.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanPrompt.isEmpty else { return }
        let title = cleanLabel.isEmpty ? String(cleanPrompt.prefix(8)) : cleanLabel
        quickPhrases.insert(WatchQuickPhrase(label: title, prompt: cleanPrompt, symbol: "text.bubble.fill"), at: 0)
        persistState()
        WatchHaptics.success()
    }

    func removeQuickPhrase(id: UUID) {
        quickPhrases.removeAll { $0.id == id }
        persistState()
    }

    func persistState() {
        WatchHaptics.isEnabled = watchPreferences.hapticsEnabled
        let encoder = JSONEncoder()
        if let d = try? encoder.encode(hosts) { defaults.set(d, forKey: Keys.hosts) }
        if let sid = selectedHostId {
            defaults.set(sid.uuidString, forKey: Keys.selectedHostId)
        } else {
            defaults.removeObject(forKey: Keys.selectedHostId)
        }
        if let d = try? encoder.encode(preferences) { defaults.set(d, forKey: Keys.preferences) }
        if let d = try? encoder.encode(watchPreferences) { defaults.set(d, forKey: Keys.watchPreferences) }
        if let d = try? encoder.encode(quickPhrases) { defaults.set(d, forKey: Keys.quickPhrases) }
    }

    private func loadPersistedState() {
        let decoder = JSONDecoder()
        if let d = defaults.data(forKey: Keys.hosts),
           let decoded = try? decoder.decode([HostProfile].self, from: d) {
            hosts = decoded
        }
        if let raw = defaults.string(forKey: Keys.selectedHostId), let uuid = UUID(uuidString: raw) {
            selectedHostId = uuid
        } else {
            selectedHostId = hosts.first?.id
        }
        if let d = defaults.data(forKey: Keys.preferences),
           let decoded = try? decoder.decode(AppPreferences.self, from: d) {
            preferences = decoded
        }
        if let d = defaults.data(forKey: Keys.watchPreferences),
           let decoded = try? decoder.decode(WatchRuntimePreferences.self, from: d) {
            watchPreferences = decoded
        }
        if let d = defaults.data(forKey: Keys.quickPhrases),
           let decoded = try? decoder.decode([WatchQuickPhrase].self, from: d), !decoded.isEmpty {
            quickPhrases = decoded
        }
    }

    // MARK: - Banner & Helpers

    func showBanner(_ message: String, isError: Bool) {
        let token = UUID()
        bannerToken = token
        withAnimation(.spring(response: 0.28, dampingFraction: 0.85)) {
            bannerMessage = message
            bannerIsError = isError
        }
        Task { [weak self] in
            try? await Task.sleep(for: .seconds(isError ? 3.5 : 2.2))
            guard let self, self.bannerToken == token else { return }
            withAnimation(.easeOut(duration: 0.22)) {
                self.bannerMessage = nil
            }
        }
    }

    private func parseEffort(_ raw: String?) -> ThinkingEffortLevel? {
        guard let raw else { return nil }
        switch raw.lowercased() {
        case "low": return .low
        case "medium", "med": return .medium
        case "high": return .high
        case "extra", "xhigh", "max": return .extra
        default: return nil
        }
    }
}
