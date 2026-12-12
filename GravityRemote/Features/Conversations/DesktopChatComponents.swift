import SwiftUI
import UIKit

// MARK: - Shared Subtle Live Pulse Indicator (Replaces Stacked System Spinners)

struct LivePulseDot: View {
    var color: Color = LiquidGlassTheme.brandBlue
    var size: CGFloat = 7

    @State private var pulsing = false

    var body: some View {
        ZStack {
            Circle()
                .fill(color.opacity(0.28))
                .frame(width: size * 2.0, height: size * 2.0)
                .scaleEffect(pulsing ? 1.15 : 0.72)
                .opacity(pulsing ? 0.35 : 0.85)
            Circle()
                .fill(color)
                .frame(width: size, height: size)
        }
        .frame(width: size * 2.0, height: size * 2.0)
        .onAppear {
            withAnimation(.easeInOut(duration: 1.15).repeatForever(autoreverses: true)) {
                pulsing = true
            }
        }
    }
}

// MARK: - Message Time Separator

struct DesktopTimeSeparatorRow: View {
    let date: Date

    var body: some View {
        Text(Self.format(date))
            .font(.system(size: 11.5, weight: .medium).monospacedDigit())
            .foregroundStyle(.tertiary)
            .frame(maxWidth: .infinity, alignment: .center)
            .padding(.top, 8)
            .padding(.bottom, 2)
    }

    static func format(_ date: Date) -> String {
        let cal = Calendar.current
        let timeStr = date.formatted(date: .omitted, time: .shortened)
        if cal.isDateInToday(date) {
            return timeStr
        } else if cal.isDateInYesterday(date) {
            return "昨天 \(timeStr)"
        } else {
            return "\(date.formatted(.dateTime.month(.defaultDigits).day(.defaultDigits))) \(timeStr)"
        }
    }

    static func formatShortClock(_ date: Date) -> String {
        date.formatted(date: .omitted, time: .shortened)
    }
}

// MARK: - 1:1 Desktop Antigravity Turn Renderer

struct DesktopTurnView: View {
    let message: ChatMessage
    let conversationId: String
    let glassStyle: GlassMaterialPreference
    let showLineNumbers: Bool
    let isActiveStreamingTurn: Bool
    let onSelectArtifact: (ArtifactItem) -> Void
    let onOpenFile: (FilePreviewTarget) -> Void
    let onOpenDiff: (DiffReviewRequest) -> Void
    let onOpenMedia: (MediaLightboxTarget) -> Void
    let onOpenSubagent: (SubagentPreviewTarget) -> Void
    let onDecideApproval: (String, ApprovalDecision) -> Void
    let onRetrySend: (ChatMessage) -> Void

    var body: some View {
        switch message.role {
        case .system:
            SystemCompactionRow(message: message, allowPulse: isActiveStreamingTurn)
        case .user:
            DesktopUserMessageRow(
                message: message,
                onOpenFile: onOpenFile,
                onOpenMedia: onOpenMedia,
                onRetrySend: onRetrySend
            )
        case .assistant:
            DesktopAssistantTurnView(
                message: message,
                conversationId: conversationId,
                glassStyle: glassStyle,
                showLineNumbers: showLineNumbers,
                isActiveStreamingTurn: isActiveStreamingTurn,
                onSelectArtifact: onSelectArtifact,
                onOpenFile: onOpenFile,
                onOpenDiff: onOpenDiff,
                onOpenMedia: onOpenMedia,
                onOpenSubagent: onOpenSubagent,
                onDecideApproval: onDecideApproval
            )
        }
    }
}

// MARK: - System Compaction Divider

private struct SystemCompactionRow: View {
    let message: ChatMessage
    let allowPulse: Bool

    private var summaryText: String {
        if message.isStreaming {
            return "正在压缩上下文…"
        }
        if let before = message.compactionBeforeTokens, let after = message.compactionAfterTokens, before > 0, after > 0 {
            return "上下文已压缩 · \(formatTokens(before)) → \(formatTokens(after))"
        }
        return message.content.isEmpty ? "上下文已压缩" : message.content
    }

    var body: some View {
        HStack(spacing: 10) {
            Rectangle()
                .fill(Color.primary.opacity(0.08))
                .frame(height: 0.7)

            HStack(spacing: 5) {
                if message.isStreaming && allowPulse {
                    LivePulseDot(size: 5.5)
                } else {
                    Image(systemName: "arrow.down.right.and.arrow.up.left")
                        .font(.system(size: 10.5, weight: .semibold))
                        .foregroundStyle(message.isStreaming ? LiquidGlassTheme.brandBlue : .secondary)
                }
                Text(summaryText)
                    .font(.system(size: 11.5, weight: .medium).monospacedDigit())
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 4)
            .background(Color.primary.opacity(0.045), in: Capsule())

            Rectangle()
                .fill(Color.primary.opacity(0.08))
                .frame(height: 0.7)
        }
        .padding(.vertical, 4)
    }

    private func formatTokens(_ count: Int) -> String {
        if count >= 10_000 {
            return String(format: "%.1f万", Double(count) / 10_000.0)
        }
        if count >= 1_000 {
            return String(format: "%.1fk", Double(count) / 1_000.0)
        }
        return "\(count)"
    }
}

// MARK: - Desktop User Message Bubble (Images + File Chips + Long-Text Collapse)

private struct DesktopUserMessageRow: View {
    let message: ChatMessage
    let onOpenFile: (FilePreviewTarget) -> Void
    let onOpenMedia: (MediaLightboxTarget) -> Void
    let onRetrySend: (ChatMessage) -> Void

    @Environment(\.colorScheme) private var colorScheme
    @State private var isExpanded = false

    private var imageMedia: [UserMediaItem] {
        message.media.filter(\.isImage)
    }

    private var fileMedia: [UserMediaItem] {
        message.media.filter { !$0.isImage }
    }

    private var isLongText: Bool {
        message.content.count > 260 || message.content.components(separatedBy: "\n").count > 7
    }

    @ViewBuilder
    private var deliveryStatusAccessory: some View {
        if message.deliveryStatus == .failed {
            Button {
                onRetrySend(message)
            } label: {
                Image(systemName: "exclamationmark.circle.fill")
                    .font(.system(size: 19))
                    .foregroundStyle(LiquidGlassTheme.dangerRed)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("发送失败，轻点重试")
        } else if message.deliveryStatus == .sending {
            // 使用静态微图标代替 LivePulseDot，彻底杜绝与紧邻助手占位蓝点形成双蓝点
            Image(systemName: "arrow.up.circle")
                .font(.system(size: 13, weight: .medium))
                .foregroundStyle(.secondary.opacity(0.75))
                .accessibilityLabel("发送中")
        } else if message.deliveryStatus == .queued {
            Text("已排队")
                .font(.system(size: 10.5, weight: .semibold))
                .foregroundStyle(LiquidGlassTheme.brandBlue)
                .padding(.horizontal, 7)
                .padding(.vertical, 2.5)
                .background(LiquidGlassTheme.brandBlue.opacity(0.12), in: Capsule())
        }
    }

    private var userTimestampLabel: String? {
        guard message.createdAt.timeIntervalSince1970 > 1_000_000 else { return nil }
        let clock = DesktopTimeSeparatorRow.formatShortClock(message.createdAt)
        if let queuedAt = message.queuedAt,
           queuedAt.timeIntervalSince1970 > 1_000_000,
           abs(message.createdAt.timeIntervalSince(queuedAt)) >= 60 {
            return "排队 \(DesktopTimeSeparatorRow.formatShortClock(queuedAt)) · \(clock)"
        }
        return clock
    }

    var body: some View {
        let isDark = colorScheme == .dark
        let bubbleBg = isDark ? Color(hex: 0x1A1B20) : Color.white
        let bubbleBorder = isDark ? Color.white.opacity(0.11) : Color.black.opacity(0.08)
        let hasText = !message.content.isEmpty

        VStack(alignment: .trailing, spacing: 6) {
            if !imageMedia.isEmpty {
                HStack(alignment: .center, spacing: 8) {
                    Spacer(minLength: 32)

                    if !hasText && fileMedia.isEmpty {
                        deliveryStatusAccessory
                    }

                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(imageMedia) { item in
                                UserMediaThumbnailTile(item: item) {
                                    onOpenMedia(MediaLightboxTarget(uri: item.uri, title: item.description ?? "图片预览"))
                                }
                            }
                        }
                    }
                    .frame(maxWidth: 280, alignment: .trailing)
                    .contextMenu {
                        if message.deliveryStatus == .failed {
                            Button {
                                onRetrySend(message)
                            } label: {
                                Label("重新发送", systemImage: "arrow.clockwise")
                            }
                        }
                    }
                }
            }

            if !fileMedia.isEmpty {
                HStack(alignment: .center, spacing: 8) {
                    Spacer(minLength: 32)

                    if !hasText {
                        deliveryStatusAccessory
                    }

                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 6) {
                            ForEach(fileMedia) { item in
                                let parsed = FileReferenceCodec.parseFileURI(item.uri)
                                let name = item.description ?? parsed.fileName
                                FileChipBadge(fileName: name, compact: false) {
                                    if !item.uri.hasPrefix("pending://") {
                                        onOpenFile(FilePreviewTarget(uri: parsed.cleanUri, displayName: name, startLine: nil, endLine: nil))
                                    }
                                }
                            }
                        }
                    }
                    .frame(maxWidth: 300, alignment: .trailing)
                    .contextMenu {
                        if message.deliveryStatus == .failed {
                            Button {
                                onRetrySend(message)
                            } label: {
                                Label("重新发送", systemImage: "arrow.clockwise")
                            }
                        }
                    }
                }
            }

            if hasText {
                HStack(alignment: .center, spacing: 8) {
                    Spacer(minLength: 44)

                    deliveryStatusAccessory

                    VStack(alignment: .leading, spacing: 5) {
                        Text(message.content)
                            .font(.system(size: 14.8))
                            .lineSpacing(4.5)
                            .foregroundStyle(.primary)
                            .lineLimit(isLongText && !isExpanded ? 7 : nil)
                            .textSelection(.enabled)

                        if isLongText {
                            Button {
                                withAnimation(.snappy(duration: 0.22)) {
                                    isExpanded.toggle()
                                }
                            } label: {
                                Text(isExpanded ? "收起" : "展开全文")
                                    .font(.system(size: 12, weight: .medium))
                                    .foregroundStyle(LiquidGlassTheme.brandBlue)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 10)
                    .background(
                        RoundedRectangle(cornerRadius: 16, style: .continuous)
                            .fill(bubbleBg)
                            .shadow(color: Color.black.opacity(isDark ? 0.25 : 0.045), radius: 5, x: 0, y: 2)
                    )
                    .overlay(
                        RoundedRectangle(cornerRadius: 16, style: .continuous)
                            .strokeBorder(bubbleBorder, lineWidth: 0.75)
                    )
                    .contextMenu {
                        Button {
                            UIPasteboard.general.string = message.content
                        } label: {
                            Label("复制内容", systemImage: "doc.on.doc")
                        }
                        if message.deliveryStatus == .failed {
                            Button {
                                onRetrySend(message)
                            } label: {
                                Label("重新发送", systemImage: "arrow.clockwise")
                            }
                        }
                    }
                }
            } else if imageMedia.isEmpty && fileMedia.isEmpty && message.deliveryStatus == .failed {
                HStack(spacing: 8) {
                    Spacer(minLength: 44)
                    deliveryStatusAccessory
                }
            }

            if let tsLabel = userTimestampLabel {
                Text(tsLabel)
                    .font(.system(size: 10.5, weight: .regular).monospacedDigit())
                    .foregroundStyle(.tertiary)
                    .padding(.trailing, 4)
            }
        }
        .padding(.top, 4)
    }
}

