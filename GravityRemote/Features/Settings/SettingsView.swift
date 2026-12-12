import SwiftUI

struct SettingsView: View {
    @Environment(AppState.self) private var appState
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.openURL) private var openURL

    private enum HostEditorTarget: Identifiable {
        case create
        case edit(HostProfile)

        var id: String {
            switch self {
            case .create: return "create-host"
            case .edit(let h): return "edit-\(h.id.uuidString)"
            }
        }
    }

    @State private var showClearCacheConfirm = false
    @State private var showDefaultModelSheet = false
    @State private var hostEditorTarget: HostEditorTarget?
    @State private var pendingDeleteHost: HostProfile?
    @State private var isCheckingUpdate = false
    @State private var updateAlertTitle = ""
    @State private var updateAlertMessage = ""
    @State private var updateDownloadURL: URL?
    @State private var showUpdateAlert = false

    private var cardSurface: Color {
        LiquidGlassTheme.cardSurface(for: colorScheme)
    }

    private var isConnectionPulsing: Bool {
        switch appState.directHealth {
        case .connecting, .reconnecting:
            return true
        case .idle, .connected, .offline:
            return false
        }
    }

    private var connectionStatusLabel: String {
        switch appState.directHealth {
        case .connected:
            return appState.activeEndpointKind == "外网远程" ? "远程直连" : "局域网直连"
        case .connecting:
            return "连接中"
        case .reconnecting:
            return "重连中"
        case .offline:
            return "已断开"
        case .idle:
            return "未连接"
        }
    }

    private func statusPillBackground(for health: ConnectionHealth) -> Color {
        let alpha: Double = colorScheme == .dark ? 0.15 : 0.10
        switch health {
        case .connected:
            return LiquidGlassTheme.onlineGreen.opacity(alpha)
        case .connecting, .reconnecting:
            return LiquidGlassTheme.warningAmber.opacity(alpha)
        case .offline:
            return LiquidGlassTheme.dangerRed.opacity(alpha)
        case .idle:
            return LiquidGlassTheme.cardSurfaceNested(for: colorScheme)
        }
    }

    private var defaultModelSummary: String {
        let model = appState.preferences.defaultModel
        let effort = appState.preferences.defaultEffort
        if model == .orchestrator {
            let planner = appState.preferences.defaultOrchestratorPlanner
            let clamped = planner.clampedEffort(effort)
            return "规划核 \(planner.shortTitle) · 强度 \(clamped.shortTitle)"
        }
        if model.supportsAdjustableEffort {
            let clamped = model.clampedEffort(effort)
            return "思考强度 · \(clamped.fullTitle)"
        }
        return "固定均衡推理强度"
    }

    @ViewBuilder
    private var watchSyncRow: some View {
        Button {
            appState.notifyWatchSnapshotChanged()
            appState.showBanner("已向 Apple Watch 推送主机与偏好配置")
        } label: {
            HStack(spacing: 10) {
                AgyGlyph(kind: .watchSync, size: 18, weight: 1.65)
                    .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                    .frame(width: 24)

                Text("同步到 Apple Watch")
                    .foregroundStyle(.primary)
                    .lineLimit(1)

                Spacer(minLength: 6)

                Text(WatchSyncBridge.shared.watchPairStatusLabel)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    var body: some View {
        @Bindable var state = appState
        let accent = LiquidGlassTheme.adaptiveAccent(for: colorScheme)
        let isDark = colorScheme == .dark

        NavigationStack {
            ZStack {
                AmbientCanvasBackground()

                List {
                    // 1. 品牌与可点重连状态轻胶囊
                    Section {
                        HStack(spacing: 14) {
                            AntigravityAppIconBadge(size: 46)

                            VStack(alignment: .leading, spacing: 3) {
                                Text("GravityRemote")
                                    .font(.title3.weight(.semibold))
                                Text("版本 \(Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0.0")")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }

                            Spacer(minLength: 8)

                            Button {
                                Task { await appState.connectActiveHost(forceNewGeneration: true) }
                            } label: {
                                let statusFg = LiquidGlassTheme.statusTextColor(for: appState.directHealth, colorScheme: colorScheme)
                                HStack(spacing: 5) {
                                    LiveStatusDot(
                                        color: LiquidGlassTheme.statusColor(for: appState.directHealth),
                                        isPulsing: isConnectionPulsing
                                    )
                                    .scaleEffect(0.82)
                                    .frame(width: 10, height: 10)

                                    Text(connectionStatusLabel)
                                        .font(.system(size: 12, weight: .semibold))
                                        .foregroundStyle(statusFg)
                                        .lineLimit(1)

                                    AgyGlyph(kind: .refreshOrbit, size: 11.5, weight: 1.85)
                                        .foregroundStyle(statusFg.opacity(0.85))
                                }
                                .padding(.horizontal, 10)
                                .padding(.vertical, 6)
                                .background(statusPillBackground(for: appState.directHealth), in: Capsule())
                                .overlay(
                                    Capsule()
                                        .strokeBorder(
                                            LiquidGlassTheme.statusColor(for: appState.directHealth).opacity(isDark ? 0.24 : 0.18),
                                            lineWidth: 0.7
                                        )
                                )
                                .contentShape(Capsule())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel("重新连接主机，当前状态：\(connectionStatusLabel)")
                        }
                        .padding(.vertical, 4)
                    }
                    .listRowBackground(cardSurface)

                    // 2. 已配对设备（简洁直接切换；繁琐配对流程收起到「新建设备」向导内）
                    Section {
                        if appState.hosts.isEmpty {
                            Text("尚未配对电脑设备，点击下方「新建设备」开始配对。")
                                .font(.footnote)
                                .foregroundStyle(.secondary)
                        } else {
                            ForEach(appState.hosts) { host in
                                let isSelected = appState.selectedHost?.id == host.id
                                Button {
                                    appState.selectHost(host)
                                } label: {
                                    HStack(spacing: 10) {
                                        ZStack {
                                            RoundedRectangle(cornerRadius: 9, style: .continuous)
                                                .fill(
                                                    isSelected
                                                        ? LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme)
                                                        : LiquidGlassTheme.cardSurfaceNested(for: colorScheme)
                                                )
                                                .frame(width: 34, height: 34)
                                            AgyGlyph(kind: .hostTerminal, size: 17, weight: 1.65)
                                                .foregroundStyle(isSelected ? accent : .secondary)
                                        }

                                        VStack(alignment: .leading, spacing: 2.5) {
                                            HStack(spacing: 6) {
                                                Text(host.name)
                                                    .font(.subheadline.weight(.semibold))
                                                    .foregroundStyle(.primary)
                                                    .lineLimit(1)

                                                if isSelected {
                                                    StatusBadgePill(text: "当前", tone: .accent)
                                                }
                                            }

                                            Text(hostEndpointSummary(host))
                                                .font(.caption)
                                                .foregroundStyle(.secondary)
                                                .lineLimit(1)
                                                .truncationMode(.middle)
                                        }

                                        Spacer(minLength: 6)

                                        if isSelected {
                                            HStack(spacing: 4) {
                                                LiveStatusDot(
                                                    color: LiquidGlassTheme.statusColor(for: appState.directHealth),
                                                    isPulsing: isConnectionPulsing
                                                )
                                                Text(appState.directHealth.label)
                                                    .font(.caption2.weight(.medium))
                                                    .foregroundStyle(LiquidGlassTheme.statusTextColor(for: appState.directHealth, colorScheme: colorScheme))
                                                    .lineLimit(1)
                                            }
                                        }
                                    }
                                    .contentShape(Rectangle())
                                }
                                .buttonStyle(.plain)
                                .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                                    Button(role: .destructive) {
                                        pendingDeleteHost = host
                                    } label: {
                                        Label("删除", systemImage: "trash")
                                    }

                                    Button {
                                        hostEditorTarget = .edit(host)
                                    } label: {
                                        Label("编辑", systemImage: "pencil")
                                    }
                                    .tint(LiquidGlassTheme.adaptiveAccentFill(for: colorScheme))
                                }
                                .contextMenu {
                                    Button("切换并连接", systemImage: "bolt.horizontal") {
                                        appState.selectHost(host)
                                    }
                                    Button("编辑主机配置", systemImage: "pencil") {
                                        hostEditorTarget = .edit(host)
                                    }
                                    Divider()
                                    Button("删除主机", systemImage: "trash", role: .destructive) {
                                        pendingDeleteHost = host
                                    }
                                }
                            }
                        }

                        Button {
                            hostEditorTarget = .create
                        } label: {
                            HStack {
                                Label("新建设备", systemImage: "plus.circle.fill")
                                    .foregroundStyle(accent)
                                Spacer()
                                Text("自动发现 / 手动配对")
                                    .font(.caption)
                                    .foregroundStyle(.tertiary)
                            }
                        }
                    } header: {
                        Text("已配对设备")
                    } footer: {
                        Text("点按设备直接连接，左滑或长按可编辑配置或删除。")
                    }
                    .listRowBackground(cardSurface)

                    // 3. Apple Watch 协同（独立分组，结构清晰）
                    Section {
                        watchSyncRow
                    } header: {
                        Text("Apple Watch 协同")
                    } footer: {
                        Text("将当前主机与偏好配置立即同步到已配对的 Apple Watch。")
                    }
                    .listRowBackground(cardSurface)

                    // 4. 模型与偏好
                    Section("模型与偏好") {
                        Button {
                            showDefaultModelSheet = true
                        } label: {
                            HStack(spacing: 12) {
                                OfficialModelLogoView(model: state.preferences.defaultModel, size: 22)
                                    .frame(width: 30, height: 30)
                                    .background(LiquidGlassTheme.cardSurfaceNested(for: colorScheme), in: RoundedRectangle(cornerRadius: 8, style: .continuous))

                                VStack(alignment: .leading, spacing: 3) {
                                    HStack(spacing: 6) {
                                        Text(state.preferences.defaultModel.title)
                                            .font(.subheadline.weight(.semibold))
                                            .foregroundStyle(.primary)
                                            .lineLimit(1)

                                        Text("默认模型")
                                            .font(.system(size: 10.5, weight: .medium))
                                            .foregroundStyle(.secondary)
                                            .padding(.horizontal, 6)
                                            .padding(.vertical, 1.5)
                                            .background(LiquidGlassTheme.cardSurfaceNested(for: colorScheme), in: Capsule())
                                    }

                                    Text(defaultModelSummary)
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                        .lineLimit(1)
                                }

                                Spacer(minLength: 6)

                                Image(systemName: "chevron.right")
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(.tertiary)
                            }
                            .padding(.vertical, 2)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .onChange(of: state.preferences.defaultModel) { _, newModel in
                            state.preferences.defaultEffort = newModel.clampedEffort(
                                state.preferences.defaultEffort,
                                orchestratorPlanner: state.preferences.defaultOrchestratorPlanner
                            )
                        }

                        if state.preferences.defaultModel == .orchestrator {
                            VStack(alignment: .leading, spacing: 10) {
                                HStack {
                                    Text("默认编排规划模型")
                                    Spacer()
                                    Text(state.preferences.defaultOrchestratorPlanner.title)
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(accent)
                                }

                                OrchestratorPlannerGlassButtonGroup(
                                    selectedPlanner: $state.preferences.defaultOrchestratorPlanner,
                                    availablePlanners: appState.availableOrchestratorPlanners,
                                    glassStyle: state.preferences.glassMaterial
                                )

                                Divider()
                                    .opacity(0.3)

                                HStack {
                                    Text("默认思考强度")
                                    Spacer()
                                    let plannerEfforts = state.preferences.defaultOrchestratorPlanner.supportedEfforts
                                    let clampedEffort = state.preferences.defaultOrchestratorPlanner.clampedEffort(state.preferences.defaultEffort)
                                    Text(clampedEffort.fullTitle)
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(
                                            EffortLiquidGlassSlider.claudeValueColor(
                                                for: clampedEffort,
                                                in: plannerEfforts,
                                                isDark: isDark
                                            )
                                        )
                                }

                                EffortLiquidGlassSlider(
                                    selectedEffort: $state.preferences.defaultEffort,
                                    supportedEfforts: state.preferences.defaultOrchestratorPlanner.supportedEfforts,
                                    glassStyle: state.preferences.glassMaterial
                                )
                            }
                            .padding(.vertical, 4)
                            .onChange(of: state.preferences.defaultOrchestratorPlanner) { _, newPlanner in
                                state.preferences.defaultEffort = newPlanner.clampedEffort(state.preferences.defaultEffort)
                            }
                        } else if state.preferences.defaultModel.supportsAdjustableEffort {
                            VStack(alignment: .leading, spacing: 10) {
                                HStack {
                                    Text("默认思考强度")
                                    Spacer()
                                    let modelEfforts = state.preferences.defaultModel.supportedEfforts
                                    let clampedEffort = state.preferences.defaultModel.clampedEffort(state.preferences.defaultEffort)
                                    Text(clampedEffort.fullTitle)
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(
                                            EffortLiquidGlassSlider.claudeValueColor(
                                                for: clampedEffort,
                                                in: modelEfforts,
                                                isDark: isDark
                                            )
                                        )
                                }

                                EffortLiquidGlassSlider(
                                    selectedEffort: $state.preferences.defaultEffort,
                                    supportedEfforts: state.preferences.defaultModel.supportedEfforts,
                                    glassStyle: state.preferences.glassMaterial
                                )
                            }
                            .padding(.vertical, 4)
                        }

                        Picker("工具执行策略", selection: $state.preferences.permissionPreset) {
                            ForEach(ToolPermissionPreset.allCases) { preset in
                                Text(preset.title).tag(preset)
                            }
                        }
                    }
                    .listRowBackground(cardSurface)

                    // 5. 界面与阅读
                    Section("界面与阅读") {
                        Picker("外观模式", selection: $state.preferences.appearanceMode) {
                            ForEach(AppAppearanceMode.allCases) { mode in
                                Text(mode.title).tag(mode)
                            }
                        }

                        Picker("液态玻璃材质", selection: $state.preferences.glassMaterial) {
                            ForEach(GlassMaterialPreference.allCases) { material in
                                Text(material.title).tag(material)
                            }
                        }

                        Toggle("网络切换自动重连", isOn: $state.preferences.autoReconnect)
                        Toggle("代码块显示行号", isOn: $state.preferences.showCodeLineNumbers)
                        Toggle("显示配额状态徽标", isOn: $state.preferences.showQuotaPaceBadges)
                    }
                    .listRowBackground(cardSurface)

                    Section("版本与维护") {
                        Button {
                            Task { await checkGitHubUpdate() }
                        } label: {
                            HStack {
                                Text("检查 GitHub 更新")
                                    .foregroundStyle(.primary)
                                Spacer()
                                if isCheckingUpdate {
                                    ProgressView().controlSize(.small)
                                } else {
                                    Text("v\(Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0.0")")
                                        .font(.subheadline)
                                        .foregroundStyle(.secondary)
                                }
                            }
                        }
                        .disabled(isCheckingUpdate)

                        Button(role: .destructive) {
                            showClearCacheConfirm = true
                        } label: {
                            Text("清理本地会话缓存")
                                .foregroundStyle(LiquidGlassTheme.dangerText(for: colorScheme))
                        }
                    }
                    .listRowBackground(cardSurface)
                }
                .listStyle(.insetGrouped)
                .contentMargins(.top, 6, for: .scrollContent)
                .scrollContentBackground(.hidden)
                .scrollEdgeEffectStyle(.soft, for: .all)
            }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Text("设置")
                        .font(.system(size: 18, weight: .bold))
                        .foregroundStyle(.primary)
                }
                .sharedBackgroundVisibility(.hidden)
            }
            .sheet(isPresented: $showDefaultModelSheet) {
                ModelAndEffortSheet(
                    selectedModel: $state.preferences.defaultModel,
                    selectedEffort: $state.preferences.defaultEffort,
                    selectedOrchestratorPlanner: $state.preferences.defaultOrchestratorPlanner,
                    availablePlanners: appState.availableOrchestratorPlanners,
                    glassStyle: state.preferences.glassMaterial
                )
                .presentationDetents([.medium, .large])
            }
            .sheet(item: $hostEditorTarget) { target in
                switch target {
                case .create:
                    AddHostPairingSheet()
                case .edit(let host):
                    HostEditorSheet(existingHost: host)
                }
            }
            .confirmationDialog(
                "确认删除主机「\(pendingDeleteHost?.name ?? "")」？",
                isPresented: Binding(
                    get: { pendingDeleteHost != nil },
                    set: { if !$0 { pendingDeleteHost = nil } }
                ),
                titleVisibility: .visible
            ) {
                Button("删除主机", role: .destructive) {
                    if let target = pendingDeleteHost {
                        appState.deleteHost(target)
                    }
                    pendingDeleteHost = nil
                }
                Button("取消", role: .cancel) { pendingDeleteHost = nil }
            } message: {
                Text("将同时从钥匙串清除该主机的访问令牌。")
            }
            .confirmationDialog("清理本地会话缓存？", isPresented: $showClearCacheConfirm, titleVisibility: .visible) {
                Button("确认清理", role: .destructive) {
                    appState.clearLocalCache()
                }
                Button("取消", role: .cancel) {}
            } message: {
                Text("仅清理手机端本地内存缓存，不会影响电脑上的会话与主机配置。")
            }
            .alert(updateAlertTitle, isPresented: $showUpdateAlert) {
                if let url = updateDownloadURL {
                    Button("前往 GitHub 下载") {
                        openURL(url)
                    }
                    Button("稍后", role: .cancel) {}
                } else {
                    Button("好", role: .cancel) {}
                }
            } message: {
                Text(updateAlertMessage)
            }
        }
    }

    private func checkGitHubUpdate() async {
        isCheckingUpdate = true
        defer { isCheckingUpdate = false }
        let currentVersion = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0.0"

        // 优先走已连接的电脑端检查接口（可复用电脑代理与统一仓库配置）
        if let base = appState.effectiveBaseURL,
           let host = appState.selectedHost {
            var comps = URLComponents(url: base.appending(path: "api/v1/update/check"), resolvingAgainstBaseURL: false)
            comps?.queryItems = [URLQueryItem(name: "force", value: "1")]
            if let reqURL = comps?.url {
                var req = URLRequest(url: reqURL)
                req.timeoutInterval = 8
                let tok = appState.token(for: host)
                if !tok.isEmpty {
                    req.setValue("Bearer \(tok)", forHTTPHeaderField: "Authorization")
                }
                if let (data, resp) = try? await URLSession.shared.data(for: req),
                   let http = resp as? HTTPURLResponse, (200..<300).contains(http.statusCode),
                   let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] {
                    let hasUpdate = (obj["hasUpdate"] as? Bool) ?? false
                    let latest = obj["latestVersion"] as? String
                    let notes = (obj["releaseNotes"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                    let msg = (obj["message"] as? String) ?? "当前已是最新版本"
                    let urlStr = obj["releaseUrl"] as? String
                    updateAlertTitle = hasUpdate ? "发现新版本 v\(latest ?? "")" : "版本检查"
                    updateAlertMessage = hasUpdate ? (notes.isEmpty ? msg : notes) : msg
                    updateDownloadURL = hasUpdate ? urlStr.flatMap(URL.init(string:)) : nil
                    showUpdateAlert = true
                    return
                }
            }
        }

        // 离线回退：直接请求 GitHub Releases API
        let fallbackRepo = "miracle09140327/GravityRemote"
        guard let apiURL = URL(string: "https://api.github.com/repos/\(fallbackRepo)/releases/latest") else { return }
        var req = URLRequest(url: apiURL)
        req.timeoutInterval = 8
        req.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
        req.setValue("GravityRemote/\(currentVersion)", forHTTPHeaderField: "User-Agent")
        do {
            let (data, resp) = try await URLSession.shared.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
            if code == 404 {
                updateAlertTitle = "版本检查"
                updateAlertMessage = "当前版本 v\(currentVersion)（GitHub 尚未发布更高公开版本）"
                updateDownloadURL = nil
            } else if (200..<300).contains(code),
                      let obj = try JSONSerialization.jsonObject(with: data) as? [String: Any],
                      let tag = obj["tag_name"] as? String {
                let latest = tag.trimmingCharacters(in: CharacterSet(charactersIn: "vV "))
                let newer = latest.compare(currentVersion, options: .numeric) == .orderedDescending
                let notes = (obj["body"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                updateAlertTitle = newer ? "发现新版本 v\(latest)" : "已是最新版本"
                updateAlertMessage = newer ? (notes.isEmpty ? "前往 GitHub 下载最新版 GravityRemote。" : String(notes.prefix(300))) : "当前已是最新版本 v\(currentVersion)。"
                updateDownloadURL = newer ? (obj["html_url"] as? String).flatMap(URL.init(string:)) : nil
            } else {
                updateAlertTitle = "检查失败"
                updateAlertMessage = "暂时无法连接到 GitHub，请稍后重试。"
                updateDownloadURL = nil
            }
        } catch {
            updateAlertTitle = "检查失败"
            updateAlertMessage = "暂时无法连接到 GitHub，请确认网络后重试。"
            updateDownloadURL = nil
        }
        showUpdateAlert = true
    }

    private func hostEndpointSummary(_ host: HostProfile) -> String {
        let lan = host.baseURLString.trimmingCharacters(in: .whitespacesAndNewlines)
        let remote = host.remoteURLString?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if !lan.isEmpty && !remote.isEmpty {
            return "\(lan) · 双通道"
        }
        return lan.isEmpty ? remote : lan
    }
}
