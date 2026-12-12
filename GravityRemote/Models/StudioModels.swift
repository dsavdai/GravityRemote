import Foundation
import SwiftUI

enum StudioTab: String, CaseIterable, Identifiable, Sendable {
    case overview = "overview"
    case models = "models"
    case quotas = "quotas"

    var id: String { rawValue }

    var title: String {
        switch self {
        case .overview: return "总览"
        case .models: return "模型"
        case .quotas: return "配额"
        }
    }
}

enum StudioTimeRange: String, CaseIterable, Identifiable, Sendable {
    case all = "all"
    case days30 = "30d"
    case days7 = "7d"

    var id: String { rawValue }

    var title: String {
        switch self {
        case .all: return "全部"
        case .days30: return "30 天"
        case .days7: return "7 天"
        }
    }
}

struct StudioRunningItem: Identifiable, Codable, Equatable, Sendable {
    var id: String
    var title: String
    var activityMode: String?
}

struct StudioStandbyItem: Identifiable, Codable, Equatable, Sendable {
    var id: String
    var title: String
    var activityMode: String?
    var backgroundTaskCount: Int?
    var summary: String?
    var updatedAt: String?
}

struct StudioAttentionItem: Identifiable, Codable, Equatable, Sendable {
    var id: String
    var title: String
    var attentionKind: String
    var activityMode: String?
    var label: String?
    var backgroundTaskCount: Int?
    var updatedAt: String?

    var isDecision: Bool { attentionKind.lowercased() == "decision" }
}

struct StudioHeatCell: Identifiable, Codable, Equatable, Sendable {
    var date: String
    var tokens: Int
    var level: Int

    var id: String { date }
}

struct StudioWorkspaceOption: Identifiable, Codable, Equatable, Sendable {
    var id: String
    var tokens: Int
    var sessions: Int
    var isCurrent: Bool
    var projectId: String?
    var primaryPath: String?

    enum CodingKeys: String, CodingKey {
        case id, tokens, sessions, isCurrent, projectId, primaryPath
    }

    init(
        id: String,
        tokens: Int,
        sessions: Int,
        isCurrent: Bool,
        projectId: String? = nil,
        primaryPath: String? = nil
    ) {
        self.id = id
        self.tokens = tokens
        self.sessions = sessions
        self.isCurrent = isCurrent
        self.projectId = projectId
        self.primaryPath = primaryPath
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = (try? c.decodeIfPresent(String.self, forKey: .id)) ?? ""
        tokens = (try? c.decodeIfPresent(Int.self, forKey: .tokens)) ?? 0
        sessions = (try? c.decodeIfPresent(Int.self, forKey: .sessions)) ?? 0
        isCurrent = (try? c.decodeIfPresent(Bool.self, forKey: .isCurrent)) ?? false
        projectId = try? c.decodeIfPresent(String.self, forKey: .projectId)
        primaryPath = try? c.decodeIfPresent(String.self, forKey: .primaryPath)
    }
}

struct StudioModelUsageItem: Identifiable, Codable, Equatable, Sendable {
    var id: String
    var tokens: Int
    var input: Int
    var output: Int
    var cacheRead: Int
    var cacheWrite: Int
    var subagentTokens: Int
    var calls: Int
    var sessions: Int
    var cacheHitRate: Double?
    var share: Double
    var camp: String

    var totalInputTokens: Int {
        input + cacheRead + cacheWrite
    }

    var subagentPercent: Int? {
        guard tokens > 0, subagentTokens > 0 else { return nil }
        return Int((Double(subagentTokens) / Double(tokens) * 100.0).rounded())
    }
}

struct StudioModelDayPoint: Identifiable, Codable, Equatable, Sendable {
    var date: String
    var label: String
    var totalTokens: Int
    var models: [String: Int]

    var id: String { date }
}

struct StudioQuotaWindow: Codable, Equatable, Sendable {
    var available: Bool
    var id: String?
    var remaining: Double?
    var resetAt: String?
    var expired: Bool
    var disabled: Bool
    var endRemaining: Double?
    var willExhaust: Bool?
    var exhaustInMs: Int?
    var paceRatio: Double?
    var status: String?

