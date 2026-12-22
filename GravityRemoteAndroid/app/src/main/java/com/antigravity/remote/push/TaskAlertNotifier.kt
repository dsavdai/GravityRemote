package com.antigravity.remote.push

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.antigravity.remote.MainActivity
import com.antigravity.remote.R
import com.antigravity.remote.model.ConversationActivityMode
import com.antigravity.remote.model.RemoteConversation
import org.json.JSONArray
import org.json.JSONObject

internal data class TaskAlert(
    val type: String, val conversationId: String, val eventKey: String, val title: String, val body: String,
    val replyPreview: String? = null
)

internal class TaskTransitions {
    private val modes = mutableMapOf<String, ConversationActivityMode>()
    private var seeded = false

    fun reset() {
        modes.clear()
        seeded = false
    }

    fun observe(rows: List<RemoteConversation>, historical: Boolean = false, emit: (TaskAlert) -> Unit) {
        rows.forEach { row ->
            if (row.isArchived) {
                modes.remove(row.id)
                return@forEach
            }
            if (row.state == null) return@forEach
            val mode = when {
                row.needsDecision -> ConversationActivityMode.WAITING
                row.isStandby -> ConversationActivityMode.STANDBY
                row.runState.isActive -> ConversationActivityMode.RUNNING
                else -> row.resolvedActivityMode
            }
            val old = modes.put(row.id, mode)
            if (!seeded || historical || old == mode) return@forEach
            val decision = mode == ConversationActivityMode.WAITING
            if (!decision && !(old == ConversationActivityMode.RUNNING && mode == ConversationActivityMode.IDLE)) {
                return@forEach
            }
            val type = if (decision) "task_decision" else "task_completed"
            val epoch = row.state.taskEventEpoch ?: row.state.updateTime ?: System.currentTimeMillis()
            val title = row.displayTitle.takeUnless { sensitive.containsMatchIn(it) }?.take(80) ?: "会话"
            emit(TaskAlert(type, row.id, "${row.id}:$type:$epoch", if (decision) "💬 等待你的决策 · $title" else title,
                if (decision) "请打开会话查看并确认选项。" else "", row.state.lastReplyPreview))
        }
        seeded = true
    }

    private val sensitive = Regex("(?i)password|secret|token|api[ _-]?key|private[ _-]?key|密码|密钥|验证码|[a-z0-9_+/=-]{32,}")
}

internal class TaskAlertNotifier(
    private val context: Context,
    private val enabled: () -> Boolean,
    private val viewing: () -> String?
) {
    companion object {
        const val OPEN = "OPEN_TASK_ALERT"
        const val ID = "conversation_id"
        const val CHANNEL = "task_alerts"
    }

    private val history = context.getSharedPreferences("task_alert_history", Context.MODE_PRIVATE)

    // Record suppressed alerts too, so delayed FCM cannot ring after leaving the chat.
    private fun duplicate(alert: TaskAlert, remote: Boolean): Boolean = synchronized(history) {
        val recent = JSONArray(history.getString("recent", "[]") ?: "[]")
        val now = System.currentTimeMillis()
        var counterpart: JSONObject? = null
        for (i in recent.length() - 1 downTo 0) {
            val item = recent.getJSONObject(i)
            val otherSource = item.optBoolean("remote") != remote
            if (item.optString("key") == alert.eventKey) {
                if (otherSource && !item.optBoolean("paired")) {
                    item.put("paired", true)
                    history.edit().putString("recent", recent.toString()).apply()
                }
                return@synchronized true
            }
            // Distinct completion epochs identify separate turns, even seconds apart.
            val prefix = "${alert.conversationId}:task_completed:"
            if (alert.eventKey.startsWith(prefix) && item.optString("key").startsWith(prefix)) continue
            if (counterpart == null && otherSource && item.optString("id") == alert.conversationId &&
                item.optString("type") == alert.type && now - item.optLong("at") in 0L..90_000L &&
                !item.optBoolean("paired")) {
                counterpart = item
            }
        }
        // Match only one turn. A second task can complete within the same 90 seconds.
        val matched = counterpart != null
        counterpart?.put("paired", true)
        if (recent.length() >= 64) recent.remove(0)
        recent.put(JSONObject().put("key", alert.eventKey).put("at", now).put("remote", remote)
            .put("paired", matched).put("id", alert.conversationId).put("type", alert.type))
        history.edit().putString("recent", recent.toString()).apply()
        matched
    }

    fun post(alert: TaskAlert, remote: Boolean = false): Boolean {
        if (alert.type != "task_test" && (duplicate(alert, remote) || !enabled() ||
                viewing() == alert.conversationId)) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!manager.areNotificationsEnabled()) return false
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "任务完成与决策通知",
            NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(true)
            setSound(Settings.System.DEFAULT_NOTIFICATION_URI, android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION).build())
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        })
        if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        val intent = Intent(context, MainActivity::class.java).setAction(OPEN)
            .addCategory(alert.conversationId)
            .putExtra(ID, alert.conversationId)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open = PendingIntent.getActivity(context, alert.conversationId.hashCode(), intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val completed = alert.type == "task_completed"
        fun builder(title: String, text: String) = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_live_island)
            .setContentTitle(title).setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true).setContentIntent(open)
            .apply { if (completed) setGroup(alert.eventKey) }

        return try {
            if (completed) {
                alert.replyPreview?.trim()?.takeIf { it.isNotEmpty() }?.let { reply ->
                    val end = reply.offsetByCodePoints(0, minOf(160, reply.codePointCount(0, reply.length)))
                    manager.notify(alert.eventKey, 2, builder("Antigravity", reply.substring(0, end)).build())
                }
                val status = builder("已完成：${alert.title}", "可供审阅")
                    .addAction(Notification.Action.Builder(null, "前往对话", open).build())
                manager.notify(alert.eventKey, 1, status.build())
            } else {
                manager.notify(alert.eventKey, 1, builder(alert.title, alert.body).build())
            }
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
