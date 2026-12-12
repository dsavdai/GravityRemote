import Foundation

// MARK: - Unified Date Decoding (Unix seconds / ms / ISO-8601)

enum AntigravityJSONDecoder {
    static func make() -> JSONDecoder {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .custom { dec in
            let container = try dec.singleValueContainer()
            if let num = try? container.decode(Double.self) {
                if num > 100_000_000_000 { // milliseconds
                    return Date(timeIntervalSince1970: num / 1000.0)
                }
                if num > 0 {
                    return Date(timeIntervalSince1970: num)
                }
                return Date(timeIntervalSince1970: 0)
            }
            if let str = try? container.decode(String.self) {
                if let parsed = AntigravityDateCodec.parse(str) {
                    return parsed
                }
                if let num = Double(str) {
                    return num > 100_000_000_000
                        ? Date(timeIntervalSince1970: num / 1000.0)
                        : Date(timeIntervalSince1970: num)
                }
            }
            return Date(timeIntervalSince1970: 0)
        }
        return decoder
    }
}

// MARK: - Official Connect-RPC product.v1.ConversationService Models

enum ConversationRunState: String, Codable, Sendable {
    case idle = "RUN_STATE_IDLE"
    case running = "RUN_STATE_RUNNING"
    case cancelling = "RUN_STATE_CANCELLING"
    case unknown

    init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        let raw = ((try? container.decode(String.self)) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if let exact = ConversationRunState(rawValue: raw) {
            self = exact
            return
        }
        switch raw.uppercased() {
        case "IDLE", "RUN_STATE_IDLE": self = .idle
        case "RUNNING", "RUN_STATE_RUNNING": self = .running
        case "CANCELLING", "CANCELING", "RUN_STATE_CANCELLING": self = .cancelling
        default: self = .unknown
        }
    }

    var displayLabel: String {
        switch self {
        case .idle: return "就绪"
        case .running: return "运行中"
        case .cancelling: return "正在停止"
        case .unknown: return "空闲"
        }
    }

    var isActive: Bool {
        self == .running || self == .cancelling
    }
}

struct ConversationMetadata: Codable, Equatable, Hashable, Sendable {
    var createTime: String?
    var projectId: String?
    var environmentId: String?
    var parentConversationId: String?
    var rootConversationId: String?
    var tags: [String]?
}

struct ConversationAnnotations: Codable, Equatable, Hashable, Sendable {
    var title: String?
    var tags: [String]?
    var archived: Bool?
    var pinned: Bool?
    var starred: Bool?
    var conversationGroupId: String?
}

enum ConversationActivityMode: String, Codable, Hashable, Sendable {
    case running
    case standby
    case waiting
    case idle

    init(from decoder: Decoder) throws {
        let c = try decoder.singleValueContainer()
        let raw = ((try? c.decode(String.self)) ?? "").trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        self = ConversationActivityMode(rawValue: raw) ?? .idle
    }

    var displayLabel: String {
        switch self {
        case .running: return "运行中"
        case .standby: return "待命"
        case .waiting: return "待决策"
        case .idle: return "就绪"
        }
    }
}

enum ConversationAttentionKind: String, Codable, Hashable, Sendable {
    case decision
    case unread

    init(from decoder: Decoder) throws {
        let c = try decoder.singleValueContainer()
        let raw = ((try? c.decode(String.self)) ?? "").trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        self = ConversationAttentionKind(rawValue: raw) ?? .unread
    }
}

struct ConversationState: Codable, Equatable, Hashable, Sendable {
    var summary: String?
    var runState: ConversationRunState?
    var updateTime: String?
    var activityMode: ConversationActivityMode?
    var hasUnread: Bool?
    var needsDecision: Bool?
    var attentionKind: ConversationAttentionKind?
    var attentionLabel: String?
    var backgroundTaskCount: Int?
    var lastUserViewTime: String?
}

struct RemoteConversation: Identifiable, Codable, Equatable, Hashable, Sendable {
    var id: String
    var metadata: ConversationMetadata?
    var annotations: ConversationAnnotations?
    var state: ConversationState?

    var displayTitle: String {
        if let title = annotations?.title?.trimmingCharacters(in: .whitespacesAndNewlines), !title.isEmpty {
            return title
        }
        if let summary = state?.summary?.trimmingCharacters(in: .whitespacesAndNewlines), !summary.isEmpty {
            return summary
        }
        return "新会话"
    }

    var isPinned: Bool { annotations?.pinned ?? false }
    var isStarred: Bool { annotations?.starred ?? false }
    var isArchived: Bool { annotations?.archived ?? false }
    var runState: ConversationRunState { state?.runState ?? .idle }
    var activityMode: ConversationActivityMode {
        if let m = state?.activityMode { return m }
        if state?.needsDecision == true { return .waiting }
        if runState.isActive { return .running }
        if (state?.backgroundTaskCount ?? 0) > 0 { return .standby }
        return .idle
    }
    var isStandby: Bool { activityMode == .standby }
    var needsDecision: Bool { state?.needsDecision == true || activityMode == .waiting || state?.attentionKind == .decision }
    var hasUnread: Bool { state?.hasUnread == true || state?.attentionKind == .unread }
    var needsAttention: Bool { !isArchived && (needsDecision || hasUnread) }
    var attentionKind: ConversationAttentionKind? {
        guard !isArchived else { return nil }
        if needsDecision { return .decision }
        if hasUnread { return .unread }
        return state?.attentionKind
    }
    var attentionLabel: String? {
        let raw = state?.attentionLabel?.trimmingCharacters(in: .whitespacesAndNewlines)
        if let raw, !raw.isEmpty { return raw }
        if needsDecision { return "等待你的决策" }
        if hasUnread { return "新汇报待查看" }
        if isStandby {
            let cnt = state?.backgroundTaskCount ?? 0
            return cnt > 0 ? "待命 · \(cnt) 项后台任务" : "后台待命中"
        }
        return nil
    }
    var backgroundTaskCount: Int { state?.backgroundTaskCount ?? 0 }
    var isLiveOrStandby: Bool { runState.isActive || activityMode == .standby || activityMode == .waiting }
    var projectDisplayName: String {
        guard let pid = metadata?.projectId?.trimmingCharacters(in: .whitespacesAndNewlines),
              !pid.isEmpty,
              pid != "outside-of-project",
              UUID(uuidString: pid) == nil else {
            return "全局工作区"
        }
        return pid
    }

    var updatedDate: Date? {
        let raw = state?.updateTime ?? metadata?.createTime
        guard let raw else { return nil }
        return AntigravityDateCodec.parse(raw)
    }
}

