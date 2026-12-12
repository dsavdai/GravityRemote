import SwiftUI
import WatchKit

/// 精准继承 Antigravity 官方 Liquid Glass 色彩体系与 OLED 手表视觉规范
enum WatchTheme {
    // 1:1 复刻原版品牌与语义色
    static let brandBlue = Color(red: 0.24, green: 0.49, blue: 0.96)
    static let brandCyan = Color(red: 0.22, green: 0.68, blue: 0.94)
    static let onlineGreen = Color(red: 0.18, green: 0.78, blue: 0.48)
    static let warningAmber = Color(red: 0.96, green: 0.64, blue: 0.18)
    static let dangerRed = Color(red: 0.94, green: 0.30, blue: 0.32)
    static let energyPurple = Color(red: 0.58, green: 0.20, blue: 0.92)
    static let energyViolet = Color(red: 0.66, green: 0.33, blue: 0.97)
    static let diffAddGreen = Color(red: 0.388, green: 0.596, blue: 0.310)
    static let diffDelRed = Color(red: 0.871, green: 0.333, blue: 0.333)

    // 纯中性炭黑 OLED 层次（零蓝偏、高对比、低功耗）
    static let canvasBlack = Color.black
    static let cardSurface = Color(white: 0.115)
    static let elevatedSurface = Color(white: 0.165)
    static let userBubbleSurface = Color(red: 0.102, green: 0.106, blue: 0.125)
    static let codeBlockSurface = Color(white: 0.085)
    static let cardBorder = Color.white.opacity(0.10)
    static let subtleBorder = Color.white.opacity(0.07)
    static let accentSilver = Color(white: 0.88)

    /// 识别紧凑表盘（40mm / 41mm），自动微调字号与内边距防截断
    @MainActor
    static var isCompactWatch: Bool {
        WKInterfaceDevice.current().screenBounds.width < 185
    }

    @MainActor
    static var horizontalPadding: CGFloat {
        isCompactWatch ? 6 : 8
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

    static func paceColor(for status: String) -> Color {
        switch status.lowercased() {
        case "ok", "good":
            return onlineGreen
        case "tight", "warn", "warning":
            return warningAmber
        case "low", "exhaust", "exhausted", "critical":
            return dangerRed
        default:
            return brandBlue
        }
    }
}

/// 针对 OLED 手表节能定制的环境画布背景：纯黑基底 + 顶部极克制银灰/微蓝呼吸光雾
struct WatchAmbientBackground: View {
    var tintColor: Color = Color.white

    var body: some View {
        ZStack {
            WatchTheme.canvasBlack.ignoresSafeArea()
            RadialGradient(
                colors: [
                    tintColor.opacity(0.085),
                    .clear
                ],
                center: .top,
                startRadius: 4,
                endRadius: 135
            )
            .ignoresSafeArea()
        }
    }
}

/// 统一 GravityRemote 无白底透明彩虹三段徽标
struct WatchAppIconBadge: View {
    var size: CGFloat = 18

    var body: some View {
        Image("AntigravityLogo")
            .resizable()
            .interpolation(.high)
            .scaledToFit()
            .frame(width: size, height: size)
    }
}

/// 官方模型品牌徽标（完整复用 Gemini / Antigravity / Claude / OpenAI 品牌资产）
struct WatchOfficialModelLogo: View {
    let model: AntigravityModel
    var size: CGFloat = 15

    var body: some View {
        switch model {
        case .gemini4Neon, .gemini4Carbon, .gemini4Hydrogen:
            Image("BrandGeminiLogo")
                .resizable()
                .interpolation(.high)
                .scaledToFit()
                .frame(width: size, height: size)
        case .orchestrator:
            Image("AntigravityLogo")
                .resizable()
                .interpolation(.high)
                .scaledToFit()
                .frame(width: size, height: size)
        case .claudeOpus55, .claudeSonnet55:
            Image("BrandClaudeLogo")
                .resizable()
                .interpolation(.high)
                .scaledToFit()
                .frame(width: size, height: size)
        }
    }
}

/// 节能状态指示点：非活跃态零动画，仅在 scenePhase == .active 且运行中时克制脉动
struct WatchLiveStatusDot: View {
    let color: Color
    let isPulsing: Bool
    var size: CGFloat = 7

    @Environment(\.scenePhase) private var scenePhase
    @State private var pulse = false

    private var shouldAnimate: Bool {
        isPulsing && scenePhase == .active
    }

    var body: some View {
        ZStack {
            if shouldAnimate {
                Circle()
                    .fill(color.opacity(0.34))
                    .frame(width: size * 1.9, height: size * 1.9)
                    .scaleEffect(pulse ? 1.2 : 0.78)
                    .opacity(pulse ? 0.14 : 0.65)
                    .animation(.easeInOut(duration: 1.35).repeatForever(autoreverses: true), value: pulse)
            }
            Circle()
                .fill(color)
                .frame(width: size, height: size)
        }
        .frame(width: size * 1.9, height: size * 1.9)
        .onAppear {
            pulse = shouldAnimate
        }
        .onChange(of: shouldAnimate) { _, active in
            pulse = active
        }
    }
}

/// 统一实底微边卡片容器（与手机端数据卡视觉完全同源，避免大面积玻璃叠层导致手表掉帧）
struct WatchCardModifier: ViewModifier {
    var cornerRadius: CGFloat = 14
    var fill: Color = WatchTheme.cardSurface
    var border: Color = WatchTheme.cardBorder
    var padding: CGFloat = 10

    func body(content: Content) -> some View {
        content
            .padding(padding)
            .background(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .fill(fill)
            )
            .overlay(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .strokeBorder(border, lineWidth: 0.7)
            )
    }
}

/// 悬浮控制胶囊液态玻璃容器（克制用于交互控制胶囊与动作按钮）
struct WatchGlassCapsuleModifier: ViewModifier {
    let style: GlassMaterialPreference
    var tint: Color? = nil

    func body(content: Content) -> some View {
        if let tint {
            content
                .glassEffect(style.swiftUIGlass.tint(tint).interactive(), in: .capsule)
        } else {
            content
                .glassEffect(style.swiftUIGlass.interactive(), in: .capsule)
        }
    }
}

extension View {
    func watchCard(
        cornerRadius: CGFloat = 14,
        fill: Color = WatchTheme.cardSurface,
        border: Color = WatchTheme.cardBorder,
        padding: CGFloat = 10
    ) -> some View {
        modifier(WatchCardModifier(cornerRadius: cornerRadius, fill: fill, border: border, padding: padding))
    }

    func watchGlassCapsule(_ style: GlassMaterialPreference, tint: Color? = nil) -> some View {
        modifier(WatchGlassCapsuleModifier(style: style, tint: tint))
    }
}
