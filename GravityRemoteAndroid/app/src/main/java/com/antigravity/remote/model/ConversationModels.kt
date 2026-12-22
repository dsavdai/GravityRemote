package com.antigravity.remote.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/** 兼容 Python Bridge 输出的秒级/毫秒级数值时间戳及 ISO-8601 字符串，统一归一化为 epoch 毫秒；缺失时返回稳定哨兵 0L 避免每轮轮询误判变更 */
object FlexibleEpochMillisSerializer : KSerializer<Long> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("FlexibleEpochMillis", PrimitiveKind.LONG)

    override fun deserialize(decoder: Decoder): Long {
        if (decoder is JsonDecoder) {
            val el = decoder.decodeJsonElement()
            if (el is JsonNull) return 0L
            if (el is JsonPrimitive) {
                val longVal = el.longOrNull
                if (longVal != null) {
                    return if (longVal in 1..99_999_999_999L) longVal * 1000L else longVal
                }
                val dblVal = el.doubleOrNull
                if (dblVal != null) {
                    return if (dblVal > 0 && dblVal < 1e11) (dblVal * 1000.0).toLong() else dblVal.toLong()
                }
                val strVal = el.content.trim()
                if (strVal.isNotEmpty()) {
                    return AntigravityDateCodec.parseEpochMillis(strVal) ?: 0L
                }
            }
            return 0L
        }
        val raw = decoder.decodeLong()
        return if (raw in 1..99_999_999_999L) raw * 1000L else raw
    }

    override fun serialize(encoder: Encoder, value: Long) {
        encoder.encodeLong(value)
    }
}

@OptIn(ExperimentalSerializationApi::class)
object NullableFlexibleEpochMillisSerializer : KSerializer<Long?> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("NullableFlexibleEpochMillis", PrimitiveKind.LONG)

    override fun deserialize(decoder: Decoder): Long? {
        if (decoder is JsonDecoder) {
            val el = decoder.decodeJsonElement()
            if (el is JsonNull) return null
            if (el is JsonPrimitive && el.content == "null" && !el.isString) return null
            if (el is JsonPrimitive) {
                val longVal = el.longOrNull
                if (longVal != null) {
                    return if (longVal in 1..99_999_999_999L) longVal * 1000L else longVal
                }
                val dblVal = el.doubleOrNull
                if (dblVal != null) {
                    return if (dblVal > 0 && dblVal < 1e11) (dblVal * 1000.0).toLong() else dblVal.toLong()
                }
                return AntigravityDateCodec.parseEpochMillis(el.content)
            }
            return null
        }
        return if (decoder.decodeNotNullMark()) decoder.decodeLong() else decoder.decodeNull()
    }

    override fun serialize(encoder: Encoder, value: Long?) {
        if (value == null) encoder.encodeNull() else encoder.encodeLong(value)
    }
}

@Serializable(with = ConversationRunStateSerializer::class)
enum class ConversationRunState(val wireValue: String, val displayLabel: String) {
    IDLE("RUN_STATE_IDLE", "就绪"),
    RUNNING("RUN_STATE_RUNNING", "运行中"),
    CANCELLING("RUN_STATE_CANCELLING", "正在停止"),
    UNKNOWN("UNKNOWN", "空闲");

    val isActive: Boolean
        get() = this == RUNNING || this == CANCELLING

    companion object {
        fun fromWire(raw: String?): ConversationRunState = when (raw?.trim()?.uppercase(Locale.US)) {
            "RUN_STATE_IDLE", "IDLE" -> IDLE
            "RUN_STATE_RUNNING", "RUNNING" -> RUNNING
            "RUN_STATE_CANCELLING", "CANCELLING", "CANCELING" -> CANCELLING
            else -> UNKNOWN
        }
    }
}

private fun decodeLenientString(decoder: Decoder): String? {
    if (decoder is JsonDecoder) {
        val el = decoder.decodeJsonElement()
        if (el is JsonNull) return null
        if (el is JsonPrimitive) return el.content
        return null
    }
    return try {
        decoder.decodeString()
    } catch (_: Exception) {
        null
    }
}

object ConversationRunStateSerializer : KSerializer<ConversationRunState> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("ConversationRunState", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): ConversationRunState =
        ConversationRunState.fromWire(decodeLenientString(decoder))

    override fun serialize(encoder: Encoder, value: ConversationRunState) {
        encoder.encodeString(value.wireValue)
    }
}