    enum CodingKeys: String, CodingKey {
        case available, id, remaining, resetAt, expired, disabled
        case endRemaining, willExhaust, exhaustInMs, paceRatio, status
    }

    init(
        available: Bool = false,
        id: String? = nil,
        remaining: Double? = nil,
        resetAt: String? = nil,
        expired: Bool = false,
        disabled: Bool = false,
        endRemaining: Double? = nil,
        willExhaust: Bool? = nil,
        exhaustInMs: Int? = nil,
        paceRatio: Double? = nil,
        status: String? = nil
    ) {
        self.available = available
        self.id = id
        self.remaining = remaining
        self.resetAt = resetAt
        self.expired = expired
        self.disabled = disabled
        self.endRemaining = endRemaining
        self.willExhaust = willExhaust
        self.exhaustInMs = exhaustInMs
        self.paceRatio = paceRatio
        self.status = status
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        available = (try? c.decodeIfPresent(Bool.self, forKey: .available)) ?? false
        id = try? c.decodeIfPresent(String.self, forKey: .id)
        remaining = try? c.decodeIfPresent(Double.self, forKey: .remaining)
        resetAt = try? c.decodeIfPresent(String.self, forKey: .resetAt)
        expired = (try? c.decodeIfPresent(Bool.self, forKey: .expired)) ?? false
        disabled = (try? c.decodeIfPresent(Bool.self, forKey: .disabled)) ?? false
        endRemaining = try? c.decodeIfPresent(Double.self, forKey: .endRemaining)
        willExhaust = try? c.decodeIfPresent(Bool.self, forKey: .willExhaust)
        exhaustInMs = try? c.decodeIfPresent(Int.self, forKey: .exhaustInMs)
        paceRatio = try? c.decodeIfPresent(Double.self, forKey: .paceRatio)
        status = try? c.decodeIfPresent(String.self, forKey: .status)
    }
}

struct StudioQuotaGroup: Identifiable, Codable, Equatable, Sendable {
    var id: String
    var kind: String
    var name: String
    var description: String?
    var paceStatus: String
    var paceLabel: String
    var paceDetail: String?
    var fiveHour: StudioQuotaWindow?
    var weekly: StudioQuotaWindow?
    var observedTokens: Int?

    enum CodingKeys: String, CodingKey {
        case id, kind, name, description, paceStatus, paceLabel, paceDetail
        case fiveHour, weekly, observedTokens
    }

    init(
        id: String,
        kind: String = "",
        name: String = "",
        description: String? = nil,
        paceStatus: String = "ok",
        paceLabel: String = "",
        paceDetail: String? = nil,
        fiveHour: StudioQuotaWindow? = nil,
        weekly: StudioQuotaWindow? = nil,
        observedTokens: Int? = nil
    ) {
        self.id = id
        self.kind = kind
        self.name = name
        self.description = description
        self.paceStatus = paceStatus
        self.paceLabel = paceLabel
        self.paceDetail = paceDetail
        self.fiveHour = fiveHour
        self.weekly = weekly
        self.observedTokens = observedTokens
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = (try? c.decodeIfPresent(String.self, forKey: .id)) ?? UUID().uuidString
        kind = (try? c.decodeIfPresent(String.self, forKey: .kind)) ?? ""
        name = (try? c.decodeIfPresent(String.self, forKey: .name)) ?? id
        description = try? c.decodeIfPresent(String.self, forKey: .description)
        paceStatus = (try? c.decodeIfPresent(String.self, forKey: .paceStatus)) ?? "ok"
        paceLabel = (try? c.decodeIfPresent(String.self, forKey: .paceLabel)) ?? ""
        paceDetail = try? c.decodeIfPresent(String.self, forKey: .paceDetail)
        fiveHour = try? c.decodeIfPresent(StudioQuotaWindow.self, forKey: .fiveHour)
        weekly = try? c.decodeIfPresent(StudioQuotaWindow.self, forKey: .weekly)
        observedTokens = try? c.decodeIfPresent(Int.self, forKey: .observedTokens)
    }
}

struct StudioQuotaRefreshResponse: Codable, Sendable {
    var quotaGroups: [StudioQuotaGroup]
    var quotaUpdatedAt: String?
    var antigravityOnline: Bool?
}

