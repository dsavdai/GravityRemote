import SwiftUI

/// Antigravity 官方液态玻璃视觉基座与品牌资产组件
enum LiquidGlassTheme {
    static let brandBlue = Color(red: 0.24, green: 0.49, blue: 0.96)
    static let brandCyan = Color(red: 0.22, green: 0.68, blue: 0.94)
    static let onlineGreen = Color(red: 0.18, green: 0.78, blue: 0.48)
    static let warningAmber = Color(red: 0.96, green: 0.64, blue: 0.18)
    static let dangerRed = Color(red: 0.94, green: 0.30, blue: 0.32)

    /// 深色模式下改用克制柔和的中性淡灰/银白强调色，浅色模式保持清爽 Google 品牌蓝
    static func adaptiveAccent(for colorScheme: ColorScheme) -> Color {
        colorScheme == .dark ? Color(white: 0.86) : brandBlue
    }

    static func adaptiveAccentFill(for colorScheme: ColorScheme) -> Color {
        colorScheme == .dark ? Color(white: 0.24) : brandBlue
    }

    static func adaptiveAccentSubtle(for colorScheme: ColorScheme) -> Color {
        colorScheme == .dark ? Color.white.opacity(0.11) : brandBlue.opacity(0.11)
    }

    // MARK: - 统一表面、描边与双阶可读语义色（Google × Codex × Claude Code 融合色板）

    static func cardSurface(for colorScheme: ColorScheme) -> Color {
        colorScheme == .dark ? Color(white: 0.115) : Color.white
    }

    static func cardSurfaceNested(for colorScheme: ColorScheme) -> Color {
        colorScheme == .dark ? Color.white.opacity(0.055) : Color.black.opacity(0.035)
    }

    static func cardBorder(for colorScheme: ColorScheme) -> Color {
        colorScheme == .dark ? Color.white.opacity(0.085) : Color.black.opacity(0.065)
    }

    static func neutralMetaAccent(for colorScheme: ColorScheme) -> Color {
        colorScheme == .dark ? Color(red: 0.60, green: 0.63, blue: 0.65) : Color(red: 0.37, green: 0.39, blue: 0.41)
    }

    /// 浅色模式下加深语义文字前景色以通过 WCAG AA，深色模式保持通透柔和
    static let infoBlue = Color(red: 0.23, green: 0.51, blue: 0.96)

    static func infoText(for colorScheme: ColorScheme) -> Color {
        colorScheme == .dark ? Color(red: 0.43, green: 0.66, blue: 1.0) : Color(red: 0.11, green: 0.36, blue: 0.84)
    }

    static func successText(for colorScheme: ColorScheme) -> Color {
        colorScheme == .dark ? Color(red: 0.25, green: 0.73, blue: 0.31) : Color(red: 0.075, green: 0.45, blue: 0.20)
    }

    static func warningText(for colorScheme: ColorScheme) -> Color {
        colorScheme == .dark ? Color(red: 0.96, green: 0.69, blue: 0.25) : Color(red: 0.69, green: 0.375, blue: 0.0)
    }

    static func dangerText(for colorScheme: ColorScheme) -> Color {
        colorScheme == .dark ? Color(red: 0.97, green: 0.32, blue: 0.29) : Color(red: 0.77, green: 0.13, blue: 0.12)
    }

    static func diffAddBackground(for colorScheme: ColorScheme) -> Color {
        colorScheme == .dark
            ? Color(red: 0.18, green: 0.63, blue: 0.26).opacity(0.17)
            : Color(red: 0.10, green: 0.50, blue: 0.22).opacity(0.11)
    }

    static func diffDeleteBackground(for colorScheme: ColorScheme) -> Color {
        colorScheme == .dark
            ? Color(red: 0.97, green: 0.32, blue: 0.29).opacity(0.17)
            : Color(red: 0.81, green: 0.13, blue: 0.18).opacity(0.09)
    }

    static func statusColor(for health: ConnectionHealth) -> Color {
        switch health {
        case .connected:
            return onlineGreen
        case .connecting, .reconnecting:
            return warningAmber
        case .offline:
            return dangerRed
        case .idle:
            return .secondary
        }
    }

    static func statusTextColor(for health: ConnectionHealth, colorScheme: ColorScheme) -> Color {
        switch health {
        case .connected:
            return successText(for: colorScheme)
        case .connecting, .reconnecting:
            return warningText(for: colorScheme)
        case .offline:
            return dangerText(for: colorScheme)
        case .idle:
            return .secondary
        }
    }
}

/// 统一全 App 的克制语义状态胶囊（进行中 / 已允许 / 目录缺失 / 离线等）
struct StatusBadgePill: View {
    enum Tone {
        case info
        case success
        case warning
        case danger
        case accent
        case neutral
    }

    let text: String
    var symbol: String? = nil
    var showPulseDot: Bool = false
    var tone: Tone = .neutral

    @Environment(\.colorScheme) private var colorScheme

