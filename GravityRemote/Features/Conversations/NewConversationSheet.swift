import SwiftUI
import UIKit

/// 原生直接发信息式「新对话」界面：
/// 彻底告别填表和写标题，进入即可直接选择项目/模型并输入信息发送，发送瞬间自动创建并无缝进入实时对话。
struct NewConversationSheet: View {
    @Environment(AppState.self) private var appState
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dismiss) private var dismiss

    var initialProjectId: String? = nil
    var onCreated: ((RemoteConversation) -> Void)? = nil

    @State private var draft = ""
    @State private var pendingAttachments: [PendingComposerAttachment] = []
    @State private var selectedProjectId: String? = nil
    @State private var selectedModel: AntigravityModel = .gemini4Neon
    @State private var selectedEffort: ThinkingEffortLevel = .high
    @State private var selectedOrchestratorPlanner: OrchestratorPlannerModel = .neon
    @State private var isSubmitting = false
    @State private var showCreateProjectSheet = false
    @State private var didInitialize = false

    private var availableProjects: [ProjectSummary] {
        appState.activeNonGlobalProjects
    }

    private var selectedProject: ProjectSummary? {
        guard let pid = selectedProjectId, !pid.isEmpty else { return nil }
        return appState.project(for: pid)
    }

    private var selectedProjectLabel: String {
        selectedProject?.name ?? "全局工作区"
    }

    private var selectedProjectSubtitle: String {
        if let project = selectedProject {
            if let path = project.primaryPath, !path.isEmpty {
                return path
            }
            if let label = project.workspaceLabel, !label.isEmpty {
                return label
            }
        }
        return "直接发送消息，自动创建并进入对话"
    }

    var body: some View {
        let accent = LiquidGlassTheme.adaptiveAccent(for: colorScheme)
        let metaAccent = LiquidGlassTheme.neutralMetaAccent(for: colorScheme)
        let hasProject = selectedProject != nil

        NavigationStack {
            ZStack {
                AmbientCanvasBackground()

                VStack(spacing: 0) {
                    // 纯净空白对话区（零表单、零标题输入），轻点空白处自动收起键盘
                    VStack(spacing: 0) {
                        Spacer()

                        VStack(spacing: 14) {
                            AntigravityAppIconBadge(size: 50)

                            // 全页唯一目标工作区 / 项目选择入口（避免与底部输入栏重复）
                            Menu {
                                Button {
                                    if selectedProjectId != nil {
                                        UIImpactFeedbackGenerator(style: .light).impactOccurred()
                                        selectedProjectId = nil
                                    }
                                } label: {
                                    HStack {
                                        Label("全局工作区", systemImage: "globe")
                                        if selectedProjectId == nil {
                                            Image(systemName: "checkmark")
                                        }
                                    }
                                }

                                if !availableProjects.isEmpty {
                                    Divider()
                                    ForEach(availableProjects) { proj in
                                        Button {
                                            if selectedProjectId != proj.id {
                                                UIImpactFeedbackGenerator(style: .light).impactOccurred()
                                                selectedProjectId = proj.id
                                            }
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

                                Divider()
                                Button {
                                    showCreateProjectSheet = true
                                } label: {
                                    Label("新建本地项目…", systemImage: "folder.badge.plus")
                                }
                            } label: {
                                HStack(spacing: 6.5) {
                                    Image(systemName: hasProject ? "folder.fill" : "globe")
                                        .font(.system(size: 12.5, weight: .semibold))
                                        .foregroundStyle(hasProject ? accent : metaAccent)
                                    Text(selectedProjectLabel)
                                        .font(.system(size: 13.5, weight: .medium))
                                        .foregroundStyle(.primary)
                                        .lineLimit(1)
                                    Image(systemName: "chevron.up.chevron.down")
                                        .font(.system(size: 10, weight: .semibold))
                                        .foregroundStyle(metaAccent.opacity(0.8))
                                }
                                .padding(.horizontal, 14)
                                .padding(.vertical, 8)
                                .background(
                                    LiquidGlassTheme.cardSurface(for: colorScheme),
                                    in: Capsule()
                                )
                                .overlay(
                                    Capsule()
                                        .strokeBorder(
                                            hasProject
                                                ? accent.opacity(colorScheme == .dark ? 0.32 : 0.38)
                                                : LiquidGlassTheme.cardBorder(for: colorScheme),
                                            lineWidth: 0.75
                                        )
                                )
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel("选择目标项目，当前为 \(selectedProjectLabel)")

                            Text(selectedProjectSubtitle)
                                .font(
                                    hasProject
                                        ? .system(size: 11.5, design: .monospaced)
                                        : .system(size: 12.5)
                                )
                                .foregroundStyle(metaAccent)
                                .lineLimit(1)
                                .truncationMode(hasProject ? .head : .tail)
                                .padding(.horizontal, 8)
                        }
                        .padding(.horizontal, 28)

                        Spacer()
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .contentShape(Rectangle())
                    .onTapGesture {
                        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                    }

                    // 底部液态玻璃聊天输入岛：专注模型/附件/发送，不再重复展示项目选择器
                    MorphingComposerBar(
                        text: $draft,
                        attachments: $pendingAttachments,
                        selectedModel: $selectedModel,
                        selectedEffort: $selectedEffort,
                        selectedOrchestratorPlanner: $selectedOrchestratorPlanner,
                        placeholder: "输入信息",
                        isStreaming: isSubmitting,
                        glassStyle: appState.preferences.glassMaterial,
                        showContextButton: false,
                        autoFocus: true,
                        availablePlanners: appState.availableOrchestratorPlanners,
                        onSend: sendAndStartConversation,
                        onStop: {}
                    )
                }
            }
            .navigationTitle("新对话")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button {
                        dismiss()
                    } label: {
                        Image(systemName: "xmark")
                            .font(.system(size: 14, weight: .semibold))
                    }
                    .accessibilityLabel("关闭")
                }
            }
            .sheet(isPresented: $showCreateProjectSheet) {
                ProjectEditorSheet(existing: nil) { createdProject in
                    selectedProjectId = createdProject.id
                }
            }
            .onAppear {
                guard !didInitialize else { return }
                didInitialize = true
                selectedModel = appState.preferences.defaultModel
                selectedOrchestratorPlanner = appState.preferences.defaultOrchestratorPlanner
                selectedEffort = selectedModel.clampedEffort(
                    appState.preferences.defaultEffort,
                    orchestratorPlanner: selectedOrchestratorPlanner
                )
                if let initialProjectId, !initialProjectId.isEmpty, initialProjectId != "outside-of-project" {
                    selectedProjectId = initialProjectId
                } else {
                    selectedProjectId = nil
                }
                if appState.projects.isEmpty {
                    Task { await appState.refreshProjects(force: false, silent: true) }
                }
            }
        }
    }

    private func sendAndStartConversation() {
        let prompt = draft.trimmingCharacters(in: .whitespacesAndNewlines)
        let files = pendingAttachments
        guard (!prompt.isEmpty || !files.isEmpty), !isSubmitting else { return }
        draft = ""
        pendingAttachments = []
        isSubmitting = true
        let targetPid = selectedProjectId
        Task {
            let created = await appState.createConversation(
                title: nil,
                projectId: targetPid,
                model: selectedModel,
                effort: selectedEffort,
                orchestratorPlanner: selectedOrchestratorPlanner,
                initialPrompt: prompt,
                initialAttachments: files
            )
            isSubmitting = false
            if let created {
                dismiss()
                onCreated?(created)
            } else {
                if draft.isEmpty { draft = prompt }
                if pendingAttachments.isEmpty { pendingAttachments = files }
            }
        }
    }
}
