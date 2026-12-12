package com.antigravity.remote

import android.app.Application
import com.antigravity.remote.state.AppState

class AntigravityRemoteApplication : Application() {
    val appState: AppState by lazy { AppState(applicationContext) }
}
