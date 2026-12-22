package com.antigravity.remote.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class SurfaceMaterialPreference(val rawValue: String, val title: String) {
    STANDARD_M3("regular", "标准 Material 3");

    companion object {
        // Legacy "clear" preferences also use opaque Material 3 surfaces.
        @Suppress("UNUSED_PARAMETER")
        fun fromRaw(raw: String?): SurfaceMaterialPreference = STANDARD_M3
    }
}

enum class AppAppearanceMode(val rawValue: String, val title: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色"),
    DARK("dark", "深色");

    companion object {
        fun fromRaw(raw: String?): AppAppearanceMode {
            val cleaned = raw?.trim() ?: return SYSTEM
            return entries.firstOrNull { it.rawValue.equals(cleaned, ignoreCase = true) } ?: SYSTEM
        }
    }
}

/** Antigravity 官方思考强度档位（对应官方文档 Low / Medium / High / Extra(xhigh)） */
enum class ThinkingEffortLevel(
    val levelValue: Int,
    val shortTitle: String,
    val fullTitle: String,
    val apiSuffix: String
) {
    LOW(0, "低", "低 · 快速响应", "low"),
    MEDIUM(1, "中", "中 · 均衡推理", "medium"),
    HIGH(2, "高", "高 · 深度思考", "high"),
    EXTRA(3, "极高", "极高 · 极限推理", "xhigh");

    companion object {
        fun fromApi(raw: String?): ThinkingEffortLevel = when (raw?.trim()?.lowercase()) {
            "low" -> LOW
            "medium" -> MEDIUM
            "xhigh", "extra" -> EXTRA
            else -> HIGH
        }

        fun fromLevelValue(v: Int): ThinkingEffortLevel =
            entries.firstOrNull { it.levelValue == v } ?: HIGH
    }
}

/** 蜂群编排器（Orchestrator）可选的主规划核模型 */
enum class OrchestratorPlannerModel(
    val id: String,
    val title: String,
    val shortTitle: String,
    val subtitle: String,
    val legacyModelId: String,
    val supportedEfforts: List<ThinkingEffortLevel>
) {
    NEON(
        id = "neon",
        title = "Gemini 4 Neon",
        shortTitle = "Neon",
        subtitle = "旗舰深度规划 · 常规步骤自动分流至 1H",
        legacyModelId = "gemini-pro-orchestrator-neon",
        supportedEfforts = listOf(
            ThinkingEffortLevel.LOW,
            ThinkingEffortLevel.MEDIUM,
            ThinkingEffortLevel.HIGH,
            ThinkingEffortLevel.EXTRA
        )
    ),
    CARBON(
        id = "carbon",
        title = "Gemini 4 Carbon",
        shortTitle = "Carbon",
        subtitle = "长程工程规划 · 协同 1H 极速执行",
        legacyModelId = "gemini-pro-orchestrator",
        supportedEfforts = listOf(
            ThinkingEffortLevel.LOW,
            ThinkingEffortLevel.MEDIUM,
            ThinkingEffortLevel.HIGH
        )
    ),
    ARGON(
        id = "argon",
        title = "Gemini 4 Argon",
        shortTitle = "Argon",
        subtitle = "均衡视觉分析规划 · 协同 1H 执行",
        legacyModelId = "gemini-pro-orchestrator-argon",
        supportedEfforts = listOf(
            ThinkingEffortLevel.LOW,
            ThinkingEffortLevel.MEDIUM,
            ThinkingEffortLevel.HIGH
        )
    );

    fun clampedEffort(desired: ThinkingEffortLevel): ThinkingEffortLevel {
        return if (supportedEfforts.contains(desired)) desired else supportedEfforts.last()
    }

    fun modelId(effort: ThinkingEffortLevel): String {
        return "gemini-pro-orchestrator-$id-${clampedEffort(effort).apiSuffix}"
    }

    companion object {
        fun fromId(raw: String?): OrchestratorPlannerModel = when (raw?.trim()?.lowercase()) {
            "carbon" -> CARBON
            "argon" -> ARGON
            else -> NEON
        }
    }
}

