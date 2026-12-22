package com.antigravity.remote.push

import android.content.Context
import android.os.Build
import com.antigravity.remote.AntigravityRemoteApplication
import com.antigravity.remote.service.ConversationServiceClient
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlin.coroutines.resume

private data class FcmClientConfig(
    val projectId: String, val projectNumber: String, val apiKey: String, val appId: String
) {
    fun initialize(context: Context): Boolean {
        if (listOf(projectId, projectNumber, apiKey, appId).any { it.isBlank() }) return false
        val existing = FirebaseApp.getApps(context).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
        if (existing != null) {
            return existing.options.applicationId == appId && existing.options.projectId == projectId
        }
        val options = FirebaseOptions.Builder()
            .setProjectId(projectId).setGcmSenderId(projectNumber)
            .setApiKey(apiKey).setApplicationId(appId).build()
        FirebaseApp.initializeApp(context.applicationContext, options)
        return true
    }
}

internal object PushNotificationManager {
    private fun prefs(context: Context) = context.getSharedPreferences("fcm_bootstrap", Context.MODE_PRIVATE)

    fun ensureFirebaseInitialized(context: Context) {
        val store = prefs(context)
        if (!store.contains("appId")) return
        runCatching {
            FcmClientConfig(store.getString("projectId", "").orEmpty(),
                store.getString("projectNumber", "").orEmpty(), store.getString("apiKey", "").orEmpty(),
                store.getString("appId", "").orEmpty()).initialize(context)
        }
    }

    suspend fun sync(
        context: Context, client: ConversationServiceClient, base: String, auth: String,
        enabled: Boolean, newToken: String? = null
    ): String? {
        val response = client.pushRequest(base, auth, "config")
        if (!response.optBoolean("fcmConfigured")) return null
        val raw = response.optJSONObject("clientConfig") ?: return null
        val config = FcmClientConfig(raw.getString("projectId"), raw.getString("projectNumber"),
            raw.getString("apiKey"), raw.getJSONObject("appIds").optString(context.packageName))
        if (config.projectId != response.optString("projectId") || !config.initialize(context)) return null
        val store = prefs(context)
        val device = store.getString("deviceId", null) ?: UUID.randomUUID().toString()
        store.edit().putString("deviceId", device).putString("projectId", config.projectId)
            .putString("projectNumber", config.projectNumber).putString("apiKey", config.apiKey)
            .putString("appId", config.appId).apply()
        val token = newToken ?: withTimeoutOrNull(12_000L) {
            suspendCancellableCoroutine<String?> { continuation ->
                FirebaseMessaging.getInstance().token.addOnCompleteListener {
                    continuation.resume(if (it.isSuccessful) it.result else null)
                }
            }
        } ?: return null
        val registration = JSONObject().put("token", token).put("packageName", context.packageName)
            .put("deviceId", device).put("deviceName", Build.MODEL).put("enabled", enabled)
        return token.takeIf { client.pushRequest(base, auth, "register", registration).optBoolean("ok") }
    }
}

class GravityFirebaseMessagingService : FirebaseMessagingService() {
    // FCM invokes these callbacks on its worker thread. Finish before releasing the wake lock.
    override fun onNewToken(token: String) {
        runBlocking(Dispatchers.Main.immediate) {
            (application as AntigravityRemoteApplication).appState.syncPush(token)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        val type = data["type"] ?: return
        val id = data["conversationId"].orEmpty()
        val key = data["eventKey"] ?: return
        if (type !in setOf("task_completed", "task_decision", "task_test")) return
        if (type != "task_test" && id.isBlank()) return
        runBlocking(Dispatchers.Main.immediate) {
            val state = (application as AntigravityRemoteApplication).appState
            val title = data["taskTitle"] ?: data["title"].orEmpty().removePrefix("✅ 任务已完成 · ")
            state.taskAlerts.post(TaskAlert(type, id, key, title, data["body"].orEmpty(),
                data["replyPreview"]), remote = true)
        }
    }
}
