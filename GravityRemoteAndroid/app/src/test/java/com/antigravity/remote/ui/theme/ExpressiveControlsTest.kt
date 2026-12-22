package com.antigravity.remote.ui.theme

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performScrollTo
import com.antigravity.remote.model.ChatMessage
import com.antigravity.remote.model.StreamEventPayload
import com.antigravity.remote.model.QuestionSubmission
import com.antigravity.remote.state.AppState
import com.antigravity.remote.ui.components.DesktopTurnView
import com.antigravity.remote.ui.screens.FollowWaitingQuestion
import kotlinx.serialization.json.Json
import androidx.compose.ui.test.assertIsNotEnabled
import com.antigravity.remote.model.AskQuestion
import com.antigravity.remote.model.QuestionEntry
import com.antigravity.remote.model.QuestionOption
import com.antigravity.remote.model.ToolCallItem
import com.antigravity.remote.ui.components.QuestionCard
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.antigravity.remote.model.AppAppearanceMode
import com.antigravity.remote.model.SurfaceMaterialPreference
import com.antigravity.remote.model.ThinkingEffortLevel
import com.antigravity.remote.state.MainTab
import com.antigravity.remote.ui.components.EffortMaterialSlider
import com.antigravity.remote.ui.components.FloatingMaterialNavBar
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExpressiveControlsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun navigationExposesLargeTargetsAndUpdatesSelection() {
        val tab = mutableStateOf(MainTab.WORKSPACE)
        compose.setContent {
            AntigravityTheme(AppAppearanceMode.LIGHT, SurfaceMaterialPreference.STANDARD_M3, false) {
                FloatingMaterialNavBar(tab.value, { tab.value = it })
            }
        }
        MainTab.entries.forEach {
            compose.onNodeWithText(it.title)
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
                .performClick()
            compose.onNodeWithText(it.title).assertIsSelected()
        }
    }

    @Test
    fun effortCanBeAdjustedWithoutDragging() {
        val levels = ThinkingEffortLevel.entries.take(3)
        val effort = mutableStateOf(levels.first())
        compose.setContent {
            AntigravityTheme(AppAppearanceMode.DARK, SurfaceMaterialPreference.STANDARD_M3) {
                EffortMaterialSlider(effort.value, levels, { effort.value = it })
            }
        }
        compose.onNodeWithContentDescription("思考强度").assertHeightIsAtLeast(48.dp)
            .performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        compose.runOnIdle { assertEquals(levels[1], effort.value) }
        compose.onNodeWithText(levels[1].shortTitle).assertIsSelected()
    }

    @Test
    fun inlineQuestionUpgradeScrollsPastThinkingAndSubmitsChoices() {
        val placeholder = Json.decodeFromString<ChatMessage>(
            """{"isStreaming":true,"isThinkingActive":true,"toolCalls":[{"id":"t","name":"ask_question"}],
                "timelineSegments":[{"kind":"thinking","text":"Thinking","isActive":true},
                {"kind":"tool","tool":{"id":"t","name":"ask_question"}}]}"""
        )
        val event = Json.decodeFromString<StreamEventPayload>(
            """{"type":"tool_call_start","toolId":"t","stepIndex":374,
                "askQuestion":{"stepIndex":374,"trajectoryId":"traj","status":"waiting","questions":[
                {"question":"Choose","options":[{"id":"x","text":"Single"}]},
                {"question":"Choose several","isMultiSelect":true,
                 "options":[{"id":"a","text":"Alpha"},{"id":"b","text":"Beta"}]}]}}"""
        )
        val current = mutableStateOf(placeholder)
        var sent: QuestionSubmission? = null
        compose.setContent {
            AntigravityTheme(AppAppearanceMode.LIGHT, SurfaceMaterialPreference.STANDARD_M3, false) {
                val list = rememberLazyListState()
                val message = current.value
                FollowWaitingQuestion(listOf(message), list)
                LazyColumn(Modifier.height(300.dp), state = list) {
                    item {
                        DesktopTurnView(message, "test", true, false, { null }, { _, _ -> },
                            onQuestion = { tool, answers, cancel ->
                                sent = requireNotNull(tool.askQuestion).submission(answers, cancel)
                            },
                            onOpenArtifact = {}, onOpenFile = {}, onOpenTurnDiff = { _, _ -> },
                            onOpenStepDiff = {}, onOpenMedia = { _, _ -> }, onOpenSubagent = { _, _ -> })
                    }
                    item { Spacer(Modifier.height(6.dp)) }
                }
            }
        }
        compose.runOnIdle {
            val updated = AppState.applyStreamSnapshot(placeholder, event, 10)
            // Simulate a lagging timeline while the tool snapshot is already available.
            current.value = updated.copy(timelineSegments = placeholder.timelineSegments, isThinkingActive = true)
        }
        compose.onNodeWithText("提交回答").assertIsDisplayed().assertIsNotEnabled()
        for (label in listOf("Single", "Alpha", "Beta", "提交回答")) {
            compose.onNodeWithText(label).performScrollTo().performClick()
        }
        compose.runOnIdle {
            assertEquals(374, sent?.stepIndex)
            assertEquals("traj", sent?.trajectoryId)
            assertEquals(listOf(listOf("x"), listOf("a", "b")), sent?.answers?.map { it.selectedOptionIds })
        }
    }

    @Test
    fun questionIsInteractiveAndShowsSubmittedChoice() {
        val entry = QuestionEntry("请选择", listOf(QuestionOption("a", "方案甲"), QuestionOption("b", "方案乙")))
        val ask = AskQuestion(1, status = "waiting", questions = listOf(entry))
        val current = mutableStateOf(ToolCallItem(askQuestion = ask))
        compose.setContent {
            AntigravityTheme(AppAppearanceMode.LIGHT, SurfaceMaterialPreference.STANDARD_M3, false) {
                QuestionCard(current.value) { tool, answers, cancel ->
                    val submission = ask.submission(answers, cancel)
                    current.value = tool.copy(askQuestion = ask.copy(status = "answered", answers = submission.answers))
                }
            }
        }
        compose.onNodeWithText("提交回答").assertIsNotEnabled()
        compose.onNodeWithText("方案甲").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("方案乙").performClick()
        compose.onNodeWithText("方案乙").assertIsSelected()
        compose.onNodeWithText("提交回答").performClick()
        compose.onNodeWithContentDescription("展开提问").performClick()
        compose.onNodeWithText("方案乙").assertExists()
        compose.runOnIdle { assertEquals(listOf("b"), current.value.askQuestion?.answers?.single()?.selectedOptionIds) }
    }
}