@Serializable
data class ConversationMetadata(
    val createTime: String? = null,
    val projectId: String? = null,
    val environmentId: String? = null,
    val parentConversationId: String? = null,
    val rootConversationId: String? = null,
    val tags: List<String>? = null
)

@Serializable
data class ConversationAnnotations(
    val title: String? = null,
    val tags: List<String>? = null,
    val archived: Boolean? = null,
    val pinned: Boolean? = null,
    val starred: Boolean? = null,
    val conversationGroupId: String? = null
)

enum class ConversationActivityMode(val rawValue: String, val displayLabel: String) {
    RUNNING("running", "运行中"),
    STANDBY("standby", "待命"),
    WAITING("waiting", "待决策"),
    IDLE("idle", "就绪");

    companion object {
        fun fromRaw(raw: String?): ConversationActivityMode? = when (raw?.trim()?.lowercase(Locale.US)) {
            "running" -> RUNNING
            "standby" -> STANDBY
            "waiting" -> WAITING
            "idle" -> IDLE
            else -> null
        }
    }
}

enum class ConversationAttentionKind(val rawValue: String) {
    DECISION("decision"),
    UNREAD("unread");

    companion object {
        fun fromRaw(raw: String?): ConversationAttentionKind? = when (raw?.trim()?.lowercase(Locale.US)) {
            "decision" -> DECISION
            "unread" -> UNREAD
            else -> null
        }
    }
}

@Serializable
data class ConversationState(
    val summary: String? = null,
    val runState: ConversationRunState? = null,
    val updateTime: String? = null,
    val taskEventEpoch: String? = null,
    val lastReplyPreview: String? = null,
    val activityMode: String? = null,
    val hasUnread: Boolean? = null,
    val needsDecision: Boolean? = null,
    val attentionKind: String? = null,
    val attentionLabel: String? = null,
    val backgroundTaskCount: Int? = null,
    val lastUserViewTime: String? = null
)

@Serializable
data class RemoteConversation(
    val id: String,
    val metadata: ConversationMetadata? = null,
    val annotations: ConversationAnnotations? = null,
    val state: ConversationState? = null
) {
    val displayTitle: String
        get() {
            val t = annotations?.title?.trim()
            if (!t.isNullOrEmpty()) return t
            val s = state?.summary?.trim()
            if (!s.isNullOrEmpty()) return s
            return "新会话"
        }

    val isPinned: Boolean get() = annotations?.pinned ?: false
    val isStarred: Boolean get() = annotations?.starred ?: false
    val isArchived: Boolean get() = annotations?.archived ?: false
    val runState: ConversationRunState get() = state?.runState ?: ConversationRunState.IDLE

    val resolvedActivityMode: ConversationActivityMode
        get() {
            ConversationActivityMode.fromRaw(state?.activityMode)?.let { return it }
            if (state?.needsDecision == true) return ConversationActivityMode.WAITING
            if (runState.isActive) return ConversationActivityMode.RUNNING
            if ((state?.backgroundTaskCount ?: 0) > 0) return ConversationActivityMode.STANDBY
            return ConversationActivityMode.IDLE
        }

    val isStandby: Boolean get() = resolvedActivityMode == ConversationActivityMode.STANDBY
    val needsDecision: Boolean
        get() = state?.needsDecision == true ||
            resolvedActivityMode == ConversationActivityMode.WAITING ||
            ConversationAttentionKind.fromRaw(state?.attentionKind) == ConversationAttentionKind.DECISION
    val hasUnread: Boolean
        get() = state?.hasUnread == true ||
            ConversationAttentionKind.fromRaw(state?.attentionKind) == ConversationAttentionKind.UNREAD
    val needsAttention: Boolean get() = !isArchived && (needsDecision || hasUnread)
    val resolvedAttentionKind: ConversationAttentionKind?
        get() {
            if (isArchived) return null
            if (needsDecision) return ConversationAttentionKind.DECISION
            if (hasUnread) return ConversationAttentionKind.UNREAD
            return ConversationAttentionKind.fromRaw(state?.attentionKind)
        }
    val attentionLabel: String?
        get() {
            val raw = state?.attentionLabel?.trim()
            if (!raw.isNullOrEmpty()) return raw
            if (needsDecision) return "等待你的决策"
            if (hasUnread) return "新汇报待查看"
            if (isStandby) {
                val cnt = state?.backgroundTaskCount ?: 0
                return if (cnt > 0) "待命 · $cnt 项后台任务" else "后台待命中"
            }
            return null
        }
    val backgroundTaskCount: Int get() = state?.backgroundTaskCount ?: 0
    val isLiveOrStandby: Boolean
        get() = runState.isActive ||
            resolvedActivityMode == ConversationActivityMode.STANDBY ||
            resolvedActivityMode == ConversationActivityMode.WAITING

    val projectIdOrGlobal: String
        get() {
            val pid = metadata?.projectId?.trim()
            return if (pid.isNullOrEmpty()) GLOBAL_PROJECT_ID else pid
        }

    val isGlobalProject: Boolean
        get() = projectIdOrGlobal == GLOBAL_PROJECT_ID

    val projectDisplayName: String
        get() {
            val pid = metadata?.projectId?.trim()
            if (pid.isNullOrEmpty() || pid == GLOBAL_PROJECT_ID) return "全局工作区"
            if (UUID_REGEX.matches(pid)) return "项目工作区"
            return pid
        }

    val updatedEpochMs: Long?
        get() {
            val raw = state?.updateTime ?: metadata?.createTime ?: return null
            return AntigravityDateCodec.parseEpochMillis(raw)
        }

    companion object {
        const val GLOBAL_PROJECT_ID = "outside-of-project"
        private val UUID_REGEX =
            Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    }
}