struct StudioDailyPoint: Identifiable, Codable, Equatable, Sendable {
    var dateKey: String
    var label: String
    var billableTokens: Int
    var totalTokens: Int
    var turns: Int

    var id: String { dateKey }
}

struct StudioDistributionItem: Identifiable, Codable, Equatable, Sendable {
    var name: String
    var count: Int
    var share: Double

    var id: String { name }
}

struct StudioOverview: Codable, Equatable, Sendable {
    var revision: Int
    var generatedAt: String
    var hostname: String
    var antigravityOnline: Bool
    var range: String
    var workspace: String
    var includeArchived: Bool
    var detectedWorkspace: String?

    var runningConversations: Int
    var runningItems: [StudioRunningItem]
    var standbyConversations: Int
    var standbyItems: [StudioStandbyItem]
    var attentionCount: Int
    var waitingDecisionCount: Int
    var unreadConversations: Int
    var attentionItems: [StudioAttentionItem]
    var totalConversations: Int

    // Studio 6 核心 KPI
    var sessions: Int
    var activeSessions: Int
    var archivedSessions: Int
    var hasArchived: Bool
    var subagentSessions: Int
    var calls: Int
    var totalTokens: Int
    var mainTokens: Int
    var subagentTokens: Int
    var totalInput: Int
    var cacheReadTokens: Int
    var cacheHitRate: Double
    var activeDays: Int
    var peakHour: String?
    var favoriteModel: String?

    // 热力图、趣味阅读对比、模型分布、工作区与真实配额池
    var heatCells: [StudioHeatCell]
    var heatPeak: Int
    var funBook: String?
    var models: [StudioModelUsageItem]
    var modelDays: [StudioModelDayPoint]
    var workspaces: [StudioWorkspaceOption]
    var quotaGroups: [StudioQuotaGroup]
    var quotaUpdatedAt: String?

    // 兼容统计字段
    var weeklyBillableTokens: Int
    var weeklyInputTokens: Int
    var weeklyOutputTokens: Int
    var weeklyCacheReadTokens: Int
    var daysUntilWeeklyReset: Int
    var avgTokensPerConversation: Int
    var avgOutputPerConversation: Int
    var avgTokensPerTurn: Int
    var avgTurnsPerConversation: Double
    var last24hTokens: Int
    var peakHourRange: String
    var activeDaysLast7: Int
    var dailyTrend: [StudioDailyPoint]
    var topModels: [StudioDistributionItem]

    enum CodingKeys: String, CodingKey {
        case revision, generatedAt, hostname, antigravityOnline, range, workspace, includeArchived, detectedWorkspace
        case runningConversations, runningItems, standbyConversations, standbyItems
        case attentionCount, waitingDecisionCount, unreadConversations, attentionItems
        case totalConversations
        case sessions, activeSessions, archivedSessions, hasArchived, subagentSessions, calls
        case totalTokens, mainTokens, subagentTokens, totalInput, cacheReadTokens, cacheHitRate
        case activeDays, peakHour, favoriteModel
        case heatCells, heatPeak, funBook, models, modelDays, workspaces, quotaGroups, quotaUpdatedAt
        case weeklyBillableTokens, weeklyInputTokens, weeklyOutputTokens, weeklyCacheReadTokens
        case daysUntilWeeklyReset, avgTokensPerConversation, avgOutputPerConversation, avgTokensPerTurn
        case avgTurnsPerConversation, last24hTokens, peakHourRange, activeDaysLast7, dailyTrend, topModels
    }

