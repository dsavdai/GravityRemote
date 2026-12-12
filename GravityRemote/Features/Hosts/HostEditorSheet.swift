import SwiftUI
import UIKit

struct HostEditorSheet: View {
    @Environment(AppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    let existingHost: HostProfile?

    private struct EndpointProbeResult: Identifiable, Equatable {
        let id: String
        let label: String
        let ok: Bool
        let message: String
    }

    @State private var name = ""
    @State private var baseURLString = ""
    @State private var remoteURLString = ""
    @State private var token = ""
    @State private var useTLS = false
    @State private var isTesting = false
    @State private var testResults: [EndpointProbeResult] = []

    private var canTestOrSave: Bool {
        !baseURLString.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            || !remoteURLString.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("设备名称（例如 我的工作站）", text: $name)

                    TextField("局域网地址（例如 192.168.1.100:8765）", text: $baseURLString)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)

                    TextField("外网访问地址（例如 Tailscale Funnel 域名）", text: $remoteURLString)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)

                    Toggle("局域网启用 HTTPS 加密", isOn: $useTLS)
                } header: {
                    Text("主机信息")
                } footer: {
                    Text("在家连上局域网后，App 会自动同步电脑的外网地址；出门切换移动网络时自动无感切换。")
                }

                Section("鉴权凭证") {
                    SecureField("访问令牌（加密存入系统钥匙串）", text: $token)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                }

                Section {
                    Button {
                        Task { await runProbe() }
                    } label: {
                        HStack {
                            if isTesting {
                                ProgressView().controlSize(.small)
                            } else {
                                Image(systemName: "waveform.path.ecg")
                            }
                            Text(isTesting ? "正在并发测试双通道…" : "测试局域网与外网连接")
                        }
                    }
                    .disabled(!canTestOrSave || isTesting)

                    ForEach(testResults) { item in
                        Label(
                            "\(item.label)：\(item.message)",
                            systemImage: item.ok ? "checkmark.circle.fill" : "exclamationmark.triangle.fill"
                        )
                        .font(.footnote)
                        .foregroundStyle(item.ok ? LiquidGlassTheme.onlineGreen : LiquidGlassTheme.dangerRed)
                    }
                }
            }
            .navigationTitle(existingHost == nil ? "添加主机" : "编辑主机")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button("保存") {
                        let cleanName = name.trimmingCharacters(in: .whitespacesAndNewlines)
                        let cleanURL = baseURLString.trimmingCharacters(in: .whitespacesAndNewlines)
                        let cleanRemote = remoteURLString.trimmingCharacters(in: .whitespacesAndNewlines)

                        var profile = existingHost ?? HostProfile(
                            name: cleanName.isEmpty ? "我的电脑" : cleanName,
                            baseURLString: cleanURL,
                            remoteURLString: cleanRemote.isEmpty ? nil : cleanRemote,
                            useTLS: useTLS
                        )
                        profile.name = cleanName.isEmpty ? "我的电脑" : cleanName
                        profile.baseURLString = cleanURL
                        profile.remoteURLString = cleanRemote.isEmpty ? nil : cleanRemote
                        profile.useTLS = useTLS

                        appState.saveHost(profile, token: token)
                        dismiss()
                    }
                    .fontWeight(.semibold)
                    .disabled(!canTestOrSave)
                }
            }
            .onAppear {
                if let host = existingHost {
                    name = host.name
                    baseURLString = host.baseURLString
                    remoteURLString = host.remoteURLString ?? ""
                    useTLS = host.useTLS
                    token = appState.token(for: host)
                }
            }
        }
    }

    private func runProbe() async {
        isTesting = true
        testResults = []
        let profile = HostProfile(
            name: "probe",
            baseURLString: baseURLString,
            remoteURLString: remoteURLString.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : remoteURLString,
            useTLS: useTLS
        )
        let endpoints = profile.probeEndpoints
        var results: [EndpointProbeResult] = []
        var seenKeys: Set<String> = []

        for ep in endpoints {
            let key = ep.url.absoluteString.lowercased()
            guard seenKeys.insert(key).inserted else { continue }
            let schemeText = (ep.url.scheme ?? "http").uppercased()
            let hostText = ep.url.host ?? (ep.isRemote ? "remote" : "lan")
            let portSuffix = ep.url.port.map { ":\($0)" } ?? ""
            let label = ep.isRemote
                ? "外网 \(schemeText) (\(hostText)\(portSuffix))"
                : "局域网 \(schemeText) (\(hostText)\(portSuffix))"
            let res = await appState.testSingleEndpoint(url: ep.url, token: token, timeout: ep.isRemote ? 5.0 : 2.5)
            switch res {
            case .success(let (health, ms)):
                let agTip = (health.antigravityOnline ?? false) ? "桌面端在线" : "桌面端未运行"
                results.append(EndpointProbeResult(id: key, label: label, ok: true, message: "已连通，延迟 \(ms) 毫秒（\(agTip)）"))
            case .failure(let err):
                results.append(EndpointProbeResult(id: key, label: label, ok: false, message: err.localizedDescription))
            }
        }

        if results.isEmpty {
            results.append(EndpointProbeResult(id: "invalid", label: "地址校验", ok: false, message: "请输入有效的局域网或外网地址"))
        }
        testResults = results
        isTesting = false
    }
}

