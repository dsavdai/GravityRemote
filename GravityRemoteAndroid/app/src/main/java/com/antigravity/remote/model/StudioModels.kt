package com.antigravity.remote.model

import androidx.compose.ui.graphics.Color
import kotlinx.serialization.Serializable
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class StudioTab(val rawValue: String, val title: String) {
    OVERVIEW("overview", "总览"),
    MODELS("models", "模型"),
    QUOTAS("quotas", "配额")
}

enum class StudioTimeRange(val rawValue: String, val title: String) {
    ALL("all", "全部"),
    DAYS_30("30d", "30 天"),
    DAYS_7("7d", "7 天")
}

@Serializable
data class StudioRunningItem(
    val id: String,
    val title: String,
    val activityMode: String? = null
)

@Serializable
data class StudioStandbyItem(
    val id: String,
    val title: String,
    val activityMode: String? = null,
    val backgroundTaskCount: Int? = null,
    val summary: String? = null,
    val updatedAt: String? = null
)

@Serializable
data class StudioAttentionItem(
    val id: String,
    val title: String,
    val attentionKind: String = "unread",
    val activityMode: String? = null,
    val label: String? = null,
    val backgroundTaskCount: Int? = null,
    val updatedAt: String? = null
) {
    val isDecision: Boolean get() = attentionKind.equals("decision", ignoreCase = true)
}

@Serializable
data class StudioHeatCell(
    val date: String,
    val tokens: Long = 0L,
    val level: Int = 0
)

@Serializable
data class StudioWorkspaceOption(
    val id: String,
    val tokens: Long = 0L,
    val sessions: Int = 0,
    val isCurrent: Boolean = false,
    val projectId: String? = null,
    val primaryPath: String? = null
)

@Serializable
data class StudioModelUsageItem(
    val id: String,
    val tokens: Long = 0L,
    val input: Long = 0L,
    val output: Long = 0L,
    val cacheRead: Long = 0L,
    val cacheWrite: Long = 0L,
    val subagentTokens: Long = 0L,
    val calls: Int = 0,
    val sessions: Int = 0,
    val cacheHitRate: Double? = null,
    val share: Double = 0.0,
    val camp: String = "other"
) {
    val totalInputTokens: Long get() = input + cacheRead + cacheWrite

    val subagentPercent: Int?
        get() {
            if (tokens <= 0L || subagentTokens <= 0L) return null
            return ((subagentTokens.toDouble() / tokens.toDouble()) * 100.0).roundToInt()
        }
}

@Serializable
data class StudioModelDayPoint(
    val date: String,
    val label: String,
    val totalTokens: Long = 0L,
    val models: Map<String, Long> = emptyMap()
)

@Serializable
data class StudioQuotaWindow(
    val available: Boolean = false,
    val id: String? = null,
    val remaining: Double? = null,
    val resetAt: String? = null,
    val expired: Boolean = false,
    val disabled: Boolean = false,
    val endRemaining: Double? = null,
    val willExhaust: Boolean? = null,
    val exhaustInMs: Long? = null,
    val paceRatio: Double? = null,
    val status: String? = null
)

@Serializable
data class StudioQuotaGroup(
    val id: String,
    val kind: String,
    val name: String,
    val description: String? = null,
    val paceStatus: String = "ok",
    val paceLabel: String = "充裕",
    val paceDetail: String? = null,
    val fiveHour: StudioQuotaWindow? = null,
    val weekly: StudioQuotaWindow? = null,
    val observedTokens: Long? = null
)

@Serializable
data class StudioQuotaRefreshResponse(
    val quotaGroups: List<StudioQuotaGroup> = emptyList(),
    val quotaUpdatedAt: String? = null,
    val antigravityOnline: Boolean? = null
)

@Serializable
data class StudioDailyPoint(
    val dateKey: String,
    val label: String,
    val billableTokens: Long = 0L,
    val totalTokens: Long = 0L,
    val turns: Int = 0
)

@Serializable
data class StudioDistributionItem(
    val name: String,
    val count: Int = 0,
    val share: Double = 0.0
)

