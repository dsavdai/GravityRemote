import SwiftUI

/// 手表专属模型与表冠思考强度调节面板
/// 与桌面端当前在架双品牌 6 款模型 + 蜂群编排器 3 规划核保持对齐
struct WatchModelEffortSheet: View {
    @Binding var selectedModel: AntigravityModel
    @Binding var selectedEffort: ThinkingEffortLevel
    @Binding var selectedPlanner: OrchestratorPlannerModel
    var onManualChange: (() -> Void)? = nil

    @Environment(WatchAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 10) {
                    // 1. 顶部：表冠联动思考强度 / 编排器规划核
                    if selectedModel == .orchestrator {
                        VStack(alignment: .leading, spacing: 8) {
                            Label("编排器规划核", systemImage: "point.3.connected.trianglepath.dotted")
                                .font(.system(size: 11.5, weight: .semibold))
                                .foregroundStyle(WatchTheme.brandCyan)

                            HStack(spacing: 4) {
                                ForEach(appState.availableOrchestratorPlanners) { planner in
                                    let isSel = planner == selectedPlanner
                                    Button {
                                        WatchHaptics.crownDetent()
                                        selectedPlanner = planner
                                        selectedEffort = planner.clampedEffort(selectedEffort)
                                        onManualChange?()
                                    } label: {
                                        Text(planner.shortTitle)
                                            .font(.system(size: 11, weight: isSel ? .bold : .medium))
                                            .foregroundStyle(isSel ? .white : .secondary)
                                            .frame(maxWidth: .infinity)
                                            .padding(.vertical, 6)
                                            .background(
                                                Capsule().fill(isSel ? WatchTheme.brandBlue : Color.white.opacity(0.09))
                                            )
                                    }
                                    .buttonStyle(.plain)
                                }
                            }

                            WatchEffortEnergyBar(
                                selectedEffort: Binding(
                                    get: { selectedEffort },
                                    set: {
                                        selectedEffort = $0
                                        onManualChange?()
                                    }
                                ),
                                supportedEfforts: selectedPlanner.supportedEfforts
                            )
                        }
                        .watchCard(cornerRadius: 14, padding: 10)
                    } else if selectedModel.supportsAdjustableEffort {
                        WatchEffortEnergyBar(
                            selectedEffort: Binding(
                                get: { selectedEffort },
                                set: {
                                    selectedEffort = $0
                                    onManualChange?()
                                }
                            ),
                            supportedEfforts: selectedModel.supportedEfforts
                        )
                        .watchCard(cornerRadius: 14, padding: 10)
                    } else {
                        HStack(spacing: 6) {
                            WatchOfficialModelLogo(model: selectedModel, size: 15)
                            Text("\(selectedModel.shortTitle) 固定均衡推理强度")
                                .font(.system(size: 11))
                                .foregroundStyle(.secondary)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .watchCard(cornerRadius: 12, padding: 9)
                    }

                    // 2. Gemini 阵营
                    modelGroupCard(title: "Gemini", logoModel: .gemini4Neon, models: AntigravityModel.geminiModels)

                    // 3. Claude 阵营
                    modelGroupCard(title: "Claude", logoModel: .claudeOpus55, models: AntigravityModel.claudeModels)
                }
                .padding(.horizontal, WatchTheme.horizontalPadding)
                .padding(.bottom, 14)
            }
            .background(WatchAmbientBackground())
            .navigationTitle("模型与强度")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button {
                        WatchHaptics.tap()
                        dismiss()
                    } label: {
                        Image(systemName: "checkmark")
                            .font(.system(size: 13.5, weight: .bold))
                            .foregroundStyle(.white)
                    }
                    .tint(WatchTheme.brandBlue)
                }
            }
        }
    }

    private func modelGroupCard(title: String, logoModel: AntigravityModel, models: [AntigravityModel]) -> some View {
        VStack(alignment: .leading, spacing: 5) {
            HStack(spacing: 5) {
                WatchOfficialModelLogo(model: logoModel, size: 14)
                Text(title)
                    .font(.system(size: 11.5, weight: .bold))
                    .foregroundStyle(.secondary)
            }
            .padding(.horizontal, 2)

            VStack(spacing: 3) {
                ForEach(models) { model in
                    let isSel = model == selectedModel
                    Button {
                        WatchHaptics.tap()
                        selectedModel = model
                        selectedEffort = model.clampedEffort(selectedEffort, orchestratorPlanner: selectedPlanner)
                        onManualChange?()
                    } label: {
                        HStack(spacing: 6) {
                            Text(model.title)
                                .font(.system(size: 12, weight: isSel ? .semibold : .regular))
                                .foregroundStyle(.primary)
                                .lineLimit(1)
                            Spacer(minLength: 2)
                            if isSel {
                                Image(systemName: "checkmark.circle.fill")
                                    .font(.system(size: 13))
                                    .foregroundStyle(WatchTheme.brandBlue)
                            }
                        }
                        .padding(.horizontal, 9)
                        .padding(.vertical, 7)
                        .background(
                            RoundedRectangle(cornerRadius: 10, style: .continuous)
                                .fill(isSel ? WatchTheme.brandBlue.opacity(0.18) : Color.white.opacity(0.05))
                        )
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        .watchCard(cornerRadius: 14, padding: 8)
    }
}
