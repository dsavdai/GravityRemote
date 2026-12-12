import SwiftUI

/// 手表上下文窗口与推理速率遥测面板（含压缩徽标 + 一键发送 /compact）
struct WatchTelemetrySheet: View {
    let telemetry: ConversationTelemetry?
    let onSendCompact: () -> Void

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 9) {
                    if let telemetry {
                        if let ctx = telemetry.context {
                            let pct = Int((ctx.usedFraction * 100).rounded())
                            let ringColor: Color = ctx.usedFraction >= 0.9 ? WatchTheme.dangerRed : (ctx.usedFraction >= 0.75 ? WatchTheme.warningAmber : WatchTheme.brandBlue)

                            VStack(spacing: 8) {
                                ZStack {
                                    Circle()
                                        .stroke(Color.white.opacity(0.12), lineWidth: 7)
                                    Circle()
                                        .trim(from: 0, to: min(1.0, max(0.03, ctx.usedFraction)))
                                        .stroke(ringColor, style: StrokeStyle(lineWidth: 7, lineCap: .round))
                                        .rotationEffect(.degrees(-90))
                                    VStack(spacing: 1) {
                                        Text("\(pct)%")
                                            .font(.system(size: 18, weight: .bold, design: .rounded))
                                            .monospacedDigit()
                                            .foregroundStyle(ringColor)
                                        Text("上下文")
                                            .font(.system(size: 9.5))
                                            .foregroundStyle(.secondary)
                                    }
                                }
                                .frame(width: 78, height: 78)

                                Text("\(TokenNumberFormatter.chinese(ctx.usedTokens)) / \(TokenNumberFormatter.chinese(ctx.maxTokens))")
                                    .font(.system(size: 11.5, weight: .semibold, design: .rounded))
                                    .monospacedDigit()

                                if ctx.isCompacting {
                                    Label("正在压缩上下文…", systemImage: "arrow.triangle.2.circlepath")
                                        .font(.system(size: 10.5, weight: .semibold))
                                        .foregroundStyle(WatchTheme.brandCyan)
                                } else if ctx.compactionCount > 0 {
                                    Label("已自动压缩 ×\(ctx.compactionCount)", systemImage: "checkmark.seal.fill")
                                        .font(.system(size: 10.5, weight: .medium))
                                        .foregroundStyle(WatchTheme.onlineGreen)
                                }
                            }
                            .frame(maxWidth: .infinity)
                            .watchCard(cornerRadius: 14, padding: 10)
                        }

                        Button {
                            WatchHaptics.tap()
                            onSendCompact()
                        } label: {
                            Label("发送 /compact 压缩", systemImage: "arrow.down.right.and.arrow.up.left")
                                .font(.system(size: 12, weight: .semibold))
                                .foregroundStyle(.white)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 8)
                                .background(WatchTheme.brandBlue, in: Capsule())
                        }
                        .buttonStyle(.plain)

                        // Cache & TPS 关键性能指标
                        let cols = [GridItem(.flexible(), spacing: 6), GridItem(.flexible(), spacing: 6)]
                        LazyVGrid(columns: cols, spacing: 6) {
                            metricCard(
                                title: "缓存命中",
                                value: telemetry.cache.hitRate.map { "\(Int(($0 * 100).rounded()))%" } ?? "—",
                                accent: WatchTheme.onlineGreen
                            )
                            metricCard(
                                title: "均速 TPS",
                                value: telemetry.throughput.avgTps.map { String(format: "%.1f", $0) } ?? "—",
                                accent: WatchTheme.brandCyan
                            )
                            metricCard(
                                title: "首字延迟",
                                value: telemetry.throughput.avgTtftSeconds.map { String(format: "%.1fs", $0) } ?? "—",
                                accent: WatchTheme.accentSilver
                            )
                            metricCard(
                                title: "请求轮次",
                                value: "\(telemetry.requests)",
                                accent: WatchTheme.brandBlue
                            )
                        }
                    } else {
                        WatchStatusPlaceholderCard(
                            symbol: "gauge.with.dots.needle.33percent",
                            title: "暂无遥测数据",
                            subtitle: "完成至少一轮模型调用后将自动统计上下文与速率"
                        )
                    }
                }
                .padding(.horizontal, WatchTheme.horizontalPadding)
                .padding(.bottom, 14)
            }
            .background(WatchAmbientBackground())
            .navigationTitle("上下文与速率")
            .navigationBarTitleDisplayMode(.inline)
        }
    }

    private func metricCard(title: String, value: String, accent: Color) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title)
                .font(.system(size: 9.5))
                .foregroundStyle(.secondary)
            Text(value)
                .font(.system(size: 13.5, weight: .bold, design: .rounded))
                .monospacedDigit()
                .foregroundStyle(accent)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .watchCard(cornerRadius: 11, padding: 8)
    }
}
