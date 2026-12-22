package com.antigravity.remote.island

import com.antigravity.remote.model.ConversationAnnotations
import com.antigravity.remote.model.ConversationRunState
import com.antigravity.remote.model.ConversationState
import com.antigravity.remote.model.RemoteConversation
import com.antigravity.remote.model.StudioAttentionItem
import com.antigravity.remote.model.StudioOverview
import com.antigravity.remote.model.StudioRunningItem
import org.junit.Assert.*
import org.junit.Test

class IslandContentTest {
    @Test fun countsAllButOnlyShowsThreeLines() {
        val tasks = (1..4).map { IslandTask(it.toString(), "任务\n$it") }
        val content = IslandContent.from(tasks)
        assertEquals("4 个任务正在运行", content.title)
        assertEquals("处理中", content.chip)
        assertEquals("任务 1\n任务 2\n任务 3", content.body)
        assertEquals("1", content.conversationId)
        assertEquals("1", IslandContent.from(tasks.take(1)).conversationId)
        val done = IslandContent.completed(tasks.first())
        assertEquals("已完成", done.chip)
        assertTrue(done.isCompleted)
        assertEquals("1", done.conversationId)
        assertEquals("任务 1", done.title)
    }

    @Test fun decisionTakesPriorityAcrossSourcesAndSkipsUnreadAndArchived() {
        val run = RemoteConversation("a", state = ConversationState(runState = ConversationRunState.RUNNING))
        val archive = run.copy(id = "b", annotations = ConversationAnnotations(archived = true))
        val studio = StudioOverview(
            runningItems = listOf(StudioRunningItem("a", "重复"), StudioRunningItem("b", "归档")),
            attentionItems = listOf(StudioAttentionItem("a", "审核", "decision"), StudioAttentionItem("c", "未读"))
        )
        val tasks = islandTasks(listOf(run, archive), studio)
        assertEquals(listOf(IslandTask("a", "审核", true)), tasks)
        val content = IslandContent.from(tasks + IslandTask("d", "运行中"))
        assertFalse(content.isCompleted)
        val completed = IslandContent.completed(tasks.single())
        assertTrue(completed.isCompleted)
        assertFalse(completed.waiting)
        assertEquals("已完成", completed.chip)
        assertEquals("a", completed.conversationId)
        assertEquals("待确认", content.chip)
        assertEquals("1 个任务等待确认", content.title)
        assertEquals("审核", content.body)
        assertEquals("a", content.conversationId)
    }

    @Test fun demoAndTitlePrivacy() {
        assertEquals("2 个任务正在运行", IslandContent.demo.title)
        assertEquals(2, IslandContent.demo.body.lines().size)
        assertNull(IslandContent.demo.conversationId)
        assertEquals("私密会话", IslandContent.from(listOf(IslandTask("x", "gravityremote://pair"))).body)
    }
}