struct ListConversationsRequest: Encodable, Sendable {
    var pageSize: Int = 40
    var pageToken: String?
    var projectId: String?
    var includeArchived: Bool = false
}

struct ListConversationsResponse: Decodable, Sendable {
    var conversations: [RemoteConversation]?
    var nextPageToken: String?
}

struct GetConversationRequest: Encodable, Sendable {
    var conversationId: String
}

struct CreateConversationPromptItem: Encodable, Sendable {
    var text: String
}

struct CreateConversationRequest: Encodable, Sendable {
    var projectId: String?
    var title: String?
    var model: String?
    var tags: [String]?
    var prompt: [CreateConversationPromptItem]?
}

struct CreateConversationResponse: Decodable, Sendable {
    var conversation: RemoteConversation
}

struct UpdateConversationRequest: Encodable, Sendable {
    var conversationId: String
    var annotations: ConversationAnnotations
}

struct DeleteConversationRequest: Encodable, Sendable {
    var conversationId: String
}

// MARK: - Native Streaming Chat, Timeline, Tools, Approvals, Artifacts & Diffs

enum ChatRole: String, Codable, Sendable {
    case user
    case assistant
    case system
}

enum MessageDeliveryStatus: String, Codable, Equatable, Sendable {
    case sending
    case sent
    case queued
    case failed
}

enum ToolExecutionStatus: String, Codable, Sendable {
    case running
    case completed
    case failed
    case awaitingApproval
    case rejected

    init(from decoder: Decoder) throws {
        let c = try decoder.singleValueContainer()
        let raw = (try? c.decode(String.self)) ?? ""
        self = ToolExecutionStatus(rawValue: raw) ?? .completed
    }
}

struct ToolCallItem: Identifiable, Codable, Equatable, Sendable {
    var id: String
    var stepIndex: Int?
    var name: String
    var category: String?
    var verb: String?
    var summary: String
    var arguments: String
    var output: String?
    var status: ToolExecutionStatus
    var startedAt: Date
    var finishedAt: Date?
    var fileUri: String?
    var startLine: Int?
    var endLine: Int?
    var diffAdditions: Int?
    var diffDeletions: Int?
    var exitCode: Int?
    var cwd: String?
    var resultCount: Int?
    var subagentConversationId: String?
    var isArtifact: Bool?

    var durationText: String? {
        guard let finishedAt else { return nil }
        let delta = max(0.05, finishedAt.timeIntervalSince(startedAt))
        if delta >= 60 {
            let mins = Int(delta) / 60
            let secs = Int(delta) % 60
            return "\(mins)m \(secs)s"
        }
        return String(format: "%.1fs", delta)
    }

    var resolvedCategory: String {
        if let category, !category.isEmpty { return category }
        let low = name.lowercased()
        if low == "run_command" || summary.contains("终端") { return "terminal" }
        if low == "edit_file" || low == "write_file" || low == "delete_file" || summary.contains("代码编写") { return "edit" }
        if low == "invoke_subagent" { return "subagent" }
        if ["read_file", "grep_search", "find_by_name", "list_dir", "search_web"].contains(low) { return "explore" }
        return "other"
    }

    enum CodingKeys: String, CodingKey {
        case id, stepIndex, name, category, verb, summary, arguments, output, status
        case startedAt, finishedAt, fileUri, startLine, endLine
        case diffAdditions, diffDeletions, exitCode, cwd, resultCount
        case subagentConversationId, isArtifact
    }

    init(
        id: String,
        stepIndex: Int? = nil,
        name: String,
        category: String? = nil,
        verb: String? = nil,
        summary: String,
        arguments: String,
        output: String? = nil,
        status: ToolExecutionStatus,
        startedAt: Date,
        finishedAt: Date? = nil,
        fileUri: String? = nil,
        startLine: Int? = nil,
        endLine: Int? = nil,
        diffAdditions: Int? = nil,
        diffDeletions: Int? = nil,
        exitCode: Int? = nil,
        cwd: String? = nil,
        resultCount: Int? = nil,
        subagentConversationId: String? = nil,
        isArtifact: Bool? = nil
    ) {
        self.id = id
        self.stepIndex = stepIndex
        self.name = name
        self.category = category
        self.verb = verb
        self.summary = summary
        self.arguments = arguments
        self.output = output
        self.status = status
        self.startedAt = startedAt
        self.finishedAt = finishedAt
        self.fileUri = fileUri
        self.startLine = startLine
        self.endLine = endLine
        self.diffAdditions = diffAdditions
        self.diffDeletions = diffDeletions
        self.exitCode = exitCode
        self.cwd = cwd
        self.resultCount = resultCount
        self.subagentConversationId = subagentConversationId
        self.isArtifact = isArtifact
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = (try? c.decode(String.self, forKey: .id)) ?? UUID().uuidString
        stepIndex = try? c.decodeIfPresent(Int.self, forKey: .stepIndex)
        name = (try? c.decode(String.self, forKey: .name)) ?? "tool"
        category = try? c.decodeIfPresent(String.self, forKey: .category)
        verb = try? c.decodeIfPresent(String.self, forKey: .verb)
        summary = (try? c.decode(String.self, forKey: .summary)) ?? name
        arguments = (try? c.decode(String.self, forKey: .arguments)) ?? ""
        output = try? c.decodeIfPresent(String.self, forKey: .output)
        status = (try? c.decode(ToolExecutionStatus.self, forKey: .status)) ?? .completed
        startedAt = (try? c.decode(Date.self, forKey: .startedAt)) ?? Date(timeIntervalSince1970: 0)
        finishedAt = try? c.decodeIfPresent(Date.self, forKey: .finishedAt)
        fileUri = try? c.decodeIfPresent(String.self, forKey: .fileUri)
        startLine = try? c.decodeIfPresent(Int.self, forKey: .startLine)
        endLine = try? c.decodeIfPresent(Int.self, forKey: .endLine)
        diffAdditions = try? c.decodeIfPresent(Int.self, forKey: .diffAdditions)
        diffDeletions = try? c.decodeIfPresent(Int.self, forKey: .diffDeletions)
        exitCode = try? c.decodeIfPresent(Int.self, forKey: .exitCode)
        cwd = try? c.decodeIfPresent(String.self, forKey: .cwd)
        resultCount = try? c.decodeIfPresent(Int.self, forKey: .resultCount)
        subagentConversationId = try? c.decodeIfPresent(String.self, forKey: .subagentConversationId)
        isArtifact = try? c.decodeIfPresent(Bool.self, forKey: .isArtifact)
    }
}

