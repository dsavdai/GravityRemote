import SwiftUI
import WatchKit

/// 桌面同源但专为 Apple Watch 重构信息密度的对话消息气泡
struct WatchChatMessageRow: View {
    let message: ChatMessage
    let onRetryUserMessage: () -> Void
    let onOpenExecutionSteps: () -> Void
    let onOpenFile: (String, Int?, Int?) -> Void
    let onExpandCode: (String, String) -> Void
    let onOpenArtifact: (ArtifactItem) -> Void
    let onOpenTurnDiff: (TurnDiffSummary) -> Void
    let onSubmitApproval: (String, ApprovalDecision) -> Void

    var body: some View {
        switch message.role {
        case .user:
            WatchUserBubble(message: message, onRetry: onRetryUserMessage)
        case .system:
            WatchSystemBannerRow(message: message)
        case .assistant:
            WatchAssistantBubble(
                message: message,
                onOpenExecutionSteps: onOpenExecutionSteps,
                onOpenFile: onOpenFile,
                onExpandCode: onExpandCode,
                onOpenArtifact: onOpenArtifact,
                onOpenTurnDiff: onOpenTurnDiff,
                onSubmitApproval: onSubmitApproval
            )
        }
    }
}

// MARK: - 1. 用户消息气泡（紧凑高对比 + 长文折叠 + 服务端 320px 缩略图）

private struct WatchUserBubble: View {
    let message: ChatMessage
    let onRetry: () -> Void

    @Environment(WatchAppState.self) private var appState
    @State private var isExpanded = false

    private var shouldCollapse: Bool {
        message.content.count > 140
    }

    var body: some View {
        VStack(alignment: .trailing, spacing: 4) {
            // 媒体缩略图条（服务端 ?maxDim=320 省流下载）
            if !message.media.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 5) {
                        ForEach(message.media.prefix(3)) { item in
                            if item.isImage {
                                WatchThumbnailTile(uri: item.uri)
                                    .environment(appState)
                            } else {
                                let label = item.description ?? URL(string: item.uri)?.lastPathComponent ?? "附件"
                                Label(label, systemImage: "doc.fill")
                                    .font(.system(size: 10))
                                    .lineLimit(1)
                                    .padding(.horizontal, 7)
                                    .padding(.vertical, 4)
                                    .background(Color.white.opacity(0.10), in: Capsule())
                            }
                        }
                    }
                }
            }

            HStack(alignment: .bottom, spacing: 5) {
                Spacer(minLength: 10)

                deliveryIndicator

                VStack(alignment: .leading, spacing: 4) {
                    Text(shouldCollapse && !isExpanded ? String(message.content.prefix(135)) + "…" : message.content)
                        .font(.system(size: 13))
                        .foregroundStyle(.primary)
                        .lineSpacing(1.5)
                        .fixedSize(horizontal: false, vertical: true)

                    if shouldCollapse {
                        Button {
                            WatchHaptics.tap()
                            withAnimation(.snappy(duration: 0.2)) {
                                isExpanded.toggle()
                            }
                        } label: {
                            Text(isExpanded ? "收起" : "展开全文")
                                .font(.system(size: 10.5, weight: .semibold))
                                .foregroundStyle(WatchTheme.brandCyan)
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 8)
                .background(
                    RoundedRectangle(cornerRadius: 13, style: .continuous)
                        .fill(WatchTheme.userBubbleSurface)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 13, style: .continuous)
                        .strokeBorder(WatchTheme.brandBlue.opacity(0.32), lineWidth: 0.7)
                )
            }
        }
    }

    @ViewBuilder
    private var deliveryIndicator: some View {
        switch message.deliveryStatus ?? .sent {
        case .sending:
            ProgressView()
                .controlSize(.mini)
        case .queued:
            Text("排队")
                .font(.system(size: 9, weight: .bold))
                .foregroundStyle(WatchTheme.warningAmber)
                .padding(.horizontal, 5)
                .padding(.vertical, 2)
                .background(WatchTheme.warningAmber.opacity(0.18), in: Capsule())
        case .failed:
            Button(action: onRetry) {
                Image(systemName: "exclamationmark.circle.fill")
                    .font(.system(size: 15))
                    .foregroundStyle(WatchTheme.dangerRed)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("点击重试发送")
        case .sent:
            EmptyView()
        }
    }
}