    init(
        revision: Int = 0,
        generatedAt: String = "",
        hostname: String = "",
        antigravityOnline: Bool = false,
        range: String = "all",
        workspace: String = "all",
        includeArchived: Bool = true,
        detectedWorkspace: String? = nil,
        runningConversations: Int = 0,
        runningItems: [StudioRunningItem] = [],
        standbyConversations: Int = 0,
        standbyItems: [StudioStandbyItem] = [],
        attentionCount: Int = 0,
        waitingDecisionCount: Int = 0,
        unreadConversations: Int = 0,
        attentionItems: [StudioAttentionItem] = [],
        totalConversations: Int = 0,
        sessions: Int = 0,
        activeSessions: Int = 0,
        archivedSessions: Int = 0,
        hasArchived: Bool = false,
        subagentSessions: Int = 0,
        calls: Int = 0,
        totalTokens: Int = 0,
        mainTokens: Int = 0,
        subagentTokens: Int = 0,
        totalInput: Int = 0,
        cacheReadTokens: Int = 0,
        cacheHitRate: Double = 0,
        activeDays: Int = 0,
        peakHour: String? = nil,
        favoriteModel: String? = nil,
        heatCells: [StudioHeatCell] = [],
        heatPeak: Int = 0,
        funBook: String? = nil,
        models: [StudioModelUsageItem] = [],
        modelDays: [StudioModelDayPoint] = [],
        workspaces: [StudioWorkspaceOption] = [],
        quotaGroups: [StudioQuotaGroup] = [],
        quotaUpdatedAt: String? = nil,
        weeklyBillableTokens: Int = 0,
        weeklyInputTokens: Int = 0,
        weeklyOutputTokens: Int = 0,
        weeklyCacheReadTokens: Int = 0,
        daysUntilWeeklyReset: Int = 0,
        avgTokensPerConversation: Int = 0,
        avgOutputPerConversation: Int = 0,
        avgTokensPerTurn: Int = 0,
        avgTurnsPerConversation: Double = 0,
        last24hTokens: Int = 0,
        peakHourRange: String = "",
        activeDaysLast7: Int = 0,
        dailyTrend: [StudioDailyPoint] = [],
        topModels: [StudioDistributionItem] = []
    ) {
        self.revision = revision
        self.generatedAt = generatedAt
        self.hostname = hostname
        self.antigravityOnline = antigravityOnline
        self.range = range
        self.workspace = workspace
        self.includeArchived = includeArchived
        self.detectedWorkspace = detectedWorkspace
        self.runningConversations = runningConversations
        self.runningItems = runningItems
        self.standbyConversations = standbyConversations
        self.standbyItems = standbyItems
        self.attentionCount = attentionCount
        self.waitingDecisionCount = waitingDecisionCount
        self.unreadConversations = unreadConversations
        self.attentionItems = attentionItems
        self.totalConversations = totalConversations
        self.sessions = sessions
        self.activeSessions = activeSessions
        self.archivedSessions = archivedSessions
        self.hasArchived = hasArchived
        self.subagentSessions = subagentSessions
        self.calls = calls
        self.totalTokens = totalTokens
        self.mainTokens = mainTokens
        self.subagentTokens = subagentTokens
        self.totalInput = totalInput
        self.cacheReadTokens = cacheReadTokens
        self.cacheHitRate = cacheHitRate
        self.activeDays = activeDays
        self.peakHour = peakHour
        self.favoriteModel = favoriteModel
        self.heatCells = heatCells
        self.heatPeak = heatPeak
        self.funBook = funBook
        self.models = models
        self.modelDays = modelDays
        self.workspaces = workspaces
        self.quotaGroups = quotaGroups
        self.quotaUpdatedAt = quotaUpdatedAt
        self.weeklyBillableTokens = weeklyBillableTokens
        self.weeklyInputTokens = weeklyInputTokens
        self.weeklyOutputTokens = weeklyOutputTokens
        self.weeklyCacheReadTokens = weeklyCacheReadTokens
        self.daysUntilWeeklyReset = daysUntilWeeklyReset
        self.avgTokensPerConversation = avgTokensPerConversation
        self.avgOutputPerConversation = avgOutputPerConversation
        self.avgTokensPerTurn = avgTokensPerTurn
        self.avgTurnsPerConversation = avgTurnsPerConversation
        self.last24hTokens = last24hTokens
        self.peakHourRange = peakHourRange
        self.activeDaysLast7 = activeDaysLast7
        self.dailyTrend = dailyTrend
        self.topModels = topModels
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        revision = (try? c.decodeIfPresent(Int.self, forKey: .revision)) ?? 0
        generatedAt = (try? c.decodeIfPresent(String.self, forKey: .generatedAt)) ?? ""
        hostname = (try? c.decodeIfPresent(String.self, forKey: .hostname)) ?? ""
        antigravityOnline = (try? c.decodeIfPresent(Bool.self, forKey: .antigravityOnline)) ?? false
        range = (try? c.decodeIfPresent(String.self, forKey: .range)) ?? "all"
        workspace = (try? c.decodeIfPresent(String.self, forKey: .workspace)) ?? "all"
        includeArchived = (try? c.decodeIfPresent(Bool.self, forKey: .includeArchived)) ?? true
        detectedWorkspace = try? c.decodeIfPresent(String.self, forKey: .detectedWorkspace)

        runningConversations = (try? c.decodeIfPresent(Int.self, forKey: .runningConversations)) ?? 0
        runningItems = (try? c.decodeIfPresent([StudioRunningItem].self, forKey: .runningItems)) ?? []
        standbyConversations = (try? c.decodeIfPresent(Int.self, forKey: .standbyConversations)) ?? 0
        standbyItems = (try? c.decodeIfPresent([StudioStandbyItem].self, forKey: .standbyItems)) ?? []
        attentionCount = (try? c.decodeIfPresent(Int.self, forKey: .attentionCount)) ?? 0
        waitingDecisionCount = (try? c.decodeIfPresent(Int.self, forKey: .waitingDecisionCount)) ?? 0
        unreadConversations = (try? c.decodeIfPresent(Int.self, forKey: .unreadConversations)) ?? 0
        attentionItems = (try? c.decodeIfPresent([StudioAttentionItem].self, forKey: .attentionItems)) ?? []
        totalConversations = (try? c.decodeIfPresent(Int.self, forKey: .totalConversations)) ?? 0

        sessions = (try? c.decodeIfPresent(Int.self, forKey: .sessions)) ?? 0
        activeSessions = (try? c.decodeIfPresent(Int.self, forKey: .activeSessions)) ?? 0
        archivedSessions = (try? c.decodeIfPresent(Int.self, forKey: .archivedSessions)) ?? 0
        hasArchived = (try? c.decodeIfPresent(Bool.self, forKey: .hasArchived)) ?? (archivedSessions > 0)
        subagentSessions = (try? c.decodeIfPresent(Int.self, forKey: .subagentSessions)) ?? 0
        calls = (try? c.decodeIfPresent(Int.self, forKey: .calls)) ?? 0
        totalTokens = (try? c.decodeIfPresent(Int.self, forKey: .totalTokens)) ?? 0
        mainTokens = (try? c.decodeIfPresent(Int.self, forKey: .mainTokens)) ?? 0
        subagentTokens = (try? c.decodeIfPresent(Int.self, forKey: .subagentTokens)) ?? 0
        totalInput = (try? c.decodeIfPresent(Int.self, forKey: .totalInput)) ?? 0
        cacheReadTokens = (try? c.decodeIfPresent(Int.self, forKey: .cacheReadTokens)) ?? 0
        cacheHitRate = (try? c.decodeIfPresent(Double.self, forKey: .cacheHitRate)) ?? 0
        activeDays = (try? c.decodeIfPresent(Int.self, forKey: .activeDays)) ?? 0
        peakHour = try? c.decodeIfPresent(String.self, forKey: .peakHour)
        favoriteModel = try? c.decodeIfPresent(String.self, forKey: .favoriteModel)

        heatCells = (try? c.decodeIfPresent([StudioHeatCell].self, forKey: .heatCells)) ?? []
        heatPeak = (try? c.decodeIfPresent(Int.self, forKey: .heatPeak)) ?? 0
        funBook = try? c.decodeIfPresent(String.self, forKey: .funBook)
        models = (try? c.decodeIfPresent([StudioModelUsageItem].self, forKey: .models)) ?? []
        modelDays = (try? c.decodeIfPresent([StudioModelDayPoint].self, forKey: .modelDays)) ?? []
        workspaces = (try? c.decodeIfPresent([StudioWorkspaceOption].self, forKey: .workspaces)) ?? []
        quotaGroups = (try? c.decodeIfPresent([StudioQuotaGroup].self, forKey: .quotaGroups)) ?? []
        quotaUpdatedAt = try? c.decodeIfPresent(String.self, forKey: .quotaUpdatedAt)

        weeklyBillableTokens = (try? c.decodeIfPresent(Int.self, forKey: .weeklyBillableTokens)) ?? 0
        weeklyInputTokens = (try? c.decodeIfPresent(Int.self, forKey: .weeklyInputTokens)) ?? 0
        weeklyOutputTokens = (try? c.decodeIfPresent(Int.self, forKey: .weeklyOutputTokens)) ?? 0
        weeklyCacheReadTokens = (try? c.decodeIfPresent(Int.self, forKey: .weeklyCacheReadTokens)) ?? 0
        daysUntilWeeklyReset = (try? c.decodeIfPresent(Int.self, forKey: .daysUntilWeeklyReset)) ?? 0
        avgTokensPerConversation = (try? c.decodeIfPresent(Int.self, forKey: .avgTokensPerConversation)) ?? 0
        avgOutputPerConversation = (try? c.decodeIfPresent(Int.self, forKey: .avgOutputPerConversation)) ?? 0
        avgTokensPerTurn = (try? c.decodeIfPresent(Int.self, forKey: .avgTokensPerTurn)) ?? 0
        avgTurnsPerConversation = (try? c.decodeIfPresent(Double.self, forKey: .avgTurnsPerConversation)) ?? 0
        last24hTokens = (try? c.decodeIfPresent(Int.self, forKey: .last24hTokens)) ?? 0
        peakHourRange = (try? c.decodeIfPresent(String.self, forKey: .peakHourRange)) ?? ""
        activeDaysLast7 = (try? c.decodeIfPresent(Int.self, forKey: .activeDaysLast7)) ?? 0
        dailyTrend = (try? c.decodeIfPresent([StudioDailyPoint].self, forKey: .dailyTrend)) ?? []
        topModels = (try? c.decodeIfPresent([StudioDistributionItem].self, forKey: .topModels)) ?? []
    }
}

