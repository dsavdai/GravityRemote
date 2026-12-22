package com.antigravity.remote.island

import com.antigravity.remote.model.ConversationActivityMode
import com.antigravity.remote.model.RemoteConversation
import com.antigravity.remote.model.StudioOverview

internal data class IslandTask(val id: String, val title: String, val waiting: Boolean = false)

internal fun islandTasks(
    conversations: List<RemoteConversation>,
    studio: StudioOverview?
): List<IslandTask> {
    val archived = conversations.filter { it.isArchived }.mapTo(hashSetOf()) { it.id }
    val tasks = buildList {
        conversations.filter { it.needsDecision }.forEach { add(IslandTask(it.id, it.displayTitle, true)) }
        studio?.attentionItems?.filter { it.isDecision }?.forEach { add(IslandTask(it.id, it.title, true)) }
        conversations.filter {
            it.runState.isActive || it.resolvedActivityMode == ConversationActivityMode.RUNNING
        }.forEach { add(IslandTask(it.id, it.displayTitle)) }
        studio?.runningItems?.forEach { add(IslandTask(it.id, it.title)) }
    }
    return tasks.filter { it.id.isNotBlank() && it.id !in archived }.distinctBy { it.id }
}

internal data class IslandContent(
    val chip: String,
    val title: String,
    val body: String,
    val conversationId: String? = null,
    val isCompleted: Boolean = false,
    val waiting: Boolean = false
) {
    companion object {
        val demo by lazy {
            from(listOf(IslandTask("1", "检查 Android 客户端的更新"), IslandTask("2", "整理项目测试报告"))).copy(conversationId = null)
        }
        fun completed(task: IslandTask) = IslandContent(
            "已完成", displayLine(task.title), "已完成 · 点按前往对话", task.id, isCompleted = true
        )

        fun from(tasks: List<IslandTask>): IslandContent {
            require(tasks.isNotEmpty())
            val waiting = tasks.filter { it.waiting }
            val visible = waiting.ifEmpty { tasks }
            return IslandContent(
                chip = if (waiting.isEmpty()) "处理中" else "待确认",
                title = if (waiting.isEmpty()) "${tasks.size} 个任务正在运行" else "${waiting.size} 个任务等待确认",
                body = visible.take(3).joinToString("\n") { displayLine(it.title) },
                conversationId = visible.first().id,
                waiting = waiting.isNotEmpty()
            )
        }

        private val sensitive = Regex(
            """(?i)gravityremote://|bearer\s+|(?:token|password|secret|api[_-]?key|密码|密钥)\s*[:=：]|[a-z0-9_-]{32,}"""
        )

        private fun displayLine(title: String): String {
            if (sensitive.containsMatchIn(title)) return "私密会话"
            val line = title.replace(Regex("""\s+"""), " ").trim().ifBlank { "新会话" }
            return if (line.codePointCount(0, line.length) <= 32) line
            else line.substring(0, line.offsetByCodePoints(0, 31)) + "…"
        }
    }
}
