package com.antigravity.remote.push

import android.app.Notification
import android.app.NotificationManager
import com.antigravity.remote.model.ConnectionHealth
import com.antigravity.remote.MainActivity
import com.antigravity.remote.island.IslandTask
import com.antigravity.remote.island.LiveIslandController
import com.antigravity.remote.state.AppState
import com.antigravity.remote.model.ConversationState
import com.antigravity.remote.model.RemoteConversation
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TaskAlertNotifierTest {
    @Test
    fun completionPostsGroupedPairOnceEvenWithIsland() = kotlinx.coroutines.test.runTest {
        val context = RuntimeEnvironment.getApplication()
        val manager = context.getSystemService(NotificationManager::class.java)!!
        shadowOf(manager).setNotificationsEnabled(true)
        val island = LiveIslandController(context, AppState(context), this)
        val notifier = TaskAlertNotifier(context, { true }, { null })
        val tasks = listOf(IslandTask("chat-a", "A"), IslandTask("chat-b", "B"))
        val active = LiveIslandController.Input("host", tasks, true, true, false, ConnectionHealth.Connected(), "PC")
        island.update(active)
        island.update(active.copy(tasks = emptyList()))
        assertEquals("已连接到 PC", island.content.value?.body)
        val done = event.copy(eventKey = "chat-a:task_completed:42", replyPreview = "检查通过")
        assertTrue(notifier.post(done))
        assertFalse(notifier.post(done, remote = true))
        val pair = manager.activeNotifications.map { it.notification }
        assertEquals(2, pair.size)
        assertEquals(setOf(done.eventKey), pair.map { it.group }.toSet())
        pair.forEach {
            assertEquals("task_alerts", it.channelId)
            assertTrue(it.flags and Notification.FLAG_AUTO_CANCEL != 0)
            assertEquals("chat-a", shadowOf(it.contentIntent).savedIntent.getStringExtra(TaskAlertNotifier.ID))
        }
        val reply = pair.single { it.extras.getString(Notification.EXTRA_TITLE) == "Antigravity" }
        assertEquals("检查通过", reply.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
        val status = pair.single { it.extras.getString(Notification.EXTRA_TITLE) == "已完成：检查" }
        assertEquals("可供审阅", status.extras.getString(Notification.EXTRA_TEXT))
        assertEquals("前往对话", status.actions.single().title.toString())
        assertEquals(status.contentIntent, status.actions.single().actionIntent)
        assertTrue(notifier.post(done.copy(eventKey = "chat-a:task_completed:43"), remote = true))
    }

    private val event = TaskAlert("task_completed", "chat-a", "local", "检查", "")

    @Test
    fun persistentAlertDeduplicatesRemoteAndOpensConversation() {
        val context = RuntimeEnvironment.getApplication()
        val manager = context.getSystemService(NotificationManager::class.java)!!
        shadowOf(manager).setNotificationsEnabled(true)
        fun notifier() = TaskAlertNotifier(context, { true }, { "other" })
        assertTrue(notifier().post(event))
        assertFalse(notifier().post(event))
        assertFalse(notifier().post(event.copy(eventKey = "remote"), remote = true))
        val notification = manager.activeNotifications.single().notification
        assertEquals(NotificationManager.IMPORTANCE_HIGH, manager.getNotificationChannel(notification.channelId).importance)
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertTrue(notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT == 0)
        val intent = shadowOf(notification.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertEquals("OPEN_TASK_ALERT", intent.action)
        assertEquals("chat-a", intent.getStringExtra("conversation_id"))
    }

    @Test
    fun foregroundAndDisabledEventsStaySilentExceptTests() {
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context.getSystemService(NotificationManager::class.java)!!).setNotificationsEnabled(true)
        var viewing: String? = "chat-a"
        var enabled = true
        val notifier = TaskAlertNotifier(context, { enabled }, { viewing })
        assertFalse(notifier.post(event, remote = true))
        viewing = null
        assertFalse(notifier.post(event.copy(eventKey = "delayed")))
        enabled = false
        assertFalse(notifier.post(event.copy(conversationId = "b", eventKey = "disabled")))
        assertTrue(notifier.post(event.copy(type = "task_test", eventKey = "test")))
    }

    @Test
    fun matchingKeysDoNotSuppressTheNextTurnWhenDeliveryOrderReverses() {
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context.getSystemService(NotificationManager::class.java)!!).setNotificationsEnabled(true)
        val notifier = TaskAlertNotifier(context, { true }, { null })
        assertTrue(notifier.post(event))
        assertFalse(notifier.post(event, remote = true))
        val next = event.copy(eventKey = "second")
        assertTrue(notifier.post(next, remote = true))
        assertFalse(notifier.post(next))
    }

    @Test
    fun baselineAndStandbyAreQuiet() {
        val tracker = TaskTransitions()
        val alerts = mutableListOf<TaskAlert>()
        fun poll(mode: String) {
            val row = RemoteConversation("a", state = ConversationState(activityMode = mode, taskEventEpoch = "42"))
            tracker.observe(listOf(row)) { alerts.add(it) }
        }
        listOf("waiting", "running", "standby", "idle", "running", "waiting", "waiting", "running", "idle")
            .forEach { poll(it) }
        val older = RemoteConversation("old", state = ConversationState(needsDecision = true))
        tracker.observe(listOf(older), historical = true) { alerts.add(it) }
        tracker.observe(listOf(older)) { alerts.add(it) }
        assertEquals(listOf("a:task_decision:42", "a:task_completed:42"), alerts.map { it.eventKey })
    }
}