    private var foreground: Color {
        switch tone {
        case .info: return LiquidGlassTheme.infoText(for: colorScheme)
        case .success: return LiquidGlassTheme.successText(for: colorScheme)
        case .warning: return LiquidGlassTheme.warningText(for: colorScheme)
        case .danger: return LiquidGlassTheme.dangerText(for: colorScheme)
        case .accent: return LiquidGlassTheme.adaptiveAccent(for: colorScheme)
        case .neutral: return LiquidGlassTheme.neutralMetaAccent(for: colorScheme)
        }
    }

    private var dotColor: Color {
        switch tone {
        case .info: return LiquidGlassTheme.infoBlue
        case .success: return LiquidGlassTheme.onlineGreen
        case .warning: return LiquidGlassTheme.warningAmber
        case .danger: return LiquidGlassTheme.dangerRed
        case .accent: return LiquidGlassTheme.adaptiveAccent(for: colorScheme)
        case .neutral: return .secondary
        }
    }

    private var backgroundFill: Color {
        let alpha: Double = colorScheme == .dark ? 0.16 : 0.10
        switch tone {
        case .info: return LiquidGlassTheme.infoBlue.opacity(alpha)
        case .success: return LiquidGlassTheme.onlineGreen.opacity(alpha)
        case .warning: return LiquidGlassTheme.warningAmber.opacity(alpha)
        case .danger: return LiquidGlassTheme.dangerRed.opacity(alpha)
        case .accent: return LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme)
        case .neutral: return LiquidGlassTheme.cardSurfaceNested(for: colorScheme)
        }
    }

    var body: some View {
        HStack(spacing: 4.5) {
            if showPulseDot {
                LiveStatusDot(color: dotColor, isPulsing: true)
                    .scaleEffect(0.75)
                    .frame(width: 9, height: 9)
            } else if let symbol {
                Image(systemName: symbol)
                    .font(.system(size: 10, weight: .semibold))
                    .foregroundStyle(foreground)
            }
            Text(text)
                .font(.system(size: 11.5, weight: .semibold).monospacedDigit())
                .foregroundStyle(foreground)
                .lineLimit(1)
        }
        .padding(.horizontal, 8.5)
        .padding(.vertical, 3.5)
        .background(backgroundFill, in: Capsule())
    }
}

/// 克制、透气的环境画布背景：深色采用纯中性炭黑与微弱银灰光雾（零蓝偏），浅色保持原柔和冷白
struct AmbientCanvasBackground: View {
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        ZStack {
            (colorScheme == .dark
                ? Color(red: 0.052, green: 0.052, blue: 0.058)
                : Color(red: 0.955, green: 0.962, blue: 0.978))
                .ignoresSafeArea()

            RadialGradient(
                colors: [
                    colorScheme == .dark
                        ? Color.white.opacity(0.036)
                        : LiquidGlassTheme.brandBlue.opacity(0.09),
                    .clear
                ],
                center: .topLeading,
                startRadius: 20,
                endRadius: 360
            )
            .ignoresSafeArea()

            RadialGradient(
                colors: [
                    colorScheme == .dark
                        ? Color(white: 0.82).opacity(0.024)
                        : LiquidGlassTheme.brandCyan.opacity(0.06),
                    .clear
                ],
                center: .bottomTrailing,
                startRadius: 20,
                endRadius: 380
            )
            .ignoresSafeArea()
        }
    }
}

/// 统一 GravityRemote 无白底透明彩虹三段徽标
struct AntigravityAppIconBadge: View {
    var size: CGFloat = 24

    var body: some View {
        Image("AntigravityLogo")
            .resizable()
            .interpolation(.high)
            .scaledToFit()
            .frame(width: size, height: size)
    }
}

/// 首页左上角官方 Antigravity Logo + 品牌字标
struct AntigravityBrandMark: View {
    var iconSize: CGFloat = 24
    var showWordmark: Bool = true

    var body: some View {
        HStack(spacing: 8) {
            AntigravityAppIconBadge(size: iconSize)

            if showWordmark {
                Text("GravityRemote")
                    .font(.system(size: 17, weight: .semibold, design: .default))
                    .tracking(-0.3)
                    .foregroundStyle(.primary)
            }
        }
    }
}

/// 实时状态指示点（运行/连接中带克制呼吸脉动）
struct LiveStatusDot: View {
    let color: Color
    let isPulsing: Bool

    @State private var pulse = false

    var body: some View {
        ZStack {
            if isPulsing {
                Circle()
                    .fill(color.opacity(0.35))
                    .frame(width: 14, height: 14)
                    .scaleEffect(pulse ? 1.25 : 0.75)
                    .opacity(pulse ? 0.15 : 0.7)
                    .animation(.easeInOut(duration: 1.1).repeatForever(autoreverses: true), value: pulse)
            }
            Circle()
                .fill(color)
                .frame(width: 7.5, height: 7.5)
        }
        .frame(width: 14, height: 14)
        .onAppear {
            if isPulsing { pulse = true }
        }
        .onChange(of: isPulsing) { _, active in
            pulse = active
        }
    }
}