enum ApprovalDecision: String, Codable, Sendable {
    case allowOnce = "allow_once"
    case allowAlways = "allow_always"
    case deny = "deny"
}

struct ApprovalRequestItem: Identifiable, Codable, Equatable, Sendable {
    var id: String
    var title: String
    var detail: String
    var commandOrPath: String?
    var riskLevel: String
    var decision: ApprovalDecision?
    var createdAt: Date

    enum CodingKeys: String, CodingKey {
        case id, title, detail, commandOrPath, riskLevel, decision, createdAt
    }

    init(
        id: String,
        title: String,
        detail: String,
        commandOrPath: String? = nil,
        riskLevel: String = "normal",
        decision: ApprovalDecision? = nil,
        createdAt: Date = Date()
    ) {
        self.id = id
        self.title = title
        self.detail = detail
        self.commandOrPath = commandOrPath
        self.riskLevel = riskLevel
        self.decision = decision
        self.createdAt = createdAt
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = (try? c.decodeIfPresent(String.self, forKey: .id)) ?? UUID().uuidString
        title = (try? c.decodeIfPresent(String.self, forKey: .title)) ?? "请求执行权限"
        detail = (try? c.decodeIfPresent(String.self, forKey: .detail)) ?? ""
        commandOrPath = try? c.decodeIfPresent(String.self, forKey: .commandOrPath)
        riskLevel = (try? c.decodeIfPresent(String.self, forKey: .riskLevel)) ?? "normal"
        decision = try? c.decodeIfPresent(ApprovalDecision.self, forKey: .decision)
        createdAt = (try? c.decodeIfPresent(Date.self, forKey: .createdAt)) ?? Date(timeIntervalSince1970: 0)
    }
}

struct ArtifactItem: Identifiable, Codable, Equatable, Sendable {
    var id: String
    var title: String
    var kind: String
    var content: String
    var summary: String?
    var fileUri: String?
    var userFacing: Bool?
    var requestFeedback: Bool?
    var updatedAt: Date

    enum CodingKeys: String, CodingKey {
        case id, title, kind, content, summary, fileUri, userFacing, requestFeedback, updatedAt
    }

    init(
        id: String,
        title: String,
        kind: String,
        content: String,
        summary: String? = nil,
        fileUri: String? = nil,
        userFacing: Bool? = true,
        requestFeedback: Bool? = false,
        updatedAt: Date = Date()
    ) {
        self.id = id
        self.title = title
        self.kind = kind
        self.content = content
        self.summary = summary
        self.fileUri = fileUri
        self.userFacing = userFacing
        self.requestFeedback = requestFeedback
        self.updatedAt = updatedAt
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = (try? c.decode(String.self, forKey: .id)) ?? UUID().uuidString
        title = (try? c.decode(String.self, forKey: .title)) ?? "文档产物"
        kind = (try? c.decode(String.self, forKey: .kind)) ?? "markdown"
        content = (try? c.decode(String.self, forKey: .content)) ?? ""
        summary = try? c.decodeIfPresent(String.self, forKey: .summary)
        fileUri = try? c.decodeIfPresent(String.self, forKey: .fileUri)
        userFacing = try? c.decodeIfPresent(Bool.self, forKey: .userFacing)
        requestFeedback = try? c.decodeIfPresent(Bool.self, forKey: .requestFeedback)
        updatedAt = (try? c.decode(Date.self, forKey: .updatedAt)) ?? Date(timeIntervalSince1970: 0)
    }
}

struct UserMediaItem: Identifiable, Codable, Equatable, Sendable {
    var id: String
    var uri: String
    var mimeType: String
    var description: String?

    var isImage: Bool {
        let low = mimeType.lowercased()
        if low.hasPrefix("image/") { return true }
        let ext = ((description ?? uri) as NSString).pathExtension.lowercased()
        return ["png", "jpg", "jpeg", "gif", "webp", "heic"].contains(ext)
    }
}

struct PendingComposerAttachment: Identifiable, Equatable, Sendable {
    let id: UUID
    let fileName: String
    let mimeType: String
    let data: Data
    let isImage: Bool

    var sizeText: String {
        ByteCountFormatter.string(fromByteCount: Int64(data.count), countStyle: .file)
    }

    init(id: UUID = UUID(), fileName: String, mimeType: String, data: Data, isImage: Bool) {
        self.id = id
        self.fileName = fileName
        self.mimeType = mimeType
        self.data = data
        self.isImage = isImage
    }
}

struct UploadedAttachmentRef: Codable, Equatable, Sendable {
    var id: String
    var uri: String
    var path: String
    var fileName: String
    var mimeType: String
    var sizeBytes: Int
    var isImage: Bool
}

struct PlanChecklistItem: Identifiable, Codable, Equatable, Sendable {
    var id: String { "\(status)-\(title)" }
    var title: String
    var status: String // done | in_progress | pending | skipped | failed

    enum CodingKeys: String, CodingKey {
        case title, status
    }
}

struct TurnDiffFileStat: Identifiable, Codable, Equatable, Sendable {
    var id: String { uri }
    var uri: String
    var fileName: String
    var relativePath: String
    var additions: Int
    var deletions: Int

    enum CodingKeys: String, CodingKey {
        case uri, fileName, relativePath, additions, deletions
    }
}

struct TurnDiffSummary: Codable, Equatable, Sendable {
    var turnStartIndex: Int
    var turnEndIndex: Int
    var totalAdditions: Int
    var totalDeletions: Int
    var files: [TurnDiffFileStat]
}

struct ChatTimelineSegment: Identifiable, Codable, Equatable, Sendable {
    var id: String
    var kind: String // "text" | "thinking" | "tool" | "plan" | "error"
    var text: String?
    var durationSeconds: Double?
    var isActive: Bool?
    var tool: ToolCallItem?
    var planSteps: [PlanChecklistItem]?
    var stepIndex: Int?
    var createdAt: Date?
    var completedAt: Date?

    enum CodingKeys: String, CodingKey {
        case id, kind, text, durationSeconds, isActive, tool, planSteps, stepIndex, createdAt, completedAt
    }