private struct WatchThumbnailTile: View {
    let uri: String
    @Environment(WatchAppState.self) private var appState
    @State private var uiImage: UIImage?

    var body: some View {
        Group {
            if let uiImage {
                Image(uiImage: uiImage)
                    .resizable()
                    .scaledToFill()
            } else {
                ZStack {
                    Color.white.opacity(0.08)
                    ProgressView().controlSize(.mini)
                }
            }
        }
        .frame(width: 56, height: 56)
        .clipShape(RoundedRectangle(cornerRadius: 9, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 9, style: .continuous)
                .strokeBorder(Color.white.opacity(0.14), lineWidth: 0.6)
        )
        .task(id: uri) {
            if let data = await appState.loadThumbnailData(uri: uri),
               let img = UIImage(data: data) {
                uiImage = img
            }
        }
    }
}

// MARK: - 2. 系统压缩 / 事件分隔行

private struct WatchSystemBannerRow: View {
    let message: ChatMessage

    var body: some View {
        HStack(spacing: 5) {
            Image(systemName: message.systemKind == "compaction_running" ? "arrow.triangle.2.circlepath" : "sparkles")
                .font(.system(size: 10, weight: .semibold))
                .foregroundStyle(WatchTheme.brandCyan)
            Text(summaryText)
                .font(.system(size: 10.5, weight: .medium))
                .foregroundStyle(.secondary)
                .lineLimit(2)
        }
        .frame(maxWidth: .infinity)
        .padding(.horizontal, 8)
        .padding(.vertical, 5)
        .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 9, style: .continuous))
    }

    private var summaryText: String {
        if let before = message.compactionBeforeTokens, let after = message.compactionAfterTokens {
            return "上下文已压缩 \(TokenNumberFormatter.chinese(before)) → \(TokenNumberFormatter.chinese(after))"
        }
        return message.content.isEmpty ? "系统事件" : message.content
    }
}

// MARK: - 3. 助手消息流（完整保留桌面核心层级，但专为小屏折叠降噪）

private struct WatchAssistantBubble: View {
    let message: ChatMessage
    let onOpenExecutionSteps: () -> Void
    let onOpenFile: (String, Int?, Int?) -> Void
    let onExpandCode: (String, String) -> Void
    let onOpenArtifact: (ArtifactItem) -> Void
    let onOpenTurnDiff: (TurnDiffSummary) -> Void
    let onSubmitApproval: (String, ApprovalDecision) -> Void

    private var hasExecutionDetails: Bool {
        !message.thinking.isEmpty || !message.toolCalls.isEmpty || message.isThinkingActive
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            // A. 首包前活跃焦距态
            if message.isStreaming && message.content.isEmpty && !hasExecutionDetails && message.planSteps.isEmpty {
                HStack(spacing: 6) {
                    WatchLiveStatusDot(color: WatchTheme.brandBlue, isPulsing: true, size: 6.5)
                    Text(message.focusText ?? "Antigravity 正在处理…")
                        .font(.system(size: 12, weight: .medium))
                        .foregroundStyle(.secondary)
                        .lineLimit(2)
                }
                .watchCard(cornerRadius: 12, padding: 8)
            }

            // B. 独立外显的执行计划紧凑卡
            if !message.planSteps.isEmpty {
                WatchPlanCompactCard(steps: message.planSteps)
            }

            // C. 执行过程胶囊（思考 / 工具步数 / 耗时，点击进分层抽屉看细节）
            if hasExecutionDetails {
                WatchWorkedSummaryPill(
                    message: message,
                    onTap: onOpenExecutionSteps
                )
            }

            // D. 高优先级交互式审批卡（醒目大触控热区）
            ForEach(message.approvals) { approval in
                WatchApprovalCard(approval: approval) { decision in
                    onSubmitApproval(approval.id, decision)
                }
            }

            // E. 主回复 Markdown（轻量渲染）
            if !message.content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                WatchLiteMarkdownView(
                    text: message.content,
                    compact: false,
                    onOpenFile: onOpenFile,
                    onExpandCode: onExpandCode
                )
            }

