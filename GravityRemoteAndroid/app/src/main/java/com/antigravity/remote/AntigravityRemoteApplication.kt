package com.antigravity.remote

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.antigravity.remote.push.PushNotificationManager
import com.antigravity.remote.state.AppState

class AntigravityRemoteApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        PushNotificationManager.ensureFirebaseInitialized(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var startedActivityCount = 0

            override fun onActivityStarted(activity: Activity) {
                startedActivityCount++
                if (startedActivityCount == 1 && !appState.isSceneActive) {
                    appState.handleForegroundChange(true)
                }
            }

            override fun onActivityStopped(activity: Activity) {
                // Balance every start, but keep the scene active across recreation.
                startedActivityCount--
                if (startedActivityCount == 0 && !activity.isChangingConfigurations) {
                    appState.handleForegroundChange(false)
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    val appState: AppState by lazy { AppState(applicationContext).apply { isSceneActive = false } }
}
