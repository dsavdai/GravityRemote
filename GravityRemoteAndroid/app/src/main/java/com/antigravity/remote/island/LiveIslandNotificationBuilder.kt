package com.antigravity.remote.island

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import com.antigravity.remote.push.TaskAlertNotifier
import com.antigravity.remote.MainActivity
import com.antigravity.remote.R

internal class LiveIslandNotificationBuilder(private val context: Context) {
    companion object {
        const val COMPLETION_CHANNEL = "live_island_completed_v2"
        const val COMPLETION_TIMEOUT = 15_000L
        const val CHANNEL = "live_island"
        const val OPEN = "com.antigravity.remote.OPEN_ISLAND"
        const val DISCONNECT = "com.antigravity.remote.DISCONNECT_ISLAND"
        const val PROMOTE = "android.requestPromotedOngoing"
        private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    }

    init {
        val channel = NotificationChannel(CHANNEL, "灵动岛实时通知", NotificationManager.IMPORTANCE_DEFAULT)
        channel.setSound(null, null)
        channel.enableVibration(false)
        val manager = context.getSystemService(NotificationManager::class.java)!!
        manager.createNotificationChannel(channel)
        manager.createNotificationChannel(NotificationChannel(
            COMPLETION_CHANNEL, "灵动岛任务完成", NotificationManager.IMPORTANCE_HIGH
        ).apply { enableVibration(true) })
    }

    fun build(content: IslandContent): Notification {
        // ColorOS favors ProgressStyle for active tasks. Keep BigText as a safe fallback.
        if (Build.VERSION.SDK_INT >= 36) {
            val candidate = runCatching { buildTemplate(content, progress = true) }.getOrNull()
            if (candidate != null) {
                if (content.isCompleted || candidate.hasPromotableCharacteristics()) return candidate
                val standard = buildTemplate(content, progress = false)
                // Early 36.0 builds reject both templates without colorization. Preserve
                // the OPPO presentation there, and never lose eligibility vs. BigText.
                return if (standard.hasPromotableCharacteristics()) standard else candidate
            }
        }
        return buildTemplate(content, progress = false)
    }

    private fun openIntent(content: IslandContent) =
        PendingIntent.getActivity(context, content.conversationId.hashCode(),
            Intent(context, MainActivity::class.java).setAction(OPEN)
                .putExtra(TaskAlertNotifier.ID, content.conversationId)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), FLAGS)

    fun buildCompletionPopup(content: IslandContent): Notification {
        val open = openIntent(content)
        val popup = NotificationCompat.Builder(context, COMPLETION_CHANNEL)
            .setSmallIcon(R.drawable.ic_live_island)
            .setContentTitle(content.title)
            .setContentText(content.body)
            .setContentIntent(open)
            .addAction(NotificationCompat.Action.Builder(R.drawable.ic_live_island, "前往对话", open).build())
            .setOngoing(false)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setTimeoutAfter(COMPLETION_TIMEOUT)
            .build()
        return Notification.Builder.recoverBuilder(context, popup)
            .setLargeIcon(Icon.createWithResource(context, R.drawable.antigravity_logo))
            .build()
    }

    private fun buildTemplate(content: IslandContent, progress: Boolean): Notification {
        val open = openIntent(content)
        val base = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_live_island)
            .setContentTitle(content.title)
            .setContentText(content.body)
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(true)
        if (content.conversationId != null) {
            base.addAction(NotificationCompat.Action.Builder(
                R.drawable.ic_live_island,
                if (content.waiting) "去确认" else "前往对话", open
            ).build())
        }
        if (!content.isCompleted) {
            val stop = PendingIntent.getService(context, 1,
                Intent(context, LiveIslandService::class.java).setAction(DISCONNECT), FLAGS)
            base.addAction(android.R.drawable.ic_menu_close_clear_cancel, "断开连接", stop)
        }
        // Keep the native template for Android 16 ProgressStyle and short critical text.
        val builder = Notification.Builder.recoverBuilder(context, base.build())
            .setLargeIcon(Icon.createWithResource(context, R.drawable.antigravity_logo))
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        if (Build.VERSION.SDK_INT >= 36) {
            builder.setShortCriticalText(content.chip)
            // Public SDK 36.1 added setRequestPromotedOngoing(boolean). Compile against 36.0
            // and use its documented extra even when the newer API is also available.
            runCatching {
                Notification.Builder::class.java.getMethod("setRequestPromotedOngoing", Boolean::class.javaPrimitiveType)
                    .invoke(builder, true)
            }
            builder.addExtras(Bundle().apply { putBoolean(PROMOTE, true) })
        }
        if (Build.VERSION.SDK_INT >= 36 && progress) {
            builder.setStyle(Notification.ProgressStyle().apply {
                if (content.isCompleted) setProgress(100) else setProgressIndeterminate(true)
            })
        } else {
            builder.setStyle(Notification.BigTextStyle().bigText(content.body))
        }
        return builder.build()
    }
}
