package com.antigravity.remote.island

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.antigravity.remote.push.TaskAlertNotifier
import com.antigravity.remote.state.AppState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** AppState and the service share a single, main-thread notification session. */
internal class LiveIslandController(
    private val context: Context,
    private val state: AppState,
    private val scope: CoroutineScope
) {
    private val manager = context.getSystemService(NotificationManager::class.java)!!
    var taskAlertsAllowed by mutableStateOf(false)
        private set
    var allowed by mutableStateOf(false)
        private set
    var promotionAllowed by mutableStateOf<Boolean?>(null)
        private set
    var promotable by mutableStateOf<Boolean?>(null)
    var postedAsPromoted by mutableStateOf<Boolean?>(null)
        private set
    var testing by mutableStateOf(false)
        private set
    var paused by mutableStateOf(false)
        private set
    val content = MutableStateFlow<IslandContent?>(null)
    private var finishJob: Job? = null
    private var hostId: String? = null
    private var dismissed = emptySet<String>()

    private var running = emptyMap<String, IslandTask>()
    private var completedIds = emptySet<String>()

    fun handlesCompletion(id: String): Boolean = id in running || id in completedIds

    internal data class Input(
        val host: String?, val tasks: List<IslandTask>, val enabled: Boolean,
        val foreground: Boolean, val test: Boolean
    )

    fun observe() {
        scope.launch {
            snapshotFlow {
                val enabled = state.preferences.liveIslandEnabled && allowed
                Input(state.selectedHostId, if (enabled) state.liveTasks else emptyList(),
                    enabled, state.isSceneActive, testing)
            }.collect { update(it) }
        }
    }

    fun refreshPermissions() {
        val appAllowed = (Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            manager.areNotificationsEnabled()
        taskAlertsAllowed = appAllowed &&
            manager.getNotificationChannel(TaskAlertNotifier.CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        allowed = appAllowed &&
            manager.getNotificationChannel(LiveIslandNotificationBuilder.CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        promotionAllowed = if (Build.VERSION.SDK_INT >= 36) manager.canPostPromotedNotifications() else null
        if (content.value != null) checkPostedNotification()
    }

    fun checkPostedNotification() {
        if (Build.VERSION.SDK_INT < 36) return
        val activeId = content.value?.let { LiveIslandService.notificationId(it) }
        postedAsPromoted = runCatching {
            manager.activeNotifications.firstOrNull { it.id == activeId }
                ?.notification?.let { it.flags and Notification.FLAG_PROMOTED_ONGOING != 0 }
        }.getOrNull()
    }

    internal fun update(input: Input) {
        if (hostId != input.host || !input.enabled) {
            stop()
            hostId = input.host
            dismissed = emptySet()
        }
        if (input.tasks.none { it.id in dismissed }) dismissed = emptySet()
        paused = dismissed.isNotEmpty() && input.tasks.all { it.id in dismissed }
        when {
            !input.enabled -> testing = false
            input.test -> {
                running = emptyMap()
                clearCompletion()
                publish(IslandContent.demo, input.foreground)
            }
            paused -> stop()
            else -> updateTasks(input)
        }
    }

    private fun updateTasks(input: Input) {
        val activeIds = input.tasks.mapTo(mutableSetOf()) { it.id }
        val finished = running.values.filter { task ->
            task.id !in activeIds && state.conversations.none { it.id == task.id && it.isArchived }
        }
        // A decision pauses an already running task without completing it.
        running = input.tasks.filter { !it.waiting || it.id in running }.associateBy { it.id }
        if (input.tasks.isNotEmpty()) {
            dismissed = emptySet()
            publish(IslandContent.from(input.tasks), input.foreground)
        } else if (finished.isEmpty() && content.value != null && content.value?.isCompleted != true) {
            stop()
        }
        if (finished.isEmpty()) return

        // Keep polling while other tasks run. Suppress duplicate alerts for the entire batch.
        if (input.tasks.isEmpty()) publish(IslandContent.completed(finished.first()), input.foreground)
        finishJob?.cancel()
        completedIds = finished.mapTo(mutableSetOf()) { it.id }
        finishJob = scope.launch {
            delay(LiveIslandNotificationBuilder.COMPLETION_TIMEOUT)
            if (content.value?.isCompleted == true) stop() else clearCompletion()
        }
    }

    fun test(active: Boolean) {
        refreshPermissions()
        testing = active && allowed && state.preferences.liveIslandEnabled
        if (testing) publish(IslandContent.demo, foreground = true)
        else if (content.value == IslandContent.demo) stop()
    }

    fun disconnect() {
        dismissed = state.liveTasks.mapTo(mutableSetOf()) { it.id }
        paused = dismissed.isNotEmpty()
        testing = false
        stop()
    }

    fun resume() {
        dismissed = emptySet()
        paused = false
        update(Input(state.selectedHostId, state.liveTasks, allowed && state.preferences.liveIslandEnabled,
            state.isSceneActive, testing))
    }

    private fun publish(next: IslandContent, foreground: Boolean) {
        if (content.value?.isCompleted == true) clearCompletion()
        val start = content.value == null
        // Android restricts new foreground services while the activity is in the background.
        if (start && !foreground) return
        content.value = next
        if (start) {
            try {
                context.startForegroundService(Intent(context, LiveIslandService::class.java))
            } catch (_: RuntimeException) {
                disconnect()
                state.showBanner("无法启动实时通知，请检查系统后台限制")
            }
        }
    }

    fun dismissCompletion(id: String?) {
        val current = content.value ?: return
        if (current.isCompleted && current.conversationId == id) stop()
    }

    private fun clearCompletion() {
        finishJob?.cancel()
        finishJob = null
        completedIds = emptySet()
    }

    private fun stop() {
        running = emptyMap()
        clearCompletion()
        postedAsPromoted = null
        content.value = null
    }
}
