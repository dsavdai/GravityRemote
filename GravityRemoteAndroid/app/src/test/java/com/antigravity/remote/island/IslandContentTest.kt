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
    @Test fun connectionShowsOnlySafeHostNames() {
        assertEquals(IslandContent("远程", "Remote", "正在连接到 Desk PC"),
            IslandContent.connection("  Desk\n PC ", true))
        assertEquals(IslandContent("远程", "Remote", "已连接到 DESKTOP-NLHR13P"),
            IslandContent.connection("DESKTOP-NLHR13P", false))
        for (name in listOf("  ", "token=private", "https://user:pass@host")) {
            assertEquals("已连接到 电脑", IslandContent.connection(name, false).body)
        }
    }

    @Test fun showsPrimaryTaskAndTotal() {
        val tasks = (1..4).map { IslandTask(it.toString(), "任务\n$it") }
        val content = IslandContent.from(tasks)
        assertEquals("任务 1", content.title)
        assertEquals("处理中", content.chip)
        assertEquals("Antigravity 正在工作 · 共 4 个任务", content.body)
        assertEquals("1", content.conversationId)
        assertEquals("1", IslandContent.from(tasks.take(1)).conversationId)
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
        assertEquals("待确认", content.chip)
        assertEquals("审核", content.title)
        assertEquals("等待你的确认", content.body)
        assertEquals("a", content.conversationId)
    }

    @Test fun demoAndTitlePrivacy() {
        assertEquals("检查 Android 客户端的更新", IslandContent.demo.title)
        assertEquals("Antigravity 正在工作 · 共 2 个任务", IslandContent.demo.body)
        assertNull(IslandContent.demo.conversationId)
        assertEquals("私密会话", IslandContent.from(listOf(IslandTask("x", "gravityremote://pair"))).title)
    }
}
