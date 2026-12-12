import SwiftUI

enum GlassMaterialPreference: String, Codable, CaseIterable, Identifiable, Sendable {
    case regular
    case clear

    var id: String { rawValue }

    var title: String {
        switch self {
        case .regular: return "标准液态玻璃"
        case .clear: return "高透晶莹玻璃"
        }
    }

    var swiftUIGlass: Glass {
        switch self {
        case .regular: return .regular
        case .clear: return .clear
        }
    }
}

enum AppAppearanceMode: String, Codable, CaseIterable, Identifiable, Sendable {
    case system
    case light
    case dark

    var id: String { rawValue }

    var title: String {
        switch self {
        case .system: return "跟随系统"
        case .light: return "浅色"
        case .dark: return "深色"
        }
    }

    var colorScheme: ColorScheme? {
        switch self {
        case .system: return nil
        case .light: return .light
        case .dark: return .dark
        }
    }
}

/// Antigravity 官方思考强度档位（对应官方文档 Low / Medium / High / Extra(xhigh)）
enum ThinkingEffortLevel: Int, Codable, CaseIterable, Identifiable, Sendable {
    case low = 0
    case medium = 1
    case high = 2
    case extra = 3

    var id: Int { rawValue }

    var shortTitle: String {
        switch self {
        case .low: return "低"
        case .medium: return "中"
        case .high: return "高"
        case .extra: return "极高"
        }
    }

    var fullTitle: String {
        switch self {
        case .low: return "低 · 快速响应"
        case .medium: return "中 · 均衡推理"
        case .high: return "高 · 深度思考"
        case .extra: return "极高 · 极限推理"
        }
    }

    var symbolName: String {
        switch self {
        case .low: return "bolt"
        case .medium: return "gauge.medium"
        case .high: return "flame"
        case .extra: return "sparkles"
        }
    }

    var apiSuffix: String {
        switch self {
        case .low: return "low"
        case .medium: return "medium"
        case .high: return "high"
        case .extra: return "xhigh"
        }
    }
}

/// 蜂群编排器（Orchestrator）可选的主规划核模型
/// 编排模式下主核负责规划决策，日常步骤自动分流给 Gemini 4 Hydrogen (1H) 后台高速执行
enum OrchestratorPlannerModel: String, Codable, CaseIterable, Identifiable, Sendable {
    case neon = "neon"
    case carbon = "carbon"
    case argon = "argon"

    var id: String { rawValue }

    var title: String {
        switch self {
        case .neon: return "Gemini 4 Neon"
        case .carbon: return "Gemini 4 Carbon"
        case .argon: return "Gemini 4 Argon"
        }
    }

    var shortTitle: String {
        switch self {
        case .neon: return "Neon"
        case .carbon: return "Carbon"
        case .argon: return "Argon"
        }
    }

    var subtitle: String {
        switch self {
        case .neon: return "旗舰深度规划 · 常规步骤自动分流至 1H"
        case .carbon: return "长程工程规划 · 协同 1H 极速执行"
        case .argon: return "均衡视觉分析规划 · 协同 1H 执行"
        }
    }

    var symbolName: String {
        switch self {
        case .neon: return "sparkle"
        case .carbon: return "diamond"
        case .argon: return "hexagon"
        }
    }

    /// 严格对照 Language Server GetUserStatus 返回的编排器 modelId
    var modelID: String {
        switch self {
        case .neon: return "gemini-pro-orchestrator-neon"
        case .carbon: return "gemini-pro-orchestrator"
        case .argon: return "gemini-pro-orchestrator-argon"
        }
    }

    var supportedEfforts: [ThinkingEffortLevel] {
        switch self {
        case .neon:
            return [.low, .medium, .high, .extra]
        case .carbon, .argon:
            return [.low, .medium, .high]
        }
    }

    func clampedEffort(_ desired: ThinkingEffortLevel) -> ThinkingEffortLevel {
        if supportedEfforts.contains(desired) { return desired }
        return supportedEfforts.last ?? .high
    }