@Serializable
data class ListConversationsRequest(
    val pageSize: Int = 60,
    val pageToken: String? = null,
    val projectId: String? = null,
    val includeArchived: Boolean = false
)

@Serializable
data class ListConversationsResponse(
    val conversations: List<RemoteConversation>? = null,
    val nextPageToken: String? = null
)

@Serializable
data class GetConversationRequest(
    val conversationId: String
)

@Serializable
data class CreateConversationPromptItem(
    val text: String
)

@Serializable
data class CreateConversationRequest(
    val projectId: String? = null,
    val title: String? = null,
    val model: String? = null,
    val tags: List<String>? = null,
    val prompt: List<CreateConversationPromptItem>? = null
)

@Serializable
data class CreateConversationResponse(
    val conversation: RemoteConversation
)

@Serializable
data class UpdateConversationRequest(
    val conversationId: String,
    val annotations: ConversationAnnotations
)

@Serializable
data class DeleteConversationRequest(
    val conversationId: String
)

// MARK: - 原生项目与远程目录浏览模型

@Serializable
data class ProjectFolderItem(
    val uri: String = "",
    val path: String = "",
    val displayPath: String = "",
    val exists: Boolean = true,
    val isGitRepo: Boolean = false,
    val gitBranch: String? = null
)

@Serializable
data class ProjectSummary(
    val id: String,
    val name: String,
    val isGlobal: Boolean = false,
    val isSidecar: Boolean = false,
    val sidecarId: String? = null,
    val archived: Boolean = false,
    val folders: List<ProjectFolderItem> = emptyList(),
    val primaryPath: String? = null,
    val workspaceLabel: String? = null,
    val conversationCount: Int = 0,
    val activeConversationCount: Int = 0,
    val runningConversationCount: Int = 0,
    val totalTokens: Long = 0L,
    val lastActiveAt: String? = null
) {
    val primaryDisplayPath: String
        get() = folders.firstOrNull()?.displayPath ?: primaryPath ?: if (isGlobal) "不绑定特定本地目录" else ""

    val primaryGitBranch: String?
        get() = folders.firstOrNull { !it.gitBranch.isNullOrBlank() }?.gitBranch

    val hasValidFolder: Boolean
        get() = folders.any { it.exists && it.path.isNotBlank() }

    val lastActiveEpochMs: Long?
        get() = AntigravityDateCodec.parseEpochMillis(lastActiveAt)
}

@Serializable
data class ProjectsResponse(
    val defaultProjectDir: String? = null,
    val lastSelectedProjectId: String? = null,
    val projects: List<ProjectSummary> = emptyList()
)