            // F. 绝不折叠的产物卡
            ForEach(message.artifacts) { art in
                Button {
                    WatchHaptics.tap()
                    onOpenArtifact(art)
                } label: {
                    HStack(spacing: 7) {
                        Image(systemName: "doc.richtext.fill")
                            .font(.system(size: 13))
                            .foregroundStyle(WatchTheme.brandBlue)
                        VStack(alignment: .leading, spacing: 1) {
                            Text(art.title)
                                .font(.system(size: 12, weight: .semibold))
                                .foregroundStyle(.primary)
                                .lineLimit(1)
                            if art.requestFeedback == true {
                                Text("待审阅")
                                    .font(.system(size: 9.5, weight: .bold))
                                    .foregroundStyle(WatchTheme.warningAmber)
                            } else if let summary = art.summary, !summary.isEmpty {
                                Text(summary)
                                    .font(.system(size: 10))
                                    .foregroundStyle(.secondary)
                                    .lineLimit(1)
                            }
                        }
                        Spacer(minLength: 2)
                        Image(systemName: "chevron.right")
                            .font(.system(size: 9.5, weight: .semibold))
                            .foregroundStyle(.tertiary)
                    }
                    .watchCard(
                        cornerRadius: 12,
                        fill: WatchTheme.brandBlue.opacity(0.11),
                        border: WatchTheme.brandBlue.opacity(0.32),
                        padding: 8
                    )
                }
                .buttonStyle(.plain)
            }

