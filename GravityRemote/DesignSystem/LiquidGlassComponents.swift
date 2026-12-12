import SwiftUI
import UIKit
import ImageIO
import Charts
import PhotosUI
import UniformTypeIdentifiers

// MARK: - 1. 首页顶部品牌与状态栏（去除左上角玻璃滥用，保留清爽官方 Logo + 右侧控制胶囊）

struct WorkspaceGlassHeaderBar: View {
    let health: ConnectionHealth
    let hostLabel: String
    let glassStyle: GlassMaterialPreference
    let isLoading: Bool
    let onTapConnection: () -> Void
    let onTapReconnect: () -> Void

    @Namespace private var headerNamespace

    var body: some View {
        HStack(spacing: 10) {
            AntigravityBrandMark(iconSize: 24, showWordmark: true)
                .layoutPriority(1)
                .padding(.leading, 4)

            Spacer(minLength: 4)

            GlassEffectContainer(spacing: 6) {
                HStack(spacing: 6) {
                    Button(action: onTapConnection) {
                        HStack(spacing: 6) {
                            LiveStatusDot(
                                color: LiquidGlassTheme.statusColor(for: health),
                                isPulsing: health == .connecting || isLoading
                            )
                            Text(hostLabel)
                                .font(.system(size: 12.5, weight: .medium))
                                .lineLimit(1)
                                .truncationMode(.tail)
                                .foregroundStyle(.primary)
                        }
                        .padding(.horizontal, 11)
                        .frame(height: 34)
                    }
                    .buttonStyle(.plain)
                    .glassEffect(glassStyle.swiftUIGlass.interactive(), in: .capsule)
                    .glassEffectUnion(id: "header-controls", namespace: headerNamespace)

                    Button(action: onTapReconnect) {
                        Group {
                            if isLoading {
                                ProgressView()
                                    .controlSize(.mini)
                            } else {
                                AgyGlyph(kind: .refreshOrbit, size: 18.5, weight: 1.85)
                            }
                        }
                        .foregroundStyle(.primary)
                        .frame(width: 34, height: 34)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("刷新数据与连接")
                    .glassEffect(glassStyle.swiftUIGlass.interactive(), in: .circle)
                    .glassEffectUnion(id: "header-controls", namespace: headerNamespace)
                }
            }
        }
        .padding(.horizontal, 16)
        .padding(.top, 6)
        .padding(.bottom, 4)
    }
}

// MARK: - 1B. 官方模型品牌 Logo 视图

struct OfficialModelLogoView: View {
    let model: AntigravityModel
    var size: CGFloat = 20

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

// MARK: - 2. 1:1 复刻 Obsidian Prism Claude 像素矩阵液态玻璃思考强度滑杆

struct EffortLiquidGlassSlider: View {
    @Binding var selectedEffort: ThinkingEffortLevel
    let supportedEfforts: [ThinkingEffortLevel]
    var glassStyle: GlassMaterialPreference = .regular

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.scenePhase) private var scenePhase
    @State private var dragProgress: Double? = nil
    @State private var isDragging = false

    private var levels: [ThinkingEffortLevel] {
        supportedEfforts.isEmpty ? ThinkingEffortLevel.allCases : supportedEfforts
    }

    private var selectedIndex: Int {
        levels.firstIndex(of: selectedEffort) ?? max(0, levels.count - 1)
    }

    private var snappedProgress: Double {
        let denom = max(1, levels.count - 1)
        return Double(selectedIndex) / Double(denom)
    }

    private var currentProgress: Double {
        min(1.0, max(0.0, dragProgress ?? snappedProgress))
    }

    // Obsidian Prism Claude 滑块原版能量与行波参数（strict port of upstream-client.js）
    private let energyStart: Double = 0.0
    private let energyEnd: Double = 0.50

    private var claudeEnergy: Double {
        guard currentProgress > energyStart else { return 0 }
        return min(1.0, max(0.0, (currentProgress - energyStart) / max(0.001, 1.0 - energyStart)))
    }

    private var claudeIntensity: Double {
        let e = claudeEnergy
        guard e > 0 else { return 0 }
        return (pow(e, 1.5) * 1000.0).rounded() / 1000.0
    }

    private var claudeSpeed: Double {
        let e = claudeEnergy
        let spd = min(2.0, max(0.35, 2.0 * e))
        return spd / 2.0
    }

    // 预计算 6 行双频行波参数（_DRW）
    private static let rowWaves: [(w1: Double, s1: Double, p1: Double, w2: Double, s2: Double, p2: Double)] = {
        var rows: [(Double, Double, Double, Double, Double, Double)] = []
        for r in 0..<6 {
            let w1 = Double(3 + Int(hash01(0, r, 47) * 5.0))
            let s1 = (5.0 + 10.0 * hash01(0, r, 43)) / 6.2831853
            let p1 = hash01(0, r, 53)
            let w2 = Double(2 + Int(hash01(0, r, 61) * 4.0))
            let s2 = s1 * (w2 / w1)
            let p2 = hash01(0, r, 71)
            rows.append((w1, s1, p1, w2, s2, p2))
        }
        return rows
    }()

    // 预计算浅色模式 256 色柔紫灰 LUT（_getLightLut）
    private static let lightLut: [Color] = {
        func cl(_ v: Double, _ a: Double, _ b: Double) -> Double {
            min(b, max(a, floor(v + 0.5))) / 255.0
        }
        var out: [Color] = []
        out.reserveCapacity(256)
        for i in 0..<256 {
            let tv = Double(i >> 5) / 7.0
            let ov = -40.0 + (Double((i >> 2) & 7) / 7.0) * 96.0
            let pv = Double(i & 3) / 3.0
            let r = cl(187.0 - 32.0 * tv + ov + 12.0 * pv, 124.0, 240.0)
            let g = cl(184.0 - 46.0 * tv + (ov < 0 ? ov : ov * 1.05) + 12.0 * pv, 100.0, 232.0)
            let b = cl(206.0 + 4.0 * tv + (ov < 0 ? ov : ov * 0.65) + 8.0 * pv, 180.0, 252.0)
            out.append(Color(red: r, green: g, blue: b))
        }
        return out
    }()

    private static func hash01(_ a: Int, _ b: Int, _ c: Int) -> Double {
        let a32 = UInt32(bitPattern: Int32(truncatingIfNeeded: a))
        let b32 = UInt32(bitPattern: Int32(truncatingIfNeeded: b))
        let c32 = UInt32(bitPattern: Int32(truncatingIfNeeded: c))
        var h = a32 &* 374761393 &+ b32 &* 668265263 &+ c32 &* 1274126177
        h = (h ^ (h >> 13)) &* 1274126177
        h = h ^ (h >> 16)
        return Double(h % 100_000) / 100_000.0
    }

    private static func valueNoise(_ col: Int, _ row: Int, _ timeSec: Double, _ speed: Double, _ seed: Int) -> Double {
        let tt = timeSec * speed + hash01(col, row, seed) * 17.0
        let step = Int(floor(tt))
        let f = tt - Double(step)
        let e = f * f * (3.0 - 2.0 * f)
        let s0 = ((step % 997) + 997) % 997
        let s1 = ((s0 + 1) % 997)
        let a = hash01(col, row, s0 + seed * 11)
        let b = hash01(col, row, s1 + seed * 11)
        return a + (b - a) * e
    }

    private static func mergeMap(cols: Int, rows: Int) -> [UInt8] {
        var map = [UInt8](repeating: 0, count: cols * rows)
        for r in 0..<rows {
            for c in 0..<cols {
                let idx = r * cols + c
                if map[idx] != 0 { continue }
                let h = hash01(c, r, 91)
                if h < 0.02, c + 1 < cols, r + 1 < rows,
                   map[idx + 1] == 0, map[idx + cols] == 0, map[idx + cols + 1] == 0 {
                    map[idx] = 1
                    map[idx + 1] = 2
                    map[idx + cols] = 2
                    map[idx + cols + 1] = 2
                } else if h < 0.06, c + 1 < cols, map[idx + 1] == 0 {
                    map[idx] = 3
                    map[idx + 1] = 2
                } else if h < 0.08, r + 1 < rows, map[idx + cols] == 0 {
                    map[idx] = 4
                    map[idx + cols] = 2
                }
            }
        }
        return map
    }

    /// 对齐 Obsidian Prism Claude `valueColorFor(..., isClaude: true)` 色阶
    static func claudeValueColor(for level: ThinkingEffortLevel, in levels: [ThinkingEffortLevel], isDark: Bool) -> Color {
        let list = levels.isEmpty ? ThinkingEffortLevel.allCases : levels
        let n = list.count
        guard n > 1, let idx = list.firstIndex(of: level) else {
            return isDark ? Color(hex: 0xA78BFA) : Color(hex: 0x7C5CD6)
        }
        let lo = isDark ? Color(hex: 0x94A3B8) : Color(hex: 0x64748B)
        let mid = isDark ? Color(hex: 0xA78BFA) : Color(hex: 0x7C5CD6)
        let hi = isDark ? Color(hex: 0xC4B5FD) : Color(hex: 0x6D48C7)
        if idx == n - 1 { return hi }
        if idx == 0 { return lo }
        if n == 3 && idx == 1 { return mid }
        let t = Double(idx) / Double(max(1, n - 1))
        return mix(lo, hi, t: t)
    }