@Serializable
data class CreateProjectRequest(
    val name: String,
    val folderPaths: List<String>,
    val createDirectory: Boolean = false
)

@Serializable
data class UpdateProjectRequest(
    val name: String? = null,
    val folderPaths: List<String>? = null,
    val archived: Boolean? = null
)

@Serializable
data class DeleteProjectResponse(
    val deleted: Boolean = true,
    val id: String = ""
)

@Serializable
data class FsQuickRoot(
    val label: String,
    val path: String,
    val displayPath: String = ""
)

@Serializable
data class FsBrowseEntry(
    val name: String,
    val path: String,
    val uri: String = "",
    val isDir: Boolean = false,
    val sizeBytes: Long = 0L,
    val modifiedAt: String? = null,
    val language: String = ""
)

@Serializable
data class FsBrowseResponse(
    val currentPath: String = "",
    val displayPath: String = "",
    val parentPath: String? = null,
    val isGitRepo: Boolean = false,
    val gitBranch: String? = null,
    val truncated: Boolean = false,
    val quickRoots: List<FsQuickRoot> = emptyList(),
    val entries: List<FsBrowseEntry> = emptyList()
)

@Serializable
data class MkdirRequest(
    val parentPath: String,
    val name: String
)

@Serializable
data class MkdirResponse(
    val name: String = "",
    val path: String = "",
    val uri: String = "",
    val displayPath: String = "",
    val alreadyExisted: Boolean = false
)

// MARK: - 聊天角色、投递与工具枚举（全量自定义容错反序列化）

@Serializable(with = ChatRoleSerializer::class)
enum class ChatRole(val wireValue: String) {
    USER("user"),
    ASSISTANT("assistant"),
    SYSTEM("system");

    companion object {
        fun fromWire(raw: String?): ChatRole = when (raw?.trim()?.lowercase(Locale.US)) {
            "user" -> USER
            "system" -> SYSTEM
            else -> ASSISTANT
        }
    }
}

object ChatRoleSerializer : KSerializer<ChatRole> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("ChatRole", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): ChatRole = ChatRole.fromWire(decodeLenientString(decoder))
    override fun serialize(encoder: Encoder, value: ChatRole) = encoder.encodeString(value.wireValue)
}

@Serializable(with = MessageDeliveryStatusSerializer::class)
enum class MessageDeliveryStatus(val wireValue: String) {
    SENDING("sending"),
    QUEUED("queued"),
    SENT("sent"),
    FAILED("failed");

    companion object {
        fun fromWire(raw: String?): MessageDeliveryStatus = when (raw?.trim()?.lowercase(Locale.US)) {
            "sending" -> SENDING
            "queued" -> QUEUED
            "failed" -> FAILED
            else -> SENT
        }
    }
}

object MessageDeliveryStatusSerializer : KSerializer<MessageDeliveryStatus> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("MessageDeliveryStatus", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): MessageDeliveryStatus =
        MessageDeliveryStatus.fromWire(decodeLenientString(decoder))
    override fun serialize(encoder: Encoder, value: MessageDeliveryStatus) = encoder.encodeString(value.wireValue)
}

@Serializable(with = ToolExecutionStatusSerializer::class)
enum class ToolExecutionStatus(val wireValue: String) {
    RUNNING("running"),
    COMPLETED("completed"),
    FAILED("failed"),
    AWAITING_APPROVAL("awaitingApproval"),
    REJECTED("rejected");

    companion object {
        fun fromWire(raw: String?): ToolExecutionStatus = when (raw?.trim()?.lowercase(Locale.US)) {
            "running" -> RUNNING
            "completed", "done", "success" -> COMPLETED
            "failed", "error" -> FAILED
            "awaitingapproval", "awaiting_approval" -> AWAITING_APPROVAL
            "rejected", "denied" -> REJECTED
            else -> COMPLETED
        }
    }
}

object ToolExecutionStatusSerializer : KSerializer<ToolExecutionStatus> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("ToolExecutionStatus", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): ToolExecutionStatus =
        ToolExecutionStatus.fromWire(decodeLenientString(decoder))
    override fun serialize(encoder: Encoder, value: ToolExecutionStatus) = encoder.encodeString(value.wireValue)
}

@Serializable
data class QuestionOption(val id: String, val text: String)

