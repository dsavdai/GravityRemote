import SwiftUI

/// 手表设置页：iPhone 自动同步 + 多主机管理 + 模型/表冠强度 + 手表省电与触觉偏好 + 缓存清理
struct WatchSettingsView: View {
    @Environment(WatchAppState.self) private var appState

    @State private var showHostSwitcher = false
    @State private var showModelSheet = false
    @State private var editingHost: HostProfile?
    @State private var showNewPhraseAlert = false
    @State private var newPhraseText = ""

    var body: some View {
        @Bindable var state = appState

        List {
            // 1. 主机与连接状态
            Section("主机连接") {
                Button {
                    WatchHaptics.tap()
                    showHostSwitcher = true
                } label: {
                    HStack(spacing: 7) {
                        WatchLiveStatusDot(
                            color: WatchTheme.statusColor(for: appState.health),
                            isPulsing: appState.health == .connecting,
                            size: 6.5
                        )
                        VStack(alignment: .leading, spacing: 1) {
                            Text(appState.selectedHost?.name ?? "尚未配对主机")
                                .font(.system(size: 13, weight: .semibold))
                                .lineLimit(1)
                            Text(appState.health.label)
                                .font(.system(size: 10.5))
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                        Image(systemName: "chevron.right")
                            .font(.system(size: 9.5))
                            .foregroundStyle(.tertiary)
                    }
                }

                Button {
                    appState.syncFromPhoneManually()
                } label: {
                    HStack(spacing: 6) {
                        if appState.isSyncingFromPhone {
                            ProgressView().controlSize(.mini)
                        } else {
                            Image(systemName: "iphone.and.arrow.right.outward")
                                .foregroundStyle(WatchTheme.brandBlue)
                        }
                        Text("从 iPhone 同步配置")
                            .font(.system(size: 12.5))
                    }
                }

                if let selected = appState.selectedHost {
                    Button {
                        WatchHaptics.tap()
                        editingHost = selected
                    } label: {
                        Label("编辑当前主机", systemImage: "slider.horizontal.3")
                            .font(.system(size: 12.5))
                    }
                }
            }

            // 2. 模型、思考强度与权限
            Section("智能默认配置") {
                Button {
                    WatchHaptics.tap()
                    showModelSheet = true
                } label: {
                    HStack(spacing: 6) {
                        WatchOfficialModelLogo(model: appState.preferences.defaultModel, size: 15)
                        VStack(alignment: .leading, spacing: 1) {
                            Text(appState.preferences.defaultModel.shortTitle)
                                .font(.system(size: 12.5, weight: .semibold))
                            Text("强度：\(appState.preferences.defaultEffort.shortTitle)")
                                .font(.system(size: 10))
                                .foregroundStyle(WatchTheme.brandCyan)
                        }
                        Spacer()
                        Image(systemName: "chevron.right")
                            .font(.system(size: 9.5))
                            .foregroundStyle(.tertiary)
                    }
                }

                Picker("工具权限", selection: $state.preferences.permissionPreset) {
                    ForEach(ToolPermissionPreset.allCases) { preset in
                        Text(preset.title).tag(preset)
                    }
                }
                .font(.system(size: 12.5))
                .onChange(of: appState.preferences.permissionPreset) { _, _ in
                    appState.persistState()
                }
            }

            // 3. 手表性能与体验调优
            Section("手表性能与质感") {
                Toggle(isOn: $state.watchPreferences.dataSaverMode) {
                    VStack(alignment: .leading, spacing: 1) {
                        Text("手表极致省流")
                            .font(.system(size: 12.5, weight: .medium))
                        Text("精简消息、合帧流式与缩略图")
                            .font(.system(size: 9.5))
                            .foregroundStyle(.secondary)
                    }
                }
                .onChange(of: appState.watchPreferences.dataSaverMode) { _, _ in
                    appState.persistState()
                }

                Toggle(isOn: $state.watchPreferences.hapticsEnabled) {
                    Text("触觉震动反馈")
                        .font(.system(size: 12.5, weight: .medium))
                }
                .onChange(of: appState.watchPreferences.hapticsEnabled) { _, _ in
                    appState.persistState()
                }

                Picker("液态玻璃风格", selection: $state.preferences.glassMaterial) {
                    ForEach(GlassMaterialPreference.allCases) { style in
                        Text(style.title).tag(style)
                    }
                }
                .font(.system(size: 12.5))
                .onChange(of: appState.preferences.glassMaterial) { _, _ in
                    appState.persistState()
                }
            }

            // 4. 快捷短语自定义
            Section("常用指令短语") {
                Button {
                    WatchHaptics.tap()
                    newPhraseText = ""
                    showNewPhraseAlert = true
                } label: {
                    Label("新增快捷短语", systemImage: "plus.circle")
                        .font(.system(size: 12.5))
                        .foregroundStyle(WatchTheme.brandBlue)
                }
            }

            // 5. 缓存与版本
            Section("维护") {
                Button(role: .destructive) {
                    appState.clearAllLocalCaches()
                } label: {
                    Label("清理本地缓存", systemImage: "trash")
                        .font(.system(size: 12.5))
                }

                HStack {
                    Text("GravityRemote Watch")
                        .font(.system(size: 11))
                        .foregroundStyle(.secondary)
                    Spacer()
                    Text("v1.0.0")
                        .font(.system(size: 11, design: .rounded))
                        .foregroundStyle(.tertiary)
                }
            }
        }
        .navigationTitle("设置")
        .navigationBarTitleDisplayMode(.inline)
        .sheet(isPresented: $showHostSwitcher) {
            WatchHostSwitcherSheet()
                .environment(appState)
        }
        .sheet(item: $editingHost) { host in
            WatchHostEditorView(existingHost: host)
                .environment(appState)
        }
        .sheet(isPresented: $showModelSheet) {
            WatchModelEffortSheet(
                selectedModel: $state.preferences.defaultModel,
                selectedEffort: $state.preferences.defaultEffort,
                selectedPlanner: $state.preferences.defaultOrchestratorPlanner,
                onManualChange: { appState.persistState() }
            )
            .environment(appState)
        }
        .sheet(isPresented: $showNewPhraseAlert) {
            VStack(spacing: 8) {
                Text("新增常用短语")
                    .font(.system(size: 13, weight: .semibold))
                TextField("语音或输入短语内容", text: $newPhraseText)
                    .font(.system(size: 12.5))
                Button("保存") {
                    appState.addQuickPhrase(label: "", prompt: newPhraseText)
                    showNewPhraseAlert = false
                }
                .buttonStyle(.borderedProminent)
                .tint(WatchTheme.brandBlue)
                .disabled(newPhraseText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
            .padding(.horizontal, 8)
        }
    }
}
