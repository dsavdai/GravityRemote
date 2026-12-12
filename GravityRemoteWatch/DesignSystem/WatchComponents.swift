import SwiftUI

// MARK: - 1. 表冠联动 Obsidian Prism 思考强度能量条（零 60Hz 常驻耗电）

/// 复刻原版蓝→紫渐变能量条，并专为 Apple Watch 改造：
/// - 支持 Digital Crown 旋转精细切档 + 左右快捷加减按钮 + 档位直点
/// - 静态零 TimelineView 空烧电量，切档瞬间给出平滑弹簧色阶与触觉卡嗒反馈
struct WatchEffortEnergyBar: View {
    @Binding var selectedEffort: ThinkingEffortLevel
    let supportedEfforts: [ThinkingEffortLevel]

    @State private var crownValue: Double = 0
    @FocusState private var isCrownFocused: Bool

    private var levels: [ThinkingEffortLevel] {
        supportedEfforts.isEmpty ? ThinkingEffortLevel.allCases : supportedEfforts
    }

    private var selectedIndex: Int {
        levels.firstIndex(of: selectedEffort) ?? max(0, levels.count - 1)
    }

    private var progress: Double {
        guard levels.count > 1 else { return 1.0 }
        return Double(selectedIndex) / Double(levels.count - 1)
    }

    private var isHighEnergy: Bool {
        selectedEffort == .high || selectedEffort == .extra
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 7) {
            HStack {
                Label("思考强度", systemImage: selectedEffort.symbolName)
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(.primary)
                Spacer()
                Text(selectedEffort.shortTitle)
                    .font(.system(size: 12, weight: .bold))
                    .foregroundStyle(accentColor(for: selectedEffort))
            }

            // 能量渐变胶囊条（点击循环 / 表冠旋转精确切档）
            GeometryReader { geo in
                let width = max(24, geo.size.width)
                let fillWidth = max(22, width * max(0.18, progress))

                ZStack(alignment: .leading) {
                    Capsule()
                        .fill(Color.white.opacity(0.12))
                        .overlay(
                            Capsule()
                                .strokeBorder(
                                    isHighEnergy ? WatchTheme.energyViolet.opacity(0.55) : Color.white.opacity(0.10),
                                    lineWidth: 0.75
                                )
                        )

                    Capsule()
                        .fill(energyGradient)
                        .frame(width: fillWidth)
                        .animation(.spring(response: 0.28, dampingFraction: 0.82), value: progress)

                    // 档位刻度点
                    HStack(spacing: 0) {
                        ForEach(Array(levels.enumerated()), id: \.element.id) { idx, _ in
                            if idx > 0 { Spacer(minLength: 0) }
                            Circle()
                                .fill(idx <= selectedIndex ? Color.white.opacity(0.85) : Color.white.opacity(0.28))
                                .frame(width: 4, height: 4)
                        }
                    }
                    .padding(.horizontal, 8)
                }
            }
            .frame(height: 18)

            // 大触控档位按钮行
            HStack(spacing: 4) {
                ForEach(levels) { level in
                    let isSelected = level == selectedEffort
                    Button {
                        select(level)
                    } label: {
                        Text(level.shortTitle)
                            .font(.system(size: 11, weight: isSelected ? .bold : .medium))
                            .foregroundStyle(isSelected ? .white : .secondary)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 5)
                            .background(
                                Capsule()
                                    .fill(isSelected ? accentColor(for: level) : Color.white.opacity(0.08))
                            )
                    }
                    .buttonStyle(.plain)
                }
            }

            Text("转动表冠或轻点切换档位")
                .font(.system(size: 10))
                .foregroundStyle(.tertiary)
        }
        .focusable(true)
        .focused($isCrownFocused)
        .digitalCrownRotation(
            $crownValue,
            from: 0,
            through: Double(max(0, levels.count - 1)),
            by: 1.0,
            sensitivity: .medium,
            isContinuous: false,
            isHapticFeedbackEnabled: true
        )
        .onAppear {
            crownValue = Double(selectedIndex)
            isCrownFocused = true
        }
        .onChange(of: crownValue) { _, newValue in
            let idx = min(max(0, Int(newValue.rounded())), levels.count - 1)
            let target = levels[idx]
            if target != selectedEffort {
                selectedEffort = target
                WatchHaptics.crownDetent()
            }
        }
        .onChange(of: selectedEffort) { _, _ in
            let target = Double(selectedIndex)
            if abs(crownValue - target) > 0.1 {
                crownValue = target
            }
        }
    }

    private func select(_ level: ThinkingEffortLevel) {
        guard level != selectedEffort else { return }
        WatchHaptics.crownDetent()
        withAnimation(.spring(response: 0.25, dampingFraction: 0.82)) {
            selectedEffort = level
        }
    }

    private var energyGradient: LinearGradient {
        if progress <= 0.35 {
            return LinearGradient(
                colors: [WatchTheme.brandBlue, WatchTheme.brandCyan],
                startPoint: .leading,
                endPoint: .trailing
            )
        } else {
            return LinearGradient(
                colors: [WatchTheme.brandBlue, WatchTheme.energyPurple, WatchTheme.energyViolet],
                startPoint: .leading,
                endPoint: .trailing
            )
        }
    }

    private func accentColor(for level: ThinkingEffortLevel) -> Color {
        switch level {
        case .extra: return WatchTheme.energyViolet
        case .high: return WatchTheme.energyPurple
        default: return WatchTheme.brandBlue
        }
    }
}

