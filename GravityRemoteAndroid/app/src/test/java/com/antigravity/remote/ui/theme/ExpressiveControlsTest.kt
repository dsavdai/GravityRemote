package com.antigravity.remote.ui.theme

import androidx.compose.runtime.mutableStateOf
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
            AntigravityTheme(AppAppearanceMode.LIGHT, SurfaceMaterialPreference.FROSTED_TRANSLUCENT, false) {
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
            AntigravityTheme(AppAppearanceMode.DARK, SurfaceMaterialPreference.FROSTED_TRANSLUCENT) {
                EffortMaterialSlider(effort.value, levels, { effort.value = it })
            }
        }
        compose.onNodeWithContentDescription("思考强度").assertHeightIsAtLeast(48.dp)
            .performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        compose.runOnIdle { assertEquals(levels[1], effort.value) }
        compose.onNodeWithText(levels[1].shortTitle).assertIsSelected()
    }
}