private struct UserMediaThumbnailTile: View {
    let item: UserMediaItem
    let onTap: () -> Void

    @Environment(AppState.self) private var appState
    @State private var uiImage: UIImage?

    var body: some View {
        Button(action: onTap) {
            ZStack {
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(Color.primary.opacity(0.06))
                if let uiImage {
                    Image(uiImage: uiImage)
                        .resizable()
                        .scaledToFill()
                } else {
                    Image(systemName: "photo")
                        .font(.system(size: 18))
                        .foregroundStyle(.secondary)
                }
            }
            .frame(width: 64, height: 64)
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .strokeBorder(Color.primary.opacity(0.10), lineWidth: 0.6)
            )
        }
        .buttonStyle(.plain)
        .task(id: item.uri) {
            if let data = await appState.fetchMediaData(uri: item.uri) {
                uiImage = UIImage(data: data)
            }
        }
    }
}

// MARK: - Dedicated Prominent Plan Steps Goal Card (Never Hidden Inside Small Collapsible)

struct DesktopPlanStepsCard: View {
    let items: [PlanChecklistItem]
    let isRunning: Bool
    var activePulseStepIndex: Int? = nil

    @Environment(\.colorScheme) private var colorScheme
    @State private var isExpanded: Bool = true
    @State private var userToggled: Bool = false

    private var doneCount: Int {
        items.filter { $0.status == "done" }.count
    }

    private var allCompleted: Bool {
        !items.isEmpty && items.allSatisfy { $0.status == "done" || $0.status == "skipped" }
    }

    private var progressFraction: Double {
        guard !items.isEmpty else { return 0 }
        let inProgWeight = items.contains(where: { $0.status == "in_progress" }) && isRunning ? 0.35 : 0.0
        return min(1.0, (Double(doneCount) + inProgWeight) / Double(items.count))
    }

    private var activeStepTitle: String? {
        items.first(where: { $0.status == "in_progress" })?.title
    }

    private var effectiveExpanded: Bool {
        // 默认始终展开执行计划以便直观查看每步进度与结果，点击头部仍可手动收起
        userToggled ? isExpanded : true
    }

    var body: some View {
        let isDark = colorScheme == .dark
        let cardBg = LiquidGlassTheme.cardSurface(for: colorScheme)
        let borderColor = LiquidGlassTheme.cardBorder(for: colorScheme)
        let accentColor: Color = allCompleted ? LiquidGlassTheme.successText(for: colorScheme) : LiquidGlassTheme.brandBlue

        VStack(alignment: .leading, spacing: 0) {
            // 卡片顶栏：目标标题 + 进度数字 + 展开按钮 + 顶部进度条
            Button {
                withAnimation(.snappy(duration: 0.22)) {
                    let next = !effectiveExpanded
                    userToggled = true
                    isExpanded = next
                }
            } label: {
                VStack(alignment: .leading, spacing: 9) {
                    HStack(alignment: .center, spacing: 8) {
                        ZStack {
                            RoundedRectangle(cornerRadius: 7, style: .continuous)
                                .fill(accentColor.opacity(isDark ? 0.18 : 0.12))
                                .frame(width: 24, height: 24)
                            Group {
                                if allCompleted {
                                    Image(systemName: "checkmark.seal.fill")
                                        .font(.system(size: 12, weight: .semibold))
                                } else {
                                    AgyGlyph(kind: .planChecklist, size: 14, weight: 1.75)
                                }
                            }
                            .foregroundStyle(accentColor)
                        }

                        VStack(alignment: .leading, spacing: 1.5) {
                            Text(allCompleted ? "执行计划已完成" : "执行计划")
                                .font(.system(size: 14, weight: .semibold))
                                .foregroundStyle(.primary)

                            if !effectiveExpanded, let cur = activeStepTitle {
                                Text(cur)
                                    .font(.system(size: 12))
                                    .foregroundStyle(.secondary)
                                    .lineLimit(1)
                            }
                        }

                        Spacer(minLength: 6)

                        Text("\(doneCount) / \(items.count)")
                            .font(.system(size: 12, weight: .semibold, design: .rounded).monospacedDigit())
                            .foregroundStyle(accentColor)
                            .padding(.horizontal, 8)
                            .padding(.vertical, 3)
                            .background(accentColor.opacity(isDark ? 0.16 : 0.10), in: Capsule())

                        Image(systemName: "chevron.down")
                            .font(.system(size: 11, weight: .semibold))
                            .foregroundStyle(.tertiary)
                            .rotationEffect(.degrees(effectiveExpanded ? 0 : -90))
                    }

                    // 纤细流畅的进度条
                    GeometryReader { geo in
                        ZStack(alignment: .leading) {
                            Capsule()
                                .fill(Color.primary.opacity(isDark ? 0.10 : 0.07))
                            Capsule()
                                .fill(accentColor)
                                .frame(width: max(6, geo.size.width * progressFraction))
                                .animation(.smooth(duration: 0.3), value: progressFraction)
                        }
                    }
                    .frame(height: 3.5)
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 12)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            if effectiveExpanded {
                Divider()
                    .overlay(borderColor.opacity(0.6))

                VStack(alignment: .leading, spacing: 0) {
                    ForEach(Array(items.enumerated()), id: \.offset) { idx, step in
                        planStepRow(step: step, index: idx, isLast: idx == items.count - 1)
                    }
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 11)
            }
        }
        .background(
            RoundedRectangle(cornerRadius: 15, style: .continuous)
                .fill(cardBg)
                .shadow(color: Color.black.opacity(isDark ? 0.28 : 0.05), radius: 8, x: 0, y: 2)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 15, style: .continuous)
                .strokeBorder(borderColor, lineWidth: 0.75)
        )
    }

