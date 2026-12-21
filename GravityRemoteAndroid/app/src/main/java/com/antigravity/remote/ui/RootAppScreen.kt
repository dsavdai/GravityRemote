package com.antigravity.remote.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import com.antigravity.remote.ui.components.predictiveBackOverlay
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.antigravity.remote.model.RemoteConversation
import com.antigravity.remote.state.AppState
import com.antigravity.remote.state.MainTab
import com.antigravity.remote.ui.components.FloatingMaterialNavBar
import com.antigravity.remote.ui.screens.ConversationsScreen
import com.antigravity.remote.ui.screens.NativeChatScreen
import com.antigravity.remote.ui.screens.NewChatScreen
import com.antigravity.remote.ui.screens.ProjectDetailScreen
import com.antigravity.remote.ui.screens.RunningConversationsScreen
import com.antigravity.remote.ui.screens.SettingsScreen
import com.antigravity.remote.ui.screens.WorkspaceScreen
import com.antigravity.remote.ui.theme.ExpressiveMotion
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import com.antigravity.remote.ui.theme.SemanticGreen
import com.antigravity.remote.ui.theme.SemanticRed

private object Route {
    const val MAIN = "main"
    const val RUNNING = "running"
    const val NEW_CHAT = "new_chat?projectId={projectId}"
    const val CHAT = "chat/{conversationId}"
    const val PROJECT_DETAIL = "project/{projectId}"

    fun newChat(projectId: String? = null): String {
        val clean = projectId?.trim()?.takeIf { it.isNotEmpty() && it != RemoteConversation.GLOBAL_PROJECT_ID }
        return if (clean != null) "new_chat?projectId=${Uri.encode(clean)}" else "new_chat"
    }
    fun chat(conversationId: String): String = "chat/${Uri.encode(conversationId)}"
    fun projectDetail(projectId: String): String = "project/${Uri.encode(projectId)}"
}

private val BackEasing = CubicBezierEasing(0.1f, 0.1f, 0f, 1f)

