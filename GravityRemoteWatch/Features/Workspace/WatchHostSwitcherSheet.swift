import SwiftUI

/// 主机快速切换、iPhone 同步与局域网 Bonjour 发现面板
struct WatchHostSwitcherSheet: View {
    @Environment(WatchAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    @State private var showAddHost = false
    @State private var pendingDiscovered: DiscoveredHost?
    @State private var discoveredToken: String = ""

    var body: some View {
        NavigationStack {
            List {
                // 1. iPhone 一键同步
                Section("快捷配对") {
                    Button {
                        appState.syncFromPhoneManually()
                    } label: {
                        HStack(spacing: 8) {
                            if appState.isSyncingFromPhone {
                                ProgressView().controlSize(.mini)
                            } else {
                                Image(systemName: "iphone.and.arrow.right.outward")
                                    .foregroundStyle(WatchTheme.brandBlue)
                            }
                            VStack(alignment: .leading, spacing: 1) {
                                Text("从 iPhone 同步")
                                    .font(.system(size: 13, weight: .semibold))
                                Text("免手输地址与令牌")
                                    .font(.system(size: 10))
                                    .foregroundStyle(.secondary)
                            }
                        }
                    }

                    Button {
                        WatchHaptics.tap()
                        showAddHost = true
                    } label: {
                        Label("手动添加主机", systemImage: "plus.circle")
                            .font(.system(size: 13))
                    }
                }

                // 2. 已保存主机
                if !appState.hosts.isEmpty {
                    Section("已配对主机") {
                        ForEach(appState.hosts) { host in
                            let isSelected = host.id == appState.selectedHost?.id
                            Button {
                                appState.selectHost(host)
                                dismiss()
                            } label: {
                                HStack(spacing: 7) {
                                    WatchLiveStatusDot(
                                        color: isSelected ? WatchTheme.statusColor(for: appState.health) : .secondary,
                                        isPulsing: isSelected && appState.health == .connecting,
                                        size: 6.5
                                    )
                                    VStack(alignment: .leading, spacing: 1) {
                                        Text(host.name)
                                            .font(.system(size: 13, weight: isSelected ? .semibold : .regular))
                                            .lineLimit(1)
                                        Text(host.remoteURLString?.isEmpty == false ? "局域网 + 远程" : host.baseURLString)
                                            .font(.system(size: 10))
                                            .foregroundStyle(.secondary)
                                            .lineLimit(1)
                                    }
                                    Spacer()
                                    if isSelected {
                                        Image(systemName: "checkmark")
                                            .font(.system(size: 11, weight: .bold))
                                            .foregroundStyle(WatchTheme.brandBlue)
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. 局域网 Bonjour 扫描
                Section {
                    if appState.bonjourService.discoveredHosts.isEmpty {
                        Button {
                            WatchHaptics.tap()
                            appState.startTimedBonjourScan(durationSeconds: 8)
                        } label: {
                            HStack(spacing: 6) {
                                if appState.bonjourService.isScanning {
                                    ProgressView().controlSize(.mini)
                                    Text("正在扫描局域网…")
                                        .font(.system(size: 12))
                                } else {
                                    Image(systemName: "dot.radiowaves.left.and.right")
                                        .foregroundStyle(WatchTheme.brandCyan)
                                    Text("扫描局域网 Mac")
                                        .font(.system(size: 12.5))
                                }
                            }
                        }
                    } else {
                        ForEach(appState.bonjourService.discoveredHosts) { item in
                            Button {
                                WatchHaptics.tap()
                                discoveredToken = ""
                                pendingDiscovered = item
                            } label: {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(item.name)
                                        .font(.system(size: 12.5, weight: .semibold))
                                        .lineLimit(1)
                                    Text("\(item.host):\(item.port)")
                                        .font(.system(size: 10, design: .monospaced))
                                        .foregroundStyle(.secondary)
                                }
                            }
                        }
                    }
                } header: {
                    Text("局域网发现")
                }
            }
            .navigationTitle("主机连接")
            .onAppear {
                if appState.hosts.isEmpty {
                    appState.startTimedBonjourScan(durationSeconds: 8)
                }
            }
            .onDisappear {
                appState.stopBonjourScan()
            }
            .sheet(isPresented: $showAddHost) {
                WatchHostEditorView(existingHost: nil)
                    .environment(appState)
            }
            .sheet(item: $pendingDiscovered) { discovered in
                VStack(spacing: 8) {
                    Text("配对 \(discovered.name)")
                        .font(.system(size: 13, weight: .semibold))
                        .lineLimit(1)
                    TextField("访问令牌（可选）", text: $discoveredToken)
                        .font(.system(size: 12))
                    Button("保存并连接") {
                        appState.addDiscoveredHost(discovered, token: discoveredToken)
                        pendingDiscovered = nil
                        dismiss()
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(WatchTheme.brandBlue)
                }
                .padding(.horizontal, 8)
            }
        }
    }
}