@Serializable
data class QuestionEntry(
    val question: String,
    val options: List<QuestionOption> = emptyList(),
    val isMultiSelect: Boolean = false
)

@Serializable
data class QuestionAnswer(
    val selectedOptionIds: List<String> = emptyList(),
    val writeInResponse: String = "",
    val skipped: Boolean = false
) {
    val hasAnswer get() = selectedOptionIds.isNotEmpty() || writeInResponse.isNotBlank()

    fun toggle(id: String, multi: Boolean): QuestionAnswer = when {
        !multi -> QuestionAnswer(listOf(id))
        id in selectedOptionIds -> copy(selectedOptionIds = selectedOptionIds - id)
        else -> copy(selectedOptionIds = selectedOptionIds + id)
    }
}

@Serializable
data class AskQuestion(
    val stepIndex: Int,
    val trajectoryId: String? = null,
    val status: String,
    val questions: List<QuestionEntry>,
    val answers: List<QuestionAnswer> = emptyList(),
    @kotlinx.serialization.Transient val submitting: Boolean = false
) {
    fun submission(draft: List<QuestionAnswer>, cancel: Boolean): QuestionSubmission {
        require(status == "waiting" && !submitting)
        if (cancel) return QuestionSubmission(stepIndex, trajectoryId, emptyList(), true)
        require(draft.size == questions.size && draft.any { it.hasAnswer })
        val normalized = draft.mapIndexed { index, answer ->
            val entry = questions[index]
            val ids = answer.selectedOptionIds
            require(ids.distinct().size == ids.size && ids.all { id -> entry.options.any { it.id == id } })
            require(entry.isMultiSelect || ids.size + (if (answer.writeInResponse.isBlank()) 0 else 1) <= 1)
            answer.copy(writeInResponse = answer.writeInResponse.trim(), skipped = !answer.hasAnswer)
        }
        return QuestionSubmission(stepIndex, trajectoryId, normalized, false)
    }
}

@Serializable
data class QuestionSubmission(
    val stepIndex: Int,
    val trajectoryId: String?,
    val answers: List<QuestionAnswer>,
    val cancelled: Boolean
)

@Serializable
data class QuestionReceipt(val ok: Boolean, val stepIndex: Int)

@Serializable
data class ToolCallItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "tool",
    val summary: String = "",
    val arguments: String = "",
    val output: String? = null,
    val status: ToolExecutionStatus = ToolExecutionStatus.COMPLETED,
    @Serializable(with = FlexibleEpochMillisSerializer::class)
    val startedAt: Long = 0L,
    @Serializable(with = NullableFlexibleEpochMillisSerializer::class)
    val finishedAt: Long? = null,
    val stepIndex: Int? = null,
    val category: String? = null,
    val verb: String? = null,
    val fileUri: String? = null,
    val startLine: Int? = null,
    val endLine: Int? = null,
    val diffAdditions: Int? = null,
    val diffDeletions: Int? = null,
    val exitCode: Int? = null,
    val cwd: String? = null,
    val resultCount: Int? = null,
    val askQuestion: AskQuestion? = null,
    val subagentConversationId: String? = null,
    val isArtifact: Boolean? = null
) {
    val resolvedCategory: String
        get() {
            val c = category?.trim().orEmpty()
            if (c.isNotEmpty()) return c
            val low = name.lowercase(Locale.US)
            return when {
                low == "run_command" || low.contains("terminal") || summary.contains("终端") -> "terminal"
                low in setOf("edit_file", "write_file", "delete_file", "replace_file_content", "multi_replace_file_content") ||
                    summary.contains("代码编写") -> "edit"
                low == "invoke_subagent" || !subagentConversationId.isNullOrBlank() -> "subagent"
                low in setOf("read_file", "grep_search", "find_by_name", "list_dir", "search_web", "view_file", "view_file_outline") -> "explore"
                else -> "other"
            }
        }

    val durationText: String?
        get() {
            val end = finishedAt ?: return null
            if (startedAt <= 0L || end <= 0L) return null
            val delta = maxOf(0.05, (end - startedAt) / 1000.0)
            return if (delta >= 60.0) {
                val mins = (delta / 60.0).toInt()
                val secs = (delta % 60.0).toInt()
                "${mins}m ${secs}s"
            } else {
                String.format(Locale.US, "%.1fs", delta)
            }
        }
}