    init(
        id: String,
        kind: String,
        text: String? = nil,
        durationSeconds: Double? = nil,
        isActive: Bool? = nil,
        tool: ToolCallItem? = nil,
        planSteps: [PlanChecklistItem]? = nil,
        stepIndex: Int? = nil,
        createdAt: Date? = nil,
        completedAt: Date? = nil
    ) {
        self.id = id
        self.kind = kind
        self.text = text
        self.durationSeconds = durationSeconds
        self.isActive = isActive
        self.tool = tool
        self.planSteps = planSteps
        self.stepIndex = stepIndex
        self.createdAt = createdAt
        self.completedAt = completedAt
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = (try? c.decode(String.self, forKey: .id)) ?? UUID().uuidString
        self.kind = (try? c.decode(String.self, forKey: .kind)) ?? "text"
        self.text = try? c.decodeIfPresent(String.self, forKey: .text)
        self.durationSeconds = try? c.decodeIfPresent(Double.self, forKey: .durationSeconds)
        self.isActive = try? c.decodeIfPresent(Bool.self, forKey: .isActive)
        self.tool = try? c.decodeIfPresent(ToolCallItem.self, forKey: .tool)
        self.planSteps = try? c.decodeIfPresent([PlanChecklistItem].self, forKey: .planSteps)
        self.stepIndex = try? c.decodeIfPresent(Int.self, forKey: .stepIndex)
        self.createdAt = Self.decodeFlexibleDate(container: c, key: .createdAt)
        self.completedAt = Self.decodeFlexibleDate(container: c, key: .completedAt)
    }

    private static func decodeFlexibleDate(container: KeyedDecodingContainer<CodingKeys>, key: CodingKeys) -> Date? {
        if let date = try? container.decodeIfPresent(Date.self, forKey: key) {
            return date
        }
        if let raw = try? container.decodeIfPresent(String.self, forKey: key) {
            return AntigravityDateCodec.parse(raw)
        }
        if let ts = try? container.decodeIfPresent(Double.self, forKey: key), ts > 0 {
            return Date(timeIntervalSince1970: ts)
        }
        return nil
    }
}

struct FilePreviewResponse: Identifiable, Decodable, Equatable, Sendable {
    var id: String { "\(uri)#\(startLine ?? 0)-\(endLine ?? 0)" }
    var uri: String
    var path: String
    var fileName: String
    var relativePath: String
    var language: String
    var content: String
    var totalLines: Int
    var truncated: Bool
    var isBinary: Bool
    var sizeBytes: Int
    var startLine: Int?
    var endLine: Int?
}

struct DiffLineItem: Identifiable, Decodable, Equatable, Sendable {
    var id: String { "\(type)-\(oldLine ?? -1)-\(newLine ?? -1)-\(text.hashValue)" }
    var type: String // "context" | "add" | "delete"
    var oldLine: Int?
    var newLine: Int?
    var text: String

    enum CodingKeys: String, CodingKey {
        case type, oldLine, newLine, text
    }
}

struct DiffHunkItem: Identifiable, Decodable, Equatable, Sendable {
    var id: String { header }
    var header: String
    var oldStart: Int
    var newStart: Int
    var lines: [DiffLineItem]

    enum CodingKeys: String, CodingKey {
        case header, oldStart, newStart, lines
    }
}

struct DiffDocumentResponse: Identifiable, Decodable, Equatable, Sendable {
    var id: String { "\(uri)-\(additions)-\(deletions)-\(hunks.count)" }
    var uri: String
    var fileName: String
    var relativePath: String
    var language: String
    var additions: Int
    var deletions: Int
    var truncated: Bool
    var hunks: [DiffHunkItem]
}

struct ChatMessage: Identifiable, Codable, Equatable, Sendable {
    var id: String
    var role: ChatRole
    var content: String
    var thinking: String
    var isThinkingActive: Bool
    var thinkingStartedAt: Date?
    var thinkingDurationSeconds: Double?
    var isStreaming: Bool
    var toolCalls: [ToolCallItem]
    var approvals: [ApprovalRequestItem]
    var artifacts: [ArtifactItem]
    var createdAt: Date
    var completedAt: Date?
    var queuedAt: Date?
    var modelLabel: String?
    var errorMessage: String?
    var deliveryStatus: MessageDeliveryStatus?
    var sendModel: AntigravityModel?
    var sendEffort: ThinkingEffortLevel?
    var sendOrchestratorPlanner: OrchestratorPlannerModel?

    // 电脑版 Antigravity 对齐字段
    var workedDurationMs: Int?
    var turnStartStepIndex: Int?
    var turnEndStepIndex: Int?
    var timelineSegments: [ChatTimelineSegment]
    var planSteps: [PlanChecklistItem]
    var turnDiff: TurnDiffSummary?
    var media: [UserMediaItem]
    var focusText: String?
    var systemKind: String?
    var compactionBeforeTokens: Int?
    var compactionAfterTokens: Int?
    var clientMessageId: String?
    var isWorkingPlaceholder: Bool

    var hasVisibleAssistantContent: Bool {
        !content.isEmpty
            || !thinking.isEmpty
            || isThinkingActive
            || isWorkingPlaceholder
            || !toolCalls.isEmpty
            || !timelineSegments.isEmpty
            || !planSteps.isEmpty
            || !approvals.isEmpty
            || !artifacts.isEmpty
            || turnDiff != nil
            || !(errorMessage?.isEmpty ?? true)
    }

    enum CodingKeys: String, CodingKey {
        case id, role, content, thinking, isThinkingActive, thinkingStartedAt, thinkingDurationSeconds
        case isStreaming, toolCalls, approvals, artifacts, createdAt, completedAt, queuedAt, modelLabel, errorMessage
        case deliveryStatus, sendModel, sendEffort, sendOrchestratorPlanner
        case workedDurationMs, turnStartStepIndex, turnEndStepIndex
        case timelineSegments, planSteps, turnDiff, media, focusText
        case systemKind, compactionBeforeTokens, compactionAfterTokens, clientMessageId, isWorkingPlaceholder
    }