    var body: some View {
        let levelsList = levels
        let progress = currentProgress
        let intensity = claudeIntensity
        let speed = claudeSpeed
        let isDark = colorScheme == .dark
        let knobSize: CGFloat = 28

        VStack(spacing: 8) {
            GeometryReader { geo in
                let trackWidth = max(knobSize + 2, geo.size.width)
                let usableSpan = max(1, trackWidth - knobSize)
                let fillWidth = knobSize + usableSpan * progress
                let knobCenterX = knobSize * 0.5 + usableSpan * progress

                ZStack(alignment: .leading) {
                    // 1. 轨道底座（Claude 柔薰衣草外晕）
                    Capsule()
                        .fill(isDark ? Color(red: 0.50, green: 0.50, blue: 0.57).opacity(0.18) : Color(red: 0.55, green: 0.54, blue: 0.64).opacity(0.16))
                        .overlay(
                            Capsule()
                                .strokeBorder(isDark ? Color.white.opacity(0.09) : Color.black.opacity(0.07), lineWidth: 0.75)
                        )
                        .shadow(
                            color: Color(red: 0.55, green: 0.43, blue: 0.85).opacity(intensity * (isDark ? 0.38 : 0.24)),
                            radius: intensity * 10,
                            x: 0,
                            y: 0
                        )

                    // 2. Claude 渐变填充 + 6 行像素抖动矩阵流光（paintDither 1:1 复刻，严格裁剪至已填充胶囊）
                    ZStack(alignment: .leading) {
                        claudeFillGradient(for: progress)

                        if intensity > 0.01 {
                            TimelineView(.periodic(from: .now, by: isDragging ? (1.0 / 60.0) : (1.0 / 24.0))) { context in
                                let activeTime = scenePhase == .active
                                    ? context.date.timeIntervalSinceReferenceDate * speed
                                    : 0.0
                                Canvas { ctx, size in
                                    Self.paintClaudeDither(
                                        ctx: &ctx,
                                        size: size,
                                        isDark: isDark,
                                        progress: 1.0,
                                        timeSec: activeTime,
                                        intensity: intensity
                                    )
                                }
                            }
                        }
                    }
                    .frame(width: fillWidth, height: knobSize)
                    .clipShape(Capsule())

                    // 3. 离散刻度点/线（ces-ticks）
                    ForEach(Array(levelsList.enumerated()), id: \.element.id) { idx, _ in
                        let tickPct = Double(idx) / Double(max(1, levelsList.count - 1))
                        let tickX = knobSize * 0.5 + usableSpan * tickPct
                        let isCovered = progress + 0.02 >= tickPct
                        RoundedRectangle(cornerRadius: 1)
                            .fill(
                                isCovered
                                    ? (isDark ? Color.white.opacity(0.70) : Color(hex: 0x1E293B).opacity(0.38))
                                    : Color.primary.opacity(0.20)
                            )
                            .frame(width: 2, height: 8)
                            .position(x: tickX, y: knobSize * 0.5)
                    }

                    // 4. 液态玻璃圆形滑块（ces-knob）
                    Circle()
                        .fill(isDark ? Color.white.opacity(0.22) : Color(hex: 0x52617A).opacity(0.28))
                        .frame(width: knobSize, height: knobSize)
                        .glassEffect(glassStyle.swiftUIGlass.interactive(), in: .circle)
                        .overlay(
                            Circle()
                                .strokeBorder(
                                    isDark
                                        ? Color.white.opacity(isDragging ? 0.78 : 0.44)
                                        : Color.white.opacity(isDragging ? 0.85 : 0.55),
                                    lineWidth: 0.85
                                )
                        )
                        .shadow(color: Color.black.opacity(isDark ? 0.28 : 0.18), radius: 4, y: 1.5)
                        .scaleEffect(isDragging ? 1.08 : 1.0)
                        .position(x: knobCenterX, y: knobSize * 0.5)
                        .animation(.spring(response: 0.22, dampingFraction: 0.82), value: isDragging)
                }
                .contentShape(Rectangle())
                .gesture(
                    DragGesture(minimumDistance: 0)
                        .onChanged { value in
                            if !isDragging {
                                isDragging = true
                            }
                            let raw = (value.location.x - knobSize * 0.5) / usableSpan
                            let clamped = min(1.0, max(0.0, Double(raw)))
                            dragProgress = clamped
                            let nearestIdx = Int((clamped * Double(max(1, levelsList.count - 1))).rounded())
                            let targetLevel = levelsList[min(max(0, nearestIdx), levelsList.count - 1)]
                            if targetLevel != selectedEffort {
                                selectedEffort = targetLevel
                                UISelectionFeedbackGenerator().selectionChanged()
                            }
                        }
                        .onEnded { _ in
                            withAnimation(.spring(response: 0.24, dampingFraction: 0.82)) {
                                dragProgress = nil
                                isDragging = false
                            }
                        }
                )
            }
            .frame(height: knobSize)

            // 5. 档位短标签（支持单点切换，使用 Claude 档位色阶）
            HStack(spacing: 0) {
                ForEach(Array(levelsList.enumerated()), id: \.element.id) { idx, level in
                    let isSelected = level == selectedEffort
                    Button {
                        if level != selectedEffort {
                            UISelectionFeedbackGenerator().selectionChanged()
                            withAnimation(.spring(response: 0.24, dampingFraction: 0.84)) {
                                selectedEffort = level
                            }
                        }
                    } label: {
                        Text(level.shortTitle)
                            .font(.system(size: 12, weight: isSelected ? .semibold : .medium))
                            .foregroundStyle(isSelected ? Self.claudeValueColor(for: level, in: levelsList, isDark: isDark) : .secondary)
                            .frame(
                                maxWidth: .infinity,
                                alignment: idx == 0 ? .leading : (idx == levelsList.count - 1 ? .trailing : .center)
                            )
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 4)
        }
    }

    /// 1:1 复刻 Obsidian Prism `paintDither` 6 行像素矩阵与双频行波高光
    private static func paintClaudeDither(
        ctx: inout GraphicsContext,
        size: CGSize,
        isDark: Bool,
        progress: Double,
        timeSec: Double,
        intensity: Double
    ) {
        let w = Double(size.width)
        let h = Double(size.height)
        guard w > 1, h > 1, intensity > 0 else { return }

        let strength = min(1.0, max(0.0, intensity))
        let keepRatio = strength >= 1.0 ? 1.0 : (0.25 + 0.75 * strength)
        let alphaMul = 0.45 + 0.55 * strength

        // 1. 薰衣草色洗底（wash）
        let k = 1.0 - progress
        let s1 = max(0.0, min(1.0, k - 0.08))
        let s2 = max(s1, min(1.0, k + 0.18))
        let washGradient: Gradient = isDark
            ? Gradient(stops: [
                .init(color: Color(red: 112/255, green: 78/255, blue: 162/255).opacity(0), location: 0),
                .init(color: Color(red: 112/255, green: 78/255, blue: 162/255).opacity(0), location: s1),
                .init(color: Color(red: 118/255, green: 84/255, blue: 169/255).opacity(0.30 * strength), location: s2),
                .init(color: Color(red: 116/255, green: 84/255, blue: 170/255).opacity(0.75 * strength), location: 1),
            ])
            : Gradient(stops: [
                .init(color: Color(red: 142/255, green: 118/255, blue: 192/255).opacity(0), location: 0),
                .init(color: Color(red: 142/255, green: 118/255, blue: 192/255).opacity(0), location: s1),
                .init(color: Color(red: 142/255, green: 118/255, blue: 192/255).opacity(0.45 * strength), location: s2),
                .init(color: Color(red: 142/255, green: 118/255, blue: 192/255).opacity(0.95 * strength), location: 1),
            ])
        ctx.fill(
            Path(CGRect(origin: .zero, size: size)),
            with: .linearGradient(washGradient, startPoint: .zero, endPoint: CGPoint(x: size.width, y: 0))
        )

        // 2. 6 行像素矩阵抖动 + 双频行波脉冲
        let rows = 6
        let cell = max(3.0, h / Double(rows))
        let cols = Int(ceil(w / cell))
        let front = 1.0 - progress
        let lmap = isDark ? nil : mergeMap(cols: cols, rows: rows)
        let darkPurple = Color(red: 208/255, green: 192/255, blue: 246/255)
        let darkHighlight = Color(red: 220/255, green: 204/255, blue: 255/255)
        let lightHighlight = Color(red: 247/255, green: 243/255, blue: 255/255)
        let dotSize = cell * 0.72

        for col in 0..<cols {
            let x = Double(col) * cell
            let t = min(1.0, max(0.0, x / max(1.0, w)))
            let fade = min(1.0, max(0.0, (t - 0.02) / 0.48))

            for row in 0..<rows {
                if keepRatio < 1.0 && hash01(col, row, 101) > keepRatio { continue }
                let ramp = 0.92 + 0.08 * t
                let jitter = 0.25 + 0.75 * hash01(col, row, 7)
                let base = min(1.0, max(0.0, ramp * jitter)) * alphaMul
                if base < 0.05 { continue }

                let edgeJit = (hash01(col, row, 31) - 0.5) * 0.05
                if t < front + edgeJit { continue }
                let appear = (0.35 + 0.65 * min(1.0, max(0.0, (t - front - edgeJit) / 0.04))) * (isDark ? 1.0 : alphaMul)

                let rw = rowWaves[row]
                var u1 = (t * rw.w1 + timeSec * rw.s1 + rw.p1).truncatingRemainder(dividingBy: 1.0)
                if u1 < 0 { u1 += 1.0 }
                var u2 = (t * rw.w2 + timeSec * rw.s2 + rw.p2).truncatingRemainder(dividingBy: 1.0)
                if u2 < 0 { u2 += 1.0 }

                let p1 = pow(1.0 - u1, 2.6 + 3.4 * hash01(col, row, 17))
                let p2 = pow(1.0 - u2, 3.4)
                let pulse = max(p1, p2 * (0.55 + 0.45 * hash01(col, row, 19))) * 0.85
                let wAmt = min(1.0, max(0.0, pulse * (0.35 + 0.65 * t))) * (0.55 + 0.45 * hash01(col, row, 71))

                let y = Double(row) * cell

                if !isDark, let map = lmap {
                    let lt = min(1.0, max(0.0, (t - 0.05) / 0.20))
                    if lt <= 0 { continue }
                    let mv = map[row * cols + col]
                    if mv == 2 || hash01(col, row, 95) < 0.03 { continue }
                    var off = (hash01(col, row, 93) - 0.42) * (22.0 + 66.0 * t)
                    if off > 0 { off *= 1.1 }
                    let lw = cell * (mv == 3 || mv == 1 ? 2.0 : 1.0) * 0.88
                    let lh = cell * (mv == 4 || mv == 1 ? 2.0 : 1.0) * 0.88
                    let flicker = valueNoise(col, row, timeSec, 0.9, 83)
                    let density = min(1.0, max(0.0, (t - 0.12) / 0.35))
                    let presence = density > 0.9 ? 1.0 : min(1.0, max(0.0, (0.2 + 0.8 * density - flicker) / 0.2))
                    if presence <= 0.01 { continue }
                    let lAlpha = min(1.0, max(0.0, lt * appear * presence * (0.7 + 0.3 * (1.0 - flicker)) * (0.85 + 0.15 * hash01(col, row, 29))))
                    let lutIdx = (min(7, Int(t * 7.99)) << 5)
                        | (max(0, min(7, Int(((off + 40.0) / 96.0) * 7.99))) << 2)
                        | min(3, Int(pulse * 3.99))
                    ctx.fill(
                        Path(CGRect(x: x + 0.5, y: y + 0.5, width: lw, height: lh)),
                        with: .color(lightLut[lutIdx].opacity(lAlpha))
                    )
                    if wAmt > 0.03 {
                        let hiAlpha = min(1.0, (lAlpha / alphaMul) * (0.12 + 0.88 * wAmt))
                        let ins = lw * 0.14
                        ctx.fill(
                            Path(CGRect(x: x + 0.5 + ins, y: y + 0.5 + ins, width: lw - ins * 2, height: lh - ins * 2)),
                            with: .color(lightHighlight.opacity(hiAlpha))
                        )
                    }
                    continue
                }

                // 深色模式像素点阵
                let flick = valueNoise(col, row, timeSec, 1.5, 5)
                let gap = 0.6 + 0.4 * min(1.0, max(0.0, (flick - (1.0 - fade) * 0.5) / 0.3))
                let vis = min(1.0, max(0.0, (t - 0.2) / 0.18))
                let baseAlpha = 0.04 + 0.96 * vis + 0.06 * min(1.0, max(0.0, (flick - 0.5) / 0.5)) * (1.0 - vis)
                let gridAlpha = min(1.0, max(0.0, base * baseAlpha * gap * appear * 1.15 * (0.9 + 0.1 * hash01(col, row, 29))))
                if gridAlpha < 0.008 { continue }

                let rect = CGRect(x: x + 0.5, y: y + 0.5, width: dotSize, height: dotSize)
                ctx.fill(Path(rect), with: .color(darkPurple.opacity(min(1.0, gridAlpha * 0.55))))
                if wAmt > 0.03 {
                    let hiAlpha = min(1.0, (gridAlpha / alphaMul) * (0.10 + 0.72 * wAmt))
                    ctx.fill(Path(rect), with: .color(darkHighlight.opacity(hiAlpha)))
                }
            }
        }
    }

    /// 1:1 复刻 Obsidian Prism Claude `fillBackgroundFor(..., isClaude: true)`
    private func claudeFillGradient(for p: Double) -> LinearGradient {
        let mist = Color(red: 142/255, green: 118/255, blue: 192/255)
        if p <= 0.05 {
            return LinearGradient(colors: [mist.opacity(0.15), mist.opacity(0.15)], startPoint: .leading, endPoint: .trailing)
        }
        let c0 = Color(hex: 0x71717A)
        let c1 = Color(hex: 0xA78BFA)
        let c2 = Color(hex: 0x704EA2)
        let tip: Color
        if p <= energyStart + 0.0001 {
            tip = c0
        } else if p <= energyEnd + 0.0001 {
            tip = Self.mix(c0, c1, t: (p - energyStart) / max(0.001, energyEnd - energyStart))
        } else {
            tip = Self.mix(c1, c2, t: (p - energyEnd) / max(0.001, 1.0 - energyEnd))
        }
        return LinearGradient(
            colors: [mist.opacity(0.25), tip],
            startPoint: .leading,
            endPoint: .trailing
        )
    }

    private static func mix(_ c1: Color, _ c2: Color, t: Double) -> Color {
        let clamped = min(1.0, max(0.0, t))
        var r1: CGFloat = 0, g1: CGFloat = 0, b1: CGFloat = 0, a1: CGFloat = 0
        var r2: CGFloat = 0, g2: CGFloat = 0, b2: CGFloat = 0, a2: CGFloat = 0
        UIColor(c1).getRed(&r1, green: &g1, blue: &b1, alpha: &a1)
        UIColor(c2).getRed(&r2, green: &g2, blue: &b2, alpha: &a2)
        return Color(
            red: Double(r1) + (Double(r2) - Double(r1)) * clamped,
            green: Double(g1) + (Double(g2) - Double(g1)) * clamped,
            blue: Double(b1) + (Double(b2) - Double(b1)) * clamped
        )
    }
}

// MARK: - 2B. 蜂群编排器规划模型液态玻璃按钮组

struct OrchestratorPlannerGlassButtonGroup: View {
    @Binding var selectedPlanner: OrchestratorPlannerModel
    var availablePlanners: [OrchestratorPlannerModel] = OrchestratorPlannerModel.allCases
    var glassStyle: GlassMaterialPreference = .regular

    @Environment(\.colorScheme) private var colorScheme
    @Namespace private var plannerNamespace

    var body: some View {
        let planners = availablePlanners.isEmpty ? OrchestratorPlannerModel.allCases : availablePlanners
        let isDark = colorScheme == .dark
        let accent = LiquidGlassTheme.adaptiveAccent(for: colorScheme)

        VStack(alignment: .leading, spacing: 10) {
            GlassEffectContainer(spacing: 8) {
                HStack(spacing: 8) {
                    ForEach(planners) { planner in
                        let isSelected = planner == selectedPlanner
                        let selectedFg: Color = isDark ? Color(white: 0.08) : .white
                        Button {
                            if !isSelected {
                                UIImpactFeedbackGenerator(style: .light).impactOccurred()
                                withAnimation(.spring(response: 0.28, dampingFraction: 0.8)) {
                                    selectedPlanner = planner
                                }
                            }
                        } label: {
                            HStack(spacing: 5) {
                                Image(systemName: planner.symbolName)
                                    .font(.system(size: 12, weight: .semibold))
                                    .foregroundStyle(isSelected ? selectedFg : accent)
                                Text(planner.shortTitle)
                                    .font(.system(size: 13.5, weight: isSelected ? .semibold : .medium))
                                    .foregroundStyle(isSelected ? selectedFg : .primary)
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 10)
                            .contentShape(Capsule())
                        }
                        .buttonStyle(.plain)
                        .glassEffect(
                            isSelected
                                ? glassStyle.swiftUIGlass.tint(isDark ? Color(white: 0.88) : LiquidGlassTheme.brandBlue.opacity(0.82)).interactive()
                                : glassStyle.swiftUIGlass.interactive(),
                            in: .capsule
                        )
                        .glassEffectID("planner-\(planner.rawValue)", in: plannerNamespace)
                    }
                }
            }

            HStack(spacing: 6) {
                Image(systemName: "point.3.connected.trianglepath.dotted")
                    .font(.system(size: 11.5, weight: .semibold))
                    .foregroundStyle(accent)
                Text("\(selectedPlanner.subtitle) · 日常步骤协同 1H 执行")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .lineLimit(2)
            }
        }
    }
}

// MARK: - 3. 官方模型、编排器规划核与思考强度选择面板

struct ModelAndEffortSheet: View {
    @Binding var selectedModel: AntigravityModel
    @Binding var selectedEffort: ThinkingEffortLevel
    @Binding var selectedOrchestratorPlanner: OrchestratorPlannerModel
    var availablePlanners: [OrchestratorPlannerModel] = OrchestratorPlannerModel.allCases
    var glassStyle: GlassMaterialPreference = .regular

    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme
    @State private var expandedFamilies: Set<AntigravityModel.ModelFamily> = []

    private var cardBackground: Color {
        LiquidGlassTheme.cardSurface(for: colorScheme)
    }

    private var cardBorder: Color {
        LiquidGlassTheme.cardBorder(for: colorScheme)
    }

    var body: some View {
        let accent = LiquidGlassTheme.adaptiveAccent(for: colorScheme)
        NavigationStack {
            ZStack {
                AmbientCanvasBackground()

                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        // 顶部控制区：统一使用实色卡片 + 18pt 圆角，将液态玻璃视觉焦点留给 Claude 思考滑块
                        if selectedModel == .orchestrator {
                            VStack(alignment: .leading, spacing: 12) {
                                HStack {
                                    Label("编排器规划模型", systemImage: "point.3.connected.trianglepath.dotted")
                                        .font(.subheadline.weight(.semibold))
                                    Spacer()
                                    Text(selectedOrchestratorPlanner.title)
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundStyle(accent)
                                }

                                OrchestratorPlannerGlassButtonGroup(
                                    selectedPlanner: $selectedOrchestratorPlanner,
                                    availablePlanners: availablePlanners,
                                    glassStyle: glassStyle
                                )

                                Divider()
                                    .opacity(0.3)

                                HStack {
                                    Text("思考强度")
                                        .font(.subheadline.weight(.semibold))
                                    Spacer()
                                    let eff = selectedOrchestratorPlanner.clampedEffort(selectedEffort)
                                    Text(eff.fullTitle)
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundStyle(
                                            EffortLiquidGlassSlider.claudeValueColor(
                                                for: eff,
                                                in: selectedOrchestratorPlanner.supportedEfforts,
                                                isDark: colorScheme == .dark
                                            )
                                        )
                                }

                                EffortLiquidGlassSlider(
                                    selectedEffort: $selectedEffort,
                                    supportedEfforts: selectedOrchestratorPlanner.supportedEfforts,
                                    glassStyle: glassStyle
                                )
                            }
                            .padding(14)
                            .background(cardBackground, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                            .overlay(
                                RoundedRectangle(cornerRadius: 18, style: .continuous)
                                    .strokeBorder(cardBorder, lineWidth: 0.7)
                            )
                            .onChange(of: selectedOrchestratorPlanner) { _, newPlanner in
                                selectedEffort = newPlanner.clampedEffort(selectedEffort)
                            }
                        } else if selectedModel.supportsAdjustableEffort {
                            VStack(alignment: .leading, spacing: 12) {
                                HStack {
                                    Text("思考强度")
                                        .font(.subheadline.weight(.semibold))
                                    Spacer()
                                    let eff = selectedModel.clampedEffort(selectedEffort)
                                    Text(eff.fullTitle)
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundStyle(
                                            EffortLiquidGlassSlider.claudeValueColor(
                                                for: eff,
                                                in: selectedModel.supportedEfforts,
                                                isDark: colorScheme == .dark
                                            )
                                        )
                                }

                                EffortLiquidGlassSlider(
                                    selectedEffort: $selectedEffort,
                                    supportedEfforts: selectedModel.supportedEfforts,
                                    glassStyle: glassStyle
                                )
                            }
                            .padding(14)
                            .background(cardBackground, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                            .overlay(
                                RoundedRectangle(cornerRadius: 18, style: .continuous)
                                    .strokeBorder(cardBorder, lineWidth: 0.7)
                            )
                        } else {
                            HStack(spacing: 8) {
                                OfficialModelLogoView(model: selectedModel, size: 16)
                                Text("\(selectedModel.title) 采用固定均衡推理强度")
                                    .font(.footnote)
                                    .foregroundStyle(.secondary)
                            }
                            .padding(14)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(cardBackground, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                            .overlay(
                                RoundedRectangle(cornerRadius: 18, style: .continuous)
                                    .strokeBorder(cardBorder, lineWidth: 0.7)
                            )
                        }

                        // 精简双品牌选择器：Gemini、Claude（与桌面端实时在架模型对齐）
                        VStack(spacing: 0) {
                            expandableFamilySection(
                                family: .gemini,
                                logoModel: .gemini4Neon,
                                models: AntigravityModel.geminiModels
                            )

                            Divider()
                                .opacity(0.35)
                                .padding(.leading, 52)

                            expandableFamilySection(
                                family: .claude,
                                logoModel: .claudeOpus55,
                                models: AntigravityModel.claudeModels
                            )
                        }
                        .background(cardBackground, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                        .overlay(
                            RoundedRectangle(cornerRadius: 18, style: .continuous)
                                .strokeBorder(cardBorder, lineWidth: 0.7)
                        )
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 14)
                }
                .scrollEdgeEffectStyle(.soft, for: .all)
            }
            .navigationTitle("模型与思考强度")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("完成") { dismiss() }
                        .fontWeight(.semibold)
                }
            }
            .onAppear {
                if expandedFamilies.isEmpty {
                    switch selectedModel.family {
                    case .gemini:
                        expandedFamilies = [.gemini]
                    case .claude:
                        expandedFamilies = [.claude]
                    }
                }
            }
        }
        .presentationBackground(
            colorScheme == .dark
                ? Color(red: 0.052, green: 0.052, blue: 0.058)
                : Color(red: 0.955, green: 0.962, blue: 0.978)
        )
    }

    @ViewBuilder
    private func expandableFamilySection(
        family: AntigravityModel.ModelFamily,
        logoModel: AntigravityModel,
        models: [AntigravityModel]
    ) -> some View {
        let isExpanded = expandedFamilies.contains(family)
        let isFamilySelected = selectedModel.family == family

        VStack(spacing: 0) {
            Button {
                withAnimation(.spring(response: 0.28, dampingFraction: 0.85)) {
                    if isExpanded {
                        expandedFamilies.remove(family)
                    } else {
                        expandedFamilies.insert(family)
                    }
                }
            } label: {
                HStack(spacing: 12) {
                    OfficialModelLogoView(model: logoModel, size: 22)
                        .frame(width: 26)

                    Text(family.rawValue)
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(.primary)

                    Spacer()

                    if isFamilySelected && !isExpanded {
                        Text(selectedModel == .orchestrator ? "编排器 · \(selectedOrchestratorPlanner.shortTitle)" : selectedModel.shortTitle)
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }

                    Image(systemName: "chevron.right")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(.tertiary)
                        .rotationEffect(.degrees(isExpanded ? 90 : 0))
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 13.5)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            if isExpanded {
                VStack(spacing: 0) {
                    ForEach(models) { model in
                        let isSelected = model == selectedModel
                        Divider()
                            .opacity(0.25)
                            .padding(.leading, 52)

                        Button {
                            withAnimation(.spring(response: 0.28, dampingFraction: 0.82)) {
                                selectedModel = model
                                selectedEffort = model.clampedEffort(selectedEffort, orchestratorPlanner: selectedOrchestratorPlanner)
                            }
                            UIImpactFeedbackGenerator(style: .light).impactOccurred()
                        } label: {
                            HStack(spacing: 10) {
                                Text(model.title)
                                    .font(.system(size: 15, weight: isSelected ? .semibold : .regular))
                                    .foregroundStyle(.primary)

                                if model == .orchestrator {
                                    Text(selectedOrchestratorPlanner.shortTitle)
                                        .font(.system(size: 11, weight: .semibold))
                                        .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                                        .padding(.horizontal, 7)
                                        .padding(.vertical, 2)
                                        .background(LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme), in: Capsule())
                                }

                                Spacer()

                                if isSelected {
                                    Image(systemName: "checkmark")
                                        .font(.system(size: 13.5, weight: .semibold))
                                        .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                                }
                            }
                            .padding(.leading, 52)
                            .padding(.trailing, 14)
                            .padding(.vertical, 11.5)
                            .background(isSelected ? LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme).opacity(0.6) : Color.clear)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
    }
}

// MARK: - 4. 流式思考状态条（纯静态展示，不可点开）

struct ThinkingGlassCard: View {
    let isActive: Bool
    let startedAt: Date?
    let finalDurationSeconds: Double?

    var body: some View {
        HStack(spacing: 8) {
            if isActive {
                ProgressView()
                    .controlSize(.mini)
            } else {
                Image(systemName: "sparkle")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(LiquidGlassTheme.brandBlue)
            }

            thinkingTitleView
                .font(.system(size: 13, weight: .medium))
                .foregroundStyle(isActive ? .primary : .secondary)

            Spacer()
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8.5)
        .background(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .fill(isActive ? LiquidGlassTheme.brandBlue.opacity(0.08) : Color.primary.opacity(0.04))
        )
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .strokeBorder(isActive ? LiquidGlassTheme.brandBlue.opacity(0.24) : Color.primary.opacity(0.07), lineWidth: 0.6)
        )
    }

    @ViewBuilder
    private var thinkingTitleView: some View {
        if isActive, let startedAt {
            TimelineView(.periodic(from: startedAt, by: 0.2)) { context in
                let elapsed = max(0.1, context.date.timeIntervalSince(startedAt))
                Text(String(format: "正在思考 · %.1f 秒", elapsed))
            }
        } else if isActive {
            Text("正在思考…")
        } else if let finalDurationSeconds {
            Text(String(format: "已完成思考 · %.1f 秒", finalDurationSeconds))
        } else {
            Text("已完成思考")
        }
    }
}

// MARK: - 5. 工具执行状态条（纯状态一句话展示，不可点开）

struct ToolCallGlassCard: View {
    let tool: ToolCallItem
    var isMessageStreaming: Bool = true

    private var effectivelyRunning: Bool {
        tool.status == .running && isMessageStreaming
    }

    private var effectiveStatus: ToolExecutionStatus {
        (tool.status == .running && !isMessageStreaming) ? .completed : tool.status
    }

    private var statusColor: Color {
        switch effectiveStatus {
        case .running: return LiquidGlassTheme.brandBlue
        case .completed: return LiquidGlassTheme.onlineGreen
        case .failed, .rejected: return LiquidGlassTheme.dangerRed
        case .awaitingApproval: return LiquidGlassTheme.warningAmber
        }
    }

    private var statusSymbol: String {
        switch effectiveStatus {
        case .running: return "gearshape"
        case .completed: return "checkmark.circle.fill"
        case .failed: return "xmark.circle.fill"
        case .awaitingApproval: return "hand.raised.fill"
        case .rejected: return "nosign"
        }
    }

    private var statusLineText: String {
        let target: String? = {
            if let range = tool.summary.range(of: " · ") {
                let tail = String(tool.summary[range.upperBound...]).trimmingCharacters(in: .whitespacesAndNewlines)
                return tail.isEmpty ? nil : tail
            }
            return nil
        }()

        if effectiveStatus == .failed {
            return "执行失败 · \(tool.summary)"
        }
        if effectiveStatus == .rejected {
            return "已拒绝 · \(tool.summary)"
        }
        if effectiveStatus == .awaitingApproval {
            return "等待确认 · \(tool.summary)"
        }

        let lowName = tool.name.lowercased()
        let summary = tool.summary

        if lowName == "read_file" || summary.contains("代码阅读") || summary.contains("读取") {
            if let target { return effectivelyRunning ? "正在阅读 · \(target)" : "已阅读 · \(target)" }
            return effectivelyRunning ? "正在阅读代码…" : "已阅读代码"
        }
        if lowName == "edit_file" || lowName == "write_file" || summary.contains("代码编写") || summary.contains("修改") {
            if let target { return effectivelyRunning ? "正在编辑 · \(target)" : "已编辑 · \(target)" }
            return effectivelyRunning ? "正在编辑代码…" : "已编辑代码"
        }
        if lowName == "run_command" || summary.contains("终端") {
            return effectivelyRunning ? "正在执行终端命令…" : "已执行终端命令"
        }
        if lowName == "grep_search" || summary.contains("代码检索") {
            return effectivelyRunning ? "正在检索代码…" : "已检索代码"
        }
        if lowName == "find_by_name" || summary.contains("文件检索") {
            return effectivelyRunning ? "正在检索文件…" : "已检索文件"
        }
        if lowName == "list_dir" || summary.contains("目录") {
            return effectivelyRunning ? "正在浏览目录…" : "已浏览目录"
        }
        if lowName == "search_web" || summary.contains("联网") {
            return effectivelyRunning ? "正在联网检索…" : "已联网检索"
        }
        return effectivelyRunning ? "正在\(summary)…" : "已完成 · \(summary)"
    }

    var body: some View {
        HStack(spacing: 8) {
            if effectivelyRunning {
                ProgressView()
                    .controlSize(.mini)
            } else {
                Image(systemName: statusSymbol)
                    .font(.system(size: 12.5))
                    .foregroundStyle(statusColor)
            }

            Text(statusLineText)
                .font(.system(size: 13, weight: .medium))
                .foregroundStyle(effectivelyRunning ? .primary : .secondary)
                .lineLimit(1)

            Spacer(minLength: 6)

            if !effectivelyRunning, let duration = tool.durationText {
                Text(duration)
                    .font(.system(size: 11, design: .monospaced))
                    .foregroundStyle(.tertiary)
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8.5)
        .background(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .fill(Color.primary.opacity(0.04))
        )
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .strokeBorder(Color.primary.opacity(0.07), lineWidth: 0.6)
        )
    }
}

// MARK: - 6. 交互式权限审批卡片（对标 Claude Code Mobile：待审批清晰分层，已决策安静收拢）

struct ApprovalGlassCard: View {
    let approval: ApprovalRequestItem
    let glassStyle: GlassMaterialPreference
    let onDecide: (ApprovalDecision) -> Void

    @Environment(\.colorScheme) private var colorScheme
    @State private var copiedCommand = false

    private var isPending: Bool {
        approval.decision == nil
    }

    var body: some View {
        let isDark = colorScheme == .dark
        let surface = LiquidGlassTheme.cardSurface(for: colorScheme)
        let border = isPending
            ? LiquidGlassTheme.warningAmber.opacity(isDark ? 0.32 : 0.28)
            : LiquidGlassTheme.cardBorder(for: colorScheme)

        HStack(spacing: 0) {
            if isPending {
                Rectangle()
                    .fill(LiquidGlassTheme.warningAmber)
                    .frame(width: 3.5)
            }

            VStack(alignment: .leading, spacing: isPending ? 10 : 7) {
                HStack(alignment: .center, spacing: 8) {
                    Group {
                        if isPending {
                            AgyGlyph(kind: .shieldApproval, size: 16, weight: 1.75)
                        } else {
                            Image(systemName: approval.decision == .deny ? "xmark.shield" : "checkmark.shield")
                                .font(.system(size: 14.5, weight: .semibold))
                        }
                    }
                    .foregroundStyle(
                        isPending
                            ? LiquidGlassTheme.warningText(for: colorScheme)
                            : (approval.decision == .deny ? LiquidGlassTheme.dangerText(for: colorScheme) : LiquidGlassTheme.successText(for: colorScheme))
                    )

                    Text(approval.title)
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(.primary)
                        .lineLimit(2)

                    Spacer(minLength: 6)

                    if let decision = approval.decision {
                        StatusBadgePill(
                            text: decisionLabel(decision),
                            tone: decision == .deny ? .danger : .success
                        )
                    } else {
                        StatusBadgePill(text: "待确认", tone: .warning)
                    }
                }

                if !approval.detail.isEmpty {
                    Text(approval.detail)
                        .font(.system(size: 12.8))
                        .lineSpacing(3)
                        .foregroundStyle(.secondary)
                        .lineLimit(isPending ? 4 : 2)
                }

                if let cmd = approval.commandOrPath, !cmd.isEmpty {
                    HStack(alignment: .top, spacing: 8) {
                        Text("$ \(cmd)")
                            .font(.system(size: 12, design: .monospaced))
                            .foregroundStyle(.primary)
                            .lineLimit(isPending ? 4 : 2)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .textSelection(.enabled)

                        Button {
                            UIPasteboard.general.string = cmd
                            UIImpactFeedbackGenerator(style: .light).impactOccurred()
                            copiedCommand = true
                            Task {
                                try? await Task.sleep(for: .seconds(1.4))
                                copiedCommand = false
                            }
                        } label: {
                            Group {
                                if copiedCommand {
                                    Image(systemName: "checkmark")
                                        .font(.system(size: 11.5, weight: .semibold))
                                } else {
                                    AgyGlyph(kind: .copy, size: 13.5, weight: 1.65)
                                }
                            }
                            .foregroundStyle(copiedCommand ? LiquidGlassTheme.successText(for: colorScheme) : .secondary)
                                .frame(width: 24, height: 24)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("复制命令")
                    }
                    .padding(.horizontal, 10)
                    .padding(.vertical, 8)
                    .background(
                        LiquidGlassTheme.cardSurfaceNested(for: colorScheme),
                        in: RoundedRectangle(cornerRadius: 10, style: .continuous)
                    )
                }

                if isPending {
                    VStack(spacing: 8) {
                        Button {
                            UIImpactFeedbackGenerator(style: .medium).impactOccurred()
                            onDecide(.allowOnce)
                        } label: {
                            Text("允许本次")
                                .font(.system(size: 13.5, weight: .semibold))
                                .foregroundStyle(isDark ? Color(white: 0.08) : .white)
                                .frame(maxWidth: .infinity)
                                .frame(height: 36)
                                .background(
                                    isDark ? Color(white: 0.90) : LiquidGlassTheme.brandBlue,
                                    in: Capsule()
                                )
                        }
                        .buttonStyle(.plain)

                        HStack(spacing: 8) {
                            Button {
                                UIImpactFeedbackGenerator(style: .light).impactOccurred()
                                onDecide(.deny)
                            } label: {
                                Text("拒绝")
                                    .font(.system(size: 13, weight: .semibold))
                                    .foregroundStyle(LiquidGlassTheme.dangerText(for: colorScheme))
                                    .frame(maxWidth: .infinity)
                                    .frame(height: 34)
                                    .background(
                                        LiquidGlassTheme.dangerRed.opacity(isDark ? 0.14 : 0.09),
                                        in: Capsule()
                                    )
                            }
                            .buttonStyle(.plain)

                            Button {
                                UIImpactFeedbackGenerator(style: .light).impactOccurred()
                                onDecide(.allowAlways)
                            } label: {
                                Text("始终允许")
                                    .font(.system(size: 13, weight: .semibold))
                                    .foregroundStyle(.primary)
                                    .frame(maxWidth: .infinity)
                                    .frame(height: 34)
                                    .background(
                                        LiquidGlassTheme.cardSurfaceNested(for: colorScheme),
                                        in: Capsule()
                                    )
                                    .overlay(
                                        Capsule()
                                            .strokeBorder(LiquidGlassTheme.cardBorder(for: colorScheme), lineWidth: 0.7)
                                    )
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.top, 2)
                }
            }
            .padding(14)
        }
        .background(surface)
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 14, style: .continuous)
                .strokeBorder(border, lineWidth: 0.75)
        )
    }

    private func decisionLabel(_ decision: ApprovalDecision) -> String {
        switch decision {
        case .allowOnce: return "已允许本次"
        case .allowAlways: return "已始终允许"
        case .deny: return "已拒绝"
        }
    }
}

// MARK: - 7. 重写一体化饱满对齐液态玻璃输入岛（含官方模型、编排器与液态玻璃思考强度）

struct MorphingComposerBar: View {
    @Binding var text: String
    @Binding var attachments: [PendingComposerAttachment]
    @Binding var selectedModel: AntigravityModel
    @Binding var selectedEffort: ThinkingEffortLevel
    @Binding var selectedOrchestratorPlanner: OrchestratorPlannerModel
    let placeholder: String
    let isStreaming: Bool
    let glassStyle: GlassMaterialPreference
    var showContextButton: Bool = true
    var autoFocus: Bool = false
    var availablePlanners: [OrchestratorPlannerModel] = OrchestratorPlannerModel.allCases
    var telemetry: ConversationTelemetry? = nil
    var fallbackStudioOverview: StudioOverview? = nil
    var projectOptions: [ProjectSummary]? = nil
    var selectedProjectId: String? = nil
    var onSelectProject: ((String?) -> Void)? = nil
    var onInsertCompact: (() -> Void)? = nil
    let onSend: () -> Void
    let onStop: () -> Void

    @Environment(\.colorScheme) private var colorScheme
    @State private var showSlashDeck = false
    @State private var showModelSheet = false
    @State private var showContextSheet = false
    @State private var showPhotoPicker = false
    @State private var showFileImporter = false
    @State private var selectedPhotoItems: [PhotosPickerItem] = []
    @State private var isLoadingAttachment = false
    @State private var attachmentError: String?
    @State private var inputResetNonce = 0
    @State private var thumbnailCache: [UUID: UIImage] = [:]
    @FocusState private var isFocused: Bool

    private var canSend: Bool {
        !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || !attachments.isEmpty
    }

    private var showsStopAction: Bool {
        isStreaming && !canSend
    }

    private var isContextCompacting: Bool {
        telemetry?.context?.isCompacting == true
    }

    private var contextBadgeFraction: Double? {
        telemetry?.context?.usedFraction
    }

    private var contextBadgeTint: Color {
        if isContextCompacting {
            return LiquidGlassTheme.adaptiveAccent(for: colorScheme)
        }
        if let frac = contextBadgeFraction {
            if frac >= 0.90 { return LiquidGlassTheme.dangerText(for: colorScheme) }
            if frac >= 0.75 { return LiquidGlassTheme.warningText(for: colorScheme) }
            return LiquidGlassTheme.adaptiveAccent(for: colorScheme)
        }
        return .secondary
    }

    private var contextPillText: String {
        if isContextCompacting {
            return "压缩中…"
        }
        if let frac = contextBadgeFraction {
            return "\(Int((frac * 100).rounded()))%"
        }
        return "上下文"
    }

    var body: some View {
        VStack(spacing: 8) {
            if showSlashDeck {
                SlashCommandGlassDeck(glassStyle: glassStyle) { cmd in
                    let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
                    if trimmed.isEmpty || trimmed == "/" {
                        text = cmd.command
                    } else if text.hasPrefix("/") {
                        let withoutSlash = String(text.dropFirst())
                        let trimmedTail = withoutSlash.trimmingCharacters(in: .whitespaces)
                        if !trimmedTail.contains(" ") && cmd.command.lowercased().hasPrefix("/" + trimmedTail.lowercased()) {
                            text = cmd.command
                        } else {
                            text = cmd.command + trimmedTail
                        }
                    } else {
                        text = cmd.command + text
                    }
                    withAnimation(.spring(response: 0.3, dampingFraction: 0.85)) {
                        showSlashDeck = false
                    }
                    isFocused = true
                }
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }

            // 饱满一体化液态玻璃输入盒（精准垂直/水平对齐）
            VStack(spacing: 8) {
                if !attachments.isEmpty || isLoadingAttachment {
                    pendingAttachmentsStrip
                }

                if let attachmentError {
                    HStack(spacing: 6) {
                        Image(systemName: "exclamationmark.circle.fill")
                            .font(.system(size: 11.5))
                            .foregroundStyle(LiquidGlassTheme.warningAmber)
                        Text(attachmentError)
                            .font(.system(size: 11.5))
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                        Spacer()
                        Button {
                            self.attachmentError = nil
                        } label: {
                            Image(systemName: "xmark")
                                .font(.system(size: 10, weight: .semibold))
                                .foregroundStyle(.tertiary)
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(.horizontal, 6)
                }

                // 输入主行（对标 Codex / Claude Code 手机端：输入框独占 100% 宽度，长提示词更舒展）
                TextField(placeholder, text: $text, axis: .vertical)
                    .id(inputResetNonce)
                    .font(.system(size: 15.8))
                    .lineLimit(1...6)
                    .focused($isFocused)
                    .padding(.horizontal, 4)
                    .padding(.top, 4)
                    .padding(.bottom, 2)
                    .frame(minHeight: 34, alignment: .leading)
                    .onChange(of: text) { _, newValue in
                        if newValue == "/" && !showSlashDeck {
                            withAnimation(.spring(response: 0.3, dampingFraction: 0.85)) {
                                showSlashDeck = true
                            }
                        }
                    }

                // 下排工具栏：左侧工具与配置胶囊 + 最右侧发送/停止圆钮，左右边界严丝合缝对齐
                HStack(spacing: 5) {
                    Menu {
                        Button {
                            showPhotoPicker = true
                        } label: {
                            Label("相册图片", systemImage: "photo.on.rectangle.angled")
                        }
                        Button {
                            showFileImporter = true
                        } label: {
                            Label("选取文件", systemImage: "doc.badge.plus")
                        }
                    } label: {
                        AgyGlyph(kind: .plus, size: 15, weight: 1.95)
                            .foregroundStyle(attachments.isEmpty ? .secondary : LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                            .frame(width: 29, height: 29)
                            .background(Color.primary.opacity(0.06), in: Circle())
                            .contentShape(Circle())
                    }
                    .buttonStyle(.plain)
                    .fixedSize()
                    .accessibilityLabel("上传图片或文件")

                    Button {
                        withAnimation(.spring(response: 0.3, dampingFraction: 0.85)) {
                            showSlashDeck.toggle()
                        }
                    } label: {
                        AgyGlyph(kind: showSlashDeck ? .close : .slashCommand, size: showSlashDeck ? 13.5 : 15, weight: 1.95)
                        .foregroundStyle(showSlashDeck ? LiquidGlassTheme.adaptiveAccent(for: colorScheme) : .secondary)
                        .frame(width: 29, height: 29)
                        .background(
                            showSlashDeck ? LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme) : Color.primary.opacity(0.06),
                            in: Circle()
                        )
                        .contentShape(Circle())
                    }
                    .buttonStyle(.plain)
                    .fixedSize()
                    .accessibilityLabel("快捷指令")

                    if let projectOptions, let onSelectProject {
                        let selectedProject = selectedProjectId.flatMap { pid in projectOptions.first(where: { $0.id == pid }) }
                        let projectLabel = selectedProject?.name ?? "全局"
                        Menu {
                            Button {
                                onSelectProject(nil)
                            } label: {
                                HStack {
                                    Label("全局工作区", systemImage: "globe")
                                    if selectedProjectId == nil {
                                        Image(systemName: "checkmark")
                                    }
                                }
                            }

                            let realProjects = projectOptions.filter { !$0.isGlobal && !$0.isSidecar && !$0.archived }
                            if !realProjects.isEmpty {
                                Divider()
                                ForEach(realProjects) { proj in
                                    Button {
                                        onSelectProject(proj.id)
                                    } label: {
                                        HStack {
                                            Label(proj.name, systemImage: "folder")
                                            if selectedProjectId == proj.id {
                                                Image(systemName: "checkmark")
                                            }
                                        }
                                    }
                                }
                            }
                        } label: {
                            HStack(spacing: 3.5) {
                                if selectedProject != nil {
                                    AgyGlyph(kind: .workspaceFolder, size: 13, weight: 1.75)
                                        .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                                        .fixedSize()
                                }
                                Text(projectLabel)
                                    .font(.system(size: 12, weight: .medium))
                                    .foregroundStyle(selectedProject == nil ? .secondary : .primary)
                                    .lineLimit(1)
                                    .truncationMode(.tail)
                                    .fixedSize(horizontal: selectedProject == nil, vertical: false)
                                    .frame(maxWidth: selectedProject == nil ? nil : 72, alignment: .leading)
                                Image(systemName: "chevron.up.chevron.down")
                                    .font(.system(size: 8, weight: .semibold))
                                    .foregroundStyle(.tertiary)
                                    .fixedSize()
                            }
                            .padding(.horizontal, selectedProject == nil ? 9.5 : 8.5)
                            .frame(height: 29)
                            .background(
                                selectedProject == nil ? Color.primary.opacity(0.06) : LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme),
                                in: Capsule()
                            )
                        }
                        .buttonStyle(.plain)
                        .fixedSize(horizontal: true, vertical: false)
                        .layoutPriority(2)
                    }

                    Button {
                        showModelSheet = true
                    } label: {
                        HStack(spacing: 4) {
                            OfficialModelLogoView(model: selectedModel, size: 13.5)
                                .fixedSize()

                            Text(selectedModel == .orchestrator && projectOptions != nil ? "编排" : selectedModel.shortTitle)
                                .font(.system(size: 12, weight: .medium))
                                .foregroundStyle(.primary)
                                .lineLimit(1)
                                .truncationMode(.tail)

                            if selectedModel == .orchestrator {
                                Text("·")
                                    .foregroundStyle(.tertiary)
                                    .fixedSize()
                                Text("\(selectedOrchestratorPlanner.shortTitle)·\(selectedOrchestratorPlanner.clampedEffort(selectedEffort).shortTitle)")
                                    .font(.system(size: 11.5, weight: .semibold))
                                    .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                                    .lineLimit(1)
                                    .fixedSize()
                            } else if selectedModel.supportsAdjustableEffort {
                                Text("·")
                                    .foregroundStyle(.tertiary)
                                    .fixedSize()
                                Text(selectedModel.clampedEffort(selectedEffort).shortTitle)
                                    .font(.system(size: 11.5, weight: .semibold))
                                    .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                                    .lineLimit(1)
                                    .fixedSize()
                            }

                            Image(systemName: "chevron.up.chevron.down")
                                .font(.system(size: 8.5, weight: .semibold))
                                .foregroundStyle(.tertiary)
                                .fixedSize()
                        }
                        .padding(.horizontal, 8.5)
                        .frame(height: 29)
                        .background(Color.primary.opacity(0.06), in: Capsule())
                    }
                    .buttonStyle(.plain)
                    .layoutPriority(1)

                    if showContextButton {
                        Button {
                            showContextSheet = true
                        } label: {
                            HStack(spacing: 4) {
                                if isContextCompacting {
                                    ProgressView()
                                        .controlSize(.mini)
                                        .scaleEffect(0.75)
                                        .frame(width: 12, height: 12)
                                } else if let frac = contextBadgeFraction {
                                    ZStack {
                                        Circle()
                                            .stroke(Color.primary.opacity(0.14), lineWidth: 2)
                                        Circle()
                                            .trim(from: 0, to: CGFloat(min(1, max(0, frac))))
                                            .stroke(contextBadgeTint, style: StrokeStyle(lineWidth: 2, lineCap: .round))
                                            .rotationEffect(.degrees(-90))
                                    }
                                    .frame(width: 12, height: 12)
                                } else {
                                    AgyGlyph(kind: .contextGauge, size: 13, weight: 1.75)
                                        .foregroundStyle(contextBadgeTint)
                                }

                                Text(contextPillText)
                                    .font(.system(size: 11.5, weight: .medium).monospacedDigit())
                                    .foregroundStyle((isContextCompacting || contextBadgeFraction != nil) ? contextBadgeTint : .secondary)
                                    .lineLimit(1)
                            }
                            .padding(.horizontal, 8)
                            .frame(height: 29)
                            .background(Color.primary.opacity(0.06), in: Capsule())
                        }
                        .buttonStyle(.plain)
                        .fixedSize()
                    }

                    Spacer(minLength: 2)

                    Button {
                        if showsStopAction {
                            onStop()
                        } else {
                            triggerSendSafely()
                        }
                    } label: {
                        let isDark = colorScheme == .dark
                        let sendFill: Color = showsStopAction
                            ? LiquidGlassTheme.dangerRed
                            : (canSend ? (isDark ? Color(white: 0.90) : LiquidGlassTheme.brandBlue) : Color.primary.opacity(0.08))
                        let sendFg: Color = showsStopAction
                            ? Color.white
                            : (canSend ? (isDark ? Color(white: 0.08) : Color.white) : Color.secondary.opacity(0.55))
                        AgyGlyph(
                            kind: showsStopAction ? .stopSquare : .sendArrow,
                            size: showsStopAction ? 14.5 : 15.5,
                            weight: 2.05,
                            filled: showsStopAction
                        )
                            .foregroundStyle(sendFg)
                            .frame(width: 31, height: 31)
                            .background(Circle().fill(sendFill))
                            .contentShape(Circle())
                    }
                    .buttonStyle(.plain)
                    .disabled(!showsStopAction && !canSend)
                    .fixedSize()
                    .accessibilityLabel(showsStopAction ? "停止生成" : "发送消息")
                }
            }
            .padding(.horizontal, 12)
            .padding(.top, 10)
            .padding(.bottom, 10)
            .glassEffect(glassStyle.swiftUIGlass, in: .rect(cornerRadius: 24))
            .overlay(
                RoundedRectangle(cornerRadius: 24, style: .continuous)
                    .strokeBorder(
                        colorScheme == .dark ? Color.white.opacity(0.06) : Color.black.opacity(0.06),
                        lineWidth: 0.5
                    )
                    .allowsHitTesting(false)
            )
        }
        .padding(.horizontal, 12)
        .padding(.bottom, 10)
        .padding(.top, 4)
        .onAppear {
            if autoFocus {
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.18) {
                    isFocused = true
                }
            }
        }
        .sheet(isPresented: $showModelSheet) {
            ModelAndEffortSheet(
                selectedModel: $selectedModel,
                selectedEffort: $selectedEffort,
                selectedOrchestratorPlanner: $selectedOrchestratorPlanner,
                availablePlanners: availablePlanners,
                glassStyle: glassStyle
            )
            .presentationDetents([.medium, .large])
        }
        .sheet(isPresented: $showContextSheet) {
            ContextTelemetrySheet(
                telemetry: telemetry,
                studioOverview: fallbackStudioOverview,
                onCompact: onInsertCompact
            )
            .presentationDetents([.medium, .large])
        }
        .photosPicker(
            isPresented: $showPhotoPicker,
            selection: $selectedPhotoItems,
            maxSelectionCount: 6,
            matching: .images
        )
        .onChange(of: selectedPhotoItems) { _, items in
            guard !items.isEmpty else { return }
            let picked = items
            selectedPhotoItems = []
            Task {
                await importPickedPhotos(picked)
            }
        }
        .onChange(of: attachments.map(\.id), initial: true) { _, activeIds in
            let idSet = Set(activeIds)
            for key in Array(thumbnailCache.keys) where !idSet.contains(key) {
                thumbnailCache.removeValue(forKey: key)
            }
            let missingImages = attachments.filter { $0.isImage && thumbnailCache[$0.id] == nil }
            guard !missingImages.isEmpty else { return }
            Task {
                for item in missingImages {
                    let data = item.data
                    let id = item.id
                    let thumb = await Task.detached(priority: .utility) {
                        Self.makeDownsampledThumbnail(from: data, maxPixelSize: 160)
                    }.value
                    if let thumb, attachments.contains(where: { $0.id == id }) {
                        thumbnailCache[id] = thumb
                    }
                }
            }
        }
        .fileImporter(
            isPresented: $showFileImporter,
            allowedContentTypes: [.item],
            allowsMultipleSelection: true
        ) { result in
            switch result {
            case .success(let urls):
                Task {
                    await importPickedFiles(urls)
                }
            case .failure(let error):
                attachmentError = "读取文件失败：\(error.localizedDescription)"
            }
        }
    }

    private var pendingAttachmentsStrip: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(attachments) { item in
                    ZStack(alignment: .topTrailing) {
                        if item.isImage {
                            Group {
                                if let thumb = thumbnailCache[item.id] {
                                    Image(uiImage: thumb)
                                        .resizable()
                                        .scaledToFill()
                                } else {
                                    ZStack {
                                        Color.primary.opacity(0.06)
                                        Image(systemName: "photo")
                                            .font(.system(size: 16))
                                            .foregroundStyle(.secondary)
                                    }
                                }
                            }
                            .frame(width: 52, height: 52)
                            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                            .overlay(
                                RoundedRectangle(cornerRadius: 10, style: .continuous)
                                    .strokeBorder(Color.primary.opacity(0.10), lineWidth: 0.7)
                            )
                        } else {
                            HStack(spacing: 6) {
                                FileTypeMicroIcon(fileName: item.fileName, size: 16)
                                VStack(alignment: .leading, spacing: 1) {
                                    Text(item.fileName)
                                        .font(.system(size: 12, weight: .medium))
                                        .foregroundStyle(.primary)
                                        .lineLimit(1)
                                        .frame(maxWidth: 118, alignment: .leading)
                                    Text(item.sizeText)
                                        .font(.system(size: 10.5))
                                        .foregroundStyle(.secondary)
                                }
                            }
                            .padding(.horizontal, 9)
                            .padding(.vertical, 8)
                            .frame(height: 52)
                            .background(Color.primary.opacity(0.055), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                            .overlay(
                                RoundedRectangle(cornerRadius: 10, style: .continuous)
                                    .strokeBorder(Color.primary.opacity(0.09), lineWidth: 0.7)
                            )
                        }

                        Button {
                            withAnimation(.snappy(duration: 0.18)) {
                                attachments.removeAll { $0.id == item.id }
                                thumbnailCache.removeValue(forKey: item.id)
                            }
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .font(.system(size: 16))
                                .foregroundStyle(.white, Color.black.opacity(0.72))
                                .frame(width: 22, height: 22)
                                .contentShape(Circle())
                        }
                        .buttonStyle(.plain)
                        .offset(x: 7, y: -7)
                    }
                    .padding(.top, 5)
                    .padding(.trailing, 4)
                }

                if isLoadingAttachment {
                    HStack(spacing: 5) {
                        ProgressView()
                            .controlSize(.mini)
                        Text("读取中…")
                            .font(.system(size: 11.5))
                            .foregroundStyle(.secondary)
                    }
                    .padding(.horizontal, 10)
                    .frame(height: 52)
                    .background(Color.primary.opacity(0.04), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                    .padding(.top, 5)
                }
            }
            .padding(.horizontal, 4)
        }
    }

    /// 彻底解决 iOS 中文/语音输入法 markedText 在点击发送后回写残留的问题
    private func triggerSendSafely() {
        guard canSend else { return }
        attachmentError = nil
        isFocused = false
        onSend()
        text = ""
        inputResetNonce &+= 1
        Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(30))
            if !text.isEmpty {
                text = ""
                inputResetNonce &+= 1
            }
        }
    }

    @MainActor
    private func importPickedPhotos(_ items: [PhotosPickerItem]) async {
        isLoadingAttachment = true
        attachmentError = nil
        defer { isLoadingAttachment = false }

        let maxBytes = 18 * 1024 * 1024
        let stamp = Int(Date().timeIntervalSince1970)
        for (idx, item) in items.enumerated() {
            if attachments.count >= 8 {
                attachmentError = "单次最多附带 8 个文件或图片"
                break
            }
            guard let rawData = try? await item.loadTransferable(type: Data.self), !rawData.isEmpty else {
                continue
            }
            if rawData.count > maxBytes {
                attachmentError = "图片超过 18MB 上限"
                continue
            }
            let processed: (data: Data, didConvertToJPEG: Bool, thumb: UIImage?) = await Task.detached(priority: .userInitiated) {
                let compressed = Self.compressImageDataIfNeeded(rawData)
                let thumb = Self.makeDownsampledThumbnail(from: compressed.data, maxPixelSize: 160)
                return (compressed.data, compressed.didConvertToJPEG, thumb)
            }.value
            if processed.data.count > maxBytes {
                attachmentError = "图片超过 18MB 上限"
                continue
            }
            let fname = processed.didConvertToJPEG ? "photo_\(stamp)_\(idx + 1).jpg" : "photo_\(stamp)_\(idx + 1).img"
            let mime = processed.didConvertToJPEG ? "image/jpeg" : "application/octet-stream"
            let att = PendingComposerAttachment(
                fileName: fname,
                mimeType: mime,
                data: processed.data,
                isImage: true
            )
            if let thumb = processed.thumb {
                thumbnailCache[att.id] = thumb
            }
            attachments.append(att)
        }
    }

    @MainActor
    private func importPickedFiles(_ urls: [URL]) async {
        isLoadingAttachment = true
        attachmentError = nil
        defer { isLoadingAttachment = false }

        let maxBytes = 18 * 1024 * 1024
        for url in urls {
            if attachments.count >= 8 {
                attachmentError = "单次最多附带 8 个文件或图片"
                break
            }
            let result: Result<(attachment: PendingComposerAttachment, thumbnail: UIImage?), FileImportError> = await Task.detached(priority: .userInitiated) {
                let accessed = url.startAccessingSecurityScopedResource()
                defer { if accessed { url.stopAccessingSecurityScopedResource() } }
                let originalName = url.lastPathComponent
                do {
                    // 先查文件元数据大小，超限直接拦截避免把超大文件整份读入内存
                    if let values = try? url.resourceValues(forKeys: [.fileSizeKey]),
                       let fileSize = values.fileSize,
                       fileSize > maxBytes {
                        return .failure(.tooLarge(originalName))
                    }
                    let rawData = try Data(contentsOf: url)
                    if rawData.count > maxBytes {
                        return .failure(.tooLarge(originalName))
                    }
                    let ext = url.pathExtension.lowercased()
                    let utType = UTType(filenameExtension: ext)
                    var mime = utType?.preferredMIMEType ?? "application/octet-stream"
                    let isImage = utType?.conforms(to: .image) == true || mime.hasPrefix("image/")
                    var finalName = originalName
                    var finalData = rawData
                    var thumb: UIImage? = nil
                    if isImage {
                        let compressed = Self.compressImageDataIfNeeded(rawData)
                        finalData = compressed.data
                        if compressed.didConvertToJPEG {
                            mime = "image/jpeg"
                            let stem = (originalName as NSString).deletingPathExtension
                            finalName = stem.isEmpty ? "image.jpg" : "\(stem).jpg"
                        }
                        thumb = Self.makeDownsampledThumbnail(from: finalData, maxPixelSize: 160)
                    }
                    let att = PendingComposerAttachment(
                        fileName: finalName,
                        mimeType: mime,
                        data: finalData,
                        isImage: isImage
                    )
                    return .success((att, thumb))
                } catch {
                    return .failure(.readFailed(originalName))
                }
            }.value

            switch result {
            case .success(let pair):
                if let thumb = pair.thumbnail {
                    thumbnailCache[pair.attachment.id] = thumb
                }
                attachments.append(pair.attachment)
            case .failure(.tooLarge(let name)):
                attachmentError = "「\(name)」超过 18MB 上限"
            case .failure(.readFailed(let name)):
                attachmentError = "无法读取「\(name)」"
            }
        }
    }

    private enum FileImportError: Error, Sendable {
        case tooLarge(String)
        case readFailed(String)
    }

    nonisolated private static func makeDownsampledThumbnail(from data: Data, maxPixelSize: CGFloat) -> UIImage? {
        let cfData = data as CFData
        guard let source = CGImageSourceCreateWithData(cfData, nil) else {
            return UIImage(data: data)
        }
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: maxPixelSize
        ]
        guard let cgImage = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else {
            return UIImage(data: data)
        }
        return UIImage(cgImage: cgImage)
    }

    nonisolated private static func compressImageDataIfNeeded(_ data: Data) -> (data: Data, didConvertToJPEG: Bool) {
        guard let image = UIImage(data: data) else { return (data, false) }
        let maxSide: CGFloat = 2048
        let size = image.size
        var targetImage = image
        if max(size.width, size.height) > maxSide {
            let scale = maxSide / max(size.width, size.height)
            let newSize = CGSize(width: floor(size.width * scale), height: floor(size.height * scale))
            let renderer = UIGraphicsImageRenderer(size: newSize)
            targetImage = renderer.image { _ in
                image.draw(in: CGRect(origin: .zero, size: newSize))
            }
        }
        if let jpeg = targetImage.jpegData(compressionQuality: 0.85) {
            return (jpeg, true)
        }
        return (data, false)
    }
}

// MARK: - 7B. 上下文窗口、缓存占用与吞吐速率遥测面板

struct ContextTelemetrySheet: View {
    let telemetry: ConversationTelemetry?
    let studioOverview: StudioOverview?
    var onCompact: (() -> Void)? = nil

    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme

    private var surfaceColor: Color {
        colorScheme == .dark ? Color(white: 0.115) : Color.white
    }

    private var borderColor: Color {
        colorScheme == .dark ? Color.white.opacity(0.08) : Color.black.opacity(0.06)
    }

    var body: some View {
        NavigationStack {
            ZStack {
                AmbientCanvasBackground()

                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        if let tel = telemetry {
                            contextCard(tel)
                            cacheCard(tel)
                            throughputCard(tel)
                        } else if let overview = studioOverview {
                            globalSummaryCard(overview)
                        } else {
                            ContentUnavailableView(
                                "暂无上下文与速率数据",
                                systemImage: "gauge.with.dots.needle.33percent",
                                description: Text("向会话发送消息或连接桌面主机后，此处将实时显示上下文窗口占用、缓存命中率与输出速率。")
                            )
                            .padding(.top, 40)
                        }
                    }
                    .padding(16)
                }
                .scrollEdgeEffectStyle(.soft, for: .all)
            }
            .navigationTitle("上下文与性能指标")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("完成") { dismiss() }
                        .fontWeight(.semibold)
                }
            }
        }
    }

    @ViewBuilder
    private func contextCard(_ tel: ConversationTelemetry) -> some View {
        if let ctx = tel.context {
            let pct = Int((ctx.usedFraction * 100).rounded())
            let accent = LiquidGlassTheme.adaptiveAccent(for: colorScheme)
            let barTint: Color = ctx.usedFraction >= 0.90
                ? LiquidGlassTheme.dangerRed
                : (ctx.usedFraction >= 0.75 ? LiquidGlassTheme.warningAmber : accent)
            let textTint: Color = ctx.usedFraction >= 0.90
                ? LiquidGlassTheme.dangerText(for: colorScheme)
                : (ctx.usedFraction >= 0.75 ? LiquidGlassTheme.warningText(for: colorScheme) : accent)

            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 6) {
                    Label("上下文窗口占用", systemImage: "rectangle.compress.vertical")
                        .font(.system(size: 14.5, weight: .semibold))

                    if ctx.isCompacting {
                        HStack(spacing: 4) {
                            ProgressView()
                                .controlSize(.mini)
                                .scaleEffect(0.75)
                            Text("正在压缩…")
                                .font(.system(size: 11, weight: .semibold))
                        }
                        .foregroundStyle(accent)
                        .padding(.horizontal, 7)
                        .padding(.vertical, 2.5)
                        .background(LiquidGlassTheme.adaptiveAccentSubtle(for: colorScheme), in: Capsule())
                    } else if ctx.compacted || ctx.compactionCount > 0 {
                        let badgeTitle = ctx.compactionCount > 1 ? "已压缩 ×\(ctx.compactionCount)" : "已压缩"
                        StatusBadgePill(
                            text: badgeTitle,
                            symbol: "arrow.down.right.and.arrow.up.left",
                            tone: .success
                        )
                    }

                    Spacer()
                    Text("\(pct)%")
                        .font(.system(size: 16, weight: .bold, design: .rounded).monospacedDigit())
                        .foregroundStyle(textTint)
                }

                GeometryReader { geo in
                    ZStack(alignment: .leading) {
                        Capsule().fill(Color.primary.opacity(0.08))
                        Capsule()
                            .fill(barTint)
                            .frame(width: max(6, geo.size.width * min(1, max(0, ctx.usedFraction))))
                    }
                }
                .frame(height: 8)

                HStack {
                    Text(ctx.estimatedAfterCompaction ? "估算已用 \(TokenNumberFormatter.chinese(ctx.usedTokens))" : "已用 \(TokenNumberFormatter.chinese(ctx.usedTokens))")
                    Spacer()
                    Text("剩余 \(TokenNumberFormatter.chinese(ctx.remainingTokens)) / \(TokenNumberFormatter.chinese(ctx.maxTokens))")
                }
                .font(.caption)
                .foregroundStyle(.secondary)

                if !ctx.breakdown.isEmpty {
                    Divider().opacity(0.35)
                    VStack(spacing: 7) {
                        ForEach(ctx.breakdown.prefix(6)) { item in
                            HStack(spacing: 8) {
                                Text(item.label)
                                    .font(.caption)
                                    .foregroundStyle(.primary)
                                Spacer()
                                Text(TokenNumberFormatter.chinese(item.tokens))
                                    .font(.caption.monospacedDigit())
                                    .foregroundStyle(.secondary)
                                Text(String(format: "%.1f%%", item.share * 100))
                                    .font(.caption2.monospacedDigit())
                                    .foregroundStyle(.tertiary)
                                    .frame(width: 44, alignment: .trailing)
                            }
                        }
                    }
                }

                if let onCompact {
                    Button {
                        dismiss()
                        onCompact()
                    } label: {
                        Label("填入 /compact 压缩上下文", systemImage: "arrow.down.right.and.arrow.up.left")
                            .font(.system(size: 13, weight: .semibold))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 8)
                    }
                    .buttonStyle(.bordered)
                    .tint(LiquidGlassTheme.adaptiveAccent(for: colorScheme))
                }
            }
            .padding(14)
            .background(surfaceColor, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(borderColor, lineWidth: 0.7))
        }
    }

    private func cacheCard(_ tel: ConversationTelemetry) -> some View {
        let hitText = tel.cache.hitRate.map { String(format: "%.1f%%", $0 * 100) } ?? "—"
        return VStack(alignment: .leading, spacing: 10) {
            HStack {
                Label("提示词缓存", systemImage: "bolt.shield")
                    .font(.system(size: 14.5, weight: .semibold))
                Spacer()
                Text(hitText)
                    .font(.system(size: 16, weight: .bold, design: .rounded).monospacedDigit())
                    .foregroundStyle(LiquidGlassTheme.successText(for: colorScheme))
            }

            LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 8) {
                metricBox(title: "缓存命中读取", value: TokenNumberFormatter.chinese(tel.cache.cacheReadTokens))
                metricBox(title: "未缓存输入", value: TokenNumberFormatter.chinese(tel.cache.uncachedInputTokens))
                metricBox(title: "响应输出", value: TokenNumberFormatter.chinese(tel.cache.responseOutputTokens))
                metricBox(title: "思考输出", value: TokenNumberFormatter.chinese(tel.cache.thinkingOutputTokens))
            }
        }
        .padding(14)
        .background(surfaceColor, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(borderColor, lineWidth: 0.7))
    }

    private func throughputCard(_ tel: ConversationTelemetry) -> some View {
        let avgText = tel.throughput.avgTps.map { String(format: "%.1f tok/s", $0) } ?? "—"
        let latestText = tel.throughput.latestTps.map { String(format: "%.1f tok/s", $0) } ?? "—"
        let peakText = tel.throughput.peakTps.map { String(format: "%.1f tok/s", $0) } ?? "—"
        let ttftText = tel.throughput.avgTtftSeconds.map { String(format: "%.2f 秒", $0) } ?? "—"

        return VStack(alignment: .leading, spacing: 10) {
            HStack {
                Label("模型吞吐速率", systemImage: "speedometer")
                    .font(.system(size: 14.5, weight: .semibold))
                Spacer()
                Text("\(tel.requests) 次请求")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }

            LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 8) {
                metricBox(title: "平均速率", value: avgText)
                metricBox(title: "最近一次", value: latestText)
                metricBox(title: "峰值速率", value: peakText)
                metricBox(title: "平均首字延迟", value: ttftText)
            }

            if !tel.throughput.recentTps.isEmpty {
                Chart {
                    ForEach(Array(tel.throughput.recentTps.enumerated()), id: \.offset) { idx, tps in
                        BarMark(
                            x: .value("轮次", idx + 1),
                            y: .value("速率", tps)
                        )
                        .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme).gradient)
                        .cornerRadius(3)
                    }
                }
                .chartXAxis(.hidden)
                .chartYAxis {
                    AxisMarks(position: .leading) { val in
                        AxisGridLine().foregroundStyle(Color.primary.opacity(0.06))
                        if let d = val.as(Double.self) {
                            AxisValueLabel("\(Int(d))").font(.caption2)
                        }
                    }
                }
                .frame(height: 95)
                .padding(.top, 4)
            }
        }
        .padding(14)
        .background(surfaceColor, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(borderColor, lineWidth: 0.7))
    }

    private func globalSummaryCard(_ overview: StudioOverview) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label("工作台缓存与用量概览", systemImage: "bolt.shield")
                    .font(.system(size: 14.5, weight: .semibold))
                Spacer()
                Text(overview.totalInput > 0 ? String(format: "%.1f%% 命中", overview.cacheHitRate) : "—")
                    .font(.system(size: 14, weight: .bold).monospacedDigit())
                    .foregroundStyle(LiquidGlassTheme.successText(for: colorScheme))
            }

            LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 8) {
                metricBox(title: "总输入 Token", value: TokenNumberFormatter.chinese(overview.totalInput))
                metricBox(title: "缓存读取", value: TokenNumberFormatter.chinese(overview.cacheReadTokens))
                metricBox(title: "总调用次数", value: overview.calls.formatted(.number))
                metricBox(title: "会话总计", value: overview.sessions.formatted(.number))
            }
        }
        .padding(14)
        .background(surfaceColor, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(borderColor, lineWidth: 0.7))
    }

    private func metricBox(title: String, value: String) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(title)
                .font(.caption2)
                .foregroundStyle(.secondary)
            Text(value)
                .font(.system(size: 14, weight: .semibold, design: .rounded).monospacedDigit())
                .foregroundStyle(.primary)
                .lineLimit(1)
                .minimumScaleFactor(0.75)
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 8)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color.primary.opacity(0.04), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
    }
}

