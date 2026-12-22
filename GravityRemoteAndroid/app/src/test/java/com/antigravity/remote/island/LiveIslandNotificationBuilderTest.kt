package com.antigravity.remote.island

import android.app.Notification
import android.app.NotificationManager
import com.antigravity.remote.BuildConfig
import com.antigravity.remote.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class LiveIslandNotificationBuilderTest {
    @Test @Config(sdk = [36])
    fun appIdentityAndVersionMatchRelease() {
        val context = RuntimeEnvironment.getApplication()
        assertEquals("Remote", context.getString(R.string.app_name))
        assertEquals(11, BuildConfig.VERSION_CODE)
        assertEquals("1.3.2", BuildConfig.VERSION_NAME)
    }

    // The platform exposes custom RemoteViews only through these legacy fields.
    @Suppress("DEPRECATION")
    @Test @Config(sdk = [36])
    fun activeTasksPreferProgressStyleAndRequestPromotion() {
        val context = RuntimeEnvironment.getApplication()
        assertEquals("com.gravityremote.app.md3", BuildConfig.APPLICATION_ID)
        val notification = LiveIslandNotificationBuilder(context).build(IslandContent.demo)
        val channel = context.getSystemService(NotificationManager::class.java)!!
            .getNotificationChannel(notification.channelId)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, channel.importance)
        // Robolectric 4.16 ships the initial Android 16 framework (build 13921718).
        // Compare with a stock notification on that same framework: early validators
        // required colorization, which the published Live Updates contract excludes.
        val baseline = Notification.Builder(context, notification.channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setOngoing(true)
            .setContentTitle("任务")
            .setContentText("处理中")
            .setShortCriticalText("处理中")
            .addExtras(android.os.Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
            .setStyle(Notification.BigTextStyle().bigText("处理中"))
            .build()
        assertTrue(!baseline.hasPromotableCharacteristics() || notification.hasPromotableCharacteristics())
        assertFalse(notification.extras.getBoolean(Notification.EXTRA_COLORIZED))
        assertTrue(notification.flags and Notification.FLAG_GROUP_SUMMARY == 0)
        assertNull(notification.contentView)
        assertNull(notification.bigContentView)
        assertNull(notification.headsUpContentView)
        assertEquals("处理中", notification.shortCriticalText)
        assertTrue(notification.extras.getBoolean("android.requestPromotedOngoing"))
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertEquals("断开连接", notification.actions.single().title.toString())
        assertNotNull(notification.contentIntent)
        assertEquals(IslandContent.demo.title, notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(IslandContent.demo.body, notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(Notification.ProgressStyle::class.java.name, notification.extras.getString(Notification.EXTRA_TEMPLATE))
    }

    @Test @Config(sdk = [36])
    fun waitingTaskShowsProgressUntilCompleted() {
        val builder = LiveIslandNotificationBuilder(RuntimeEnvironment.getApplication())
        val waiting = builder.build(IslandContent.from(listOf(IslandTask("1", "审核", waiting = true))))
        assertEquals("待确认", waiting.shortCriticalText)
        assertEquals(Notification.ProgressStyle::class.java.name, waiting.extras.getString(Notification.EXTRA_TEMPLATE))

        assertEquals("去确认", waiting.actions.first().title.toString())
        val done = IslandContent.completed(IslandTask("42", "任务标题"))
        val completed = builder.build(done)
        assertEquals("任务标题", completed.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("前往对话", completed.actions.single().title.toString())
        val action = completed.actions.single().actionIntent
        assertEquals(completed.contentIntent, action)
        val intent = org.robolectric.Shadows.shadowOf(action).savedIntent
        assertEquals("42", intent.getStringExtra(com.antigravity.remote.push.TaskAlertNotifier.ID))
        assertEquals(LiveIslandNotificationBuilder.OPEN, intent.action)
        assertEquals(LiveIslandNotificationBuilder.CHANNEL, completed.channelId)
        assertEquals("已完成", completed.shortCriticalText)
        assertTrue(completed.extras.getBoolean(LiveIslandNotificationBuilder.PROMOTE))
        assertEquals(Notification.ProgressStyle::class.java.name, completed.extras.getString(Notification.EXTRA_TEMPLATE))
        assertEquals(100, completed.extras.getInt(Notification.EXTRA_PROGRESS))
        assertFalse(completed.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
    }

    @Test @Config(sdk = [36])
    fun completionPopupAlertsAndOpensTheSameConversation() {
        val context = RuntimeEnvironment.getApplication()
        val popup = LiveIslandNotificationBuilder(context)
            .buildCompletionPopup(IslandContent.completed(IslandTask("42", "任务")))
        assertEquals("live_island_completed_v2", popup.channelId)
        val channel = context.getSystemService(NotificationManager::class.java)!!
            .getNotificationChannel(popup.channelId)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertTrue(channel.shouldVibrate())
        assertNotNull(channel.sound)
        assertEquals(0, popup.flags and Notification.FLAG_ONGOING_EVENT)
        assertEquals(0, popup.flags and Notification.FLAG_ONLY_ALERT_ONCE)
        assertTrue(popup.flags and Notification.FLAG_AUTO_CANCEL != 0)
        assertEquals(15_000L, popup.timeoutAfter)
        assertEquals(Notification.VISIBILITY_PUBLIC, popup.visibility)
        assertEquals(Notification.CATEGORY_STATUS, popup.category)
        assertEquals(R.drawable.ic_live_island, popup.smallIcon.resId)
        assertEquals(R.drawable.antigravity_logo, popup.getLargeIcon()!!.resId)
        val action = popup.actions.single()
        assertEquals("前往对话", action.title.toString())
        assertEquals(popup.contentIntent, action.actionIntent)
        val intent = org.robolectric.Shadows.shadowOf(action.actionIntent).savedIntent
        assertEquals(LiveIslandNotificationBuilder.OPEN, intent.action)
        assertEquals("42", intent.getStringExtra(com.antigravity.remote.push.TaskAlertNotifier.ID))
    }

    @Test @Config(sdk = [36])
    fun backgroundOnlyCompletionDoesNotRepostAfterDismissal() = kotlinx.coroutines.test.runTest {
        val context = RuntimeEnvironment.getApplication()
        val manager = context.getSystemService(NotificationManager::class.java)!!
        val controller = LiveIslandController(context, com.antigravity.remote.state.AppState(context), this)
        val active = LiveIslandController.Input("host", listOf(IslandTask("42", "任务")), true, false, false)
        controller.update(active)
        assertTrue(controller.handlesCompletion("42"))
        val idle = active.copy(tasks = emptyList())
        controller.update(idle)
        assertTrue(manager.activeNotifications.any { it.id == 4202 })
        manager.cancel(4202)
        controller.update(idle.copy(foreground = true))
        assertFalse(manager.activeNotifications.any { it.id == 4202 })
        controller.dismissCompletion("42")
        assertFalse(controller.handlesCompletion("42"))
    }

    @Test @Config(sdk = [36])
    fun completionExpiresOrDismissesOnOpen() = kotlinx.coroutines.test.runTest {
        val context = RuntimeEnvironment.getApplication()
        val controller = LiveIslandController(context, com.antigravity.remote.state.AppState(context), this)
        val active = LiveIslandController.Input("host", listOf(IslandTask("42", "任务")), true, true, false)
        val idle = active.copy(tasks = emptyList(), foreground = false)
        val manager = context.getSystemService(NotificationManager::class.java)!!
        fun hasPopup() = manager.activeNotifications.any { it.id == 4202 }
        controller.update(active)
        controller.update(idle)
        assertEquals(IslandContent.completed(active.tasks.single()), controller.content.value)
        controller.dismissCompletion("unrelated")
        assertTrue(hasPopup())
        assertTrue(controller.content.value!!.isCompleted)
        controller.update(active.copy(tasks = listOf(IslandTask("43", "审核", waiting = true))))
        assertEquals("待确认", controller.content.value?.chip)
        controller.update(active)
        controller.update(idle)
        controller.dismissCompletion("42")
        assertFalse(hasPopup())
        assertNull(controller.content.value)
        controller.update(active)
        controller.update(idle)
        kotlinx.coroutines.delay(14_999)
        assertTrue(controller.content.value!!.isCompleted)
        kotlinx.coroutines.delay(2)
        assertFalse(hasPopup())
        assertNull(controller.content.value)
    }

    @Test @Config(sdk = [33])
    fun olderAndroidUsesStandardMultilineNotification() {
        val notification = LiveIslandNotificationBuilder(RuntimeEnvironment.getApplication()).build(IslandContent.demo)
        assertEquals(IslandContent.demo.body, notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
        assertFalse(notification.extras.containsKey(LiveIslandNotificationBuilder.PROMOTE))
    }
}