    init(
        id: String = UUID().uuidString,
        role: ChatRole,
        content: String = "",
        thinking: String = "",
        isThinkingActive: Bool = false,
        thinkingStartedAt: Date? = nil,
        thinkingDurationSeconds: Double? = nil,
        isStreaming: Bool = false,
        toolCalls: [ToolCallItem] = [],
        approvals: [ApprovalRequestItem] = [],
        artifacts: [ArtifactItem] = [],
        createdAt: Date = Date(),
        completedAt: Date? = nil,
        queuedAt: Date? = nil,
        modelLabel: String? = nil,
        errorMessage: String? = nil,
        deliveryStatus: MessageDeliveryStatus? = nil,
        sendModel: AntigravityModel? = nil,
        sendEffort: ThinkingEffortLevel? = nil,
        sendOrchestratorPlanner: OrchestratorPlannerModel? = nil,
        workedDurationMs: Int? = nil,
        turnStartStepIndex: Int? = nil,
        turnEndStepIndex: Int? = nil,
        timelineSegments: [ChatTimelineSegment] = [],
        planSteps: [PlanChecklistItem] = [],
        turnDiff: TurnDiffSummary? = nil,
        media: [UserMediaItem] = [],
        focusText: String? = nil,
        systemKind: String? = nil,
        compactionBeforeTokens: Int? = nil,
        compactionAfterTokens: Int? = nil,
        clientMessageId: String? = nil,
        isWorkingPlaceholder: Bool = false
    ) {
        self.id = id
        self.role = role
        self.content = content
        self.thinking = thinking
        self.isThinkingActive = isThinkingActive
        self.thinkingStartedAt = thinkingStartedAt
        self.thinkingDurationSeconds = thinkingDurationSeconds
        self.isStreaming = isStreaming
        self.toolCalls = toolCalls
        self.approvals = approvals
        self.artifacts = artifacts
        self.createdAt = createdAt
        self.completedAt = completedAt
        self.queuedAt = queuedAt
        self.modelLabel = modelLabel
        self.errorMessage = errorMessage
        self.deliveryStatus = deliveryStatus
        self.sendModel = sendModel
        self.sendEffort = sendEffort
        self.sendOrchestratorPlanner = sendOrchestratorPlanner
        self.workedDurationMs = workedDurationMs
        self.turnStartStepIndex = turnStartStepIndex
        self.turnEndStepIndex = turnEndStepIndex
        self.timelineSegments = timelineSegments
        self.planSteps = planSteps
        self.turnDiff = turnDiff
        self.media = media
        self.focusText = focusText
        self.systemKind = systemKind
        self.compactionBeforeTokens = compactionBeforeTokens
        self.compactionAfterTokens = compactionAfterTokens
        self.clientMessageId = clientMessageId
        self.isWorkingPlaceholder = isWorkingPlaceholder
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = (try? c.decode(String.self, forKey: .id)) ?? UUID().uuidString
        role = (try? c.decode(ChatRole.self, forKey: .role)) ?? .assistant
        content = (try? c.decode(String.self, forKey: .content)) ?? ""
        thinking = (try? c.decode(String.self, forKey: .thinking)) ?? ""
        isThinkingActive = (try? c.decode(Bool.self, forKey: .isThinkingActive)) ?? false
        thinkingStartedAt = Self.decodeFlexibleDate(container: c, key: .thinkingStartedAt)
        thinkingDurationSeconds = try? c.decodeIfPresent(Double.self, forKey: .thinkingDurationSeconds)
        isStreaming = (try? c.decode(Bool.self, forKey: .isStreaming)) ?? false
        toolCalls = (try? c.decode([ToolCallItem].self, forKey: .toolCalls)) ?? []
        approvals = (try? c.decode([ApprovalRequestItem].self, forKey: .approvals)) ?? []
        artifacts = (try? c.decode([ArtifactItem].self, forKey: .artifacts)) ?? []
        createdAt = Self.decodeFlexibleDate(container: c, key: .createdAt) ?? Date(timeIntervalSince1970: 0)
        completedAt = Self.decodeFlexibleDate(container: c, key: .completedAt)
        queuedAt = Self.decodeFlexibleDate(container: c, key: .queuedAt)
        modelLabel = try? c.decodeIfPresent(String.self, forKey: .modelLabel)
        errorMessage = try? c.decodeIfPresent(String.self, forKey: .errorMessage)
        deliveryStatus = try? c.decodeIfPresent(MessageDeliveryStatus.self, forKey: .deliveryStatus)
        sendModel = try? c.decodeIfPresent(AntigravityModel.self, forKey: .sendModel)
        sendEffort = try? c.decodeIfPresent(ThinkingEffortLevel.self, forKey: .sendEffort)
        sendOrchestratorPlanner = try? c.decodeIfPresent(OrchestratorPlannerModel.self, forKey: .sendOrchestratorPlanner)
        workedDurationMs = try? c.decodeIfPresent(Int.self, forKey: .workedDurationMs)
        turnStartStepIndex = try? c.decodeIfPresent(Int.self, forKey: .turnStartStepIndex)
        turnEndStepIndex = try? c.decodeIfPresent(Int.self, forKey: .turnEndStepIndex)
        timelineSegments = (try? c.decode([ChatTimelineSegment].self, forKey: .timelineSegments)) ?? []
        planSteps = (try? c.decode([PlanChecklistItem].self, forKey: .planSteps)) ?? []
        turnDiff = try? c.decodeIfPresent(TurnDiffSummary.self, forKey: .turnDiff)
        media = (try? c.decode([UserMediaItem].self, forKey: .media)) ?? []
        focusText = try? c.decodeIfPresent(String.self, forKey: .focusText)
        systemKind = try? c.decodeIfPresent(String.self, forKey: .systemKind)
        compactionBeforeTokens = try? c.decodeIfPresent(Int.self, forKey: .compactionBeforeTokens)
        compactionAfterTokens = try? c.decodeIfPresent(Int.self, forKey: .compactionAfterTokens)
        clientMessageId = try? c.decodeIfPresent(String.self, forKey: .clientMessageId)
        isWorkingPlaceholder = (try? c.decode(Bool.self, forKey: .isWorkingPlaceholder)) ?? false
    }

    private static func decodeFlexibleDate(container: KeyedDecodingContainer<CodingKeys>, key: CodingKeys) -> Date? {
        if let date = try? container.decodeIfPresent(Date.self, forKey: key) {
            return date
        }
        if let raw = try? container.decodeIfPresent(String.self, forKey: key) {
            return AntigravityDateCodec.parse(raw)
        }
        if let ts = try? container.decodeIfPresent(Double.self, forKey: key), ts > 0 {
            return Date(timeIntervalSince1970: ts)
        }
        return nil
    }
}

// MARK: - SSE Stream Event Envelope

struct StreamEventPayload: Decodable, Sendable {
    var seq: Int?
    var runId: String?
    var type: String
    var conversationId: String?
    var messageId: String?
    var stepIndex: Int?
    var delta: String?
    var text: String?
    var durationSeconds: Double?
    var toolId: String?
    var toolName: String?
    var toolCategory: String?
    var toolVerb: String?
    var toolSummary: String?
    var toolArgs: String?
    var toolOutput: String?
    var toolStatus: String?
    var fileUri: String?
    var startLine: Int?
    var endLine: Int?
    var diffAdditions: Int?
    var diffDeletions: Int?
    var exitCode: Int?
    var cwd: String?
    var resultCount: Int?
    var subagentConversationId: String?
    var isArtifact: Bool?
    var approvalId: String?
    var approvalTitle: String?
    var approvalDetail: String?
    var commandOrPath: String?
    var riskLevel: String?
    var artifactId: String?
    var artifactTitle: String?
    var artifactKind: String?
    var artifactContent: String?
    var artifactSummary: String?
    var requestFeedback: Bool?
    var planSteps: [PlanChecklistItem]?
    var compactionBeforeTokens: Int?
    var compactionAfterTokens: Int?
    var clientMessageId: String?
    var isInterrupting: Bool?
    var runState: String?
    var model: String?
    var error: String?