/// 统一新建设备配对向导（仅在点击「新建设备」时弹出：自动开启局域网扫描 + 可切换手动填写，平时在设置中完全收起）
struct AddHostPairingSheet: View {
    private enum PairingTab: String, CaseIterable, Identifiable {
        case discover = "自动发现"
        case manual = "手动配置"

        var id: String { rawValue }
    }

    @Environment(AppState.self) private var appState
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss

    @State private var mode: PairingTab = .discover
    @State private var selectedDiscoveredId: String?
    @State private var adoptToken = ""

    // 手动配置表单状态
    @State private var name = ""
    @State private var baseURLString = ""
    @State private var remoteURLString = ""
    @State private var token = ""
    @State private var useTLS = false
    @State private var isTesting = false
    @State private var testStatusMessage: String?
    @State private var testStatusOk = false
    @State private var pasteFeedback: String?
    @State private var pasteFeedbackOk = false

    private var canSaveManual: Bool {
        !baseURLString.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            || !remoteURLString.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    var body: some View {
        let accent = LiquidGlassTheme.adaptiveAccent(for: colorScheme)
        let isDark = colorScheme == .dark

        NavigationStack {
            ZStack {
                AmbientCanvasBackground()

                List {
                    Section {
                        Picker("配对方式", selection: $mode) {
                            ForEach(PairingTab.allCases) { tab in
                                Text(tab.rawValue).tag(tab)
                            }
                        }
                        .pickerStyle(.segmented)
                        .listRowInsets(EdgeInsets(top: 6, leading: 0, bottom: 6, trailing: 0))
                        .listRowBackground(Color.clear)
                    }

                    if mode == .discover {
                        Section {
                            HStack(spacing: 10) {
                                Image(systemName: "dot.radiowaves.left.and.right")
                                    .foregroundStyle(accent)
                                Text(appState.bonjourDiscovery.isScanning ? "正在扫描局域网中的电脑…" : "局域网自动发现已暂停")
                                    .font(.subheadline)
                                    .foregroundStyle(.primary)
                                Spacer()
                                if appState.bonjourDiscovery.isScanning {
                                    ProgressView().controlSize(.small)
                                } else {
                                    Button("重新扫描") {
                                        appState.bonjourDiscovery.startScanning()
                                    }
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(accent)
                                }
                            }

                            if let err = appState.bonjourDiscovery.lastError, !err.isEmpty {
                                Label(err, systemImage: "exclamationmark.triangle")
                                    .font(.caption)
                                    .foregroundStyle(LiquidGlassTheme.warningText(for: colorScheme))
                            }

                            if appState.bonjourDiscovery.discoveredHosts.isEmpty {
                                Text("未发现附近电脑时，请确认电脑已打开 GravityRemote 控制台，或切换到上方「手动配置」。")
                                    .font(.footnote)
                                    .foregroundStyle(.secondary)
                            } else {
                                ForEach(appState.bonjourDiscovery.discoveredHosts) { found in
                                    let isExpanded = selectedDiscoveredId == found.id
                                    VStack(alignment: .leading, spacing: 10) {
                                        Button {
                                            withAnimation(.snappy(duration: 0.2)) {
                                                if isExpanded {
                                                    selectedDiscoveredId = nil
                                                } else {
                                                    selectedDiscoveredId = found.id
                                                    adoptToken = ""
                                                }
                                            }
                                        } label: {
                                            HStack(spacing: 10) {
                                                Image(systemName: "desktopcomputer")
                                                    .foregroundStyle(LiquidGlassTheme.successText(for: colorScheme))
                                                VStack(alignment: .leading, spacing: 2) {
                                                    Text(found.name)
                                                        .font(.subheadline.weight(.semibold))
                                                        .foregroundStyle(.primary)
                                                    Text(found.addressString + (found.tailscaleAddress != nil ? " · 含远程通道" : ""))
                                                        .font(.caption)
                                                        .foregroundStyle(.secondary)
                                                        .lineLimit(1)
                                                }
                                                Spacer()
                                                Text(isExpanded ? "收起" : "配对")
                                                    .font(.caption.weight(.semibold))
                                                    .foregroundStyle(isDark ? Color(white: 0.08) : .white)
                                                    .padding(.horizontal, 11)
                                                    .padding(.vertical, 5)
                                                    .background(isDark ? Color(white: 0.88) : LiquidGlassTheme.brandBlue, in: Capsule())
                                            }
                                            .contentShape(Rectangle())
                                        }
                                        .buttonStyle(.plain)

                                        if isExpanded {
                                            VStack(alignment: .leading, spacing: 8) {
                                                SecureField("输入电脑访问令牌（若开启鉴权）", text: $adoptToken)
                                                    .textInputAutocapitalization(.never)
                                                    .autocorrectionDisabled()
                                                    .font(.subheadline)
                                                    .padding(.horizontal, 10)
                                                    .padding(.vertical, 8)
                                                    .background(LiquidGlassTheme.cardSurfaceNested(for: colorScheme), in: RoundedRectangle(cornerRadius: 9, style: .continuous))

                                                Button {
                                                    appState.adoptDiscoveredHost(found, token: adoptToken)
                                                    dismiss()
                                                } label: {
                                                    Text("保存并立即连接")
                                                        .font(.subheadline.weight(.semibold))
                                                        .frame(maxWidth: .infinity)
                                                        .padding(.vertical, 9)
                                                }
                                                .buttonStyle(.borderedProminent)
                                                .tint(LiquidGlassTheme.adaptiveAccentFill(for: colorScheme))
                                            }
                                        }
                                    }
                                    .padding(.vertical, 2)
                                }
                            }
                        } header: {
                            Text("附近可配对的电脑")
                        }
                        .listRowBackground(LiquidGlassTheme.cardSurface(for: colorScheme))
                    } else {
                        Section {
                            Button {
                                applyClipboardPairingCode()
                            } label: {
                                Label("粘贴电脑端一键配对码", systemImage: "doc.on.clipboard")
                                    .font(.subheadline.weight(.medium))
                                    .foregroundStyle(accent)
                            }
                            if let msg = pasteFeedback {
                                Text(msg)
                                    .font(.caption)
                                    .foregroundStyle(pasteFeedbackOk ? LiquidGlassTheme.onlineGreen : LiquidGlassTheme.dangerRed)
                            }
                        } footer: {
                            Text("在电脑端控制台点击「复制配对码」，回到这里轻点即可自动填完所有信息。")
                        }
                        .listRowBackground(LiquidGlassTheme.cardSurface(for: colorScheme))

                        Section {
                            TextField("设备名称（例如 我的 Mac）", text: $name)
                            TextField("局域网地址（例如 192.168.1.100:8765）", text: $baseURLString)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .keyboardType(.URL)
                            TextField("外网访问地址（例如 Tailscale Funnel 域名）", text: $remoteURLString)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .keyboardType(.URL)
                            Toggle("局域网启用 HTTPS 加密", isOn: $useTLS)
                        } header: {
                            Text("主机信息")
                        }
                        .listRowBackground(LiquidGlassTheme.cardSurface(for: colorScheme))

                        Section("鉴权凭证") {
                            SecureField("访问令牌（加密存入系统钥匙串）", text: $token)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                        }
                        .listRowBackground(LiquidGlassTheme.cardSurface(for: colorScheme))

                        Section {
                            Button {
                                Task { await runQuickProbe() }
                            } label: {
                                HStack {
                                    if isTesting {
                                        ProgressView().controlSize(.small)
                                    } else {
                                        Image(systemName: "waveform.path.ecg")
                                    }
                                    Text(isTesting ? "正在测试连接…" : "测试连接")
                                }
                            }
                            .disabled(!canSaveManual || isTesting)

                            if let msg = testStatusMessage {
                                Label(msg, systemImage: testStatusOk ? "checkmark.circle.fill" : "exclamationmark.triangle.fill")
                                    .font(.footnote)
                                    .foregroundStyle(testStatusOk ? LiquidGlassTheme.onlineGreen : LiquidGlassTheme.dangerRed)
                            }
                        }
                        .listRowBackground(LiquidGlassTheme.cardSurface(for: colorScheme))
                    }
                }
                .scrollContentBackground(.hidden)
            }
            .navigationTitle("新建设备")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("取消") { dismiss() }
                }
                if mode == .manual {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("保存") {
                            let cleanName = name.trimmingCharacters(in: .whitespacesAndNewlines)
                            let cleanURL = baseURLString.trimmingCharacters(in: .whitespacesAndNewlines)
                            let cleanRemote = remoteURLString.trimmingCharacters(in: .whitespacesAndNewlines)
                            let profile = HostProfile(
                                name: cleanName.isEmpty ? "我的电脑" : cleanName,
                                baseURLString: cleanURL,
                                remoteURLString: cleanRemote.isEmpty ? nil : cleanRemote,
                                useTLS: useTLS
                            )
                            appState.saveHost(profile, token: token)
                            dismiss()
                        }
                        .fontWeight(.semibold)
                        .disabled(!canSaveManual)
                    }
                }
            }
            .onAppear {
                if mode == .discover {
                    appState.bonjourDiscovery.startScanning()
                }
            }
            .onChange(of: mode) { _, next in
                if next == .discover {
                    appState.bonjourDiscovery.startScanning()
                } else {
                    appState.bonjourDiscovery.stopScanning()
                }
            }
            .onDisappear {
                appState.bonjourDiscovery.stopScanning()
            }
        }
    }

    private func applyClipboardPairingCode() {
        guard let raw = UIPasteboard.general.string?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            pasteFeedbackOk = false
            pasteFeedback = "剪贴板为空，请先在电脑端控制台复制配对码。"
            return
        }
        // 支持 gravityremote://pair?name=...&lan=...&remote=...&token=... 与 JSON 两种格式
        if raw.lowercased().hasPrefix("gravityremote://"),
           let comps = URLComponents(string: raw),
           let items = comps.queryItems {
            var map: [String: String] = [:]
            for it in items {
                if let v = it.value, !v.isEmpty { map[it.name.lowercased()] = v }
            }
            if let v = map["name"] { name = v }
            if let v = map["lan"] { baseURLString = v }
            if let v = map["remote"] { remoteURLString = v }
            if let v = map["token"] { token = v }
            if !baseURLString.isEmpty || !remoteURLString.isEmpty {
                pasteFeedbackOk = true
                pasteFeedback = "已自动填入电脑地址与访问令牌，可直接保存连接。"
                return
            }
        }
        if let data = raw.data(using: .utf8),
           let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] {
            if let v = obj["name"] as? String, !v.isEmpty { name = v }
            if let v = (obj["lan"] ?? obj["lanURL"]) as? String, !v.isEmpty { baseURLString = v }
            if let v = (obj["remote"] ?? obj["remoteURL"]) as? String, !v.isEmpty { remoteURLString = v }
            if let v = obj["token"] as? String, !v.isEmpty { token = v }
            if !baseURLString.isEmpty || !remoteURLString.isEmpty {
                pasteFeedbackOk = true
                pasteFeedback = "已自动填入电脑地址与访问令牌，可直接保存连接。"
                return
            }
        }
        pasteFeedbackOk = false
        pasteFeedback = "未识别到有效的 GravityRemote 配对码。"
    }

    private func runQuickProbe() async {
        isTesting = true
        testStatusMessage = nil
        let profile = HostProfile(
            name: "probe",
            baseURLString: baseURLString,
            remoteURLString: remoteURLString.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : remoteURLString,
            useTLS: useTLS
        )
        for ep in profile.probeEndpoints {
            let res = await appState.testSingleEndpoint(url: ep.url, token: token, timeout: ep.isRemote ? 5.0 : 2.5)
            switch res {
            case .success(let (health, ms)):
                let tip = (health.antigravityOnline ?? false) ? "桌面端在线" : "桌面端未运行"
                testStatusOk = true
                testStatusMessage = "已连通（\(ms)ms · \(tip)）"
                isTesting = false
                return
            case .failure(let err):
                testStatusOk = false
                testStatusMessage = err.localizedDescription
            }
        }
        if testStatusMessage == nil {
            testStatusOk = false
            testStatusMessage = "请输入有效的局域网或外网地址"
        }
        isTesting = false
    }
}