            // G. 修改文件汇总卡（点击看文件变更清单）
            if let diff = message.turnDiff, !diff.files.isEmpty {
                Button {
                    WatchHaptics.tap()
                    onOpenTurnDiff(diff)
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "doc.badge.gearshape")
                            .font(.system(size: 11.5))
                            .foregroundStyle(WatchTheme.brandCyan)
                        Text("修改 \(diff.files.count) 个文件")
                            .font(.system(size: 11.5, weight: .semibold))
                            .foregroundStyle(.primary)
                        Spacer()
                        Text("+\(diff.totalAdditions)")
                            .font(.system(size: 10.5, weight: .bold, design: .monospaced))
                            .foregroundStyle(WatchTheme.diffAddGreen)
                        Text("-\(diff.totalDeletions)")
                            .font(.system(size: 10.5, weight: .bold, design: .monospaced))
                            .foregroundStyle(WatchTheme.diffDelRed)
                    }
                    .watchCard(cornerRadius: 11, padding: 8)
                }
                .buttonStyle(.plain)
            }

            // H. 错误提示
            if let err = message.errorMessage, !err.isEmpty {
                HStack(alignment: .top, spacing: 5) {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .font(.system(size: 11))
                        .foregroundStyle(WatchTheme.dangerRed)
                    Text(err)
                        .font(.system(size: 11))
                        .foregroundStyle(WatchTheme.dangerRed)
                }
                .watchCard(
                    cornerRadius: 10,
                    fill: WatchTheme.dangerRed.opacity(0.12),
                    border: WatchTheme.dangerRed.opacity(0.35),
                    padding: 7
                )
            }

            // I. 静默底部元信息（零定时器，极省电）
            if !message.isStreaming && (!message.content.isEmpty || !message.artifacts.isEmpty) {
                HStack(spacing: 5) {
                    if let label = message.modelLabel, !label.isEmpty {
                        Text(label)
                            .font(.system(size: 9.5, weight: .medium))
                            .foregroundStyle(.tertiary)
                            .lineLimit(1)
                    }
                    Spacer()
                    Text(message.createdAt.formatted(date: .omitted, time: .shortened))
                        .font(.system(size: 9.5, design: .rounded))
                        .monospacedDigit()
                        .foregroundStyle(.tertiary)
                }
                .padding(.horizontal, 2)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

// MARK: - 3B. 紧凑计划卡

private struct WatchPlanCompactCard: View {
    let steps: [PlanChecklistItem]
    @State private var expanded = false

    private var completedCount: Int {
        steps.filter { $0.status == "done" || $0.status == "completed" }.count
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            Button {
                WatchHaptics.tap()
                withAnimation(.snappy(duration: 0.2)) {
                    expanded.toggle()
                }
            } label: {
                HStack(spacing: 5) {
                    Image(systemName: "list.bullet.clipboard.fill")
                        .font(.system(size: 11))
                        .foregroundStyle(WatchTheme.brandBlue)
                    Text("执行计划 \(completedCount)/\(steps.count)")
                        .font(.system(size: 11.5, weight: .semibold))
                        .foregroundStyle(.primary)
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.system(size: 9.5, weight: .semibold))
                        .foregroundStyle(.tertiary)
                        .rotationEffect(.degrees(expanded ? 90 : 0))
                }
            }
            .buttonStyle(.plain)

            // 细进度条
            GeometryReader { geo in
                let pct = steps.isEmpty ? 0 : Double(completedCount) / Double(steps.count)
                ZStack(alignment: .leading) {
                    Capsule().fill(Color.white.opacity(0.10))
                    Capsule().fill(WatchTheme.onlineGreen).frame(width: max(4, geo.size.width * pct))
                }
            }
            .frame(height: 3.5)

            if expanded {
                VStack(alignment: .leading, spacing: 4) {
                    ForEach(Array(steps.enumerated()), id: \.offset) { _, step in
                        HStack(alignment: .top, spacing: 5) {
                            Image(systemName: icon(for: step.status))
                                .font(.system(size: 10))
                                .foregroundStyle(color(for: step.status))
                                .padding(.top, 1)
                            Text(step.title)
                                .font(.system(size: 11))
                                .foregroundStyle(step.status == "done" ? .secondary : .primary)
                                .strikethrough(step.status == "done")
                        }
                    }
                }
                .padding(.top, 2)
            }
        }
        .watchCard(cornerRadius: 12, padding: 8)
    }

    private func icon(for status: String) -> String {
        switch status {
        case "done", "completed": return "checkmark.circle.fill"
        case "in_progress": return "smallcircle.filled.circle"
        case "failed": return "xmark.circle.fill"
        default: return "circle"
        }
    }

    private func color(for status: String) -> Color {
        switch status {
        case "done", "completed": return WatchTheme.onlineGreen
        case "in_progress": return WatchTheme.brandBlue
        case "failed": return WatchTheme.dangerRed
        default: return .secondary
        }
    }
}

// MARK: - 3C. 执行过程折叠胶囊（替代小屏满屏刷工具日志）

private struct WatchWorkedSummaryPill: View {
    let message: ChatMessage
    let onTap: () -> Void

    private var runningTool: ToolCallItem? {
        message.toolCalls.last(where: { $0.status == .running || $0.status == .awaitingApproval })
    }

    private var summaryTitle: String {
        if let active = runningTool {
            return active.summary.isEmpty ? active.name : active.summary
        }
        if message.isThinkingActive {
            return "正在深度思考…"
        }
        var parts: [String] = []
        if let ms = message.workedDurationMs, ms >= 1000 {
            let secs = ms / 1000
            parts.append(secs >= 60 ? "运行 \(secs / 60)分\(secs % 60)秒" : "运行 \(secs)秒")
        } else if let dur = message.thinkingDurationSeconds, dur >= 1 {
            parts.append("思考 \(Int(dur.rounded()))秒")
        }
        if !message.toolCalls.isEmpty {
            parts.append("\(message.toolCalls.count) 步工具")
        }
        return parts.isEmpty ? "查看执行过程" : parts.joined(separator: " · ")
    }