@Serializable(with = ApprovalDecisionSerializer::class)
enum class ApprovalDecision(val rawValue: String) {
    ALLOW_ONCE("allow_once"),
    ALLOW_ALWAYS("allow_always"),
    DENY("deny");

    companion object {
        fun fromWire(raw: String?): ApprovalDecision = when (raw?.trim()?.lowercase(Locale.US)) {
            "allow_always", "allowalways" -> ALLOW_ALWAYS
            "deny", "denied", "reject", "rejected" -> DENY
            else -> ALLOW_ONCE
        }
    }
}

object ApprovalDecisionSerializer : KSerializer<ApprovalDecision> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("ApprovalDecision", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): ApprovalDecision =
        ApprovalDecision.fromWire(decodeLenientString(decoder))
    override fun serialize(encoder: Encoder, value: ApprovalDecision) = encoder.encodeString(value.rawValue)
}

@Serializable
data class ApprovalRequestItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val detail: String = "",
    val commandOrPath: String? = null,
    val riskLevel: String = "normal",
    val decision: ApprovalDecision? = null,
    @Serializable(with = FlexibleEpochMillisSerializer::class)
    val createdAt: Long = 0L
)

@Serializable
data class ArtifactItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val kind: String = "markdown",
    val content: String = "",
    val summary: String? = null,
    val fileUri: String? = null,
    val userFacing: Boolean? = true,
    val requestFeedback: Boolean? = false,
    @Serializable(with = FlexibleEpochMillisSerializer::class)
    val updatedAt: Long = 0L
)

// MARK: - 桌面版对齐附件、计划、时间线、代码预览与 Diff 模型

@Serializable
data class UserMediaItem(
    val id: String = UUID.randomUUID().toString(),
    val uri: String = "",
    val mimeType: String = "",
    val description: String? = null
) {
    val isImage: Boolean
        get() {
            val low = mimeType.lowercase(Locale.US)
            if (low.startsWith("image/")) return true
            val ext = (description ?: uri).substringAfterLast('.', "").lowercase(Locale.US)
            return ext in setOf("png", "jpg", "jpeg", "gif", "webp", "heic")
        }
}

data class PendingComposerAttachment(
    val id: String = UUID.randomUUID().toString(),
    val fileName: String,
    val mimeType: String,
    val data: ByteArray,
    val isImage: Boolean
) {
    val sizeText: String
        get() {
            val bytes = data.size.toLong()
            return when {
                bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
                bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
                else -> "$bytes B"
            }
        }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PendingComposerAttachment) return false
        return id == other.id &&
            fileName == other.fileName &&
            mimeType == other.mimeType &&
            isImage == other.isImage &&
            data.contentEquals(other.data)
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + fileName.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + isImage.hashCode()
        result = 31 * result + data.contentHashCode()
        return result
    }
}

@Serializable
data class UploadedAttachmentRef(
    val id: String,
    val uri: String,
    val path: String = "",
    val fileName: String = "",
    val mimeType: String = "",
    val sizeBytes: Int = 0,
    val isImage: Boolean = false
)

@Serializable
data class PlanChecklistItem(
    val title: String,
    val status: String = "pending" // done | in_progress | pending | skipped | failed
) {
    /** 列表渲染稳定不冲突 key（结合索引，防重复标题/状态触发 LazyColumn key 崩溃） */
    fun listKey(index: Int): String = "$index|$status|$title"

    val id: String get() = "$status-$title"
}

@Serializable
data class TurnDiffFileStat(
    val uri: String,
    val fileName: String,
    val relativePath: String = "",
    val additions: Int = 0,
    val deletions: Int = 0
)

@Serializable
data class TurnDiffSummary(
    val turnStartIndex: Int = 0,
    val turnEndIndex: Int = 0,
    val totalAdditions: Int = 0,
    val totalDeletions: Int = 0,
    val files: List<TurnDiffFileStat> = emptyList()
)