/** Antigravity 官方当前在架模型体系（与桌面端 GetUserStatus 20 项实时配置 1:1 对齐） */
enum class AntigravityModel(
    val id: String,
    val family: ModelFamily,
    val title: String,
    val shortTitle: String,
    val subtitle: String,
    val baseSupportedEfforts: List<ThinkingEffortLevel>
) {
    GEMINI_4_NEON(
        id = "gemini-4-neon",
        family = ModelFamily.GEMINI,
        title = "Gemini 4 Neon",
        shortTitle = "4 Neon",
        subtitle = "旗舰深度推理 · 支持极高思考强度",
        baseSupportedEfforts = listOf(
            ThinkingEffortLevel.LOW,
            ThinkingEffortLevel.MEDIUM,
            ThinkingEffortLevel.HIGH,
            ThinkingEffortLevel.EXTRA
        )
    ),
    GEMINI_4_CARBON(
        id = "gemini-4-carbon",
        family = ModelFamily.GEMINI,
        title = "Gemini 4 Carbon",
        shortTitle = "4 Carbon",
        subtitle = "长程工程推理 · 均衡架构与编码",
        baseSupportedEfforts = listOf(
            ThinkingEffortLevel.LOW,
            ThinkingEffortLevel.MEDIUM,
            ThinkingEffortLevel.HIGH
        )
    ),
    GEMINI_4_HYDROGEN(
        id = "gemini-4-hydrogen",
        family = ModelFamily.GEMINI,
        title = "Gemini 4 Hydrogen",
        shortTitle = "4 Hydrogen",
        subtitle = "高吞吐极速执行 · 支持极高思考强度",
        baseSupportedEfforts = listOf(
            ThinkingEffortLevel.LOW,
            ThinkingEffortLevel.MEDIUM,
            ThinkingEffortLevel.HIGH,
            ThinkingEffortLevel.EXTRA
        )
    ),
    GEMINI_4_HELIUM(
        id = "gemini-4-helium",
        family = ModelFamily.GEMINI,
        title = "Gemini 4 Helium",
        shortTitle = "4 Helium",
        subtitle = "支持低至极高四档思考强度",
        baseSupportedEfforts = ThinkingEffortLevel.entries
    ),
    ORCHESTRATOR(
        id = "orchestrator",
        family = ModelFamily.GEMINI,
        title = "Orchestrator 编排器",
        shortTitle = "编排器",
        subtitle = "选择主规划核 + 自动分流 1H 执行",
        baseSupportedEfforts = emptyList()
    ),
    CLAUDE_OPUS_55(
        id = "claude-opus-5-5",
        family = ModelFamily.CLAUDE,
        title = "Claude Opus 5.5",
        shortTitle = "Opus 5.5",
        subtitle = "深度复杂推演与长程编码",
        baseSupportedEfforts = listOf(
            ThinkingEffortLevel.LOW,
            ThinkingEffortLevel.MEDIUM,
            ThinkingEffortLevel.HIGH
        )
    ),
    CLAUDE_SONNET_55(
        id = "claude-sonnet-5-5",
        family = ModelFamily.CLAUDE,
        title = "Claude Sonnet 5.5",
        shortTitle = "Sonnet 5.5",
        subtitle = "敏捷代码理解与日常开发",
        baseSupportedEfforts = listOf(
            ThinkingEffortLevel.LOW,
            ThinkingEffortLevel.MEDIUM,
            ThinkingEffortLevel.HIGH
        )
    );

    enum class ModelFamily(val displayName: String) {
        GEMINI("Gemini"),
        CLAUDE("Claude")
    }

    val supportsAdjustableEffort: Boolean
        get() = baseSupportedEfforts.size > 1 || this == ORCHESTRATOR

    fun supportedEfforts(orchestratorPlanner: OrchestratorPlannerModel = OrchestratorPlannerModel.NEON): List<ThinkingEffortLevel> {
        return if (this == ORCHESTRATOR) orchestratorPlanner.supportedEfforts else baseSupportedEfforts
    }

    fun clampedEffort(
        desired: ThinkingEffortLevel,
        orchestratorPlanner: OrchestratorPlannerModel = OrchestratorPlannerModel.NEON
    ): ThinkingEffortLevel {
        val list = supportedEfforts(orchestratorPlanner)
        if (list.isEmpty()) return ThinkingEffortLevel.HIGH
        return if (list.contains(desired)) desired else list.last()
    }

    fun resolvedModelId(
        effort: ThinkingEffortLevel,
        orchestratorPlanner: OrchestratorPlannerModel = OrchestratorPlannerModel.NEON
    ): String {
        if (this == ORCHESTRATOR) {
            return orchestratorPlanner.modelId(effort)
        }
        val safe = clampedEffort(effort, orchestratorPlanner)
        return "$id-${safe.apiSuffix}"
    }

    fun displaySummary(
        effort: ThinkingEffortLevel,
        orchestratorPlanner: OrchestratorPlannerModel = OrchestratorPlannerModel.NEON
    ): String {
        if (this == ORCHESTRATOR) {
            return "编排器 · ${orchestratorPlanner.shortTitle} · ${orchestratorPlanner.clampedEffort(effort).shortTitle}"
        }
        if (supportsAdjustableEffort) {
            return "$shortTitle · ${clampedEffort(effort, orchestratorPlanner).shortTitle}"
        }
        return shortTitle
    }

    companion object {
        private val heliumAlias = Regex(
            """(?:gemini[ _-])?(?:4[ _-])?helium(?:[ _-]\(?(?:low|medium|high|xhigh|extra)\)?)?""",
            RegexOption.IGNORE_CASE
        )

        val geminiModels = listOf(
            GEMINI_4_NEON,
            GEMINI_4_CARBON,
            GEMINI_4_HYDROGEN,
            GEMINI_4_HELIUM,
            ORCHESTRATOR
        )
        val claudeModels = listOf(CLAUDE_OPUS_55, CLAUDE_SONNET_55)

        fun fromRaw(raw: String?): AntigravityModel {
            val cleaned = raw?.trim() ?: return GEMINI_4_NEON
            if (heliumAlias.matches(cleaned)) return GEMINI_4_HELIUM
            return when (cleaned.lowercase()) {
                "claude-opus-5-5-thinking" -> CLAUDE_OPUS_55
                "claude-sonnet-5-5-thinking" -> CLAUDE_SONNET_55
                // 已下架旧模型向当前同定位在架模型平滑回退
                "gemini-4-argon" -> GEMINI_4_CARBON
                "gemini-3.8-flash" -> GEMINI_4_HYDROGEN
                "gpt-oss-120b", "gpt-oss-120b-medium" -> GEMINI_4_NEON
                else -> entries.firstOrNull { it.id.equals(cleaned, ignoreCase = true) } ?: GEMINI_4_NEON
            }
        }
    }
}

