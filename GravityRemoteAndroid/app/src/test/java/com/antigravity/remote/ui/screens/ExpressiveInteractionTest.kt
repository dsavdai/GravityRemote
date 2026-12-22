package com.antigravity.remote.ui.screens

import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.antigravity.remote.model.AntigravityModel
import com.antigravity.remote.model.AppAppearanceMode
import com.antigravity.remote.model.ContextWindowTelemetry
import com.antigravity.remote.model.ConversationTelemetry
import com.antigravity.remote.model.OrchestratorPlannerModel
import com.antigravity.remote.model.PendingComposerAttachment
import com.antigravity.remote.ui.RootAppScreen
import com.antigravity.remote.BuildConfig
import com.antigravity.remote.model.ConversationRunState
import com.antigravity.remote.model.ConversationState
import com.antigravity.remote.model.RemoteConversation
import com.antigravity.remote.model.StudioOverview
import com.antigravity.remote.model.SurfaceMaterialPreference
import com.antigravity.remote.model.ThinkingEffortLevel
import com.antigravity.remote.model.HostProfile
import com.antigravity.remote.state.AppState
import com.antigravity.remote.state.MainTab
import com.antigravity.remote.ui.components.ExpressiveMenuItem
import com.antigravity.remote.ui.components.ModelAndEffortSheet
import com.antigravity.remote.ui.components.MorphingComposerBar
import com.antigravity.remote.ui.components.PredictiveBackFullscreenDialog
import com.antigravity.remote.ui.components.attachmentMenuProperties
import com.antigravity.remote.ui.theme.AntigravityTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h780dp")
class ExpressiveInteractionTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun heliumIsSelectableInGeminiSheetWithExtraEffort() {
        val selected = mutableStateOf(AntigravityModel.GEMINI_4_NEON)
        val effort = mutableStateOf(ThinkingEffortLevel.EXTRA)
        compose.setContent {
            AntigravityTheme(AppAppearanceMode.LIGHT) {
                ModelAndEffortSheet(
                    selected.value, effort.value, OrchestratorPlannerModel.NEON,
                    OrchestratorPlannerModel.entries, { selected.value = it }, { effort.value = it }, {}, {}
                )
            }
        }
        val row = compose.onNode(hasText("Gemini 4 Helium") and hasClickAction())
        row.performScrollTo().assertIsDisplayed().performClick()
        row.assertIsSelected()
        compose.runOnIdle {
            assertEquals(AntigravityModel.GEMINI_4_HELIUM, selected.value)
            assertEquals(ThinkingEffortLevel.EXTRA, effort.value)
        }
    }

    @Test
    fun overviewShowsAllPoolsAndRefreshes() {
        var calls = 0
        val names = listOf("Gemini", "Claude", "Codex CLI")
        val window = com.antigravity.remote.model.StudioQuotaWindow(available = true, remaining = 0.75)
        compose.setContent {
            QuotaQuickStrip(false, { calls++ }, names.map {
                com.antigravity.remote.model.StudioQuotaGroup(it, it, it, fiveHour = window, weekly = window)
            }, onTap = {})
        }
        names.forEach { compose.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed() }
        compose.onNodeWithContentDescription("实时刷新配额").performClick()
        compose.runOnIdle { assertEquals(1, calls) }
    }

    @Test
    @Config(sdk = [36], qualifiers = "w600dp-h780dp")
    fun btwInsertsTrailingSpaceAndClosesMenu() {
        var draft = ""
        compose.setContent {
            Composer(AntigravityModel.GEMINI_4_CARBON, 0.43, onTextChange = { draft = it })
        }
        compose.onNodeWithContentDescription("打开指令菜单").performClick()
        compose.onNodeWithText("顺便一问").assertIsDisplayed()
        compose.onNodeWithText("/btw").performClick()
        compose.onNodeWithText("/btw").assertDoesNotExist()
        compose.runOnIdle { assertEquals("/btw ", draft) }
    }

    @Test
    fun roundEighteenVersion() {
        assertEquals(17, BuildConfig.VERSION_CODE)
        assertEquals("1.3.8", BuildConfig.VERSION_NAME)
    }

    @Test
    fun conversationsBackReturnsToWorkspaceAndReleasesDispatcher() {
        lateinit var dispatcher: OnBackPressedDispatcher
        compose.setContent {
            val context = LocalContext.current
            val state = remember {
                AppState(context.applicationContext).apply {
                    selectedTab = MainTab.CONVERSATIONS
                    // The list requires a selected host, but a blank URL keeps this fixture offline.
                    fun <T> seed(name: String, value: T) {
                        val field = AppState::class.java.getDeclaredField("${name}\$delegate")
                        field.isAccessible = true
                        @Suppress("UNCHECKED_CAST")
                        val state = field.get(this) as androidx.compose.runtime.MutableState<T>
                        state.value = value
                    }
                    seed("hosts", listOf(HostProfile(name = "Offline", baseURLString = "")))
                    seed("conversations", listOf(RemoteConversation("card", state = ConversationState(
                        summary = "Motion test", runState = ConversationRunState.RUNNING
                    ))))
                }
            }
            dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            AntigravityTheme(AppAppearanceMode.LIGHT, dynamicColor = false) {
                RootAppScreen(state)
            }
        }
        compose.onAllNodesWithText("Motion test")[0].assertIsDisplayed()
        compose.runOnIdle { dispatcher.onBackPressed() }
        compose.runOnIdle { assertTrue(!dispatcher.hasEnabledCallbacks()) }
    }

    @Test
    fun chatRendersWithoutNavigationScopes() {
        compose.setContent {
            val context = LocalContext.current
            val state = remember { AppState(context.applicationContext) }
            NativeChatScreen(state, "standalone", {})
        }
        compose.onNodeWithContentDescription("返回").assertIsDisplayed()
    }

    @Test
    fun darkSettingsUseHighContrastContent() {
        var foreground = Color.Unspecified
        compose.setContent {
            val context = LocalContext.current
            val state = remember { AppState(context.applicationContext) }
            AntigravityTheme(AppAppearanceMode.DARK, dynamicColor = false) {
                foreground = MaterialTheme.colorScheme.onSurface
                assertEquals(foreground, LocalContentColor.current)
                assertTrue(foreground != Color.Black)
                val background = MaterialTheme.colorScheme.surfaceContainerLow
                assertTrue((foreground.luminance() + 0.05f) / (background.luminance() + 0.05f) >= 4.5f)
                SettingsScreen(state)
            }
        }
        for (title in listOf("灵动岛实时通知", "任务完成与待决策推送")) {
            val results = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(title, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            assertEquals(title, foreground, results.single().layoutInput.style.color)
        }
    }

    @Test
    fun readingSettingsOmitTheMaterialPicker() {
        compose.setContent {
            val context = LocalContext.current
            val state = remember { AppState(context.applicationContext) }
            AntigravityTheme(AppAppearanceMode.LIGHT, dynamicColor = false) {
                SettingsScreen(state)
            }
        }
        compose.onNodeWithText("界面与阅读").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("界面胶囊材质").assertDoesNotExist()
        compose.onNodeWithText("柔雾半透").assertDoesNotExist()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun favoriteModelFitsTwoLinesAt360dp() {
        val model = mutableStateOf<String?>(null)
        compose.setContent {
            AntigravityTheme(AppAppearanceMode.LIGHT, dynamicColor = false) {
                Box(Modifier.width(360.dp).padding(horizontal = 16.dp)) {
                    StudioKpiGrid(StudioOverview(favoriteModel = model.value))
                }
            }
        }
        // With no cache data and no model, both values are placeholders.
        compose.onAllNodesWithText("—").assertCountEquals(2)
        compose.runOnIdle { model.value = "  " }
        compose.onAllNodesWithText("—").assertCountEquals(2)

        for ((raw, expected) in listOf(
            "gemini helium" to "Gemini 4 Helium",
            "Gemini neon" to "Gemini Neon",
            "gemini carbon" to "Gemini Carbon",
            "gemini-neon" to "Gemini-Neon",
            "Claude Sonnet 4.6" to "Claude Sonnet 4.6",
            "Claude Opus 4.6" to "Claude Opus 4.6",
            "Orchestrator" to "Orchestrator",
            "Orchestrator (Neon)" to "Orchestrator (Neon)"
        )) {
            compose.runOnIdle { model.value = raw }
            val results = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(expected).assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            val layout = results.single()
            val details = "$expected: ${layout.lineCount} lines, size=${layout.size}, " +
                "paragraph=${layout.multiParagraph.width}x${layout.multiParagraph.height}, " +
                "constraints=${layout.layoutInput.constraints}, font=${layout.layoutInput.style.fontSize}"
            assertTrue(details, layout.lineCount in 1..2)
            assertTrue(details, (0 until layout.lineCount).none { layout.isLineEllipsized(it) })
            assertTrue(details, !layout.hasVisualOverflow)
            assertEquals(expected.length, layout.getLineEnd(layout.lineCount - 1, visibleEnd = true))
            val cache = compose.onNodeWithText("暂无缓存统计").fetchSemanticsNode().boundsInRoot
            val favorite = compose.onNodeWithText("按用量排序").fetchSemanticsNode().boundsInRoot
            assertEquals(expected, cache.bottom, favorite.bottom, 1f)
        }
    }

    @Test
    fun islandDetailsAndSwitchOperateIndependently() {
        val enabled = mutableStateOf(false)
        compose.setContent {
            Column {
                IslandSettingsMenu(enabled.value, if (enabled.value) "已开启" else "已关闭", { enabled.value = it }) {
                    Text("通知权限")
                }
            }
        }
        val toggle = compose.onNodeWithContentDescription("灵动岛实时通知开关")
        val details = compose.onNodeWithText("通知权限")
        details.assertDoesNotExist()
        toggle.assertIsOff().performClick()
        toggle.assertIsOn()
        details.assertDoesNotExist()
        compose.onNodeWithText("灵动岛实时通知").performClick()
        details.assertIsDisplayed()
        toggle.performClick()
        toggle.assertIsOff()
        details.assertIsDisplayed()
        compose.onNodeWithText("灵动岛实时通知").performClick()
        details.assertDoesNotExist()
    }

    @Test
    fun longPressTargetsOnlyOneOccurrenceOfTheConversation() {
        val menu = ConversationMenuState()
        val conv = RemoteConversation("same")
        compose.setContent {
            val context = LocalContext.current
            val state = remember { AppState(context.applicationContext) }
            Column {
                for (section in listOf("attention", "project:one")) {
                    SwipeableConversationItem(conv, state, false, section, menu) {}
                }
            }
        }
        compose.onAllNodesWithText(conv.displayTitle)[1].performTouchInput { longClick() }
        compose.onAllNodesWithText("永久删除").assertCountEquals(1)
        compose.runOnIdle {
            menu.dismiss(ConversationMenuKey("attention", conv.id))
            assertEquals(ConversationMenuKey("project:one", conv.id), menu.menuTargetKey)
        }
        compose.onNodeWithText("永久删除").performClick()
        compose.runOnIdle {
            assertEquals(conv, menu.pendingDeleteConv)
            assertEquals(null, menu.menuTargetKey)
        }
    }

    @Test
    fun pickerSelectionAndDisabledItemAreExposedToAccessibility() {
        compose.setContent {
            Column {
                ExpressiveMenuItem(text = { Text("当前") }, selected = true, onClick = {})
                ExpressiveMenuItem(text = { Text("移除") }, destructive = true, enabled = false, onClick = {})
            }
        }
        compose.onNodeWithText("当前").assertIsSelected()
        compose.onNodeWithText("移除").assertIsNotEnabled()
    }

    @Composable
    private fun Composer(
        model: AntigravityModel, fraction: Double,
        modifier: Modifier = Modifier,
        height: (Dp) -> Unit = {},
        text: String = "",
        onTextChange: (String) -> Unit = {},
        attachments: List<PendingComposerAttachment> = emptyList(),
        onAttachmentsChange: (List<PendingComposerAttachment>) -> Unit = {}
    ) {
        MorphingComposerBar(
            modifier = modifier, onComposerCardHeightChanged = height, attachments = attachments,
            text = text, onTextChange = onTextChange, placeholder = "消息", isStreaming = false,
            selectedModel = model, onSelectModel = {},
            selectedEffort = ThinkingEffortLevel.MEDIUM, onSelectEffort = {},
            selectedOrchestratorPlanner = OrchestratorPlannerModel.NEON, onSelectOrchestratorPlanner = {},
            telemetry = ConversationTelemetry("test", context = ContextWindowTelemetry(usedFraction = fraction)),
            selectedProjectName = "long project name with many words", onTapProjectSelector = {},
            onAttachmentsChange = onAttachmentsChange, onSend = {}, onStop = {}
        )
    }

    @Test
    fun disabledNotificationBadgeRequestsPermission() {
        val actions = mutableListOf<String>()
        compose.setContent {
            Column {
                IslandPermissionBadges(false, false,
                    onRequest = { actions.add("request") }, onPromote = { actions.add("promote") })
            }
        }
        compose.onNodeWithText("未开启").performClick()
        compose.onNodeWithText("false").performClick()
        compose.runOnIdle { assertEquals(listOf("request", "promote"), actions) }
    }

    @Test
    fun attachmentPopupPreservesInputFocusAndBackDismisses() {
        assertTrue(!attachmentMenuProperties.focusable && attachmentMenuProperties.dismissOnClickOutside)
        lateinit var dispatcher: OnBackPressedDispatcher
        compose.setContent {
            dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            Composer(AntigravityModel.GEMINI_4_CARBON, 0.43)
        }
        val input = compose.onNode(hasSetTextAction())
        input.performClick().assertIsFocused()
        compose.onNodeWithContentDescription("添加附件").performClick()
        compose.onNodeWithText("相册图片").assertExists()
        input.assertIsFocused()
        compose.runOnIdle { dispatcher.onBackPressed() }
        compose.onNodeWithText("相册图片").assertDoesNotExist()
        input.assertIsFocused()
    }

    @Test
    fun slashPillsFloatWithoutMovingTheComposer() {
        var height = 0.dp
        compose.setContent {
            Box(Modifier.fillMaxSize()) {
                Composer(AntigravityModel.GEMINI_4_CARBON, 0.43, Modifier.align(Alignment.BottomCenter),
                    height = { height = it })
            }
        }
        val plus = compose.onNodeWithContentDescription("添加附件")
        val before = plus.fetchSemanticsNode().boundsInRoot
        val base = compose.runOnIdle { height }
        assertTrue(base > 0.dp)
        compose.onNodeWithContentDescription("打开指令菜单").performClick()
        val plan = compose.onNodeWithText("/plan").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val goal = compose.onNodeWithText("/goal").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(plan.right < goal.left && plan.top == goal.top)
        assertEquals(before, plus.fetchSemanticsNode().boundsInRoot)
        compose.runOnIdle { assertEquals(base, height) }
        compose.onNodeWithText("/goal").performClick()
        compose.onNodeWithText("/plan").assertDoesNotExist()
    }

    @Test
    fun longDraftLeavesRoomForToolbarAndCornerRemoval() {
        val file = PendingComposerAttachment(fileName = "preview.txt", mimeType = "text/plain",
            data = byteArrayOf(1), isImage = false)
        var removed = false
        compose.setContent {
            Composer(AntigravityModel.GEMINI_4_CARBON, 0.43, text = "line\n".repeat(30),
                attachments = listOf(file), onAttachmentsChange = { removed = it.isEmpty() })
        }
        val close = compose.onNodeWithContentDescription("移除附件")
        val badge = close.fetchSemanticsNode().boundsInRoot
        val label = compose.onNodeWithText(file.fileName).fetchSemanticsNode().boundsInRoot
        val field = compose.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot
        with(compose.density) {
            assertTrue(badge.width <= 32.dp.roundToPx() && badge.right > label.right && badge.top < label.top)
            assertTrue(field.height <= 104.dp.roundToPx())
        }
        compose.onNodeWithContentDescription("添加附件").assertIsDisplayed()
        close.performClick()
        compose.runOnIdle { assertTrue(removed) }
    }

    @Test
    fun narrowComposerKeepsBothEndsInsideThePaddedBounds() {
        val model = mutableStateOf(AntigravityModel.ORCHESTRATOR)
        compose.setContent {
            Box(Modifier.width(360.dp)) {
                Composer(model.value, if (model.value == AntigravityModel.ORCHESTRATOR) 1.0 else 0.43)
            }
        }
        for ((choice, label) in listOf(AntigravityModel.ORCHESTRATOR to "100%", AntigravityModel.GEMINI_4_CARBON to "43%")) {
            compose.runOnIdle { model.value = choice }
            val plus = compose.onNodeWithContentDescription("添加附件").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val slash = compose.onNodeWithContentDescription("打开指令菜单").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val name = compose.onNodeWithText(choice.shortTitle, substring = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val context = compose.onNode(hasClickAction() and hasText(label))
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            with(compose.density) {
                assertTrue(plus.left >= 23.dp.toPx())
                assertTrue(context.right <= 337.dp.toPx())
                assertTrue("Context pill bounds: $context", context.width >= 64.dp.roundToPx())
                assertTrue(plus.right <= slash.left && slash.right <= name.left && name.right <= context.left)
            }
        }
    }

    @Test
    fun slashDeckSurvivesCancelledGestureAndClosesOnCommit() {
        lateinit var dispatcher: OnBackPressedDispatcher
        compose.setContent {
            dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            Composer(AntigravityModel.GEMINI_4_CARBON, 0.43)
        }
        compose.onNodeWithContentDescription("打开指令菜单").performClick()
        compose.onNodeWithText("/plan").assertIsDisplayed()
        compose.runOnIdle {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(90f, 0f, 0.6f, BackEventCompat.EDGE_LEFT))
        }
        compose.runOnIdle { dispatcher.dispatchOnBackCancelled() }
        compose.onNodeWithText("/plan").assertIsDisplayed()
        compose.runOnIdle { dispatcher.onBackPressed() }
        compose.onNodeWithText("/plan").assertDoesNotExist()
    }

    @Test
    fun searchBackClearsQueryBeforeReopening() {
        lateinit var dispatcher: OnBackPressedDispatcher
        compose.setContent {
            val context = LocalContext.current
            val state = remember { AppState(context.applicationContext) }
            dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            ConversationsScreen(state, 0.dp, {}, {}, {})
        }
        compose.onNodeWithText("请先在「设置」中配对或选择一台 Mac / Win 主机。").assertIsDisplayed()
        compose.onNodeWithContentDescription("搜索会话").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("needle")
        compose.onNodeWithText("needle").assertExists()
        compose.runOnIdle { dispatcher.onBackPressed() }
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithContentDescription("搜索会话").performClick()
        compose.onNodeWithText("搜索项目、分支或会话标题").assertIsDisplayed()
    }

    @Test
    fun fullscreenPreviewTracksThemeAndHandlesBackOnce() {
        val mode = mutableStateOf(AppAppearanceMode.LIGHT)
        lateinit var dispatcher: OnBackPressedDispatcher
        lateinit var window: android.view.Window
        var dismissed = 0
        compose.setContent {
            AntigravityTheme(mode.value, SurfaceMaterialPreference.STANDARD_M3, false) {
                PredictiveBackFullscreenDialog(onDismissRequest = { dismissed++ }) {
                    dispatcher = checkNotNull(LocalView.current.findViewTreeOnBackPressedDispatcherOwner()).onBackPressedDispatcher
                    window = (LocalView.current.parent as DialogWindowProvider).window
                    Box(Modifier.fillMaxSize()) { Text("预览") }
                }
            }
        }
        compose.onNodeWithText("预览").assertIsDisplayed()
        for (appearance in listOf(AppAppearanceMode.LIGHT, AppAppearanceMode.DARK)) {
            compose.runOnIdle { mode.value = appearance }
            compose.runOnIdle {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                assertEquals(appearance == AppAppearanceMode.LIGHT, controller.isAppearanceLightStatusBars)
                assertEquals(appearance == AppAppearanceMode.LIGHT, controller.isAppearanceLightNavigationBars)
            }
        }
        compose.runOnIdle { dispatcher.onBackPressed() }
        compose.runOnIdle { assertEquals(1, dismissed) }
    }
}