@Serializable
data class ChatTimelineSegment(
    val id: String = UUID.randomUUID().toString(),
    val kind: String = "text", // "text" | "thinking" | "tool" | "plan" | "error"
    val text: String? = null,
    val durationSeconds: Double? = null,
    val isActive: Boolean? = null,
    val tool: ToolCallItem? = null,
    val planSteps: List<PlanChecklistItem>? = null,
    val stepIndex: Int? = null,
    @Serializable(with = NullableFlexibleEpochMillisSerializer::class)
    val createdAt: Long? = null,
    @Serializable(with = NullableFlexibleEpochMillisSerializer::class)
    val completedAt: Long? = null
)

@Serializable
data class FilePreviewResponse(
    val uri: String = "",
    val path: String = "",
    val fileName: String = "",
    val relativePath: String = "",
    val language: String = "text",
    val content: String = "",
    val totalLines: Int = 0,
    val truncated: Boolean = false,
    val isBinary: Boolean = false,
    val sizeBytes: Long = 0L,
    val startLine: Int? = null,
    val endLine: Int? = null
) {
    val id: String get() = "$uri#${startLine ?: 0}-${endLine ?: 0}"
}

@Serializable
data class DiffLineItem(
    val type: String = "context", // "context" | "add" | "delete"
    val oldLine: Int? = null,
    val newLine: Int? = null,
    val text: String = ""
)

@Serializable
data class DiffHunkItem(
    val header: String = "",
    val oldStart: Int = 1,
    val newStart: Int = 1,
    val lines: List<DiffLineItem> = emptyList()
)

@Serializable
data class DiffDocumentResponse(
    val uri: String = "",
    val fileName: String = "",
    val relativePath: String = "",
    val language: String = "text",
    val additions: Int = 0,
    val deletions: Int = 0,
    val truncated: Boolean = false,
    val hunks: List<DiffHunkItem> = emptyList()
) {
    val id: String get() = "$uri-$additions-$deletions-${hunks.size}"
}

@Serializable
data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: ChatRole = ChatRole.ASSISTANT,
    val content: String = "",
    val thinking: String = "",
    val isThinkingActive: Boolean = false,
    @Serializable(with = NullableFlexibleEpochMillisSerializer::class)
    val thinkingStartedAt: Long? = null,
    val thinkingDurationSeconds: Double? = null,
    val isStreaming: Boolean = false,
    val toolCalls: List<ToolCallItem> = emptyList(),
    val approvals: List<ApprovalRequestItem> = emptyList(),
    val artifacts: List<ArtifactItem> = emptyList(),
    @Serializable(with = FlexibleEpochMillisSerializer::class)
    val createdAt: Long = 0L,
    @Serializable(with = NullableFlexibleEpochMillisSerializer::class)
    val completedAt: Long? = null,
    @Serializable(with = NullableFlexibleEpochMillisSerializer::class)
    val queuedAt: Long? = null,
    val modelLabel: String? = null,
    val errorMessage: String? = null,
    val deliveryStatus: MessageDeliveryStatus? = null,
    val sendModelId: String? = null,
    val sendEffortLevel: Int? = null,
    val sendOrchestratorPlannerId: String? = null,
    val systemKind: String? = null,
    val compactionBeforeTokens: Long? = null,
    val compactionAfterTokens: Long? = null,
    val clientMessageId: String? = null,
    // 桌面版对齐扩展字段
    val workedDurationMs: Int? = null,
    val turnStartStepIndex: Int? = null,
    val turnEndStepIndex: Int? = null,
    val timelineSegments: List<ChatTimelineSegment> = emptyList(),
    val planSteps: List<PlanChecklistItem> = emptyList(),
    val turnDiff: TurnDiffSummary? = null,
    val media: List<UserMediaItem> = emptyList(),
    val focusText: String? = null,
    val isWorkingPlaceholder: Boolean = false
) {
    val hasVisibleAssistantContent: Boolean
        get() = content.isNotEmpty() ||
            thinking.isNotEmpty() ||
            isThinkingActive ||
            isWorkingPlaceholder ||
            toolCalls.isNotEmpty() ||
            timelineSegments.isNotEmpty() ||
            planSteps.isNotEmpty() ||
            approvals.isNotEmpty() ||
            artifacts.isNotEmpty() ||
            turnDiff != null ||
            !errorMessage.isNullOrEmpty()
}