enum WeeklyQuotaPlan: String, Codable, CaseIterable, Identifiable, Sendable {
    case ultra
    case ultraPlus
    case pro

    var id: String { rawValue }

    var title: String {
        switch self {
        case .ultra: return "AI Ultra"
        case .ultraPlus: return "AI Ultra · 1 亿档"
        case .pro: return "AI Pro"
        }
    }

    var weeklyLimitTokens: Int {
        switch self {
        case .ultra: return 50_000_000
        case .ultraPlus: return 100_000_000
        case .pro: return 10_000_000
        }
    }
}

/// 多阵营模型色系（Gemini 蓝青 / Claude 琥珀红 / GPT 翠绿 / DeepSeek 紫粉）
enum StudioColorPalette {
    static let geminiColors: [Color] = [
        Color(red: 0.31, green: 0.55, blue: 1.00),
        Color(red: 0.13, green: 0.83, blue: 0.93),
        Color(red: 0.51, green: 0.55, blue: 0.97),
        Color(red: 0.18, green: 0.83, blue: 0.75),
        Color(red: 0.58, green: 0.77, blue: 0.99),
    ]

    static let claudeColors: [Color] = [
        Color(red: 0.96, green: 0.62, blue: 0.04),
        Color(red: 0.98, green: 0.44, blue: 0.52),
        Color(red: 0.98, green: 0.45, blue: 0.09),
        Color(red: 0.98, green: 0.75, blue: 0.14),
        Color(red: 0.96, green: 0.25, blue: 0.37),
    ]