    private func planStepRow(step: PlanChecklistItem, index: Int, isLast: Bool) -> some View {
        let isDark = colorScheme == .dark
        let isInProgress = step.status == "in_progress"
        let isActiveHighlight = isInProgress && isRunning
        let lineColor: Color = {
            if step.status == "done" { return Color(hex: 0x63984F).opacity(0.45) }
            if isActiveHighlight { return LiquidGlassTheme.brandBlue.opacity(0.42) }
            return Color.primary.opacity(0.11)
        }()

        return HStack(alignment: .top, spacing: 11) {
            // 左侧 20pt 固定宽垂直轴：图标严格居中，杜绝与文字错位
            VStack(spacing: 0) {
                stepStatusBadge(
                    status: step.status,
                    isActiveNow: isActiveHighlight,
                    allowPulse: isActiveHighlight && activePulseStepIndex == index
                )
                    .frame(width: 20, height: 20)

                if !isLast {
                    Rectangle()
                        .fill(lineColor)
                        .frame(width: 1.5)
                        .frame(minHeight: 16, maxHeight: .infinity)
                        .padding(.vertical, 2)
                }
            }
            .frame(width: 20)

            // 右侧步骤内容：与 20pt 圆心 0px 精确水平中轴对齐
            HStack(alignment: .center, spacing: 6) {
                Text(step.title)
                    .font(.system(size: 13.8, weight: isActiveHighlight ? .semibold : .regular))
                    .foregroundStyle(stepTitleColor(status: step.status, isActiveNow: isActiveHighlight))
                    .strikethrough(step.status == "skipped", color: .secondary)
                    .lineSpacing(3)
                    .fixedSize(horizontal: false, vertical: true)

                Spacer(minLength: 4)

                if isActiveHighlight {
                    Text("进行中")
                        .font(.system(size: 10.5, weight: .semibold))
                        .foregroundStyle(LiquidGlassTheme.brandBlue)
                        .padding(.horizontal, 6.5)
                        .padding(.vertical, 2)
                        .background(LiquidGlassTheme.brandBlue.opacity(isDark ? 0.20 : 0.12), in: Capsule())
                }
            }
            .padding(.horizontal, isActiveHighlight ? 9 : 0)
            .padding(.vertical, isActiveHighlight ? 5 : 1)
            .background {
                if isActiveHighlight {
                    RoundedRectangle(cornerRadius: 8, style: .continuous)
                        .fill(LiquidGlassTheme.brandBlue.opacity(isDark ? 0.11 : 0.065))
                }
            }
            .padding(.bottom, isLast ? 0 : 8)
        }
    }

    @ViewBuilder
    private func stepStatusBadge(status: String, isActiveNow: Bool, allowPulse: Bool) -> some View {
        switch status {
        case "done":
            Image(systemName: "checkmark.circle.fill")
                .font(.system(size: 16.5, weight: .semibold))
                .foregroundStyle(Color(hex: 0x63984F))
        case "in_progress":
            if allowPulse {
                LivePulseDot(color: LiquidGlassTheme.brandBlue, size: 7)
            } else {
                Image(systemName: "smallcircle.filled.circle")
                    .font(.system(size: 15.5, weight: .medium))
                    .foregroundStyle(LiquidGlassTheme.brandBlue.opacity(isActiveNow ? 0.92 : 0.7))
            }
        case "failed":
            Image(systemName: "xmark.circle.fill")
                .font(.system(size: 16.5, weight: .semibold))
                .foregroundStyle(Color(hex: 0xDE5555))
        case "skipped":
            Image(systemName: "circle.dashed")
                .font(.system(size: 15.5, weight: .medium))
                .foregroundStyle(.secondary)
        default:
            Image(systemName: "circle")
                .font(.system(size: 15.5, weight: .regular))
                .foregroundStyle(.secondary.opacity(0.55))
        }
    }

    private func stepTitleColor(status: String, isActiveNow: Bool) -> Color {
        switch status {
        case "done":
            return colorScheme == .dark ? Color(hex: 0xD4D4D8) : Color(hex: 0x3F3F46)
        case "in_progress":
            return isActiveNow ? .primary : (colorScheme == .dark ? Color(hex: 0xE4E4E7) : Color(hex: 0x27272A))
        case "failed":
            return Color(hex: 0xDE5555)
        case "skipped":
            return .secondary
        default:
            return colorScheme == .dark ? Color(hex: 0xD4D4D8) : Color(hex: 0x3F3F46)
        }
    }
}

// MARK: - Desktop Assistant Turn (Chronological Inline Text + Single-Pulse Arbitration)

private struct DesktopAssistantTurnView: View {
    let message: ChatMessage
    let conversationId: String
    let glassStyle: GlassMaterialPreference
    let showLineNumbers: Bool
    let isActiveStreamingTurn: Bool
    let onSelectArtifact: (ArtifactItem) -> Void
    let onOpenFile: (FilePreviewTarget) -> Void
    let onOpenDiff: (DiffReviewRequest) -> Void
    let onOpenMedia: (MediaLightboxTarget) -> Void
    let onOpenSubagent: (SubagentPreviewTarget) -> Void
    let onDecideApproval: (String, ApprovalDecision) -> Void

    private enum AssistantRenderBlock: Identifiable {
        case text(id: String, text: String, createdAt: Date?)
        case workGroup(
            id: String,
            segments: [ChatTimelineSegment],
            startedAt: Date?,
            completedAt: Date?,
            isTailGroup: Bool
        )
        case plan(id: String, items: [PlanChecklistItem])
        case error(id: String, text: String)

        var id: String {
            switch self {
            case .text(let id, _, _): return id
            case .workGroup(let id, _, _, _, _): return id
            case .plan(let id, _): return id
            case .error(let id, _): return id
            }
        }
    }

    private enum ActivePulseTarget: Equatable {
        case none
        case placeholder
        case tool(workGroupId: String, toolId: String)
        case thinking(workGroupId: String, segmentId: String)
        case planStep(Int)
    }

    private var effectivePlanSteps: [PlanChecklistItem] {
        if !message.planSteps.isEmpty {
            return message.planSteps
        }
        return message.timelineSegments.last(where: { $0.kind == "plan" })?.planSteps ?? []
    }

    private var effectiveSegments: [ChatTimelineSegment] {
        if !message.timelineSegments.isEmpty {
            return message.timelineSegments
        }
        var out: [ChatTimelineSegment] = []
        if !message.thinking.isEmpty || message.isThinkingActive {
            out.append(ChatTimelineSegment(
                id: "compat-think-\(message.id)",
                kind: "thinking",
                text: message.thinking,
                durationSeconds: message.thinkingDurationSeconds,
                isActive: message.isThinkingActive && isActiveStreamingTurn,
                createdAt: message.thinkingStartedAt ?? message.createdAt
            ))
        }
        for tool in message.toolCalls {
            out.append(ChatTimelineSegment(
                id: "compat-tool-\(tool.id)",
                kind: "tool",
                tool: tool,
                stepIndex: tool.stepIndex,
                createdAt: tool.startedAt,
                completedAt: tool.finishedAt
            ))
        }
        if !message.content.isEmpty {
            out.append(ChatTimelineSegment(
                id: "compat-text-\(message.id)",
                kind: "text",
                text: message.content,
                createdAt: message.completedAt ?? message.createdAt
            ))
        }
        return out
    }

    /// 严格按原始时间顺序构建渲染块：所有正文段（text）永远原地直出，仅相邻非正文段（thinking / tool）原地聚合成工作组。
    private var renderBlocks: [AssistantRenderBlock] {
        var rawBlocks: [AssistantRenderBlock] = []
        var workBuffer: [ChatTimelineSegment] = []
        var workGroupSeq = 0
        var emittedPlan = false
        var hasAnyTextBlock = false

        func flushWorkBuffer() {
            guard !workBuffer.isEmpty else { return }
            let firstId = workBuffer[0].id
            let gid = "wg-\(workGroupSeq)-\(firstId)"
            workGroupSeq += 1

            let starts: [Date] = workBuffer.compactMap { seg in
                if let d = seg.createdAt, d.timeIntervalSince1970 > 1_000_000 { return d }
                if let d = seg.tool?.startedAt, d.timeIntervalSince1970 > 1_000_000 { return d }
                return nil
            }
            let ends: [Date] = workBuffer.compactMap { seg in
                if let d = seg.completedAt, d.timeIntervalSince1970 > 1_000_000 { return d }
                if let d = seg.tool?.finishedAt, d.timeIntervalSince1970 > 1_000_000 { return d }
                if let d = seg.createdAt, d.timeIntervalSince1970 > 1_000_000 { return d }
                return nil
            }
            rawBlocks.append(.workGroup(
                id: gid,
                segments: workBuffer,
                startedAt: starts.min(),
                completedAt: ends.max(),
                isTailGroup: false
            ))
            workBuffer.removeAll(keepingCapacity: true)
        }

        for seg in effectiveSegments {
            switch seg.kind {
            case "thinking":
                if !(seg.text?.isEmpty ?? true) || seg.isActive == true {
                    workBuffer.append(seg)
                }
            case "tool":
                if seg.tool != nil {
                    workBuffer.append(seg)
                }
            case "text":
                if let txt = seg.text, !txt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    flushWorkBuffer()
                    rawBlocks.append(.text(id: seg.id, text: txt, createdAt: seg.createdAt))
                    hasAnyTextBlock = true
                }
            case "plan":
                if !emittedPlan && !effectivePlanSteps.isEmpty {
                    flushWorkBuffer()
                    rawBlocks.append(.plan(id: seg.id, items: effectivePlanSteps))
                    emittedPlan = true
                }
            case "error":
                if let errTxt = seg.text?.trimmingCharacters(in: .whitespacesAndNewlines), !errTxt.isEmpty {
                    flushWorkBuffer()
                    rawBlocks.append(.error(id: seg.id, text: errTxt))
                }
            default:
                break
            }
        }
        flushWorkBuffer()

