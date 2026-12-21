package com.antigravity.remote.state

import android.app.Application
import com.antigravity.remote.model.AppPreferences
import com.antigravity.remote.model.ConversationFilterTab
import com.antigravity.remote.model.ConversationProjectScope
import com.antigravity.remote.model.ThreadListViewMode
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ConversationPreferencesTest {
    @Test
    fun stateRestoresAllListChoices() {
        val context: Application = RuntimeEnvironment.getApplication()
        val project = ConversationProjectScope.Project("project:42")
        AppState(context).updatePreferences {
            it.copy(
                conversationFilterRaw = ConversationFilterTab.RUNNING.name,
                threadListViewModeRaw = ThreadListViewMode.TIMELINE.name
            ).withProjectScope(project)
        }
        val restored = AppState(context).preferences
        assertEquals(ConversationFilterTab.RUNNING, restored.conversationFilter)
        assertEquals(ThreadListViewMode.TIMELINE, restored.threadListViewMode)
        assertEquals(project, restored.projectScope)
        assertEquals(restored, restored.validatedProjectScope(listOf(project.id)))
        for (ids in listOf(emptyList(), listOf("other"))) {
            assertEquals(restored.withProjectScope(ConversationProjectScope.All), restored.validatedProjectScope(ids))
        }
    }

    @Test
    fun invalidValuesFallBackIndependently() {
        val prefs = AppPreferences(
            conversationFilterRaw = "unknown",
            threadListViewModeRaw = "unknown",
            projectScopeRaw = "project: "
        )
        assertEquals(ConversationFilterTab.ACTIVE, prefs.conversationFilter)
        assertEquals(ThreadListViewMode.WORKSPACES, prefs.threadListViewMode)
        assertEquals(ConversationProjectScope.All, prefs.projectScope)
        val global = prefs.withProjectScope(ConversationProjectScope.Global)
        assertEquals(ConversationProjectScope.Global, global.validatedProjectScope(emptyList()).projectScope)
    }
}
