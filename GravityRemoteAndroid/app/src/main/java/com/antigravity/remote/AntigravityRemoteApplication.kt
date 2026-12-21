package com.antigravity.remote

import android.app.Application
import com.antigravity.remote.push.PushNotificationManager
import com.antigravity.remote.state.AppState

class AntigravityRemoteApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        PushNotificationManager.ensureFirebaseInitialized(this)
    }

    val appState: AppState by lazy { AppState(applicationContext).apply { isSceneActive = false } }
}
