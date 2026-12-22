package com.antigravity.remote

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import com.antigravity.remote.island.LiveIslandNotificationBuilder
import com.antigravity.remote.push.TaskAlertNotifier
import com.antigravity.remote.ui.RootAppScreen

class MainActivity : ComponentActivity() {
    private val appState get() = (application as AntigravityRemoteApplication).appState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent.data?.let { appState.importPairingUri(it) }
        setAppContent { RootAppScreen(it) }
        if (savedInstanceState == null) openNotification(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.data?.let { appState.importPairingUri(it) }
        openNotification(intent)
    }

    private fun openNotification(intent: Intent) {
        val id = when (intent.action) {
            LiveIslandNotificationBuilder.OPEN -> intent.getStringExtra(TaskAlertNotifier.ID)
                ?.also { appState.island.dismissCompletion(it) }
            TaskAlertNotifier.OPEN -> intent.getStringExtra(TaskAlertNotifier.ID)
                ?.takeIf { it.isNotBlank() } ?: return
            else -> return
        }
        startActivity(id?.let { SecondaryRouteActivity.chatIntent(this, it) }
            ?: SecondaryRouteActivity.runningIntent(this))
    }
}
