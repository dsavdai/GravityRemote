package com.antigravity.remote.push

import android.app.Notification
import android.app.NotificationManager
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
    fun completedBatchStaysSilentForLocalAndDelayedRemoteEvents() = kotlinx.coroutines.test.runTest {
        val context = RuntimeEnvironment.getApplication()
        val manager = context.getSystemService(NotificationManager::class.java)!!
        shadowOf(manager).setNotificationsEnabled(true)
        val island = LiveIslandController(context, AppState(context), this)
        val notifier = TaskAlertNotifier(context, { true }, { null }, island::handlesCompletion)
        val tasks = listOf(IslandTask("chat-a", "A"), IslandTask("chat-b", "B"))
        val active = LiveIslandController.Input("host", tasks, true, true, false)
        island.update(active)
        island.update(active.copy(tasks = emptyList()))
        assertFalse(notifier.post(event))
        assertFalse(notifier.post(event.copy(conversationId = "chat-b", eventKey = "second")))
        island.dismissCompletion("chat-a")
        assertFalse(notifier.post(event.copy(eventKey = "remote"), remote = true))
        assertTrue(manager.activeNotifications.isEmpty())
    }

    private val event = TaskAlert("task_completed", "chat-a", "local", "完成", "查看结果")

    @Test
    fun islandOwnsOnlyTrackedCompletionsAndDeduplicatesDelayedPush() {
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context.getSystemService(NotificationManager::class.java)!!).setNotificationsEnabled(true)
        var tracked = true
        val notifier = TaskAlertNotifier(context, { true }, { null }) { tracked && it == "chat-a" }
        assertFalse(notifier.post(event))
        assertTrue(notifier.post(event.copy(type = "task_decision", eventKey = "decision")))
        assertTrue(notifier.post(event.copy(conversationId = "b", eventKey = "other")))
        tracked = false
        assertFalse(notifier.post(event.copy(eventKey = "delayed"), remote = true))
    }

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