@Serializable
data class StudioOverview(
    val revision: Int = 0,
    val generatedAt: String = "",
    val hostname: String = "",
    val antigravityOnline: Boolean = false,
    val range: String = "all",
    val workspace: String = "all",
    val includeArchived: Boolean = true,
    val detectedWorkspace: String? = null,

    val runningConversations: Int = 0,
    val runningItems: List<StudioRunningItem> = emptyList(),
    val standbyConversations: Int = 0,
    val standbyItems: List<StudioStandbyItem> = emptyList(),
    val attentionCount: Int = 0,
    val waitingDecisionCount: Int = 0,
    val unreadConversations: Int = 0,
    val attentionItems: List<StudioAttentionItem> = emptyList(),
    val totalConversations: Int = 0,

    val sessions: Int = 0,
    val activeSessions: Int = 0,
    val archivedSessions: Int = 0,
    val hasArchived: Boolean = false,
    val subagentSessions: Int = 0,
    val calls: Int = 0,
    val totalTokens: Long = 0L,
    val mainTokens: Long = 0L,
    val subagentTokens: Long = 0L,
    val totalInput: Long = 0L,
    val cacheReadTokens: Long = 0L,
    val cacheHitRate: Double = 0.0,
    val activeDays: Int = 0,
    val peakHour: String? = null,
    val favoriteModel: String? = null,

    val heatCells: List<StudioHeatCell> = emptyList(),
    val heatPeak: Long = 0L,
    val funBook: String? = null,
    val models: List<StudioModelUsageItem> = emptyList(),
    val modelDays: List<StudioModelDayPoint> = emptyList(),
    val workspaces: List<StudioWorkspaceOption> = emptyList(),
    val quotaGroups: List<StudioQuotaGroup> = emptyList(),
    val quotaUpdatedAt: String? = null,

    val weeklyBillableTokens: Long = 0L,
    val weeklyInputTokens: Long = 0L,
    val weeklyOutputTokens: Long = 0L,
    val weeklyCacheReadTokens: Long = 0L,
    val daysUntilWeeklyReset: Int = 0,
    val avgTokensPerConversation: Long = 0L,
    val avgOutputPerConversation: Long = 0L,
    val avgTokensPerTurn: Long = 0L,
    val avgTurnsPerConversation: Double = 0.0,
    val last24hTokens: Long = 0L,
    val peakHourRange: String = "",
    val activeDaysLast7: Int = 0,
    val dailyTrend: List<StudioDailyPoint> = emptyList(),
    val topModels: List<StudioDistributionItem> = emptyList()
)

enum class WeeklyQuotaPlan(
    val rawValue: String,
    val title: String,
    val weeklyLimitTokens: Long
) {
    ULTRA("ultra", "AI Ultra", 50_000_000L),
    ULTRA_PLUS("ultraPlus", "AI Ultra · 1 亿档", 100_000_000L),
    PRO("pro", "AI Pro", 10_000_000L);

    companion object {
        fun fromRaw(raw: String?): WeeklyQuotaPlan {
            val cleaned = raw?.trim() ?: return ULTRA
            return entries.firstOrNull { it.rawValue.equals(cleaned, ignoreCase = true) } ?: ULTRA
        }
    }
}

/** 多阵营模型色系（Gemini 蓝青 / Claude 琥珀红 / GPT 翠绿 / DeepSeek 紫粉） */
object StudioColorPalette {
    private val geminiColors = listOf(
        Color(0.31f, 0.55f, 1.00f),
        Color(0.13f, 0.83f, 0.93f),
        Color(0.51f, 0.55f, 0.97f),
        Color(0.18f, 0.83f, 0.75f),
        Color(0.58f, 0.77f, 0.99f)
    )

    private val claudeColors = listOf(
        Color(0.96f, 0.62f, 0.04f),
        Color(0.98f, 0.44f, 0.52f),
        Color(0.98f, 0.45f, 0.09f),
        Color(0.98f, 0.75f, 0.14f),
        Color(0.96f, 0.25f, 0.37f)
    )

    private val gptColors = listOf(
        Color(0.20f, 0.83f, 0.60f),
        Color(0.64f, 0.90f, 0.21f),
        Color(0.29f, 0.87f, 0.50f),
        Color(0.37f, 0.92f, 0.83f)
    )

    private val deepseekColors = listOf(
        Color(0.65f, 0.55f, 0.98f),
        Color(0.91f, 0.47f, 0.98f),
        Color(0.75f, 0.52f, 0.99f),
        Color(0.96f, 0.45f, 0.71f)
    )

    private val fallbackColors = listOf(
        Color(0.22f, 0.74f, 0.97f),
        Color(0.93f, 0.28f, 0.60f),
        Color(0.52f, 0.80f, 0.09f),
        Color(0.98f, 0.57f, 0.24f)
    )

    fun colorMap(models: List<StudioModelUsageItem>): Map<String, Color> {
        val result = mutableMapOf<String, Color>()
        val usedCampIndex = mutableMapOf<String, Int>()
        for (item in models.sortedBy { it.id }) {
            val pool = when (item.camp) {
                "gemini" -> geminiColors
                "claude" -> claudeColors
                "gpt" -> gptColors
                "deepseek" -> deepseekColors
                else -> fallbackColors
            }
            val idx = usedCampIndex[item.camp] ?: 0
            result[item.id] = pool[idx % pool.size]
            usedCampIndex[item.camp] = idx + 1
        }
        return result
    }

    fun color(modelId: String, camp: String? = null): Color {
        val low = modelId.lowercase(Locale.US)
        val detected = camp ?: when {
            low.contains("gemini") || low.contains("neon") || low.contains("carbon") ||
                low.contains("argon") || low.contains("hydrogen") || low.contains("helium") || low.contains("orchestrator") -> "gemini"
            low.contains("claude") || low.contains("opus") || low.contains("sonnet") -> "claude"
            low.contains("gpt") -> "gpt"
            low.contains("deepseek") -> "deepseek"
            else -> "other"
        }
        var hash = 2166136261L
        for (b in modelId.toByteArray(Charsets.UTF_8)) {
            hash = (hash xor (b.toInt() and 0xff).toLong()) * 16777619L
        }
        val h = hash.toInt() and Int.MAX_VALUE
        return when (detected) {
            "gemini" -> geminiColors[h % geminiColors.size]
            "claude" -> claudeColors[h % claudeColors.size]
            "gpt" -> gptColors[h % gptColors.size]
            "deepseek" -> deepseekColors[h % deepseekColors.size]
            else -> fallbackColors[h % fallbackColors.size]
        }
    }
}