    init(type: String) {
        self.type = type
    }
}

struct BridgeHistoryResponse: Decodable, Sendable {
    var conversationId: String
    var title: String?
    var messages: [ChatMessage]
    var runState: ConversationRunState?
    var activityMode: ConversationActivityMode?
    var hasUnread: Bool?
    var needsDecision: Bool?
    var attentionKind: ConversationAttentionKind?
    var attentionLabel: String?
    var backgroundTaskCount: Int?
    var standbySummary: String?
    var activeModel: String?
    var activeEffort: String?
    var orchestratorPlanner: String?
    var activeModelLabel: String?
    var isOrchestrator: Bool?
    var projectId: String?
    var projectName: String?
    var workspacePaths: [String]?
    var totalMessages: Int?
    var hasMore: Bool?

    enum CodingKeys: String, CodingKey {
        case conversationId, title, messages, runState
        case activityMode, hasUnread, needsDecision, attentionKind, attentionLabel, backgroundTaskCount, standbySummary
        case activeModel, activeEffort
        case orchestratorPlanner, activeModelLabel, isOrchestrator
        case projectId, projectName, workspacePaths, totalMessages, hasMore
    }

    init(
        conversationId: String,
        title: String? = nil,
        messages: [ChatMessage] = [],
        runState: ConversationRunState? = nil,
        activityMode: ConversationActivityMode? = nil,
        hasUnread: Bool? = nil,
        needsDecision: Bool? = nil,
        attentionKind: ConversationAttentionKind? = nil,
        attentionLabel: String? = nil,
        backgroundTaskCount: Int? = nil,
        standbySummary: String? = nil,
        activeModel: String? = nil,
        activeEffort: String? = nil,
        orchestratorPlanner: String? = nil,
        activeModelLabel: String? = nil,
        isOrchestrator: Bool? = nil,
        projectId: String? = nil,
        projectName: String? = nil,
        workspacePaths: [String]? = nil,
        totalMessages: Int? = nil,
        hasMore: Bool? = nil
    ) {
        self.conversationId = conversationId
        self.title = title
        self.messages = messages
        self.runState = runState
        self.activityMode = activityMode
        self.hasUnread = hasUnread
        self.needsDecision = needsDecision
        self.attentionKind = attentionKind
        self.attentionLabel = attentionLabel
        self.backgroundTaskCount = backgroundTaskCount
        self.standbySummary = standbySummary
        self.activeModel = activeModel
        self.activeEffort = activeEffort
        self.orchestratorPlanner = orchestratorPlanner
        self.activeModelLabel = activeModelLabel
        self.isOrchestrator = isOrchestrator
        self.projectId = projectId
        self.projectName = projectName
        self.workspacePaths = workspacePaths
        self.totalMessages = totalMessages
        self.hasMore = hasMore
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        conversationId = (try? c.decodeIfPresent(String.self, forKey: .conversationId)) ?? ""
        title = try? c.decodeIfPresent(String.self, forKey: .title)
        messages = (try? c.decodeIfPresent([ChatMessage].self, forKey: .messages)) ?? []
        runState = try? c.decodeIfPresent(ConversationRunState.self, forKey: .runState)
        activityMode = try? c.decodeIfPresent(ConversationActivityMode.self, forKey: .activityMode)
        hasUnread = try? c.decodeIfPresent(Bool.self, forKey: .hasUnread)
        needsDecision = try? c.decodeIfPresent(Bool.self, forKey: .needsDecision)
        attentionKind = try? c.decodeIfPresent(ConversationAttentionKind.self, forKey: .attentionKind)
        attentionLabel = try? c.decodeIfPresent(String.self, forKey: .attentionLabel)
        backgroundTaskCount = try? c.decodeIfPresent(Int.self, forKey: .backgroundTaskCount)
        standbySummary = try? c.decodeIfPresent(String.self, forKey: .standbySummary)
        activeModel = try? c.decodeIfPresent(String.self, forKey: .activeModel)
        activeEffort = try? c.decodeIfPresent(String.self, forKey: .activeEffort)
        orchestratorPlanner = try? c.decodeIfPresent(String.self, forKey: .orchestratorPlanner)
        activeModelLabel = try? c.decodeIfPresent(String.self, forKey: .activeModelLabel)
        isOrchestrator = try? c.decodeIfPresent(Bool.self, forKey: .isOrchestrator)
        projectId = try? c.decodeIfPresent(String.self, forKey: .projectId)
        projectName = try? c.decodeIfPresent(String.self, forKey: .projectName)
        workspacePaths = try? c.decodeIfPresent([String].self, forKey: .workspacePaths)
        totalMessages = try? c.decodeIfPresent(Int.self, forKey: .totalMessages)
        hasMore = try? c.decodeIfPresent(Bool.self, forKey: .hasMore)
    }
}

typealias ConversationMessagesResponse = BridgeHistoryResponse

// MARK: - Projects & Remote Filesystem Models

struct ProjectFolderItem: Identifiable, Codable, Equatable, Hashable, Sendable {
    var uri: String
    var path: String
    var displayPath: String
    var exists: Bool
    var isGitRepo: Bool
    var gitBranch: String?

    var id: String { uri.isEmpty ? path : uri }

    enum CodingKeys: String, CodingKey {
        case uri, path, displayPath, exists, isGitRepo, gitBranch
    }

    init(
        uri: String,
        path: String,
        displayPath: String,
        exists: Bool = true,
        isGitRepo: Bool = false,
        gitBranch: String? = nil
    ) {
        self.uri = uri
        self.path = path
        self.displayPath = displayPath
        self.exists = exists
        self.isGitRepo = isGitRepo
        self.gitBranch = gitBranch
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        path = (try? c.decodeIfPresent(String.self, forKey: .path)) ?? ""
        uri = (try? c.decodeIfPresent(String.self, forKey: .uri)) ?? (path.isEmpty ? "" : "file://\(path)")
        displayPath = (try? c.decodeIfPresent(String.self, forKey: .displayPath)) ?? path
        exists = (try? c.decodeIfPresent(Bool.self, forKey: .exists)) ?? true
        isGitRepo = (try? c.decodeIfPresent(Bool.self, forKey: .isGitRepo)) ?? false
        gitBranch = try? c.decodeIfPresent(String.self, forKey: .gitBranch)
    }
}