    static let gptColors: [Color] = [
        Color(red: 0.20, green: 0.83, blue: 0.60),
        Color(red: 0.64, green: 0.90, blue: 0.21),
        Color(red: 0.29, green: 0.87, blue: 0.50),
        Color(red: 0.37, green: 0.92, blue: 0.83),
    ]

    static let deepseekColors: [Color] = [
        Color(red: 0.65, green: 0.55, blue: 0.98),
        Color(red: 0.91, green: 0.47, blue: 0.98),
        Color(red: 0.75, green: 0.52, blue: 0.99),
        Color(red: 0.96, green: 0.45, blue: 0.71),
    ]

    static let fallbackColors: [Color] = [
        Color(red: 0.22, green: 0.74, blue: 0.97),
        Color(red: 0.93, green: 0.28, blue: 0.60),
        Color(red: 0.52, green: 0.80, blue: 0.09),
        Color(red: 0.98, green: 0.57, blue: 0.24),
    ]

    static func colorMap(for models: [StudioModelUsageItem]) -> [String: Color] {
        var result: [String: Color] = [:]
        var usedCampIndex: [String: Int] = [:]

        for item in models.sorted(by: { $0.id < $1.id }) {
            let camp = item.camp
            let pool: [Color]
            switch camp {
            case "gemini": pool = geminiColors
            case "claude": pool = claudeColors
            case "gpt": pool = gptColors
            case "deepseek": pool = deepseekColors
            default: pool = fallbackColors
            }
            let idx = usedCampIndex[camp, default: 0]
            result[item.id] = pool[idx % pool.count]
            usedCampIndex[camp] = idx + 1
        }
        return result
    }