@Composable
fun RootAppScreen(
    appState: AppState, openIsland: Boolean, taskConversation: String? = null,
    onNotificationOpened: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val navController = rememberNavController()
    val motion = remember { NavigationMotion() }
    fun openCard(conv: RemoteConversation) {
        navController.navigate(Route.chat(conv.id))
        val entry = navController.currentBackStackEntry
        motion.target = motion.pending?.let { anchor -> entry?.id?.let { it to anchor } }
    }
    LaunchedEffect(openIsland, taskConversation) {
        if (openIsland || taskConversation != null) {
            val id = taskConversation ?: appState.island.content.value?.conversationId
            navController.navigate(id?.let { Route.chat(it) } ?: Route.RUNNING) {
                popUpTo(Route.MAIN)
                launchSingleTop = true
            }
            onNotificationOpened()
        }
    }
    val stateHolder = rememberSaveableStateHolder()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Route.MAIN
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val navBarInsets = WindowInsets.navigationBars

    // Only invalidate the route when IME visibility changes.
    val isImeOpen by remember(density) {
        derivedStateOf {
            val imeBottom = imeInsets.getBottom(density)
            val navBottom = navBarInsets.getBottom(density)
            imeBottom > navBottom + with(density) { 48.dp.roundToPx() }
        }
    }
    // 实测底部胶囊导航栏（不含系统导航栏）的真实占位高度，保底 88.dp，作为首页输入岛与胶囊之间的单一几何真相
    var bottomNavContentHeightDp by remember { mutableStateOf(88.dp) }

    val showBottomBar = currentRoute == Route.MAIN && !isImeOpen

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.canvasBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
    ) {
        NavigationLayout(motion) {
            NavHost(
                navController = navController,
                startDestination = Route.MAIN,
                enterTransition = {
                    if (motion.target?.first == targetState.id) EnterTransition.None
                    else scaleIn(tween(340, easing = BackEasing), initialScale = 0.92f) +
                        fadeIn(tween(220, easing = BackEasing))
                },
                exitTransition = {
                    scaleOut(tween(340, easing = BackEasing), targetScale = 0.96f) +
                        fadeOut(tween(240), targetAlpha = 0.86f)
                },
                popEnterTransition = {
                    fadeIn(tween(180), initialAlpha = 0.94f)
                },
                popExitTransition = {
                    fadeOut(tween(180))
                },
                modifier = Modifier.fillMaxSize()
            ) {
                composable(Route.MAIN) { entry ->
                    NavigationPage(entry, navController, backStackEntry == entry, main = true) {
                        val tabBack = predictiveBackOverlay(
                            enabled = currentRoute == Route.MAIN && appState.selectedTab != MainTab.WORKSPACE
                        ) { appState.selectedTab = MainTab.WORKSPACE }
                        Box(modifier = Modifier.fillMaxSize().then(tabBack)) {
                            stateHolder.SaveableStateProvider(key = appState.selectedTab.name) {
                                when (appState.selectedTab) {
                                    MainTab.WORKSPACE -> WorkspaceScreen(
                                        appState = appState,
                                        bottomNavClearance = bottomNavContentHeightDp,
                                        onOpenRunningConversations = { navController.navigate(Route.RUNNING) },
                                        onNavigateToConversation = { conv -> openCard(conv) }
                                    )

                                    MainTab.CONVERSATIONS -> ConversationsScreen(
                                        appState = appState,
                                        bottomClearance = if (showBottomBar) bottomNavContentHeightDp else 0.dp,
                                        onOpenConversation = { conv -> openCard(conv) },
                                        onOpenProjectDetail = { projectId ->
                                            navController.navigate(Route.projectDetail(projectId))
                                        },
                                        onNewConversation = { projectId ->
                                            navController.navigate(Route.newChat(projectId))
                                        }
                                    )

                                    MainTab.SETTINGS -> SettingsScreen(appState, bottomNavContentHeightDp)
                                }
                            }
                        }
                    }
                }

                composable(
                    route = Route.NEW_CHAT,
                    arguments = listOf(
                        navArgument("projectId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        }
                    )
                ) { entry ->
                    NavigationPage(entry, navController, backStackEntry == entry) {
                        val rawPid = entry.arguments?.getString("projectId")
                        val decodedPid = rawPid?.let { Uri.decode(it) }
                        NewChatScreen(
                            appState = appState,
                            initialProjectId = decodedPid,
                            onBack = { navController.popBackStack() },
                            onCreated = { created ->
                                navController.navigate(Route.chat(created.id)) {
                                    popUpTo(Route.NEW_CHAT) { inclusive = true }
                                }
                            }
                        )
                    }
                }

                composable(Route.RUNNING) { entry ->
                    NavigationPage(entry, navController, backStackEntry == entry) {
                        RunningConversationsScreen(
                            appState = appState,
                            onBack = { navController.popBackStack() },
                            onOpenConversation = { conv -> openCard(conv) }
                        )
                    }
                }

                composable(
                    route = Route.PROJECT_DETAIL,
                    arguments = listOf(navArgument("projectId") { type = NavType.StringType })
                ) { entry ->
                    NavigationPage(entry, navController, backStackEntry == entry) {
                        val projectId = Uri.decode(entry.arguments?.getString("projectId").orEmpty())
                        ProjectDetailScreen(
                            appState = appState,
                            projectId = projectId,
                            onBack = { navController.popBackStack() },
                            onOpenConversation = { conv -> openCard(conv) },
                            onNewConversation = { pid -> navController.navigate(Route.newChat(pid)) }
                        )
                    }
                }

                composable(
                    route = Route.CHAT,
                    arguments = listOf(navArgument("conversationId") { type = NavType.StringType })
                ) { entry ->
                    NavigationPage(entry, navController, backStackEntry == entry) {
                        val rawId = entry.arguments?.getString("conversationId").orEmpty()
                        val convId = Uri.decode(rawId)
                        NativeChatScreen(
                            appState = appState,
                            conversationId = convId,
                            onBack = { navController.popBackStack() },
                            onOpenProject = { projectId ->
                                navController.navigate(Route.projectDetail(projectId))
                            },
                            onNewConversation = { pid ->
                                navController.navigate(Route.newChat(pid))
                            }
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showBottomBar,
            enter = fadeIn(ExpressiveMotion.effects()) + slideInVertically(ExpressiveMotion.spatial()) { it / 2 },
            exit = fadeOut(ExpressiveMotion.effects()) + slideOutVertically(ExpressiveMotion.spatial()) { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.BottomCenter
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(118.dp)
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                0.38f to tokens.canvasBackground.copy(alpha = 0.76f),
                                1.0f to tokens.canvasBackground.copy(alpha = 0.97f)
                            )
                        )
                )
                FloatingMaterialNavBar(
                    selectedTab = appState.selectedTab,
                    onSelectTab = { appState.selectedTab = it },
                    conversationsBadgeCount = appState.attentionBadgeCount,
                    onContentHeightMeasured = { measuredDp ->
                        if (measuredDp >= 76.dp && measuredDp != bottomNavContentHeightDp) {
                            bottomNavContentHeightDp = measuredDp
                        }
                    }
                )
            }
        }

        AnimatedVisibility(
            visible = appState.bannerMessage != null,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 60.dp, start = 20.dp, end = 20.dp)
        ) {
            appState.bannerMessage?.let { msg ->
                val isError = msg.contains("失败") || msg.contains("异常") || msg.contains("无法") ||
                    msg.contains("不可达") || msg.contains("未送达") || msg.contains("需在")
                val isSuccess = !isError && (msg.startsWith("已") || msg.contains("成功"))
                val icon = when {
                    isError -> Icons.Rounded.ErrorOutline
                    isSuccess -> Icons.Rounded.CheckCircle
                    else -> Icons.Rounded.Info
                }
                val tint = when {
                    isError -> SemanticRed
                    isSuccess -> SemanticGreen
                    else -> tokens.accentColor
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier
                        .shadow(8.dp, CircleShape)
                        .clip(CircleShape)
                        .background(tokens.pillSurface)
                        .border(0.8.dp, tokens.pillBorder, CircleShape)
                        .padding(horizontal = 14.dp, vertical = 9.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = msg,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = tokens.primaryText
                    )
                }
            }
        }
    }
}