@Serializable
data class StreamEventPayload(
    val seq: Int? = null,
    val runId: String? = null,
    val type: String,
    val conversationId: String? = null,
    val messageId: String? = null,
    val clientMessageId: String? = null,
    val isInterrupting: Boolean? = null,
    val stepIndex: Int? = null,
    val compactionBeforeTokens: Long? = null,
    val compactionAfterTokens: Long? = null,
    val delta: String? = null,
    val text: String? = null,
    val durationSeconds: Double? = null,
    val toolId: String? = null,
    val toolName: String? = null,
    val toolSummary: String? = null,
    val toolArgs: String? = null,
    val toolOutput: String? = null,
    val toolStatus: String? = null,
    val toolCategory: String? = null,
    val toolVerb: String? = null,
    val fileUri: String? = null,
    val startLine: Int? = null,
    val endLine: Int? = null,
    val diffAdditions: Int? = null,
    val diffDeletions: Int? = null,
    val exitCode: Int? = null,
    val cwd: String? = null,
    val resultCount: Int? = null,
    val askQuestion: AskQuestion? = null,
    val subagentConversationId: String? = null,
    val isArtifact: Boolean? = null,
    val approvalId: String? = null,
    val approvalTitle: String? = null,
    val approvalDetail: String? = null,
    val commandOrPath: String? = null,
    val riskLevel: String? = null,
    val artifactId: String? = null,
    val artifactTitle: String? = null,
    val artifactKind: String? = null,
    val artifactContent: String? = null,
    val artifactSummary: String? = null,
    val requestFeedback: Boolean? = null,
    val planSteps: List<PlanChecklistItem>? = null,
    val runState: String? = null,
    val model: String? = null,
    val error: String? = null
)

@Serializable
data class BridgeHistoryResponse(
    val conversationId: String,
    val messages: List<ChatMessage> = emptyList(),
    val runState: ConversationRunState? = null,
    val activityMode: String? = null,
    val hasUnread: Boolean? = null,
    val needsDecision: Boolean? = null,
    val attentionKind: String? = null,
    val attentionLabel: String? = null,
    val backgroundTaskCount: Int? = null,
    val standbySummary: String? = null,
    val title: String? = null,
    val projectId: String? = null,
    val projectName: String? = null,
    val workspacePaths: List<String>? = null,
    val activeModel: String? = null,
    val activeEffort: String? = null,
    val orchestratorPlanner: String? = null,
    val activeModelLabel: String? = null,
    val isOrchestrator: Boolean? = null
)

@Serializable
data class ApprovalSubmitResponse(
    val status: String? = null,
    val applied: Boolean? = null,
    val desktopRequired: Boolean? = null,
    val message: String? = null
)

@Serializable
data class MarkViewedResponse(
    val status: String? = null,
    val conversationId: String? = null,
    val viewedAt: Double? = null,
    val attentionCount: Int? = null
)

data class ConversationDetectedModel(
    val model: AntigravityModel,
    val effort: ThinkingEffortLevel,
    val orchestratorPlanner: OrchestratorPlannerModel,
    val isOrchestrator: Boolean,
    val displayLabel: String?
)

@Serializable
data class BridgeHealthResponse(
    val status: String,
    val hostname: String? = null,
    val version: String? = null,
    val languageServerConnected: Boolean? = null,
    val antigravityOnline: Boolean? = null,
    val studioRevision: Int? = null,
    val runningConversations: Int? = null,
    val standbyConversations: Int? = null,
    val waitingDecisionCount: Int? = null,
    val unreadConversations: Int? = null,
    val attentionCount: Int? = null,
    val sdkAvailable: Boolean? = null,
    val lanURL: String? = null,
    val tailscaleURL: String? = null,
    val projects: List<String>? = null
)

object AntigravityDateCodec {
    private val isoFormatter = DateTimeFormatter.ISO_INSTANT.withZone(ZoneId.of("UTC"))

    fun parseEpochMillis(raw: String?): Long? {
        val cleaned = raw?.trim().orEmpty()
        if (cleaned.isEmpty()) return null
        return try {
            Instant.parse(cleaned).toEpochMilli()
        } catch (_: Exception) {
            try {
                java.time.OffsetDateTime.parse(cleaned).toInstant().toEpochMilli()
            } catch (_: Exception) {
                null
            }
        }
    }

    fun formatIso(epochMs: Long): String = isoFormatter.format(Instant.ofEpochMilli(epochMs))
}