    static func color(for modelId: String, camp: String? = nil) -> Color {
        let low = modelId.lowercased()
        let detected: String
        if let camp {
            detected = camp
        } else if low.contains("gemini") || low.contains("neon") || low.contains("carbon") || low.contains("argon") || low.contains("hydrogen") || low.contains("orchestrator") {
            detected = "gemini"
        } else if low.contains("claude") || low.contains("opus") || low.contains("sonnet") {
            detected = "claude"
        } else if low.contains("gpt") {
            detected = "gpt"
        } else if low.contains("deepseek") {
            detected = "deepseek"
        } else {
            detected = "other"
        }

        let hash: UInt64 = modelId.utf8.reduce(14695981039346656037) { acc, byte in
            (acc ^ UInt64(byte)) &* 1099511628211
        }
        switch detected {
        case "gemini": return geminiColors[Int(hash % UInt64(geminiColors.count))]
        case "claude": return claudeColors[Int(hash % UInt64(claudeColors.count))]
        case "gpt": return gptColors[Int(hash % UInt64(gptColors.count))]
        case "deepseek": return deepseekColors[Int(hash % UInt64(deepseekColors.count))]
        default: return fallbackColors[Int(hash % UInt64(fallbackColors.count))]
        }
    }
}

/// 本地实时计算重置倒计时，避免依赖频繁网络拉取
enum StudioETAFormatter {
    static func resetCountdown(from isoString: String?, now: Date = Date()) -> String {
        guard let isoString, let target = AntigravityDateCodec.parse(isoString) else {
            return "—"
        }
        let sec = Int(target.timeIntervalSince(now))
        if sec <= 0 {
            return "即将刷新"
        }
        let days = sec / 86400
        let hours = (sec % 86400) / 3600
        let minutes = (sec % 3600) / 60
        if days > 0 {
            return "\(days)天\(hours)小时"
        }
        if hours > 0 {
            return "\(hours)小时\(minutes)分"
        }
        return "\(max(1, minutes))分钟"
    }

    static func shortMonthDay(from dateKey: String) -> String {
        let parts = dateKey.split(separator: "-")
        guard parts.count == 3, let m = Int(parts[1]), let d = Int(parts[2]) else {
            return dateKey
        }
        return "\(m)月\(d)日"
    }
}

/// 纯中文大数制格式化（亿 / 万，如 6050万、1.25亿）
enum TokenNumberFormatter {
    static func chinese(_ value: Int) -> String {
        let absVal = Double(value.magnitude)
        let sign = value < 0 ? "-" : ""

        if absVal >= 99_995_000 {
            let yi = absVal / 100_000_000.0
            return "\(sign)\(formatDecimal(yi, digits: yi >= 10 ? 1 : 2))亿"
        } else if absVal >= 10_000 {
            let wan = absVal / 10_000.0
            return "\(sign)\(formatDecimal(wan, digits: wan >= 100 ? 0 : 1))万"
        } else if absVal >= 1_000 {
            return "\(sign)\(value.magnitude.formatted(.number))"
        }
        return "\(value)"
    }

    static func axisLabel(_ value: Int) -> String {
        let absVal = Double(value.magnitude)
        let sign = value < 0 ? "-" : ""
        if absVal == 0 { return "0" }
        if absVal >= 99_995_000 {
            return "\(sign)\(formatDecimal(absVal / 100_000_000.0, digits: 1))亿"
        } else if absVal >= 10_000 {
            return "\(sign)\(formatDecimal(absVal / 10_000.0, digits: 0))万"
        }
        return "\(value)"
    }

