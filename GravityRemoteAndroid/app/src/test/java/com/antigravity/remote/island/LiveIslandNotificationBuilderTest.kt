package com.antigravity.remote.island

import android.app.Notification
import android.app.NotificationManager
import com.antigravity.remote.BuildConfig
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class LiveIslandNotificationBuilderTest {
    @Test @Config(sdk = [36])
    fun bothFlavorsRequestPromotionWithTheExpectedTemplate() {
        val context = RuntimeEnvironment.getApplication()
        val notification = LiveIslandNotificationBuilder(context).build(IslandContent.demo)
        val channel = context.getSystemService(NotificationManager::class.java)!!
            .getNotificationChannel(notification.channelId)
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, channel.importance)
        assertTrue(notification.hasPromotableCharacteristics())
        assertEquals("处理中", notification.shortCriticalText)
        assertTrue(notification.extras.getBoolean("android.requestPromotedOngoing"))
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertEquals("断开连接", notification.actions.single().title.toString())
        assertNotNull(notification.contentIntent)
        assertEquals(IslandContent.demo.title, notification.extras.getString(Notification.EXTRA_TITLE))
        assertTrue(BuildConfig.APPLICATION_ID.endsWith("." + BuildConfig.ISLAND_MODE))
        val expected = when (BuildConfig.ISLAND_MODE) {
            "coloros" -> Notification.ProgressStyle::class.java
            "official" -> Notification.BigTextStyle::class.java
            else -> error("Unexpected island flavor")
        }
        assertEquals(expected.name, notification.extras.getString(Notification.EXTRA_TEMPLATE))
    }

    @Test @Config(sdk = [33])
    fun olderAndroidUsesStandardMultilineNotification() {
        val notification = LiveIslandNotificationBuilder(RuntimeEnvironment.getApplication()).build(IslandContent.demo)
        assertEquals(IslandContent.demo.body, notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
        assertFalse(notification.extras.containsKey(LiveIslandNotificationBuilder.PROMOTE))
    }
}