        // 若没有 plan segment 但存在 planSteps（兼容旧数据或流式首包），置于最顶部
        if !emittedPlan && !effectivePlanSteps.isEmpty {
            rawBlocks.insert(.plan(id: "plan-fallback-\(message.id)", items: effectivePlanSteps), at: 0)
        }

        // 若 timelineSegments 里全是非正文但 message.content 仍有文本（防极端历史丢字），确保正文直出
        if !hasAnyTextBlock {
            let fallbackText = message.content.trimmingCharacters(in: .whitespacesAndNewlines)
            if !fallbackText.isEmpty {
                rawBlocks.append(.text(
                    id: "content-fallback-\(message.id)",
                    text: message.content,
                    createdAt: message.completedAt ?? message.createdAt
                ))
            }
        }

        // 标记尾部工作组：当最后一个块是 workGroup 时标记 isTailGroup = true
        if let lastIdx = rawBlocks.indices.last,
           case .workGroup(let gid, let segs, let sAt, let cAt, _) = rawBlocks[lastIdx] {
            rawBlocks[lastIdx] = .workGroup(
                id: gid,
                segments: segs,
                startedAt: sAt,
                completedAt: cAt,
                isTailGroup: true
            )
        }

        return rawBlocks
    }

    private var visibleArtifacts: [ArtifactItem] {
        message.artifacts.filter { $0.userFacing != false }
    }

    private var totalWorkGroupCount: Int {
        renderBlocks.reduce(0) { count, block in
            if case .workGroup = block { return count + 1 }
            return count
        }
    }

    private func computePulseTarget(blocks: [AssistantRenderBlock]) -> ActivePulseTarget {
        guard isActiveStreamingTurn else { return .none }

        // 优先级 1：最晚的一个运行中工具（并行调用多工具时仅最新 1 个脉动）
        for block in blocks.reversed() {
            if case .workGroup(let gid, let segs, _, _, _) = block {
                for seg in segs.reversed() {
                    if seg.kind == "tool", let tool = seg.tool, tool.status == .running {
                        return .tool(workGroupId: gid, toolId: tool.id)
                    }
                }
            }
        }

        // 优先级 2：最晚的一个思考中段
        for block in blocks.reversed() {
            if case .workGroup(let gid, let segs, _, _, _) = block {
                for seg in segs.reversed() {
                    if seg.kind == "thinking", seg.isActive == true {
                        return .thinking(workGroupId: gid, segmentId: seg.id)
                    }
                }
            }
        }

        // 优先级 3：空白工作占位行
        if message.isWorkingPlaceholder && blocks.isEmpty {
            return .placeholder
        }

        // 优先级 4：仅当无工具/思考/占位活跃时，才授权给计划卡首个进行中步骤
        if let firstInProgressIdx = effectivePlanSteps.firstIndex(where: { $0.status == "in_progress" }) {
            return .planStep(firstInProgressIdx)
        }

        return .none
    }

    private func inlineTextTimestamps(for blocks: [AssistantRenderBlock]) -> [String: Date] {
        var result: [String: Date] = [:]
        var lastAnchor: Date? = message.createdAt.timeIntervalSince1970 > 1_000_000 ? message.createdAt : nil
        var seenTextCount = 0

        for block in blocks {
            if case .text(let id, _, let createdAt) = block {
                if let ts = createdAt, ts.timeIntervalSince1970 > 1_000_000 {
                    if let anchor = lastAnchor {
                        let gap = ts.timeIntervalSince(anchor)
                        if (seenTextCount > 0 && gap >= 120) || (seenTextCount == 0 && gap >= 180) {
                            result[id] = ts
                        }
                    }
                    lastAnchor = ts
                }
                seenTextCount += 1
            }
        }
        return result
    }

    private func combinedCopyText(from blocks: [AssistantRenderBlock]) -> String {
        let joined = blocks.compactMap { block -> String? in
            if case .text(_, let text, _) = block {
                let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
                return trimmed.isEmpty ? nil : trimmed
            }
            return nil
        }.joined(separator: "\n\n")
        return joined.isEmpty ? message.content : joined
    }

    private func shouldShowBottomError(blocks: [AssistantRenderBlock]) -> String? {
        guard let err = message.errorMessage?.trimmingCharacters(in: .whitespacesAndNewlines), !err.isEmpty else {
            return nil
        }
        let alreadyRenderedInline = blocks.contains { block in
            if case .error(_, let txt) = block {
                return txt == err
            }
            return false
        }
        return alreadyRenderedInline ? nil : err
    }

    var body: some View {
        let blocks = renderBlocks
        let pulseTarget = computePulseTarget(blocks: blocks)
        let textTimestamps = inlineTextTimestamps(for: blocks)
        let wgCount = blocks.reduce(0) { count, block in
            if case .workGroup = block { return count + 1 }
            return count
        }
        let copyText = combinedCopyText(from: blocks)
        let trailingError = shouldShowBottomError(blocks: blocks)

        VStack(alignment: .leading, spacing: 11) {
            // 1. 首包前即时工作态提示
            if message.isWorkingPlaceholder && blocks.isEmpty {
                HStack(spacing: 8) {
                    if pulseTarget == .placeholder {
                        LivePulseDot(size: 6)
                    } else {
                        Image(systemName: "smallcircle.filled.circle")
                            .font(.system(size: 12, weight: .medium))
                            .foregroundStyle(LiquidGlassTheme.brandBlue.opacity(0.85))
                    }
                    Text(message.focusText?.isEmpty == false ? (message.focusText ?? "正在处理中…") : "正在处理中…")
                        .font(.system(size: 13.5, weight: .medium))
                        .foregroundStyle(.secondary)
                }
                .padding(.vertical, 2)
            }

            // 2. 严格按时间发生顺序渲染全部正文、工作组、计划卡与内联报错
            ForEach(blocks) { block in
                switch block {
                case .text(let id, let txt, _):
                    VStack(alignment: .leading, spacing: 4) {
                        if let stamp = textTimestamps[id] {
                            Text(DesktopTimeSeparatorRow.formatShortClock(stamp))
                                .font(.system(size: 10.5, weight: .medium).monospacedDigit())
                                .foregroundStyle(.tertiary)
                                .padding(.top, 2)
                        }
                        MarkdownRenderView(
                            text: txt,
                            showCodeLineNumbers: showLineNumbers,
                            isStreaming: isActiveStreamingTurn,
                            tone: .primary,
                            onOpenFile: onOpenFile,
                            onOpenImage: { url in
                                onOpenMedia(MediaLightboxTarget(uri: url, title: "图片预览"))
                            }
                        )
                    }

                case .plan(_, let items):
                    let pulseIdx: Int? = {
                        if case .planStep(let idx) = pulseTarget { return idx }
                        return nil
                    }()
                    DesktopPlanStepsCard(
                        items: items,
                        isRunning: isActiveStreamingTurn,
                        activePulseStepIndex: pulseIdx
                    )

                case .workGroup(let gid, let segs, let startedAt, let completedAt, let isTailGroup):
                    let authToolId: String? = {
                        if case .tool(let targetGid, let tid) = pulseTarget, targetGid == gid {
                            return tid
                        }
                        return nil
                    }()
                    let authThinkingId: String? = {
                        if case .thinking(let targetGid, let sid) = pulseTarget, targetGid == gid {
                            return sid
                        }
                        return nil
                    }()

                    // 单个纯思考段原地直出 CollapsibleThinkingBlock，避免无意义的「双层折叠」
                    if segs.count == 1, segs[0].kind == "thinking" {
                        let seg = segs[0]
                        let isAct = isActiveStreamingTurn && (seg.isActive ?? false)
                        CollapsibleThinkingBlock(
                            text: seg.text ?? "",
                            durationSeconds: seg.durationSeconds,
                            isActive: isAct,
                            allowPulse: authThinkingId == seg.id,
                            startedAt: seg.createdAt ?? message.thinkingStartedAt,
                            onOpenFile: onOpenFile
                        )
                    } else {
                        WorkedForCollapsibleView(
                            messageId: message.id,
                            conversationId: conversationId,
                            segments: segs,
                            groupStartedAt: startedAt,
                            groupCompletedAt: completedAt,
                            fallbackWorkedDurationMs: wgCount == 1 ? message.workedDurationMs : nil,
                            thinkingStartedAt: startedAt ?? message.thinkingStartedAt,
                            focusText: isTailGroup ? message.focusText : nil,
                            isActiveTurn: isActiveStreamingTurn,
                            isTailGroup: isTailGroup,
                            authorizedToolId: authToolId,
                            authorizedThinkingId: authThinkingId,
                            onOpenFile: onOpenFile,
                            onOpenDiff: onOpenDiff,
                            onOpenSubagent: onOpenSubagent
                        )
                    }

                case .error(_, let errText):
                    DesktopInlineErrorBanner(text: errText)
                }
            }

            // 3. 权限审批卡片（如有）
            if !message.approvals.isEmpty {
                VStack(spacing: 10) {
                    ForEach(message.approvals) { approval in
                        ApprovalGlassCard(approval: approval, glassStyle: glassStyle) { decision in
                            onDecideApproval(approval.id, decision)
                        }
                    }
                }
            }

            // 4. 轮次产物区（绝不折叠：Artifact 卡片 + 文件改动汇总条）
            if !visibleArtifacts.isEmpty || (message.turnDiff != nil && !isActiveStreamingTurn) {
                VStack(alignment: .leading, spacing: 8) {
                    ForEach(visibleArtifacts) { artifact in
                        DesktopArtifactCard(artifact: artifact) {
                            onSelectArtifact(artifact)
                        }
                    }

                    if let turnDiff = message.turnDiff, !turnDiff.files.isEmpty, !isActiveStreamingTurn {
                        ChangedFilesSummaryView(
                            conversationId: conversationId,
                            summary: turnDiff,
                            onOpenDiff: onOpenDiff
                        )
                    }
                }
                .padding(.top, 2)
            }

            // 5. 兜底错误提示（若未在时间线内联展示）
            if let err = trailingError {
                DesktopInlineErrorBanner(text: err)
            }

            // 6. 回复底部操作栏（绝对时间戳 + 真实耗时 + 复制/分享 + 模型名）
            if !isActiveStreamingTurn && (!copyText.isEmpty || trailingError != nil || !blocks.isEmpty) {
                DesktopAssistantToolbar(
                    copyText: copyText,
                    createdAt: message.createdAt,
                    completedAt: message.completedAt,
                    workedDurationMs: message.workedDurationMs,
                    modelLabel: message.modelLabel
                )
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

private struct DesktopInlineErrorBanner: View {
    let text: String

    var body: some View {
        HStack(alignment: .top, spacing: 8) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.system(size: 13.5))
                .foregroundStyle(LiquidGlassTheme.dangerRed)
                .padding(.top, 1.5)
            Text(text)
                .font(.system(size: 13.2))
                .lineSpacing(3.5)
                .foregroundStyle(.primary)
                .textSelection(.enabled)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .fill(LiquidGlassTheme.dangerRed.opacity(0.09))
        )
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .strokeBorder(LiquidGlassTheme.dangerRed.opacity(0.22), lineWidth: 0.7)
        )
    }
}