// MARK: - 8. `/` 快捷指令液态玻璃浮盘

struct SlashCommandGlassDeck: View {
    let glassStyle: GlassMaterialPreference
    let onSelect: (SlashCommandDefinition) -> Void

    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            GlassEffectContainer(spacing: 8) {
                HStack(spacing: 8) {
                    ForEach(SlashCommandDefinition.builtIn) { item in
                        Button {
                            onSelect(item)
                        } label: {
                            HStack(spacing: 7) {
                                Image(systemName: item.symbolName)
                                    .font(.system(size: 13, weight: .semibold))
                                    .foregroundStyle(LiquidGlassTheme.adaptiveAccent(for: colorScheme))

                                VStack(alignment: .leading, spacing: 1) {
                                    Text(item.command.trimmingCharacters(in: .whitespaces))
                                        .font(.system(size: 12.5, weight: .semibold, design: .monospaced))
                                        .foregroundStyle(.primary)
                                    Text(item.title)
                                        .font(.system(size: 11))
                                        .foregroundStyle(.secondary)
                                }
                            }
                            .padding(.horizontal, 12)
                            .padding(.vertical, 8)
                        }
                        .buttonStyle(.plain)
                        .glassEffect(glassStyle.swiftUIGlass.interactive(), in: .capsule)
                    }
                }
                .padding(.horizontal, 2)
                .padding(.vertical, 2)
            }
        }
    }
}