@Serializable
data class RemoteModelGroup(
    val id: String,
    val displayName: String,
    val supportedEfforts: List<String> = emptyList(),
    val tag: String? = null,
    val description: String? = null
)

@Serializable
data class RemoteOrchestratorOption(
    val id: String,
    val plannerName: String,
    val modelId: String,
    val supportedEfforts: List<String>? = null,
    val description: String? = null
)

@Serializable
data class RemoteModelCatalog(
    val defaultModelId: String = "gemini-4-neon-high",
    val groups: List<RemoteModelGroup> = emptyList(),
    val orchestratorPlanners: List<RemoteOrchestratorOption> = emptyList()
)

enum class ToolPermissionPreset(val rawValue: String, val title: String) {
    AUTO("auto", "智能评估"),
    REQUEST_REVIEW("request-review", "逐项确认"),
    STRICT("strict", "严格审批"),
    PROCEED_IN_SANDBOX("proceed-in-sandbox", "沙盒自动放行");

    companion object {
        fun fromRaw(raw: String?): ToolPermissionPreset {
            val cleaned = raw?.trim() ?: return AUTO
            return entries.firstOrNull { it.rawValue.equals(cleaned, ignoreCase = true) } ?: AUTO
        }
    }
}

data class SlashCommandDefinition(
    val id: String,
    val command: String,
    val title: String,
    val detail: String,
    val iconKey: String
) {
    companion object {
        val builtIn = listOf(
            SlashCommandDefinition("plan", "/plan ", "规划方案", "先拆解架构与实施步骤再执行", "plan"),
            SlashCommandDefinition("goal", "/goal ", "长程目标", "持续推进直至目标完整闭环", "goal"),
            SlashCommandDefinition("btw", "/btw ", "顺便一问", "临时提问", "btw"),
            SlashCommandDefinition("boost", "/boost ", "深度思考", "多维度推理、策略权衡与严格校验", "boost"),
            SlashCommandDefinition("grill", "/grill-me ", "需求对齐", "通过交互追问明确设计取舍", "grill"),
            SlashCommandDefinition("schedule", "/schedule ", "定时任务", "创建周期性或延时执行的后台计划", "schedule"),
            SlashCommandDefinition("teamwork", "/teamwork ", "多代理协作", "并行拆分复杂项目交由团队协作", "teamwork"),
            SlashCommandDefinition("compact", "/compact", "压缩上下文", "精简当前会话上下文窗口", "compact"),
            SlashCommandDefinition("learn", "/learn ", "记忆沉淀", "将经验规范持久化供后续任务复用", "learn")
        )
    }
}