    private static func formatDecimal(_ value: Double, digits: Int) -> String {
        let raw = String(format: "%.\(digits)f", value)
        if raw.contains(".") {
            var trimmed = raw
            while trimmed.last == "0" { trimmed.removeLast() }
            if trimmed.last == "." { trimmed.removeLast() }
            return trimmed
        }
        return raw
    }
}

// MARK: - 单会话实时上下文窗口、缓存命中与吞吐速率遥测

struct ContextBreakdownItem: Codable, Equatable, Identifiable, Sendable {
    var name: String
    var label: String
    var tokens: Int
    var share: Double

    var id: String { name }
}

struct ContextWindowTelemetry: Codable, Equatable, Sendable {
    var usedTokens: Int
    var maxTokens: Int
    var remainingTokens: Int
    var usedFraction: Double
    var breakdown: [ContextBreakdownItem]
    var compacted: Bool
    var compactionCount: Int
    var lastCompactedAt: String?
    var isCompacting: Bool
    var estimatedAfterCompaction: Bool

    enum CodingKeys: String, CodingKey {
        case usedTokens, maxTokens, remainingTokens, usedFraction, breakdown
        case compacted, compactionCount, lastCompactedAt, isCompacting, estimatedAfterCompaction
    }

    init(
        usedTokens: Int,
        maxTokens: Int,
        remainingTokens: Int,
        usedFraction: Double,
        breakdown: [ContextBreakdownItem] = [],
        compacted: Bool = false,
        compactionCount: Int = 0,
        lastCompactedAt: String? = nil,
        isCompacting: Bool = false,
        estimatedAfterCompaction: Bool = false
    ) {
        self.usedTokens = usedTokens
        self.maxTokens = maxTokens
        self.remainingTokens = remainingTokens
        self.usedFraction = usedFraction
        self.breakdown = breakdown
        self.compacted = compacted
        self.compactionCount = compactionCount
        self.lastCompactedAt = lastCompactedAt
        self.isCompacting = isCompacting
        self.estimatedAfterCompaction = estimatedAfterCompaction
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        usedTokens = (try? c.decodeIfPresent(Int.self, forKey: .usedTokens)) ?? 0
        maxTokens = (try? c.decodeIfPresent(Int.self, forKey: .maxTokens)) ?? 0
        remainingTokens = (try? c.decodeIfPresent(Int.self, forKey: .remainingTokens)) ?? 0
        usedFraction = (try? c.decodeIfPresent(Double.self, forKey: .usedFraction)) ?? 0
        breakdown = (try? c.decodeIfPresent([ContextBreakdownItem].self, forKey: .breakdown)) ?? []
        compacted = (try? c.decodeIfPresent(Bool.self, forKey: .compacted)) ?? false
        compactionCount = (try? c.decodeIfPresent(Int.self, forKey: .compactionCount)) ?? 0
        lastCompactedAt = try? c.decodeIfPresent(String.self, forKey: .lastCompactedAt)
        isCompacting = (try? c.decodeIfPresent(Bool.self, forKey: .isCompacting)) ?? false
        if let boolVal = try? c.decodeIfPresent(Bool.self, forKey: .estimatedAfterCompaction) {
            estimatedAfterCompaction = boolVal
        } else if let intVal = try? c.decodeIfPresent(Int.self, forKey: .estimatedAfterCompaction) {
            estimatedAfterCompaction = intVal > 0
        } else {
            estimatedAfterCompaction = false
        }
    }
}

struct CacheTelemetry: Codable, Equatable, Sendable {
    var totalInputTokens: Int
    var uncachedInputTokens: Int
    var cacheReadTokens: Int
    var cacheWriteTokens: Int
    var outputTokens: Int
    var thinkingOutputTokens: Int
    var responseOutputTokens: Int
    var hitRate: Double?
}

struct ThroughputTelemetry: Codable, Equatable, Sendable {
    var avgTps: Double?
    var latestTps: Double?
    var peakTps: Double?
    var recentTps: [Double]
    var avgTtftSeconds: Double?
    var latestTtftSeconds: Double?
    var streamingSeconds: Double
}

struct ConversationTelemetry: Codable, Equatable, Sendable {
    var conversationId: String
    var modelLabel: String
    var requests: Int
    var context: ContextWindowTelemetry?
    var cache: CacheTelemetry
    var throughput: ThroughputTelemetry
}
