package com.antigravity.remote.island

import android.app.Notification
import android.app.NotificationManager
import com.antigravity.remote.model.ConnectionHealth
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
        assertEquals(17, BuildConfig.VERSION_CODE)
        assertEquals("1.3.8", BuildConfig.VERSION_NAME)
    }

    @Test @Config(sdk = [36])
    fun connectionHasOneDisconnectAction() {
        val builder = LiveIslandNotificationBuilder(RuntimeEnvironment.getApplication())
        val notification = builder.build(IslandContent.connection("PC", false))
        assertEquals("远程", notification.shortCriticalText)
        assertEquals("Remote", notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("已连接到 PC", notification.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(R.drawable.ic_live_island_remote, notification.smallIcon.resId)
        val action = notification.actions.single()
        assertEquals("断开连接", action.title.toString())
        assertEquals(R.drawable.ic_live_island_stop, action.getIcon()?.resId)
    }

    @Test @Config(sdk = [36])
    fun connectionSurvivesBackgroundTaskAndRespectsDismissal() = kotlinx.coroutines.test.runTest {
        val context = RuntimeEnvironment.getApplication()
        val island = LiveIslandController(context, com.antigravity.remote.state.AppState(context), this)
        val connecting = LiveIslandController.Input("host", emptyList(), true, true, false,
            ConnectionHealth.Connecting, "PC")
        val connected = connecting.copy(health = ConnectionHealth.Connected())
        val active = connected.copy(tasks = listOf(IslandTask("1", "检查")))
        island.update(connecting)
        assertEquals("正在连接到 PC", island.content.value?.body)
        island.update(connected.copy(foreground = false))
        assertEquals("已连接到 PC", island.content.value?.body)
        island.update(active.copy(foreground = false))
        assertEquals("处理中", island.content.value?.chip)
        island.update(connected.copy(foreground = false))
        assertEquals("远程", island.content.value?.chip)

        island.disconnect()
        island.update(connected)
        assertTrue(island.paused)
        assertNull(island.content.value)
        island.update(active)
        assertFalse(island.paused)
        assertEquals("1", island.content.value?.conversationId)
        island.disconnect()
        island.update(active)
        assertNull(island.content.value)
        island.update(connected)
        assertNull(island.content.value)
        island.update(connected.copy(health = ConnectionHealth.Offline("断开")))
        island.update(connecting)
        assertFalse(island.paused)
        assertEquals("远程", island.content.value?.chip)
        island.disconnect()
        island.update(connected.copy(host = "other", hostLabel = "Mac"))
        assertEquals("已连接到 Mac", island.content.value?.body)
        island.update(connected.copy(health = ConnectionHealth.Idle))
        assertNull(island.content.value)
    }

    // The platform exposes custom RemoteViews only through these legacy fields.
    @Suppress("DEPRECATION")
    @Test @Config(sdk = [36])
    fun activeTaskUsesBigTextAndRequestsPromotion() {
        val context = RuntimeEnvironment.getApplication()
        assertEquals("com.gravityremote.app.md3", BuildConfig.APPLICATION_ID)
        val notification = LiveIslandNotificationBuilder(context).build(
            IslandContent.from(listOf(IslandTask("42", "检查更新"))))
        assertNull(notification.getLargeIcon())
        assertEquals(R.drawable.ic_live_island_remote, notification.smallIcon.resId)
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
        val disconnect = notification.actions.single()
        assertEquals("断开连接", disconnect.title.toString())
        assertEquals(R.drawable.ic_live_island_stop, disconnect.getIcon()?.resId)
        assertNotNull(notification.contentIntent)
        assertEquals("检查更新", notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Antigravity 正在工作", notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(Notification.BigTextStyle::class.java.name, notification.extras.getString(Notification.EXTRA_TEMPLATE))
    }

    @Test @Config(sdk = [36])
    fun waitingTaskOpensConversation() {
        val builder = LiveIslandNotificationBuilder(RuntimeEnvironment.getApplication())
        val waiting = builder.build(IslandContent.from(listOf(IslandTask("1", "审核", waiting = true))))
        assertEquals("待确认", waiting.shortCriticalText)
        assertEquals(Notification.BigTextStyle::class.java.name, waiting.extras.getString(Notification.EXTRA_TEMPLATE))

        assertEquals("去确认", waiting.actions.single().title.toString())
        assertEquals("等待你的确认", waiting.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(waiting.contentIntent, waiting.actions.single().actionIntent)
        val intent = org.robolectric.Shadows.shadowOf(waiting.contentIntent).savedIntent
        assertEquals("1", intent.getStringExtra(com.antigravity.remote.push.TaskAlertNotifier.ID))
        assertEquals(LiveIslandNotificationBuilder.OPEN, intent.action)
    }

    @Test @Config(sdk = [36])
    fun serviceRemovesForegroundNotificationOnClose() {
        val lifecycle = org.robolectric.Robolectric.buildService(LiveIslandService::class.java).create()
        val service = lifecycle.get()
        val manager = service.getSystemService(NotificationManager::class.java)!!
        val task = IslandTask("42", "任务")
        fun post(content: IslandContent, expected: Int) {
            service.postForeground(content)
            val posted = manager.activeNotifications.single()
            assertEquals(expected, posted.id)
            assertTrue(posted.notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
            assertTrue(posted.notification.extras.getBoolean(LiveIslandNotificationBuilder.PROMOTE))
        }
        post(IslandContent.from(listOf(task)), 4201)
        post(IslandContent.from(listOf(task.copy(waiting = true))), 4201)
        service.close()
        assertTrue(manager.activeNotifications.isEmpty())
        lifecycle.destroy()
    }

    @Test @Config(sdk = [36])
    fun backgroundOnlyCompletionNeverPostsAnOrdinaryAlert() = kotlinx.coroutines.test.runTest {
        val context = RuntimeEnvironment.getApplication()
        val manager = context.getSystemService(NotificationManager::class.java)!!
        val controller = LiveIslandController(context, com.antigravity.remote.state.AppState(context), this)
        val active = LiveIslandController.Input("host", listOf(IslandTask("42", "任务")), true, false, false)
        controller.update(active)
        assertNull(controller.content.value)
        controller.update(active.copy(foreground = true))
        assertNotNull(controller.content.value)
        controller.update(active.copy(tasks = emptyList()))
        assertNull(controller.content.value)
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test @Config(sdk = [33])
    fun olderAndroidUsesStandardMultilineNotification() {
        val notification = LiveIslandNotificationBuilder(RuntimeEnvironment.getApplication()).build(IslandContent.demo)
        assertEquals(IslandContent.demo.body, notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
        assertFalse(notification.extras.containsKey(LiveIslandNotificationBuilder.PROMOTE))
    }
}