    func modelID(effort: ThinkingEffortLevel) -> String {
        "gemini-pro-orchestrator-\(rawValue)-\(clampedEffort(effort).apiSuffix)"
    }
}

/// Antigravity 官方当前在架模型体系（严格对照桌面端 GetUserStatus 20 项实时配置）
enum AntigravityModel: String, Codable, CaseIterable, Identifiable, Sendable {
    case gemini4Neon = "gemini-4-neon"
    case gemini4Carbon = "gemini-4-carbon"
    case gemini4Hydrogen = "gemini-4-hydrogen"
    case orchestrator = "orchestrator"
    case claudeOpus55 = "claude-opus-5-5"
    case claudeSonnet55 = "claude-sonnet-5-5"

    init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        let raw = (try? container.decode(String.self)) ?? ""
        self = Self.fromBridgeIdentifier(raw) ?? .gemini4Neon
    }

    static func fromBridgeIdentifier(_ raw: String) -> AntigravityModel? {
        let normalized = raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        switch normalized {
        case "claude-opus-5-5-thinking", "claude-opus-5-5":
            return .claudeOpus55
        case "claude-sonnet-5-5-thinking", "claude-sonnet-5-5":
            return .claudeSonnet55
        // 已下架旧模型向当前同定位在架模型平滑回退，防止旧缓存与历史会话解析异常
        case "gemini-4-argon":
            return .gemini4Carbon
        case "gemini-3.8-flash":
            return .gemini4Hydrogen
        case "gpt-oss-120b", "gpt-oss-120b-medium":
            return .gemini4Neon
        default:
            return AntigravityModel(rawValue: normalized)
        }
    }

    var id: String { rawValue }

    enum ModelFamily: String, CaseIterable, Identifiable, Sendable {
        case gemini = "Gemini"
        case claude = "Claude"

        var id: String { rawValue }
    }

    var family: ModelFamily {
        switch self {
        case .gemini4Neon, .gemini4Carbon, .gemini4Hydrogen, .orchestrator:
            return .gemini
        case .claudeOpus55, .claudeSonnet55:
            return .claude
        }
    }

    static let geminiModels: [AntigravityModel] = [
        .gemini4Neon, .gemini4Carbon, .gemini4Hydrogen, .orchestrator
    ]

    static let claudeModels: [AntigravityModel] = [
        .claudeOpus55, .claudeSonnet55
    ]

    var isCoreRecommended: Bool {
        switch self {
        case .gemini4Neon, .gemini4Carbon, .gemini4Hydrogen, .orchestrator:
            return true
        case .claudeOpus55, .claudeSonnet55:
            return false
        }
    }

    var title: String {
        switch self {
        case .gemini4Neon: return "Gemini 4 Neon"
        case .gemini4Carbon: return "Gemini 4 Carbon"
        case .gemini4Hydrogen: return "Gemini 4 Hydrogen"
        case .orchestrator: return "Orchestrator 编排器"
        case .claudeOpus55: return "Claude Opus 5.5"
        case .claudeSonnet55: return "Claude Sonnet 5.5"
        }
    }

    var shortTitle: String {
        switch self {
        case .gemini4Neon: return "Gemini 4 Neon"
        case .gemini4Carbon: return "Gemini 4 Carbon"
        case .gemini4Hydrogen: return "Gemini 4 Hydrogen"
        case .orchestrator: return "编排器"
        case .claudeOpus55: return "Claude Opus 5.5"
        case .claudeSonnet55: return "Claude Sonnet 5.5"
        }
    }

    var subtitle: String {
        switch self {
        case .gemini4Neon: return "旗舰深度推理 · 支持极高思考强度"
        case .gemini4Carbon: return "长程工程推理 · 均衡架构与编码"
        case .gemini4Hydrogen: return "高吞吐极速执行 · 支持极高思考强度"
        case .orchestrator: return "选择主规划核 + 自动分流 1H 执行"
        case .claudeOpus55: return "深度复杂推演与长程编码"
        case .claudeSonnet55: return "敏捷代码理解与日常开发"
        }
    }

    var symbolName: String {
        switch self {
        case .gemini4Neon: return "sparkle"
        case .gemini4Carbon: return "diamond"
        case .gemini4Hydrogen: return "bolt"
        case .orchestrator: return "point.3.connected.trianglepath.dotted"
        case .claudeOpus55: return "cpu"
        case .claudeSonnet55: return "circle.hexagongrid"
        }
    }

    var supportedEfforts: [ThinkingEffortLevel] {
        switch self {
        case .gemini4Neon, .gemini4Hydrogen:
            return [.low, .medium, .high, .extra]
        case .gemini4Carbon, .claudeOpus55, .claudeSonnet55:
            return [.low, .medium, .high]
        case .orchestrator:
            return []
        }
    }

    var supportsAdjustableEffort: Bool {
        supportedEfforts.count > 1 || self == .orchestrator
    }

    func supportedEfforts(orchestratorPlanner: OrchestratorPlannerModel) -> [ThinkingEffortLevel] {
        if self == .orchestrator {
            return orchestratorPlanner.supportedEfforts
        }
        return supportedEfforts
    }

    func clampedEffort(_ desired: ThinkingEffortLevel, orchestratorPlanner: OrchestratorPlannerModel = .neon) -> ThinkingEffortLevel {
        let list = supportedEfforts(orchestratorPlanner: orchestratorPlanner)
        guard !list.isEmpty else { return .high }
        if list.contains(desired) { return desired }
        return list.last ?? .high
    }

    func resolvedModelID(effort: ThinkingEffortLevel, orchestratorPlanner: OrchestratorPlannerModel = .neon) -> String {
        if self == .orchestrator {
            return orchestratorPlanner.modelID(effort: effort)
        }
        let safe = clampedEffort(effort, orchestratorPlanner: orchestratorPlanner)
        return "\(rawValue)-\(safe.apiSuffix)"
    }

    func displaySummary(effort: ThinkingEffortLevel, orchestratorPlanner: OrchestratorPlannerModel = .neon) -> String {
        if self == .orchestrator {
            return "编排器 · \(orchestratorPlanner.shortTitle) · \(orchestratorPlanner.clampedEffort(effort).shortTitle)"
        }
        if supportsAdjustableEffort {
            return "\(shortTitle) · \(clampedEffort(effort, orchestratorPlanner: orchestratorPlanner).shortTitle)"
        }
        return shortTitle
    }
}

