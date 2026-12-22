package com.antigravity.remote.state

import android.app.Application
import com.antigravity.remote.model.AppPreferences
import com.antigravity.remote.model.ConversationFilterTab
import com.antigravity.remote.model.ConversationProjectScope
import com.antigravity.remote.model.ThreadListViewMode
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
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
    fun thinkingDefaultsAndLegacyJson() {
        assertEquals(false, AppPreferences().alwaysExpandThinking)
        val legacy = Json.decodeFromString<AppPreferences>("""{"autoCollapseThinkingAfterDone":false}""")
        assertEquals(false, legacy.alwaysExpandThinking)
        assertEquals(false, legacy.autoCollapseThinkingAfterDone)

        val enabled = legacy.copy(alwaysExpandThinking = true)
        val json = Json.encodeToString(enabled)
        assertEquals(enabled, Json.decodeFromString<AppPreferences>(json))
    }

    @Test
    fun updatePreferencesPersistsThinkingModeInBothDirections() {
        val context: Application = RuntimeEnvironment.getApplication()
        val state = AppState(context)
        for (checked in listOf(true, false)) {
            state.updatePreferences {
                it.copy(alwaysExpandThinking = checked, autoCollapseThinkingAfterDone = !checked)
            }
            assertEquals(checked, state.preferences.alwaysExpandThinking)
            val restored = AppState(context).preferences
            assertEquals(checked, restored.alwaysExpandThinking)
            assertEquals(!checked, restored.autoCollapseThinkingAfterDone)
        }
    }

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