// MARK: - Worked For Collapsible Container (Non-Text Execution Steps Only)

private enum TimelineRenderGroup: Identifiable {
    case thinking(id: String, text: String, durationSeconds: Double?, isActive: Bool, createdAt: Date?)
    case toolGroup(id: String, tools: [ToolCallItem])

    var id: String {
        switch self {
        case .thinking(let id, _, _, _, _): return id
        case .toolGroup(let id, _): return id
        }
    }
}

private struct WorkedForCollapsibleView: View {
    let messageId: String
    let conversationId: String
    let segments: [ChatTimelineSegment]
    let groupStartedAt: Date?
    let groupCompletedAt: Date?
    let fallbackWorkedDurationMs: Int?
    let thinkingStartedAt: Date?
    let focusText: String?
    let isActiveTurn: Bool
    let isTailGroup: Bool
    let authorizedToolId: String?
    let authorizedThinkingId: String?
    let onOpenFile: (FilePreviewTarget) -> Void
    let onOpenDiff: (DiffReviewRequest) -> Void
    let onOpenSubagent: (SubagentPreviewTarget) -> Void

    @Environment(\.colorScheme) private var colorScheme
    @State private var isExpanded: Bool = true
    @State private var userHasToggled: Bool = false

    private var hasRunningWorkInGroup: Bool {
        guard isActiveTurn else { return false }
        return authorizedToolId != nil
            || authorizedThinkingId != nil
            || segments.contains(where: { seg in
                (seg.kind == "tool" && seg.tool?.status == .running)
                    || (seg.kind == "thinking" && seg.isActive == true)
            })
    }

    private var effectiveExpanded: Bool {
        // 默认直接展开显示所有查看、运行、思考步骤，避免折叠藏起来；点击头部可随时收起
        userHasToggled ? isExpanded : true
    }

    private var groupedItems: [TimelineRenderGroup] {
        var out: [TimelineRenderGroup] = []
        var toolBuffer: [ToolCallItem] = []

        func flushTools() {
            guard !toolBuffer.isEmpty else { return }
            let gid = "tg-\(toolBuffer[0].id)-\(toolBuffer.count)"
            out.append(.toolGroup(id: gid, tools: toolBuffer))
            toolBuffer.removeAll(keepingCapacity: true)
        }

        for seg in segments {
            switch seg.kind {
            case "tool":
                if let t = seg.tool {
                    toolBuffer.append(t)
                }
            case "thinking":
                flushTools()
                if let txt = seg.text, !txt.isEmpty || seg.isActive == true {
                    out.append(.thinking(
                        id: seg.id,
                        text: txt,
                        durationSeconds: seg.durationSeconds,
                        isActive: (seg.isActive ?? false) && isActiveTurn,
                        createdAt: seg.createdAt
                    ))
                }
            default:
                break
            }
        }
        flushTools()
        return out
    }

    private var groupDurationMs: Int? {
        if let start = groupStartedAt, let end = groupCompletedAt, end > start {
            let ms = Int((end.timeIntervalSince(start) * 1000.0).rounded())
            if ms >= 1000 { return ms }
        }
        let thinkSumSec = segments.compactMap { $0.kind == "thinking" ? $0.durationSeconds : nil }.reduce(0, +)
        if thinkSumSec >= 1 {
            return Int((thinkSumSec * 1000.0).rounded())
        }
        if let fb = fallbackWorkedDurationMs, fb >= 1000 {
            return fb
        }
        return nil
    }

    private var workedHeaderLabel: String {
        let toolCount = segments.filter { $0.kind == "tool" }.count
        let thinkCount = segments.filter { $0.kind == "thinking" }.count

        if hasRunningWorkInGroup {
            if let focus = focusText, !focus.isEmpty {
                return focus
            }
            if toolCount > 0 {
                return "正在执行步骤 (\(toolCount))"
            }
            return "正在思考"
        }

        if let ms = groupDurationMs, ms >= 1000 {
            let dur = Self.formatWorkedDuration(ms: ms)
            if toolCount > 0 {
                return "已运行 \(dur) · \(toolCount) 项步骤"
            }
            return "已思考 \(dur)"
        }
        if toolCount > 0 {
            return "已完成 \(toolCount) 项执行步骤"
        }
        if thinkCount > 0 {
            return "已完成思考"
        }
        return "查看执行过程"
    }