struct RemoteModelGroup: Codable, Equatable, Identifiable, Sendable {
    var id: String
    var displayName: String
    var supportedEfforts: [String]
    var tag: String?
    var description: String?
}

struct RemoteOrchestratorOption: Codable, Equatable, Identifiable, Sendable {
    var id: String
    var plannerName: String
    var modelId: String
    var supportedEfforts: [String]?
    var description: String?
}

struct RemoteModelCatalog: Codable, Equatable, Sendable {
    var defaultModelId: String
    var groups: [RemoteModelGroup]
    var orchestratorPlanners: [RemoteOrchestratorOption]
}

enum ToolPermissionPreset: String, Codable, CaseIterable, Identifiable, Sendable {
    case auto = "auto"
    case requestReview = "request-review"
    case strict = "strict"
    case proceedInSandbox = "proceed-in-sandbox"

    var id: String { rawValue }

    var title: String {
        switch self {
        case .auto: return "智能评估"
        case .requestReview: return "逐项确认"
        case .strict: return "严格审批"
        case .proceedInSandbox: return "沙盒自动放行"
        }
    }
}

struct SlashCommandDefinition: Identifiable, Hashable, Sendable {
    let id: String
    let command: String
    let title: String
    let detail: String
    let symbolName: String

    static let builtIn: [SlashCommandDefinition] = [
        SlashCommandDefinition(id: "plan", command: "/plan ", title: "规划方案", detail: "先拆解架构与实施步骤再执行", symbolName: "list.bullet.indent"),
        SlashCommandDefinition(id: "goal", command: "/goal ", title: "长程目标", detail: "持续推进直至目标完整闭环", symbolName: "flag"),
        SlashCommandDefinition(id: "boost", command: "/boost ", title: "深度思考", detail: "多维度推理、策略权衡与严格校验", symbolName: "sparkle"),
        SlashCommandDefinition(id: "grill", command: "/grill-me ", title: "需求对齐", detail: "通过交互追问明确设计取舍", symbolName: "text.bubble"),
        SlashCommandDefinition(id: "schedule", command: "/schedule ", title: "定时任务", detail: "创建周期性或延时执行的后台计划", symbolName: "clock"),
        SlashCommandDefinition(id: "teamwork", command: "/teamwork ", title: "多代理协作", detail: "并行拆分复杂项目交由团队协作", symbolName: "person.2"),
        SlashCommandDefinition(id: "compact", command: "/compact", title: "压缩上下文", detail: "精简当前会话上下文窗口", symbolName: "arrow.down.right.and.arrow.up.left"),
        SlashCommandDefinition(id: "learn", command: "/learn ", title: "记忆沉淀", detail: "将经验规范持久化供后续任务复用", symbolName: "bookmark")
    ]
}