    var body: some View {
        Button {
            WatchHaptics.tap()
            onTap()
        } label: {
            HStack(spacing: 6) {
                if message.isStreaming && (message.isThinkingActive || runningTool != nil) {
                    ProgressView().controlSize(.mini)
                } else {
                    Image(systemName: "sparkle")
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundStyle(WatchTheme.brandBlue)
                }

                Text(summaryTitle)
                    .font(.system(size: 11.5, weight: .medium))
                    .foregroundStyle(message.isStreaming ? .primary : .secondary)
                    .lineLimit(1)

                Spacer(minLength: 2)

                Image(systemName: "chevron.right")
                    .font(.system(size: 9.5, weight: .semibold))
                    .foregroundStyle(.tertiary)
            }
            .padding(.horizontal, 9)
            .padding(.vertical, 7)
            .background(
                RoundedRectangle(cornerRadius: 11, style: .continuous)
                    .fill(message.isStreaming ? WatchTheme.brandBlue.opacity(0.12) : Color.white.opacity(0.06))
            )
            .overlay(
                RoundedRectangle(cornerRadius: 11, style: .continuous)
                    .strokeBorder(message.isStreaming ? WatchTheme.brandBlue.opacity(0.32) : Color.white.opacity(0.09), lineWidth: 0.6)
            )
        }
        .buttonStyle(.plain)
    }
}

// MARK: - 3D. 高对比醒目权限审批卡

private struct WatchApprovalCard: View {
    let approval: ApprovalRequestItem
    let onDecide: (ApprovalDecision) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 7) {
            HStack(spacing: 5) {
                Image(systemName: "shield.lefthalf.filled")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(WatchTheme.warningAmber)
                Text(approval.title)
                    .font(.system(size: 12, weight: .bold))
                    .lineLimit(1)
            }

            Text(approval.commandOrPath ?? approval.detail)
                .font(.system(size: 10.5, design: .monospaced))
                .foregroundStyle(.secondary)
                .lineLimit(3)

            if let decision = approval.decision {
                Label(
                    decision == .deny ? "已拒绝" : (decision == .allowAlways ? "已始终允许" : "已允许本次"),
                    systemImage: decision == .deny ? "xmark.circle.fill" : "checkmark.circle.fill"
                )
                .font(.system(size: 11, weight: .semibold))
                .foregroundStyle(decision == .deny ? WatchTheme.dangerRed : WatchTheme.onlineGreen)
            } else {
                HStack(spacing: 5) {
                    Button {
                        onDecide(.deny)
                    } label: {
                        Text("拒绝")
                            .font(.system(size: 11.5, weight: .bold))
                            .foregroundStyle(.white)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 7)
                            .background(WatchTheme.dangerRed, in: Capsule())
                    }
                    .buttonStyle(.plain)

                    Button {
                        onDecide(.allowOnce)
                    } label: {
                        Text("允许")
                            .font(.system(size: 11.5, weight: .bold))
                            .foregroundStyle(.white)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 7)
                            .background(WatchTheme.onlineGreen, in: Capsule())
                    }
                    .buttonStyle(.plain)
                }

                Button {
                    onDecide(.allowAlways)
                } label: {
                    Text("始终允许")
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundStyle(WatchTheme.brandCyan)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 5)
                        .background(WatchTheme.brandCyan.opacity(0.14), in: Capsule())
                }
                .buttonStyle(.plain)
            }
        }
        .watchCard(
            cornerRadius: 13,
            fill: WatchTheme.warningAmber.opacity(0.11),
            border: WatchTheme.warningAmber.opacity(0.40),
            padding: 9
        )
    }
}