enum class ConversationFilterTab(val title: String) {
    ACTIVE("全部"),
    RUNNING("进行中"),
    PINNED("置顶"),
    STARRED("星标"),
    ARCHIVED("归档")
}

enum class ThreadListViewMode {
    WORKSPACES,
    TIMELINE
}

sealed interface ConversationProjectScope {
    data object All : ConversationProjectScope
    data object Global : ConversationProjectScope
    data class Project(val id: String) : ConversationProjectScope
}

@Serializable
data class AppPreferences(
    val dynamicColor: Boolean = true,
    val appearanceModeRaw: String = AppAppearanceMode.SYSTEM.rawValue,
    val surfaceMaterialRaw: String = SurfaceMaterialPreference.STANDARD_M3.rawValue,
    val defaultModelRaw: String = AntigravityModel.GEMINI_4_NEON.id,
    val defaultEffortLevel: Int = ThinkingEffortLevel.HIGH.levelValue,
    val defaultOrchestratorPlannerRaw: String = OrchestratorPlannerModel.NEON.id,
    val permissionPresetRaw: String = ToolPermissionPreset.AUTO.rawValue,
    val autoReconnect: Boolean = true,
    val taskAlertsEnabled: Boolean = true,
    val liveIslandEnabled: Boolean = true,
    val showCodeLineNumbers: Boolean = true,
    val showQuotaPaceBadges: Boolean = true,
    val alwaysExpandThinking: Boolean = false,
    val autoCollapseThinkingAfterDone: Boolean = true,
    val hapticFeedbackEnabled: Boolean = true,
    val weeklyQuotaPlanRaw: String = WeeklyQuotaPlan.ULTRA.rawValue,
    val conversationFilterRaw: String = ConversationFilterTab.ACTIVE.name,
    val threadListViewModeRaw: String = ThreadListViewMode.WORKSPACES.name,
    val projectScopeRaw: String = "all"
) {
    val conversationFilter: ConversationFilterTab
        get() = ConversationFilterTab.entries.firstOrNull { it.name == conversationFilterRaw }
            ?: ConversationFilterTab.ACTIVE
    val threadListViewMode: ThreadListViewMode
        get() = ThreadListViewMode.entries.firstOrNull { it.name == threadListViewModeRaw }
            ?: ThreadListViewMode.WORKSPACES
    val projectScope: ConversationProjectScope
        get() = when {
            projectScopeRaw == "global" -> ConversationProjectScope.Global
            projectScopeRaw.startsWith("project:") -> projectScopeRaw.removePrefix("project:")
                .takeIf { it.isNotBlank() }?.let { ConversationProjectScope.Project(it) }
                ?: ConversationProjectScope.All
            else -> ConversationProjectScope.All
        }

    fun withProjectScope(scope: ConversationProjectScope) = copy(projectScopeRaw = when (scope) {
        ConversationProjectScope.All -> "all"
        ConversationProjectScope.Global -> "global"
        is ConversationProjectScope.Project -> "project:${scope.id}"
    })

    fun validatedProjectScope(projectIds: Collection<String>): AppPreferences {
        val scope = projectScope
        return if (scope is ConversationProjectScope.Project && scope.id !in projectIds) {
            withProjectScope(ConversationProjectScope.All)
        } else this
    }

    val appearanceMode: AppAppearanceMode get() = AppAppearanceMode.fromRaw(appearanceModeRaw)
    val surfaceMaterial: SurfaceMaterialPreference get() = SurfaceMaterialPreference.fromRaw(surfaceMaterialRaw)
    val defaultModel: AntigravityModel get() = AntigravityModel.fromRaw(defaultModelRaw)
    val defaultEffort: ThinkingEffortLevel get() = ThinkingEffortLevel.fromLevelValue(defaultEffortLevel)
    val defaultOrchestratorPlanner: OrchestratorPlannerModel get() = OrchestratorPlannerModel.fromId(defaultOrchestratorPlannerRaw)
    val permissionPreset: ToolPermissionPreset get() = ToolPermissionPreset.fromRaw(permissionPresetRaw)
    val weeklyQuotaPlan: WeeklyQuotaPlan get() = WeeklyQuotaPlan.fromRaw(weeklyQuotaPlanRaw)
}
