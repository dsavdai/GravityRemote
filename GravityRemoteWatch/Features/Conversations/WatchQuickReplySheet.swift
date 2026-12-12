import SwiftUI

/// 手表端快捷指令与一键短语面板（解决手表打字痛点的核心利器）
/// 1. 顶部原生语音听写/自定义输入框（支持顺手保存为新常用短语）
/// 2. 开发者高频一键短语（继续推进 / 确认执行 / 汇报现状 / 总结改动 / 跑测试 / 排查隐患）
/// 3. 完整 8 大内置 Slash 指令（/plan, /goal, /boost, /grill-me, /compact, /learn, /schedule, /teamwork）
struct WatchQuickReplySheet: View {
    let isQueueing: Bool
    let onSend: (String) -> Void

    @Environment(WatchAppState.self) private var appState
    @State private var customText: String = ""
    @State private var pendingSlashCommand: SlashCommandDefinition?
    @State private var slashExtraText: String = ""

    var body: some View {
        NavigationStack {
            List {
                Section(isQueueing ? "语音插队输入" : "语音 / 自定义输入") {
                    TextField("开口听写或输入…", text: $customText)
                        .font(.system(size: 13))
                        .onSubmit {
                            submitCustom()
                        }

                    if !customText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        Button {
                            submitCustom()
                        } label: {
                            Label(isQueueing ? "立即插队发送" : "立即发送", systemImage: "paperplane.fill")
                                .font(.system(size: 12.5, weight: .semibold))
                                .foregroundStyle(WatchTheme.brandBlue)
                        }

                        Button {
                            appState.addQuickPhrase(label: "", prompt: customText)
                            submitCustom()
                        } label: {
                            Label("发送并存为常用短语", systemImage: "bookmark.fill")
                                .font(.system(size: 11.5))
                                .foregroundStyle(WatchTheme.brandCyan)
                        }
                    }
                }

                Section("一键常用短语") {
                    ForEach(appState.quickPhrases) { phrase in
                        Button {
                            WatchHaptics.tap()
                            onSend(phrase.prompt)
                        } label: {
                            HStack(spacing: 7) {
                                Image(systemName: phrase.symbol)
                                    .font(.system(size: 11.5, weight: .semibold))
                                    .foregroundStyle(WatchTheme.brandBlue)
                                    .frame(width: 18)
                                VStack(alignment: .leading, spacing: 1) {
                                    Text(phrase.label)
                                        .font(.system(size: 12.5, weight: .semibold))
                                    Text(phrase.prompt)
                                        .font(.system(size: 10))
                                        .foregroundStyle(.secondary)
                                        .lineLimit(1)
                                }
                            }
                        }
                        .swipeActions(edge: .trailing) {
                            Button(role: .destructive) {
                                appState.removeQuickPhrase(id: phrase.id)
                            } label: {
                                Label("删除", systemImage: "trash")
                            }
                        }
                    }
                }

                Section("Slash 快捷指令") {
                    ForEach(SlashCommandDefinition.builtIn) { cmd in
                        Button {
                            WatchHaptics.tap()
                            if cmd.command == "/compact" {
                                onSend("/compact")
                            } else {
                                slashExtraText = ""
                                pendingSlashCommand = cmd
                            }
                        } label: {
                            HStack(spacing: 7) {
                                Image(systemName: cmd.symbolName)
                                    .font(.system(size: 11.5, weight: .semibold))
                                    .foregroundStyle(WatchTheme.brandCyan)
                                    .frame(width: 18)
                                VStack(alignment: .leading, spacing: 1) {
                                    Text(cmd.command)
                                        .font(.system(size: 12.5, weight: .bold, design: .monospaced))
                                    Text(cmd.detail)
                                        .font(.system(size: 10))
                                        .foregroundStyle(.secondary)
                                        .lineLimit(1)
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle(isQueueing ? "插队指令" : "快捷发送")
            .sheet(item: $pendingSlashCommand) { cmd in
                VStack(alignment: .leading, spacing: 8) {
                    Label(cmd.command, systemImage: cmd.symbolName)
                        .font(.system(size: 13.5, weight: .bold, design: .monospaced))
                        .foregroundStyle(WatchTheme.brandCyan)
                    Text(cmd.detail)
                        .font(.system(size: 11))
                        .foregroundStyle(.secondary)
                    TextField("补充说明（可留空直发）", text: $slashExtraText)
                        .font(.system(size: 12.5))
                        .onSubmit {
                            sendSlash(cmd)
                        }
                    Button {
                        sendSlash(cmd)
                    } label: {
                        Text("发送 \(cmd.command)")
                            .font(.system(size: 12.5, weight: .semibold))
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(WatchTheme.brandBlue)
                }
                .padding(.horizontal, 8)
            }
        }
    }

    private func submitCustom() {
        let trimmed = customText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        customText = ""
        onSend(trimmed)
    }

    private func sendSlash(_ cmd: SlashCommandDefinition) {
        let extra = slashExtraText.trimmingCharacters(in: .whitespacesAndNewlines)
        let full = extra.isEmpty ? cmd.command : "\(cmd.command) \(extra)"
        pendingSlashCommand = nil
        onSend(full)
    }
}