struct ProjectSummary: Identifiable, Codable, Equatable, Hashable, Sendable {
    var id: String
    var name: String
    var isGlobal: Bool
    var isSidecar: Bool
    var sidecarId: String?
    var archived: Bool
    var folders: [ProjectFolderItem]
    var primaryPath: String?
    var workspaceLabel: String?
    var conversationCount: Int
    var activeConversationCount: Int
    var runningConversationCount: Int
    var totalTokens: Int
    var lastActiveAt: String?

    enum CodingKeys: String, CodingKey {
        case id, name, isGlobal, isSidecar, sidecarId, archived, folders
        case primaryPath, workspaceLabel, conversationCount, activeConversationCount
        case runningConversationCount, totalTokens, lastActiveAt
    }

    init(
        id: String,
        name: String,
        isGlobal: Bool = false,
        isSidecar: Bool = false,
        sidecarId: String? = nil,
        archived: Bool = false,
        folders: [ProjectFolderItem] = [],
        primaryPath: String? = nil,
        workspaceLabel: String? = nil,
        conversationCount: Int = 0,
        activeConversationCount: Int = 0,
        runningConversationCount: Int = 0,
        totalTokens: Int = 0,
        lastActiveAt: String? = nil
    ) {
        self.id = id
        self.name = name
        self.isGlobal = isGlobal
        self.isSidecar = isSidecar
        self.sidecarId = sidecarId
        self.archived = archived
        self.folders = folders
        self.primaryPath = primaryPath
        self.workspaceLabel = workspaceLabel
        self.conversationCount = conversationCount
        self.activeConversationCount = activeConversationCount
        self.runningConversationCount = runningConversationCount
        self.totalTokens = totalTokens
        self.lastActiveAt = lastActiveAt
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = (try? c.decodeIfPresent(String.self, forKey: .id)) ?? UUID().uuidString
        name = (try? c.decodeIfPresent(String.self, forKey: .name)) ?? "未命名项目"
        isGlobal = (try? c.decodeIfPresent(Bool.self, forKey: .isGlobal)) ?? false
        isSidecar = (try? c.decodeIfPresent(Bool.self, forKey: .isSidecar)) ?? false
        sidecarId = try? c.decodeIfPresent(String.self, forKey: .sidecarId)
        archived = (try? c.decodeIfPresent(Bool.self, forKey: .archived)) ?? false
        folders = (try? c.decodeIfPresent([ProjectFolderItem].self, forKey: .folders)) ?? []
        primaryPath = try? c.decodeIfPresent(String.self, forKey: .primaryPath)
        workspaceLabel = try? c.decodeIfPresent(String.self, forKey: .workspaceLabel)
        conversationCount = (try? c.decodeIfPresent(Int.self, forKey: .conversationCount)) ?? 0
        activeConversationCount = (try? c.decodeIfPresent(Int.self, forKey: .activeConversationCount)) ?? 0
        runningConversationCount = (try? c.decodeIfPresent(Int.self, forKey: .runningConversationCount)) ?? 0
        totalTokens = (try? c.decodeIfPresent(Int.self, forKey: .totalTokens)) ?? 0
        lastActiveAt = try? c.decodeIfPresent(String.self, forKey: .lastActiveAt)
    }

    var lastActiveDate: Date? {
        guard let lastActiveAt, !lastActiveAt.isEmpty else { return nil }
        return AntigravityDateCodec.parse(lastActiveAt)
    }

    var primaryDisplayPath: String? {
        if let first = folders.first, !first.displayPath.isEmpty {
            return first.displayPath
        }
        if let primaryPath, !primaryPath.isEmpty {
            return primaryPath
        }
        return nil
    }

    var primaryGitBranch: String? {
        folders.first(where: { $0.isGitRepo && !($0.gitBranch?.isEmpty ?? true) })?.gitBranch
    }

    var hasExistingFolder: Bool {
        folders.contains(where: { $0.exists })
    }
}

struct ProjectsResponse: Decodable, Equatable, Sendable {
    var defaultProjectDir: String?
    var lastSelectedProjectId: String?
    var projects: [ProjectSummary]

    enum CodingKeys: String, CodingKey {
        case defaultProjectDir, lastSelectedProjectId, projects
    }

    init(defaultProjectDir: String? = nil, lastSelectedProjectId: String? = nil, projects: [ProjectSummary] = []) {
        self.defaultProjectDir = defaultProjectDir
        self.lastSelectedProjectId = lastSelectedProjectId
        self.projects = projects
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        defaultProjectDir = try? c.decodeIfPresent(String.self, forKey: .defaultProjectDir)
        lastSelectedProjectId = try? c.decodeIfPresent(String.self, forKey: .lastSelectedProjectId)
        projects = (try? c.decodeIfPresent([ProjectSummary].self, forKey: .projects)) ?? []
    }
}

struct CreateProjectRequest: Encodable, Sendable {
    var name: String
    var folderPaths: [String]
    var createDirectory: Bool
}

struct UpdateProjectRequest: Encodable, Sendable {
    var name: String?
    var folderPaths: [String]?
    var archived: Bool?
}

struct DeleteProjectResponse: Decodable, Equatable, Sendable {
    var deleted: Bool
    var id: String

    enum CodingKeys: String, CodingKey {
        case deleted, id
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        deleted = (try? c.decodeIfPresent(Bool.self, forKey: .deleted)) ?? false
        id = (try? c.decodeIfPresent(String.self, forKey: .id)) ?? ""
    }
}

struct FsQuickRoot: Identifiable, Codable, Equatable, Hashable, Sendable {
    var label: String
    var path: String
    var displayPath: String

    var id: String { path }

    enum CodingKeys: String, CodingKey {
        case label, path, displayPath
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        path = (try? c.decodeIfPresent(String.self, forKey: .path)) ?? ""
        label = (try? c.decodeIfPresent(String.self, forKey: .label)) ?? (path as NSString).lastPathComponent
        displayPath = (try? c.decodeIfPresent(String.self, forKey: .displayPath)) ?? path
    }
}

struct FsBrowseEntry: Identifiable, Codable, Equatable, Hashable, Sendable {
    var name: String
    var path: String
    var uri: String
    var isDir: Bool
    var sizeBytes: Int
    var modifiedAt: String?
    var language: String

