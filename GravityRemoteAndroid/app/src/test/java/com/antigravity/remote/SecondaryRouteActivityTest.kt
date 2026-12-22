package com.antigravity.remote

import android.content.Intent
import android.os.Looper
import com.antigravity.remote.model.RemoteConversation
import com.antigravity.remote.state.MainTab
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h780dp")
class SecondaryRouteActivityTest {
    private val app get() = RuntimeEnvironment.getApplication() as AntigravityRemoteApplication

    @Test
    fun explicitIntentsRoundTrip() {
        fun checkRoute(intent: Intent, expected: SecondaryRoute) {
            assertEquals(SecondaryRouteActivity::class.java.name, intent.component?.className)
            assertEquals(expected, SecondaryRouteActivity.parseRoute(intent))
        }
        checkRoute(SecondaryRouteActivity.chatIntent(app, "c"), SecondaryRoute.Chat("c"))
        checkRoute(SecondaryRouteActivity.newChatIntent(app, "p"), SecondaryRoute.NewChat("p"))
        checkRoute(
            SecondaryRouteActivity.newChatIntent(app, RemoteConversation.GLOBAL_PROJECT_ID),
            SecondaryRoute.NewChat(null)
        )
        checkRoute(SecondaryRouteActivity.projectDetailIntent(app, "p"), SecondaryRoute.ProjectDetail("p"))
        checkRoute(SecondaryRouteActivity.runningIntent(app), SecondaryRoute.Running)
        assertNull(SecondaryRouteActivity.parseRoute(Intent()))
        assertNull(SecondaryRouteActivity.parseRoute(SecondaryRouteActivity.chatIntent(app, "")))
    }

    @Test
    fun workspaceAndChatLeaveBackToSystemAndShareForeground() {
        val state = app.appState
        state.selectedTab = MainTab.WORKSPACE
        assertFalse(state.isSceneActive)
        val main = Robolectric.buildActivity(MainActivity::class.java).setup()
        shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
        assertTrue(state.isSceneActive)
        assertFalse(main.get().onBackPressedDispatcher.hasEnabledCallbacks())

        main.pause()
        val chat = Robolectric.buildActivity(
            SecondaryRouteActivity::class.java, SecondaryRouteActivity.chatIntent(app, "chat-id")
        ).setup()
        main.stop()
        shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
        assertTrue(state.isSceneActive)
        // NativeChatScreen sets this in its foreground DisposableEffect.
        assertEquals("chat-id", state.viewingConversationId)
        assertFalse(chat.get().onBackPressedDispatcher.hasEnabledCallbacks())

        chat.pause()
        // On API 36 Robolectric calls performRestart(true), which already runs onStart.
        main.restart().resume()
        chat.stop().destroy()
        assertTrue(state.isSceneActive)
        main.pause().stop().destroy()
        assertFalse(state.isSceneActive)
    }
}
