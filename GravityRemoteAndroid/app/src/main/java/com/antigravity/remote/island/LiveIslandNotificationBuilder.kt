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
import com.antigravity.remote.BuildConfig
import com.antigravity.remote.MainActivity
import com.antigravity.remote.R

internal class LiveIslandNotificationBuilder(private val context: Context) {
    companion object {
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
        context.getSystemService(NotificationManager::class.java)!!.createNotificationChannel(channel)
    }

    fun build(content: IslandContent): Notification {
        // FluidCapsule's OPPO profile favors a progress template. Keep BigText as a safe fallback.
        if (Build.VERSION.SDK_INT >= 36 && BuildConfig.ISLAND_MODE == "coloros" &&
            content != IslandContent.completed
        ) {
            val candidate = runCatching { buildTemplate(content, progress = true) }.getOrNull()
            if (candidate != null) {
                if (candidate.hasPromotableCharacteristics()) return candidate
                val standard = buildTemplate(content, progress = false)
                // Early 36.0 builds reject both templates without colorization. Preserve
                // the OPPO presentation there, and never lose eligibility vs. BigText.
                return if (standard.hasPromotableCharacteristics()) standard else candidate
            }
        }
        return buildTemplate(content, progress = false)
    }

    private fun buildTemplate(content: IslandContent, progress: Boolean): Notification {
        val open = PendingIntent.getActivity(context, 0,
            Intent(context, MainActivity::class.java).setAction(OPEN)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), FLAGS)
        val stop = PendingIntent.getService(context, 1,
            Intent(context, LiveIslandService::class.java).setAction(DISCONNECT), FLAGS)
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_live_island)
            .setLargeIcon(Icon.createWithResource(context, R.drawable.antigravity_logo))
            .setContentTitle(content.title)
            .setContentText(content.body)
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(
                Icon.createWithResource(context, android.R.drawable.ic_menu_close_clear_cancel),
                "断开连接", stop
            ).build())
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
            builder.setStyle(Notification.ProgressStyle().setProgressIndeterminate(true))
        } else {
            builder.setStyle(Notification.BigTextStyle().bigText(content.body))
        }
        return builder.build()
    }
}
