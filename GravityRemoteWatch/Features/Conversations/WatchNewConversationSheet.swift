import SwiftUI

/// 零表单新建对话：选目标项目 + 语音听写或快捷模板，发出即创建并直入实时聊天页
struct WatchNewConversationSheet: View {
    var preselectedProjectId: String? = nil
    let onCreated: (RemoteConversation) -> Void

    @Environment(WatchAppState.self) private var appState
    @Environment(\.dismiss) private var dismiss

    @State private var selectedProjectId: String?
    @State private var selectedModel: AntigravityModel = .gemini4Neon
    @State private var selectedEffort: ThinkingEffortLevel = .high
    @State private var selectedPlanner: OrchestratorPlannerModel = .neon
    @State private var promptText: String = ""
    @State private var isCreating = false
    @State private var showModelSheet = false

    private var selectedProjectName: String {
        if let pid = selectedProjectId,
           let proj = appState.projects.first(where: { $0.id == pid }) {
            return proj.name
        }
        return "全局工作区"
    }

    var body: some View {
        NavigationStack {
            List {
                Section("语音 / 输入首条指令") {
                    TextField("开口说出你的任务…", text: $promptText)
                        .font(.system(size: 13))
                        .onSubmit {
                            submitPrompt(promptText)
                        }

                    if !promptText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        Button {
                            submitPrompt(promptText)
                        } label: {
                            HStack {
                                if isCreating {
                                    ProgressView().controlSize(.mini)
                                } else {
                                    Image(systemName: "paperplane.fill")
                                }
                                Text("创建并发送")
                                    .font(.system(size: 13, weight: .semibold))
                            }
                            .foregroundStyle(WatchTheme.brandBlue)
                        }
                        .disabled(isCreating)
                    }
                }

                Section("目标项目与模型") {
                    Picker("项目", selection: $selectedProjectId) {
                        Text("全局工作区").tag(Optional<String>.none)
                        ForEach(appState.projects.filter { !$0.isGlobal }) { proj in
                            Text(proj.name).tag(Optional(proj.id))
                        }
                    }
                    .font(.system(size: 12.5))

                    Button {
                        WatchHaptics.tap()
                        showModelSheet = true
                    } label: {
                        HStack(spacing: 6) {
                            WatchOfficialModelLogo(model: selectedModel, size: 15)
                            Text(selectedModel == .orchestrator ? "编排 · \(selectedPlanner.shortTitle)" : selectedModel.shortTitle)
                                .font(.system(size: 12.5, weight: .medium))
                            Spacer()
                            Text(selectedEffort.shortTitle)
                                .font(.system(size: 11, weight: .bold))
                                .foregroundStyle(WatchTheme.brandCyan)
                        }
                    }
                }

                Section("快捷模板一键发起") {
                    ForEach(appState.quickPhrases.prefix(4)) { phrase in
                        Button {
                            submitPrompt(phrase.prompt)
                        } label: {
                            Label(phrase.label, systemImage: phrase.symbol)
                                .font(.system(size: 12))
                        }
                        .disabled(isCreating)
                    }
                }
            }
            .navigationTitle("新建对话")
            .onAppear {
                selectedProjectId = preselectedProjectId
                selectedModel = appState.preferences.defaultModel
                selectedEffort = appState.preferences.defaultEffort
                selectedPlanner = appState.preferences.defaultOrchestratorPlanner
            }
            .sheet(isPresented: $showModelSheet) {
                WatchModelEffortSheet(
                    selectedModel: $selectedModel,
                    selectedEffort: $selectedEffort,
                    selectedPlanner: $selectedPlanner
                )
                .environment(appState)
            }
        }
    }

    private func submitPrompt(_ text: String) {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, !isCreating else { return }
        isCreating = true
        WatchHaptics.tap()
        Task {
            let created = await appState.createConversationAndSend(
                prompt: trimmed,
                projectId: selectedProjectId,
                model: selectedModel,
                effort: selectedEffort,
                planner: selectedPlanner
            )
            isCreating = false
            if let created {
                onCreated(created)
                dismiss()
            }
        }
    }
}