// MARK: - 2. 配额紧凑进度条（5h / 周）

struct WatchQuotaMeterRow: View {
    let label: String
    let remainingPercent: Double
    let resetText: String?
    let tint: Color

    private var clampedFraction: Double {
        min(1.0, max(0.0, remainingPercent / 100.0))
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            HStack(spacing: 4) {
                Text(label)
                    .font(.system(size: 10.5, weight: .medium))
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                Spacer(minLength: 2)
                if let resetText, !resetText.isEmpty {
                    Text(resetText)
                        .font(.system(size: 9.5, design: .rounded))
                        .monospacedDigit()
                        .foregroundStyle(.tertiary)
                        .lineLimit(1)
                }
                Text("\(Int(remainingPercent.rounded()))%")
                    .font(.system(size: 10.5, weight: .bold, design: .rounded))
                    .monospacedDigit()
                    .foregroundStyle(tint)
            }

            GeometryReader { geo in
                ZStack(alignment: .leading) {
                    Capsule()
                        .fill(Color.white.opacity(0.10))
                    Capsule()
                        .fill(tint)
                        .frame(width: max(4, geo.size.width * clampedFraction))
                }
            }
            .frame(height: 5)
        }
    }
}

// MARK: - 3. 紧凑上下文环形进度微标

struct WatchContextRingBadge: View {
    let fraction: Double
    let isCompacting: Bool

    private var clamped: Double {
        min(1.0, max(0.0, fraction))
    }

    private var ringColor: Color {
        if isCompacting { return WatchTheme.brandCyan }
        if clamped >= 0.90 { return WatchTheme.dangerRed }
        if clamped >= 0.75 { return WatchTheme.warningAmber }
        return WatchTheme.brandBlue
    }

    var body: some View {
        HStack(spacing: 4) {
            ZStack {
                Circle()
                    .stroke(Color.white.opacity(0.16), lineWidth: 2)
                Circle()
                    .trim(from: 0, to: max(0.05, clamped))
                    .stroke(ringColor, style: StrokeStyle(lineWidth: 2, lineCap: .round))
                    .rotationEffect(.degrees(-90))
            }
            .frame(width: 12, height: 12)

            Text(isCompacting ? "压缩中" : "\(Int((clamped * 100).rounded()))%")
                .font(.system(size: 10.5, weight: .semibold, design: .rounded))
                .monospacedDigit()
                .foregroundStyle(ringColor)
        }
        .padding(.horizontal, 7)
        .padding(.vertical, 3.5)
        .background(ringColor.opacity(0.14), in: Capsule())
    }
}

// MARK: - 4. 全局顶置液态玻璃轻量提示条

struct WatchFloatingBanner: View {
    let message: String
    let isError: Bool
    let glassStyle: GlassMaterialPreference

    var body: some View {
        HStack(spacing: 5) {
            Image(systemName: isError ? "exclamationmark.triangle.fill" : "checkmark.circle.fill")
                .font(.system(size: 11, weight: .semibold))
                .foregroundStyle(isError ? WatchTheme.warningAmber : WatchTheme.onlineGreen)
            Text(message)
                .font(.system(size: 11, weight: .medium))
                .foregroundStyle(.primary)
                .lineLimit(2)
                .multilineTextAlignment(.leading)
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 6)
        .watchGlassCapsule(glassStyle)
        .shadow(color: .black.opacity(0.35), radius: 6, y: 2)
        .padding(.horizontal, 6)
    }
}

// MARK: - 5. 统一空态 / 错误重试卡

struct WatchStatusPlaceholderCard: View {
    let symbol: String
    let title: String
    let subtitle: String
    var actionTitle: String? = nil
    var action: (() -> Void)? = nil

    var body: some View {
        VStack(spacing: 6) {
            Image(systemName: symbol)
                .font(.system(size: 20, weight: .medium))
                .foregroundStyle(.secondary)
            Text(title)
                .font(.system(size: 13, weight: .semibold))
                .foregroundStyle(.primary)
                .multilineTextAlignment(.center)
            Text(subtitle)
                .font(.system(size: 11))
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
            if let actionTitle, let action {
                Button {
                    WatchHaptics.tap()
                    action()
                } label: {
                    Text(actionTitle)
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(.white)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                        .background(WatchTheme.brandBlue, in: Capsule())
                }
                .buttonStyle(.plain)
                .padding(.top, 2)
            }
        }
        .frame(maxWidth: .infinity)
        .watchCard(cornerRadius: 14, padding: 12)
    }
}
