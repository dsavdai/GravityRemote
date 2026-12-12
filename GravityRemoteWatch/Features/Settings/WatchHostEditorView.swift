import SwiftUI

/// 手表端手动添加 / 编辑 / 删除主机配置
struct WatchHostEditorView: View {
    let existingHost: HostProfile?

    @Environment(WatchAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    @State private var name: String = ""
    @State private var lanURL: String = ""
    @State private var remoteURL: String = ""
    @State private var token: String = ""

    var body: some View {
        NavigationStack {
            Form {
                Section("主机名称") {
                    TextField("例如：MacBook", text: $name)
                        .font(.system(size: 12.5))
                }

                Section("连接地址") {
                    TextField("局域网 IP:8765", text: $lanURL)
                        .font(.system(size: 12, design: .monospaced))
                    TextField("远程地址 (可选)", text: $remoteURL)
                        .font(.system(size: 12, design: .monospaced))
                }

                Section("访问令牌") {
                    SecureField("Bridge Token", text: $token)
                        .font(.system(size: 12, design: .monospaced))
                }

                Section {
                    Button {
                        save()
                    } label: {
                        Text("保存并连接")
                            .font(.system(size: 13, weight: .semibold))
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(WatchTheme.brandBlue)
                    .disabled(lanURL.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && remoteURL.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)

                    if let existingHost {
                        Button(role: .destructive) {
                            appState.deleteHost(existingHost)
                            dismiss()
                        } label: {
                            Text("删除此主机")
                                .font(.system(size: 12.5))
                                .frame(maxWidth: .infinity)
                        }
                    }
                }
            }
            .navigationTitle(existingHost == nil ? "添加主机" : "编辑主机")
            .onAppear {
                if let host = existingHost {
                    name = host.name
                    lanURL = host.baseURLString
                    remoteURL = host.remoteURLString ?? ""
                    token = KeychainStore.load(for: host.tokenKeychainAccount) ?? ""
                }
            }
        }
    }

    private func save() {
        let cleanLAN = lanURL.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanRemote = remoteURL.trimmingCharacters(in: .whitespacesAndNewlines)
        let displayName = name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? (cleanLAN.isEmpty ? "远程主机" : cleanLAN)
            : name.trimmingCharacters(in: .whitespacesAndNewlines)

        let profile = HostProfile(
            id: existingHost?.id ?? UUID(),
            name: displayName,
            baseURLString: cleanLAN,
            remoteURLString: cleanRemote.isEmpty ? nil : cleanRemote,
            useTLS: cleanLAN.lowercased().hasPrefix("https://"),
            lastConnectedAt: existingHost?.lastConnectedAt,
            isBonjourDiscovered: existingHost?.isBonjourDiscovered ?? false,
            deviceSubtitle: "手动配置"
        )
        appState.saveHost(profile, token: token)
        WatchHaptics.success()
        dismiss()
    }
}