struct AppPreferences: Codable, Equatable, Sendable {
    var appearanceMode: AppAppearanceMode = .system
    var glassMaterial: GlassMaterialPreference = .regular
    var defaultModel: AntigravityModel = .gemini4Neon
    var defaultEffort: ThinkingEffortLevel = .high
    var defaultOrchestratorPlanner: OrchestratorPlannerModel = .neon
    var permissionPreset: ToolPermissionPreset = .auto
    var autoReconnect: Bool = true
    var showCodeLineNumbers: Bool = true
    var showQuotaPaceBadges: Bool = true
    var autoCollapseThinkingAfterDone: Bool = true
    var hapticFeedbackEnabled: Bool = true
    var weeklyQuotaPlan: WeeklyQuotaPlan = .ultra

    init() {}

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.appearanceMode = (try? c.decode(AppAppearanceMode.self, forKey: .appearanceMode)) ?? .system
        self.glassMaterial = (try? c.decode(GlassMaterialPreference.self, forKey: .glassMaterial)) ?? .regular
        self.defaultModel = (try? c.decode(AntigravityModel.self, forKey: .defaultModel)) ?? .gemini4Neon
        self.defaultEffort = (try? c.decode(ThinkingEffortLevel.self, forKey: .defaultEffort)) ?? .high
        self.defaultOrchestratorPlanner = (try? c.decode(OrchestratorPlannerModel.self, forKey: .defaultOrchestratorPlanner)) ?? .neon
        self.permissionPreset = (try? c.decode(ToolPermissionPreset.self, forKey: .permissionPreset)) ?? .auto
        self.autoReconnect = (try? c.decode(Bool.self, forKey: .autoReconnect)) ?? true
        self.showCodeLineNumbers = (try? c.decode(Bool.self, forKey: .showCodeLineNumbers)) ?? true
        self.showQuotaPaceBadges = (try? c.decode(Bool.self, forKey: .showQuotaPaceBadges)) ?? true
        self.autoCollapseThinkingAfterDone = (try? c.decode(Bool.self, forKey: .autoCollapseThinkingAfterDone)) ?? true
        self.hapticFeedbackEnabled = (try? c.decode(Bool.self, forKey: .hapticFeedbackEnabled)) ?? true
        self.weeklyQuotaPlan = (try? c.decode(WeeklyQuotaPlan.self, forKey: .weeklyQuotaPlan)) ?? .ultra
    }
}