    var id: String { path.isEmpty ? name : path }

    enum CodingKeys: String, CodingKey {
        case name, path, uri, isDir, sizeBytes, modifiedAt, language
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        name = (try? c.decodeIfPresent(String.self, forKey: .name)) ?? ""
        path = (try? c.decodeIfPresent(String.self, forKey: .path)) ?? ""
        uri = (try? c.decodeIfPresent(String.self, forKey: .uri)) ?? (path.isEmpty ? "" : "file://\(path)")
        isDir = (try? c.decodeIfPresent(Bool.self, forKey: .isDir)) ?? false
        sizeBytes = (try? c.decodeIfPresent(Int.self, forKey: .sizeBytes)) ?? 0
        modifiedAt = try? c.decodeIfPresent(String.self, forKey: .modifiedAt)
        language = (try? c.decodeIfPresent(String.self, forKey: .language)) ?? ""
    }
}

struct FsBrowseResponse: Decodable, Equatable, Sendable {
    var currentPath: String
    var displayPath: String
    var parentPath: String?
    var isGitRepo: Bool
    var gitBranch: String?
    var truncated: Bool
    var quickRoots: [FsQuickRoot]
    var entries: [FsBrowseEntry]

    enum CodingKeys: String, CodingKey {
        case currentPath, displayPath, parentPath, isGitRepo, gitBranch, truncated, quickRoots, entries
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        currentPath = (try? c.decodeIfPresent(String.self, forKey: .currentPath)) ?? ""
        displayPath = (try? c.decodeIfPresent(String.self, forKey: .displayPath)) ?? currentPath
        parentPath = try? c.decodeIfPresent(String.self, forKey: .parentPath)
        isGitRepo = (try? c.decodeIfPresent(Bool.self, forKey: .isGitRepo)) ?? false
        gitBranch = try? c.decodeIfPresent(String.self, forKey: .gitBranch)
        truncated = (try? c.decodeIfPresent(Bool.self, forKey: .truncated)) ?? false
        quickRoots = (try? c.decodeIfPresent([FsQuickRoot].self, forKey: .quickRoots)) ?? []
        entries = (try? c.decodeIfPresent([FsBrowseEntry].self, forKey: .entries)) ?? []
    }
}

struct FsMkdirRequest: Encodable, Sendable {
    var parentPath: String
    var name: String
}

struct FsMkdirResponse: Decodable, Equatable, Sendable {
    var name: String
    var path: String
    var uri: String
    var displayPath: String
    var alreadyExisted: Bool

    enum CodingKeys: String, CodingKey {
        case name, path, uri, displayPath, alreadyExisted
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        name = (try? c.decodeIfPresent(String.self, forKey: .name)) ?? ""
        path = (try? c.decodeIfPresent(String.self, forKey: .path)) ?? ""
        uri = (try? c.decodeIfPresent(String.self, forKey: .uri)) ?? (path.isEmpty ? "" : "file://\(path)")
        displayPath = (try? c.decodeIfPresent(String.self, forKey: .displayPath)) ?? path
        alreadyExisted = (try? c.decodeIfPresent(Bool.self, forKey: .alreadyExisted)) ?? false
    }
}

struct ConversationDetectedModel: Equatable, Sendable {
    var model: AntigravityModel
    var effort: ThinkingEffortLevel
    var orchestratorPlanner: OrchestratorPlannerModel
    var isOrchestrator: Bool
    var displayLabel: String?
}

struct ApprovalSubmitResponse: Decodable, Sendable {
    var status: String?
    var applied: Bool?
    var desktopRequired: Bool?
    var message: String?
}

struct MarkViewedResponse: Decodable, Sendable {
    var status: String?
    var conversationId: String?
    var viewedAt: Double?
    var attentionCount: Int?
}

struct BridgeHealthResponse: Decodable, Sendable {
    var status: String
    var hostname: String?
    var version: String?
    var languageServerConnected: Bool?
    var antigravityOnline: Bool?
    var studioRevision: Int?
    var runningConversations: Int?
    var standbyConversations: Int?
    var waitingDecisionCount: Int?
    var unreadConversations: Int?
    var attentionCount: Int?
    var sdkAvailable: Bool?
    var preventSleepActive: Bool?
    var lanURL: String?
    var tailscaleURL: String?
    var projects: [String]?

    init(
        status: String,
        hostname: String? = nil,
        version: String? = nil,
        languageServerConnected: Bool? = nil,
        antigravityOnline: Bool? = nil,
        studioRevision: Int? = nil,
        runningConversations: Int? = nil,
        standbyConversations: Int? = nil,
        waitingDecisionCount: Int? = nil,
        unreadConversations: Int? = nil,
        attentionCount: Int? = nil,
        sdkAvailable: Bool? = nil,
        preventSleepActive: Bool? = nil,
        lanURL: String? = nil,
        tailscaleURL: String? = nil,
        projects: [String]? = nil
    ) {
        self.status = status
        self.hostname = hostname
        self.version = version
        self.languageServerConnected = languageServerConnected
        self.antigravityOnline = antigravityOnline
        self.studioRevision = studioRevision
        self.runningConversations = runningConversations
        self.standbyConversations = standbyConversations
        self.waitingDecisionCount = waitingDecisionCount
        self.unreadConversations = unreadConversations
        self.attentionCount = attentionCount
        self.sdkAvailable = sdkAvailable
        self.preventSleepActive = preventSleepActive
        self.lanURL = lanURL
        self.tailscaleURL = tailscaleURL
        self.projects = projects
    }
}

enum AntigravityDateCodec {
    static let fractionalStyle = Date.ISO8601FormatStyle(includingFractionalSeconds: true)
    static let basicStyle = Date.ISO8601FormatStyle(includingFractionalSeconds: false)

    nonisolated(unsafe) private static let parseCache: NSCache<NSString, NSDate> = {
        let cache = NSCache<NSString, NSDate>()
        cache.countLimit = 512
        return cache
    }()

    static func parse(_ raw: String) -> Date? {
        guard !raw.isEmpty else { return nil }
        let key = raw as NSString
        if let hit = parseCache.object(forKey: key) {
            return hit as Date
        }
        guard let parsed = (try? fractionalStyle.parse(raw)) ?? (try? basicStyle.parse(raw)) else {
            return nil
        }
        parseCache.setObject(parsed as NSDate, forKey: key)
        return parsed
    }

    static func format(_ date: Date) -> String {
        fractionalStyle.format(date)
    }
}