    var body: some View {
        let guideColor = colorScheme == .dark ? Color.white.opacity(0.13) : Color.black.opacity(0.10)
        let shouldShowHeaderPulse = !effectiveExpanded && (authorizedToolId != nil || authorizedThinkingId != nil)

        VStack(alignment: .leading, spacing: 5) {
            Button {
                withAnimation(.easeOut(duration: 0.18)) {
                    let next = !effectiveExpanded
                    userHasToggled = true
                    isExpanded = next
                }
            } label: {
                HStack(spacing: 6) {
                    if shouldShowHeaderPulse {
                        LivePulseDot(size: 5.5)
                    } else if hasRunningWorkInGroup && !effectiveExpanded {
                        Image(systemName: "smallcircle.filled.circle")
                            .font(.system(size: 11, weight: .medium))
                            .foregroundStyle(LiquidGlassTheme.brandBlue.opacity(0.85))
                    } else {
                        AgyGlyph(kind: .sparkleTrace, size: 12.5, weight: 1.65)
                            .foregroundStyle(.tertiary)
                    }

                    Text(workedHeaderLabel)
                        .font(.system(size: 12.8, weight: .medium))
                        .monospacedDigit()
                        .foregroundStyle(hasRunningWorkInGroup ? .primary : .secondary)
                        .lineLimit(1)

                    Image(systemName: "chevron.right")
                        .font(.system(size: 10, weight: .semibold))
                        .foregroundStyle(.tertiary)
                        .rotationEffect(.degrees(effectiveExpanded ? 90 : 0))
                }
                .padding(.vertical, 3.5)
                .padding(.horizontal, 2)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            if effectiveExpanded {
                HStack(alignment: .top, spacing: 10) {
                    Rectangle()
                        .fill(guideColor)
                        .frame(width: 1.5)
                        .padding(.vertical, 3)

                    VStack(alignment: .leading, spacing: 7) {
                        ForEach(groupedItems) { group in
                            switch group {
                            case .thinking(let segId, let text, let dur, let active, let segCreatedAt):
                                CollapsibleThinkingBlock(
                                    text: text,
                                    durationSeconds: dur,
                                    isActive: active,
                                    allowPulse: authorizedThinkingId == segId,
                                    startedAt: segCreatedAt ?? thinkingStartedAt,
                                    onOpenFile: onOpenFile
                                )
                            case .toolGroup(_, let tools):
                                CollapsibleToolGroupBlock(
                                    conversationId: conversationId,
                                    tools: tools,
                                    isMessageStreaming: isActiveTurn,
                                    authorizedToolId: authorizedToolId,
                                    hideGroupHeader: groupedItems.count == 1,
                                    onOpenFile: onOpenFile,
                                    onOpenDiff: onOpenDiff,
                                    onOpenSubagent: onOpenSubagent
                                )
                            }
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .padding(.leading, 5)
                .padding(.top, 1)
                .transition(.opacity.combined(with: .move(edge: .top)))
            }
        }
    }

    static func formatWorkedDuration(ms: Int) -> String {
        let totalSec = max(1, Int((Double(ms) / 1000.0).rounded()))
        if totalSec < 60 {
            return "\(totalSec) 秒"
        }
        let mins = totalSec / 60
        let remSec = totalSec % 60
        if mins < 60 {
            if mins < 5 && remSec >= 10 {
                return "\(mins) 分 \(remSec) 秒"
            }
            return "\(mins) 分钟"
        }
        let hours = mins / 60
        let remMins = mins % 60
        return remMins > 0 ? "\(hours) 小时 \(remMins) 分钟" : "\(hours) 小时"
    }
}

// MARK: - Collapsible Thinking Block (Entity Text Tone + Left Guide Line)

private struct CollapsibleThinkingBlock: View {
    let text: String
    let durationSeconds: Double?
    let isActive: Bool
    let allowPulse: Bool
    let startedAt: Date?
    let onOpenFile: (FilePreviewTarget) -> Void

    @Environment(\.colorScheme) private var colorScheme
    @State private var isExpanded: Bool = false

    var body: some View {
        let ruleColor = colorScheme == .dark ? Color.white.opacity(0.18) : Color.black.opacity(0.14)
        VStack(alignment: .leading, spacing: 4) {
            Button {
                withAnimation(.easeOut(duration: 0.16)) {
                    isExpanded.toggle()
                }
            } label: {
                HStack(spacing: 6) {
                    if isActive && allowPulse {
                        LivePulseDot(size: 5.5)
                    } else if isActive {
                        Image(systemName: "smallcircle.filled.circle")
                            .font(.system(size: 11, weight: .medium))
                            .foregroundStyle(LiquidGlassTheme.brandBlue.opacity(0.85))
                    }
                    thinkingTitle
                        .font(.system(size: 12.8, weight: .medium))
                        .monospacedDigit()
                        .foregroundStyle(isActive ? .primary : .secondary)

                    if !text.isEmpty {
                        Image(systemName: "chevron.right")
                            .font(.system(size: 9.5, weight: .semibold))
                            .foregroundStyle(.tertiary)
                            .rotationEffect(.degrees(isExpanded ? 90 : 0))
                    }
                    Spacer(minLength: 0)
                }
                .padding(.vertical, 2)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            if isExpanded && !text.isEmpty {
                HStack(alignment: .top, spacing: 10) {
                    Rectangle()
                        .fill(ruleColor)
                        .frame(width: 1.5)
                    MarkdownRenderView(
                        text: text,
                        compact: true,
                        tone: .thinking,
                        onOpenFile: onOpenFile
                    )
                }
                .padding(.leading, 5)
                .padding(.vertical, 3)
            }
        }
    }

    @ViewBuilder
    private var thinkingTitle: some View {
        if isActive, let startedAt {
            TimelineView(.periodic(from: startedAt, by: 0.5)) { ctx in
                let elapsed = max(0.1, ctx.date.timeIntervalSince(startedAt))
                if elapsed >= 60 {
                    Text("正在思考 \(Int(elapsed)/60)m \(Int(elapsed)%60)s")
                } else {
                    Text(String(format: "正在思考 %.0fs", elapsed))
                }
            }
        } else if isActive {
            Text("正在思考…")
        } else if let dur = durationSeconds, dur > 0 {
            if dur >= 60 {
                Text("已思考 \(Int(dur)/60)m \(Int(dur)%60)s")
            } else {
                Text(String(format: "已思考 %.0f 秒", max(1, dur.rounded())))
            }
        } else {
            Text("思考过程")
        }
    }
}

// MARK: - Collapsible Tool Group

private struct CollapsibleToolGroupBlock: View {
    let conversationId: String
    let tools: [ToolCallItem]
    let isMessageStreaming: Bool
    let authorizedToolId: String?
    var hideGroupHeader: Bool = false
    let onOpenFile: (FilePreviewTarget) -> Void
    let onOpenDiff: (DiffReviewRequest) -> Void
    let onOpenSubagent: (SubagentPreviewTarget) -> Void

    @State private var isExpanded: Bool = true

    private var anyRunning: Bool {
        isMessageStreaming && tools.contains(where: { $0.status == .running })
    }

    private var ownsAuthorizedPulse: Bool {
        guard let authorizedToolId else { return false }
        return tools.contains(where: { $0.id == authorizedToolId })
    }

    private var groupSummaryTitle: String {
        var cats: [String] = []
        let hasExplore = tools.contains(where: { $0.resolvedCategory == "explore" })
        let hasTerminal = tools.contains(where: { $0.resolvedCategory == "terminal" })
        let hasEdit = tools.contains(where: { $0.resolvedCategory == "edit" })
        let hasSubagent = tools.contains(where: { $0.resolvedCategory == "subagent" })
        if hasExplore { cats.append(anyRunning ? "正在查阅文件" : "查阅了文件") }
        if hasTerminal { cats.append(anyRunning ? "正在运行命令" : "运行了命令") }
        if hasEdit { cats.append(anyRunning ? "正在编辑文件" : "编辑了文件") }
        if hasSubagent { cats.append(anyRunning ? "正在委派子代理" : "调用了子代理") }
        if cats.isEmpty {
            return anyRunning ? "正在执行 \(tools.count) 项操作" : "执行了 \(tools.count) 项操作"
        }
        return cats.joined(separator: "、")
    }

    var body: some View {
        let showHeader = tools.count > 1 && !hideGroupHeader
        VStack(alignment: .leading, spacing: 4) {
            if showHeader {
                Button {
                    withAnimation(.easeOut(duration: 0.16)) {
                        isExpanded.toggle()
                    }
                } label: {
                    HStack(spacing: 5) {
                        if !isExpanded && ownsAuthorizedPulse {
                            LivePulseDot(size: 5.5)
                        }
                        Text(groupSummaryTitle)
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                        Text("(\(tools.count))")
                            .font(.system(size: 11.5, design: .monospaced))
                            .foregroundStyle(.tertiary)
                        Image(systemName: "chevron.right")
                            .font(.system(size: 9.5, weight: .semibold))
                            .foregroundStyle(.tertiary)
                            .rotationEffect(.degrees(isExpanded ? 90 : 0))
                        Spacer(minLength: 0)
                    }
                    .padding(.vertical, 2)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }

            if !showHeader || isExpanded {
                VStack(alignment: .leading, spacing: 4) {
                    ForEach(tools) { tool in
                        DesktopToolStepRow(
                            conversationId: conversationId,
                            tool: tool,
                            isMessageStreaming: isMessageStreaming,
                            allowPulse: authorizedToolId == tool.id,
                            onOpenFile: onOpenFile,
                            onOpenDiff: onOpenDiff,
                            onOpenSubagent: onOpenSubagent
                        )
                    }
                }
                .padding(.leading, showHeader ? 8 : 0)
            }
        }
    }
}

private struct DesktopToolStepRow: View {
    let conversationId: String
    let tool: ToolCallItem
    let isMessageStreaming: Bool
    let allowPulse: Bool
    let onOpenFile: (FilePreviewTarget) -> Void
    let onOpenDiff: (DiffReviewRequest) -> Void
    let onOpenSubagent: (SubagentPreviewTarget) -> Void

    @Environment(\.colorScheme) private var colorScheme
    @State private var isDetailExpanded = false
    @State private var copiedCommand = false

    private var effectivelyRunning: Bool {
        tool.status == .running && isMessageStreaming
    }

    private var effectiveStatus: ToolExecutionStatus {
        (tool.status == .running && !isMessageStreaming) ? .completed : tool.status
    }

    private var hasExpandableDetail: Bool {
        !(tool.output?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
            || (tool.resolvedCategory == "terminal" && !tool.arguments.isEmpty)
            || (tool.fileUri == nil && !tool.arguments.isEmpty)
    }

    private var fileLineSuffix: String? {
        guard let s = tool.startLine, s > 0 else { return nil }
        if let e = tool.endLine, e > s { return "#L\(s)-\(e)" }
        return "#L\(s)"
    }

    private var verbLabel: String {
        if let v = tool.verb, !v.isEmpty {
            return v
        }
        switch tool.resolvedCategory {
        case "terminal": return effectivelyRunning ? "正在运行" : "已运行"
        case "edit": return effectivelyRunning ? "正在编辑" : "已编辑"
        case "subagent": return effectivelyRunning ? "正在运行子代理" : "已委派"
        case "explore":
            if tool.name == "read_file" { return effectivelyRunning ? "正在阅读" : "已阅读" }
            if tool.name == "grep_search" { return effectivelyRunning ? "正在检索" : "已检索" }
            return effectivelyRunning ? "正在探索" : "已查阅"
        default:
            return effectivelyRunning ? "正在执行" : "已完成"
        }
    }

    var body: some View {
        let isDark = colorScheme == .dark
        VStack(alignment: .leading, spacing: 5) {
            HStack(alignment: .center, spacing: 6) {
                statusLeadingIcon
                    .frame(width: 14, height: 14)

                Text(verbLabel)
                    .font(.system(size: 12.5, weight: .regular))
                    .foregroundStyle(.secondary)
                    .fixedSize()

                if let fileUri = tool.fileUri, !fileUri.isEmpty {
                    let parsed = FileReferenceCodec.parseFileURI(fileUri)
                    FileChipBadge(
                        fileName: parsed.fileName,
                        lineSuffix: fileLineSuffix,
                        compact: true
                    ) {
                        onOpenFile(FilePreviewTarget(
                            uri: parsed.cleanUri,
                            displayName: parsed.fileName,
                            startLine: tool.startLine ?? parsed.startLine,
                            endLine: tool.endLine ?? parsed.endLine
                        ))
                    }
                } else if tool.resolvedCategory == "subagent", let subCid = tool.subagentConversationId, !subCid.isEmpty {
                    Button {
                        onOpenSubagent(SubagentPreviewTarget(conversationId: subCid, roleTitle: tool.summary))
                    } label: {
                        HStack(spacing: 4) {
                            Image(systemName: "person.2.wave.2")
                                .font(.system(size: 11))
                                .foregroundStyle(LiquidGlassTheme.brandBlue)
                            Text(tool.summary)
                                .font(.system(size: 12.5, weight: .medium))
                                .foregroundStyle(.primary)
                                .lineLimit(1)
                        }
                        .padding(.horizontal, 6.5)
                        .padding(.vertical, 2)
                        .background(LiquidGlassTheme.brandBlue.opacity(0.10), in: RoundedRectangle(cornerRadius: 6, style: .continuous))
                    }
                    .buttonStyle(.plain)
                } else {
                    Text(tool.summary)
                        .font(.system(size: 12.5, weight: .medium, design: tool.resolvedCategory == "terminal" ? .monospaced : .default))
                        .foregroundStyle(.primary)
                        .lineLimit(1)
                        .truncationMode(.tail)
                }

                if (tool.diffAdditions ?? 0) > 0 || (tool.diffDeletions ?? 0) > 0 {
                    Button {
                        if let stepIdx = tool.stepIndex {
                            onOpenDiff(.step(
                                conversationId: conversationId,
                                stepIndex: stepIdx,
                                fileUri: tool.fileUri,
                                fileName: tool.summary
                            ))
                        }
                    } label: {
                        HStack(spacing: 3) {
                            if let a = tool.diffAdditions, a > 0 {
                                Text("+\(a)").foregroundStyle(Color(hex: 0x63984F))
                            }
                            if let d = tool.diffDeletions, d > 0 {
                                Text("-\(d)").foregroundStyle(Color(hex: 0xDE5555))
                            }
                        }
                        .font(.system(size: 11.5, weight: .semibold, design: .monospaced))
                        .padding(.horizontal, 5)
                        .padding(.vertical, 1.5)
                        .background(Color.primary.opacity(0.05), in: RoundedRectangle(cornerRadius: 5, style: .continuous))
                    }
                    .buttonStyle(.plain)
                }

                if let count = tool.resultCount {
                    Text("\(count) 条")
                        .font(.system(size: 11, weight: .medium).monospacedDigit())
                        .foregroundStyle(.secondary)
                        .padding(.horizontal, 6)
                        .padding(.vertical, 1.5)
                        .background(Color.primary.opacity(0.05), in: Capsule())
                }

                if let ec = tool.exitCode, tool.resolvedCategory == "terminal" {
                    Text("exit \(ec)")
                        .font(.system(size: 10.5, weight: .semibold, design: .monospaced))
                        .foregroundStyle(ec == 0 ? Color(hex: 0x63984F) : Color(hex: 0xDE5555))
                        .padding(.horizontal, 5)
                        .padding(.vertical, 1.5)
                        .background((ec == 0 ? Color(hex: 0x63984F) : Color(hex: 0xDE5555)).opacity(0.12), in: Capsule())
                }

                Spacer(minLength: 2)

                if hasExpandableDetail {
                    Button {
                        withAnimation(.easeOut(duration: 0.16)) {
                            isDetailExpanded.toggle()
                        }
                    } label: {
                        Image(systemName: "chevron.right")
                            .font(.system(size: 9.5, weight: .semibold))
                            .foregroundStyle(.tertiary)
                            .rotationEffect(.degrees(isDetailExpanded ? 90 : 0))
                            .frame(width: 22, height: 22)
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.vertical, 2)
            .contentShape(Rectangle())
            .onTapGesture {
                if hasExpandableDetail {
                    withAnimation(.easeOut(duration: 0.16)) {
                        isDetailExpanded.toggle()
                    }
                }
            }

            if isDetailExpanded && hasExpandableDetail {
                VStack(alignment: .leading, spacing: 0) {
                    if !tool.arguments.isEmpty {
                        HStack(alignment: .top, spacing: 8) {
                            Text(tool.resolvedCategory == "terminal" ? "$ \(tool.arguments)" : tool.arguments)
                                .font(.system(size: 11.5, design: .monospaced))
                                .foregroundStyle(.primary)
                                .textSelection(.enabled)
                                .frame(maxWidth: .infinity, alignment: .leading)

                            Button {
                                UIPasteboard.general.string = tool.arguments
                                copiedCommand = true
                                Task {
                                    try? await Task.sleep(for: .seconds(1.2))
                                    copiedCommand = false
                                }
                            } label: {
                                Image(systemName: copiedCommand ? "checkmark" : "doc.on.doc")
                                    .font(.system(size: 11))
                                    .foregroundStyle(copiedCommand ? Color(hex: 0x63984F) : .secondary)
                            }
                            .buttonStyle(.plain)
                        }
                        .padding(9)
                        .background(isDark ? Color.white.opacity(0.04) : Color.black.opacity(0.03))
                    }

                    if let out = tool.output?.trimmingCharacters(in: .whitespacesAndNewlines), !out.isEmpty {
                        if !tool.arguments.isEmpty {
                            Divider().opacity(0.45)
                        }
                        ScrollView([.horizontal, .vertical], showsIndicators: true) {
                            Text(out)
                                .font(.system(size: 11.5, design: .monospaced))
                                .foregroundStyle(.secondary)
                                .lineSpacing(3)
                                .fixedSize(horizontal: true, vertical: false)
                                .textSelection(.enabled)
                                .padding(9)
                        }
                        .frame(maxHeight: 220)
                    }
                }
                .background(
                    RoundedRectangle(cornerRadius: 9, style: .continuous)
                        .fill(isDark ? Color(hex: 0x111216) : Color.white)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 9, style: .continuous)
                        .strokeBorder(isDark ? Color.white.opacity(0.09) : Color.black.opacity(0.08), lineWidth: 0.7)
                )
                .clipShape(RoundedRectangle(cornerRadius: 9, style: .continuous))
                .padding(.leading, 18)
            }
        }
    }

    @ViewBuilder
    private var statusLeadingIcon: some View {
        if effectivelyRunning {
            if allowPulse {
                LivePulseDot(size: 5.5)
            } else {
                // 并行运行多个工具时，非焦点工具用静态微蓝点代替，杜绝双脉冲点紧邻堆叠
                Image(systemName: "smallcircle.filled.circle")
                    .font(.system(size: 11, weight: .medium))
                    .foregroundStyle(LiquidGlassTheme.brandBlue.opacity(0.82))
            }
        } else {
            switch effectiveStatus {
            case .failed, .rejected:
                Image(systemName: "xmark.circle.fill")
                    .font(.system(size: 11.5))
                    .foregroundStyle(Color(hex: 0xDE5555))
            case .awaitingApproval:
                Image(systemName: "hand.raised.fill")
                    .font(.system(size: 11.5))
                    .foregroundStyle(LiquidGlassTheme.warningAmber)
            default:
                AgyGlyph(kind: categoryCustomIcon, size: 12.5, weight: 1.7)
                    .foregroundStyle(.secondary)
            }
        }
    }

    private var categoryCustomIcon: AgyIconKind {
        switch tool.resolvedCategory {
        case "terminal": return .terminalCommand
        case "edit": return .compose
        case "subagent": return .sparkleTrace
        case "explore": return tool.name == "read_file" ? .codeFiles : .search
        default: return .sparkleTrace
        }
    }
}

// MARK: - Desktop Artifact Card (Never Collapsed)

private struct DesktopArtifactCard: View {
    let artifact: ArtifactItem
    let onTap: () -> Void

    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let bg = LiquidGlassTheme.cardSurface(for: colorScheme)
        let border = LiquidGlassTheme.cardBorder(for: colorScheme)
        let accent = LiquidGlassTheme.adaptiveAccent(for: colorScheme)

        Button(action: onTap) {
            VStack(alignment: .leading, spacing: 6) {
                HStack(spacing: 8) {
                    Image(systemName: artifactIcon)
                        .font(.system(size: 14.5, weight: .semibold))
                        .foregroundStyle(accent)

                    Text(artifact.title)
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(.primary)
                        .lineLimit(1)

                    Spacer(minLength: 6)

                    if artifact.requestFeedback == true {
                        StatusBadgePill(text: "待审阅", tone: .accent)
                    } else {
                        Image(systemName: "chevron.right")
                            .font(.system(size: 11, weight: .semibold))
                            .foregroundStyle(.tertiary)
                    }
                }

                if let summary = artifact.summary, !summary.isEmpty {
                    Text(summary)
                        .font(.system(size: 12.5))
                        .foregroundStyle(.secondary)
                        .lineSpacing(3)
                        .lineLimit(3)
                        .multilineTextAlignment(.leading)
                }
            }
            .padding(.horizontal, 13)
            .padding(.vertical, 11)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(bg))
            .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(border, lineWidth: 0.7))
        }
        .buttonStyle(.plain)
    }

    private var artifactIcon: String {
        switch artifact.kind.lowercased() {
        case "plan": return "list.bullet.clipboard"
        case "report": return "doc.text.magnifyingglass"
        default: return "doc.richtext"
        }
    }
}

// MARK: - Changed Files Summary Bar (3 个文件已修改 +9 -7 >  [审查])

private struct ChangedFilesSummaryView: View {
    let conversationId: String
    let summary: TurnDiffSummary
    let onOpenDiff: (DiffReviewRequest) -> Void

    @Environment(\.colorScheme) private var colorScheme
    @State private var isExpanded = false

    var body: some View {
        let isDark = colorScheme == .dark
        let border = isDark ? Color.white.opacity(0.09) : Color.black.opacity(0.08)

        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 8) {
                Button {
                    withAnimation(.easeOut(duration: 0.18)) {
                        isExpanded.toggle()
                    }
                } label: {
                    HStack(spacing: 6) {
                        Text("\(summary.files.count) 个文件已修改")
                            .font(.system(size: 13, weight: .medium))
                            .foregroundStyle(.secondary)

                        if summary.totalAdditions > 0 {
                            Text("+\(summary.totalAdditions)")
                                .font(.system(size: 12.5, weight: .semibold, design: .monospaced))
                                .foregroundStyle(LiquidGlassTheme.successText(for: colorScheme))
                        }
                        if summary.totalDeletions > 0 {
                            Text("-\(summary.totalDeletions)")
                                .font(.system(size: 12.5, weight: .semibold, design: .monospaced))
                                .foregroundStyle(LiquidGlassTheme.dangerText(for: colorScheme))
                        }

                        Image(systemName: "chevron.right")
                            .font(.system(size: 10.5, weight: .semibold))
                            .foregroundStyle(.tertiary)
                            .rotationEffect(.degrees(isExpanded ? 90 : 0))
                    }
                    .padding(.vertical, 5)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                Spacer(minLength: 8)

                Button {
                    onOpenDiff(.turn(
                        conversationId: conversationId,
                        summary: summary,
                        initialUri: summary.files.first?.uri
                    ))
                } label: {
                    HStack(spacing: 4) {
                        AgyGlyph(kind: .diffReview, size: 13.5, weight: 1.65)
                        Text("审查")
                            .font(.system(size: 12, weight: .medium))
                    }
                    .foregroundStyle(.secondary)
                    .padding(.horizontal, 9)
                    .frame(height: 26)
                    .background(
                        RoundedRectangle(cornerRadius: 7, style: .continuous)
                            .fill(isDark ? Color.white.opacity(0.05) : Color.black.opacity(0.035))
                    )
                    .overlay(
                        RoundedRectangle(cornerRadius: 7, style: .continuous)
                            .strokeBorder(border, lineWidth: 0.7)
                    )
                }
                .buttonStyle(.plain)
            }

            if isExpanded {
                VStack(spacing: 0) {
                    ForEach(summary.files) { file in
                        Button {
                            onOpenDiff(.turn(
                                conversationId: conversationId,
                                summary: summary,
                                initialUri: file.uri
                            ))
                        } label: {
                            HStack(spacing: 7) {
                                FileTypeMicroIcon(fileName: file.fileName, size: 14)

                                VStack(alignment: .leading, spacing: 1) {
                                    Text(file.fileName)
                                        .font(.system(size: 13, weight: .medium))
                                        .foregroundStyle(.primary)
                                        .lineLimit(1)
                                    if !file.relativePath.isEmpty && file.relativePath != file.fileName {
                                        Text(file.relativePath)
                                            .font(.system(size: 11, design: .monospaced))
                                            .foregroundStyle(.tertiary)
                                            .lineLimit(1)
                                            .truncationMode(.head)
                                    }
                                }

                                Spacer(minLength: 6)

                                HStack(spacing: 4) {
                                    if file.additions > 0 {
                                        Text("+\(file.additions)")
                                            .foregroundStyle(Color(hex: 0x63984F))
                                    }
                                    if file.deletions > 0 {
                                        Text("-\(file.deletions)")
                                            .foregroundStyle(Color(hex: 0xDE5555))
                                    }
                                }
                                .font(.system(size: 11.5, weight: .semibold, design: .monospaced))
                            }
                            .padding(.horizontal, 10)
                            .padding(.vertical, 7.5)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)

                        if file.id != summary.files.last?.id {
                            Divider().opacity(0.35).padding(.leading, 30)
                        }
                    }
                }
                .background(
                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                        .fill(isDark ? Color.white.opacity(0.03) : Color.black.opacity(0.02))
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                        .strokeBorder(border, lineWidth: 0.65)
                )
                .padding(.top, 4)
                .transition(.opacity.combined(with: .move(edge: .top)))
            }
        }
    }
}

// MARK: - Bottom System Message Toolbar

private struct DesktopAssistantToolbar: View {
    let copyText: String
    let createdAt: Date
    let completedAt: Date?
    let workedDurationMs: Int?
    let modelLabel: String?

    @Environment(\.colorScheme) private var colorScheme
    @State private var copied = false

    private var timestampSummary: String? {
        guard createdAt.timeIntervalSince1970 > 1_000_000 else { return nil }
        let startLabel = DesktopTimeSeparatorRow.format(createdAt)

        let effectiveMs: Int = {
            if let ms = workedDurationMs, ms >= 1000 { return ms }
            if let end = completedAt, end > createdAt {
                return Int((end.timeIntervalSince(createdAt) * 1000.0).rounded())
            }
            return 0
        }()

        if let end = completedAt,
           end.timeIntervalSince1970 > 1_000_000,
           end.timeIntervalSince(createdAt) >= 60 {
            let cal = Calendar.current
            let endLabel = cal.isDate(createdAt, inSameDayAs: end)
                ? DesktopTimeSeparatorRow.formatShortClock(end)
                : DesktopTimeSeparatorRow.format(end)
            if effectiveMs >= 60_000 {
                return "\(startLabel) – \(endLabel) · \(WorkedForCollapsibleView.formatWorkedDuration(ms: effectiveMs))"
            }
            return "\(startLabel) – \(endLabel)"
        }

        if effectiveMs >= 15_000 {
            return "\(startLabel) · 耗时 \(WorkedForCollapsibleView.formatWorkedDuration(ms: effectiveMs))"
        }
        return startLabel
    }

    var body: some View {
        HStack(spacing: 8) {
            if !copyText.isEmpty {
                Button {
                    UIPasteboard.general.string = copyText
                    UIImpactFeedbackGenerator(style: .light).impactOccurred()
                    withAnimation(.snappy(duration: 0.18)) {
                        copied = true
                    }
                    Task {
                        try? await Task.sleep(for: .seconds(1.5))
                        withAnimation(.snappy(duration: 0.18)) {
                            copied = false
                        }
                    }
                } label: {
                    Group {
                        if copied {
                            Image(systemName: "checkmark")
                                .font(.system(size: 12.5, weight: .semibold))
                        } else {
                            AgyGlyph(kind: .copy, size: 14, weight: 1.65)
                        }
                    }
                    .foregroundStyle(copied ? LiquidGlassTheme.successText(for: colorScheme) : .secondary)
                    .frame(width: 28, height: 28)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("复制回复")

                ShareLink(item: copyText) {
                    AgyGlyph(kind: .share, size: 14, weight: 1.65)
                        .foregroundStyle(.secondary)
                        .frame(width: 28, height: 28)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("分享回复")
            }

            if let ts = timestampSummary {
                Text(ts)
                    .font(.system(size: 11.5).monospacedDigit())
                    .foregroundStyle(.tertiary)
                    .lineLimit(1)
            }

            Spacer(minLength: 6)

            if let modelLabel, !modelLabel.isEmpty {
                Text(modelLabel)
                    .font(.system(size: 11, weight: .medium))
                    .foregroundStyle(.tertiary)
                    .lineLimit(1)
            }
        }
        .padding(.top, 2)
    }
}