object StudioETAFormatter {
    fun resetCountdown(isoString: String?, nowEpochMs: Long = System.currentTimeMillis()): String {
        val targetMs = AntigravityDateCodec.parseEpochMillis(isoString) ?: return "—"
        val sec = ((targetMs - nowEpochMs) / 1000L).toInt()
        if (sec <= 0) return "即将刷新"
        val days = sec / 86400
        val hours = (sec % 86400) / 3600
        val minutes = (sec % 3600) / 60
        if (days > 0) return "${days}天${hours}小时"
        if (hours > 0) return "${hours}小时${minutes}分"
        return "${maxOf(1, minutes)}分钟"
    }

    fun shortMonthDay(dateKey: String): String {
        val parts = dateKey.split('-')
        if (parts.size != 3) return dateKey
        val m = parts[1].toIntOrNull() ?: return dateKey
        val d = parts[2].toIntOrNull() ?: return dateKey
        return "${m}月${d}日"
    }
}

/** 纯中文大数制格式化（1:1 对齐 iOS 无空格「亿 / 万」两档，99_995_000 起进位避免出现 10000万） */
object TokenNumberFormatter {
    fun chinese(value: Int): String = chinese(value.toLong())

    fun chinese(value: Long): String {
        val absVal = if (value == Long.MIN_VALUE) Long.MAX_VALUE.toDouble() else abs(value).toDouble()
        val sign = if (value < 0L) "-" else ""
        return when {
            absVal >= 99_995_000.0 -> {
                val yi = absVal / 100_000_000.0
                "$sign${formatDecimal(yi, if (yi >= 10) 1 else 2)}亿"
            }
            absVal >= 10_000.0 -> {
                val wan = absVal / 10_000.0
                "$sign${formatDecimal(wan, if (wan >= 100) 0 else 1)}万"
            }
            absVal >= 1_000.0 -> {
                NumberFormat.getNumberInstance(Locale.US).format(value)
            }
            else -> value.toString()
        }
    }

    fun axisLabel(value: Int): String = axisLabel(value.toLong())

    fun axisLabel(value: Long): String {
        val absVal = if (value == Long.MIN_VALUE) Long.MAX_VALUE.toDouble() else abs(value).toDouble()
        if (absVal == 0.0) return "0"
        val sign = if (value < 0L) "-" else ""
        return when {
            absVal >= 99_995_000.0 -> "$sign${formatDecimal(absVal / 100_000_000.0, 1)}亿"
            absVal >= 10_000.0 -> "$sign${formatDecimal(absVal / 10_000.0, 0)}万"
            else -> value.toString()
        }
    }

    private fun formatDecimal(value: Double, digits: Int): String {
        val raw = String.format(Locale.US, "%.${digits}f", value)
        if (!raw.contains('.')) return raw
        return raw.trimEnd('0').trimEnd('.')
    }
}

@Serializable
data class ContextBreakdownItem(
    val name: String,
    val label: String,
    val tokens: Long = 0L,
    val share: Double = 0.0
)

@Serializable
data class ContextWindowTelemetry(
    val usedTokens: Long = 0L,
    val maxTokens: Long = 512_000L,
    val remainingTokens: Long = 0L,
    val usedFraction: Double = 0.0,
    val breakdown: List<ContextBreakdownItem> = emptyList(),
    val compacted: Boolean = false,
    val compactionCount: Int = 0,
    val lastCompactedAt: String? = null,
    val isCompacting: Boolean = false,
    val estimatedAfterCompaction: Boolean = false
)

@Serializable
data class CacheTelemetry(
    val totalInputTokens: Long = 0L,
    val uncachedInputTokens: Long = 0L,
    val cacheReadTokens: Long = 0L,
    val cacheWriteTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val thinkingOutputTokens: Long = 0L,
    val responseOutputTokens: Long = 0L,
    val hitRate: Double? = null
)

@Serializable
data class ThroughputTelemetry(
    val avgTps: Double? = null,
    val latestTps: Double? = null,
    val peakTps: Double? = null,
    val recentTps: List<Double> = emptyList(),
    val avgTtftSeconds: Double? = null,
    val latestTtftSeconds: Double? = null,
    val streamingSeconds: Double = 0.0
)

@Serializable
data class ConversationTelemetry(
    val conversationId: String,
    val modelLabel: String = "",
    val requests: Int = 0,
    val context: ContextWindowTelemetry? = null,
    val cache: CacheTelemetry = CacheTelemetry(),
    val throughput: ThroughputTelemetry = ThroughputTelemetry()
)
