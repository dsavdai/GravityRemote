package com.antigravity.remote.island

import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import com.antigravity.remote.AntigravityRemoteApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class LiveIslandService : Service() {
    internal companion object {
        const val NOTIFICATION_ID = 4201
        const val COMPLETED_NOTIFICATION_ID = 4203

        fun notificationId(content: IslandContent) =
            if (content.isCompleted) COMPLETED_NOTIFICATION_ID else NOTIFICATION_ID
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val state by lazy { (application as AntigravityRemoteApplication).appState }
    private val island get() = state.island
    private val manager by lazy { getSystemService(NotificationManager::class.java)!! }
    private val builder by lazy { LiveIslandNotificationBuilder(this) }
    private var observing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == LiveIslandNotificationBuilder.DISCONNECT) island.disconnect()
        if (island.content.value == null) {
            close()
        } else if (!observing) {
            observing = true
            scope.launch {
                island.content.collectLatest { content ->
                    if (content == null) {
                        close()
                        return@collectLatest
                    }
                    try {
                        val notification = postForeground(content)
                        if (Build.VERSION.SDK_INT >= 36) {
                            island.promotable = notification.hasPromotableCharacteristics()
                        }
                    } catch (_: RuntimeException) {
                        island.disconnect()
                        state.showBanner("实时通知启动失败，请检查通知和后台权限")
                        close()
                        return@collectLatest
                    }
                    // Promotion is assigned by the system only after posting.
                    delay(800)
                    island.checkPostedNotification()
                }
            }
            scope.launch {
                // Updating one source must not cancel the other half of the same refresh.
                val pollingNeeded = island.content.map {
                    it != null && it != IslandContent.demo && !it.isCompleted
                }.distinctUntilChanged()
                pollingNeeded.collectLatest { polling ->
                    if (!polling) return@collectLatest
                    while (isActive) {
                        delay(4000)
                        if (!state.isSceneActive) {
                            island.refreshPermissions()
                            if (!island.allowed) {
                                island.disconnect()
                                break
                            }
                            state.refreshIslandInBackground()
                        }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        island.disconnect()
        close()
    }

    internal fun postForeground(content: IslandContent): android.app.Notification {
        val notification = builder.build(content)
        startForeground(notificationId(content), notification)
        manager.cancel(if (content.isCompleted) NOTIFICATION_ID else COMPLETED_NOTIFICATION_ID)
        return notification
    }

    internal fun close() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        manager.cancel(NOTIFICATION_ID)
        manager.cancel(COMPLETED_NOTIFICATION_ID)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
