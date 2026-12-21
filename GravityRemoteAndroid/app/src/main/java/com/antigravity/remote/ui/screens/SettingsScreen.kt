package com.antigravity.remote.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import com.antigravity.remote.ui.theme.ExpressiveMotion
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import com.antigravity.remote.ui.components.ExpressiveMenu
import com.antigravity.remote.ui.components.ExpressiveMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.antigravity.remote.BuildConfig
import com.antigravity.remote.model.AntigravityModel
import com.antigravity.remote.model.AppAppearanceMode
import com.antigravity.remote.model.ConnectionHealth
import com.antigravity.remote.model.HostProfile
import com.antigravity.remote.model.SurfaceMaterialPreference
import com.antigravity.remote.model.ToolPermissionPreset
import com.antigravity.remote.state.AppState
import com.antigravity.remote.ui.components.AgyGlyph
import com.antigravity.remote.ui.components.AgyIconKind
import com.antigravity.remote.ui.components.ModelAndEffortSheet
import com.antigravity.remote.ui.theme.AmbientCanvasBackground
import com.antigravity.remote.ui.theme.AntigravityAppIconBadge
import com.antigravity.remote.ui.theme.AntigravityColors
import com.antigravity.remote.ui.theme.LiveStatusDot
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import com.antigravity.remote.ui.theme.OfficialModelLogo
import com.antigravity.remote.ui.theme.groupedShape
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

@Composable
fun SettingsScreen(appState: AppState, bottomClearance: Dp = 88.dp) {
    val tokens = LocalSurfaceTokens.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var showClearCacheConfirm by remember { mutableStateOf(false) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateDialogTitle by remember { mutableStateOf<String?>(null) }
    var updateDialogMessage by remember { mutableStateOf("") }
    var updateDownloadUrl by remember { mutableStateOf<String?>(null) }
    var showModelSheet by remember { mutableStateOf(false) }
    var showPermissionMenu by remember { mutableStateOf(false) }
    var showAppearanceMenu by remember { mutableStateOf(false) }
    var showMaterialMenu by remember { mutableStateOf(false) }

    var showAddDevicePairing by remember { mutableStateOf(false) }
    var editingHost by remember { mutableStateOf<HostProfile?>(null) }
    var deletingHost by remember { mutableStateOf<HostProfile?>(null) }
    var menuHostId by remember { mutableStateOf<String?>(null) }

    val prefs = appState.preferences
    val statusLabel = when {
        appState.directHealth.isConnected -> if (appState.activeEndpointKind == "外网远程") "远程直连" else "局域网直连"
        appState.directHealth is ConnectionHealth.Connecting -> "连接中"
        else -> "重新连接"
    }
    val statusBg = when {
        appState.directHealth.isConnected -> tokens.successBg
        appState.directHealth is ConnectionHealth.Offline -> tokens.dangerBg
        else -> tokens.subtleFill
    }
    val statusFg = when {
        appState.directHealth.isConnected -> tokens.successText
        appState.directHealth is ConnectionHealth.Offline -> tokens.dangerText
        else -> tokens.secondaryText
    }

    val modelSummary = remember(prefs.defaultModel, prefs.defaultEffort, prefs.defaultOrchestratorPlanner) {
        if (prefs.defaultModel == AntigravityModel.ORCHESTRATOR) {
            val eff = prefs.defaultOrchestratorPlanner.clampedEffort(prefs.defaultEffort)
            "Orchestrator · ${prefs.defaultOrchestratorPlanner.shortTitle} · ${eff.shortTitle}"
        } else if (prefs.defaultModel.supportsAdjustableEffort) {
            val eff = prefs.defaultModel.clampedEffort(prefs.defaultEffort)
            "${prefs.defaultModel.shortTitle} · ${eff.shortTitle}"
        } else {
            prefs.defaultModel.title
        }
    }

    val scroll = rememberScrollState()
    Box(modifier = Modifier.fillMaxSize()) {
        AmbientCanvasBackground()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .verticalScroll(scroll)
                .statusBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = bottomClearance + 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 紧凑单行顶栏标题
            Text(
                text = "设置",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = tokens.primaryText,
                modifier = Modifier.padding(start = 2.dp, top = 2.dp, bottom = 2.dp)
            )

            // 1. 品牌与语义色连接胶囊（轻点胶囊快速重连）
            SettingsCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(13.dp)
                ) {
                    AntigravityAppIconBadge(size = 44.dp)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("GravityRemote MD3", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = tokens.primaryText)
                        Text("版本 ${BuildConfig.VERSION_NAME}", fontSize = 12.sp, color = tokens.secondaryText)
                    }
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(statusBg)
                            .heightIn(min = 48.dp).clickable { scope.launch { appState.connectActiveHost() } }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        LiveStatusDot(
                            color = AntigravityColors.statusColor(appState.directHealth, tokens.secondaryText),
                            isPulsing = appState.directHealth is ConnectionHealth.Connecting
                        )
                        Text(
                            text = statusLabel,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = statusFg
                        )
                    }
                }
            }

            // 2. 已配对设备（清爽点选即连；繁琐配对流程完全收起，点击「新建设备」时再展开）
            SectionHeader("已配对设备")
            SettingsCard(grouped = true) {
                if (appState.hosts.isEmpty()) {
                    Text(
                        text = "尚未配对任何电脑，点击下方「新建设备」开始配对。",
                        fontSize = 13.sp,
                        color = tokens.secondaryText,
                        modifier = Modifier.settingSurface().padding(horizontal = 14.dp, vertical = 14.dp)
                    )
                } else {
                    appState.hosts.forEachIndexed { idx, host ->
                        val isSelected = appState.selectedHost?.id == host.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth().settingSurface()
                                .clickable { appState.selectHost(host) }
                                .padding(horizontal = 14.dp, vertical = 11.5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (isSelected) tokens.accentSubtleBg else tokens.subtleFill),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Computer,
                                    contentDescription = null,
                                    tint = if (isSelected) tokens.accentColor else tokens.secondaryText,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = host.name,
                                        fontSize = 14.5.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = tokens.primaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (isSelected) {
                                        Text(
                                            text = "已配对",
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = tokens.accentText,
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(tokens.accentSubtleBg)
                                                .padding(horizontal = 6.dp, vertical = 1.5.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = host.baseURLString.ifBlank { host.remoteURLString.orEmpty() },
                                    fontSize = 11.5.sp,
                                    color = tokens.tertiaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Box {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp).semantics { contentDescription = "设备选项" }
                                        .clip(CircleShape)
                                        .clickable { menuHostId = host.id },
                                    contentAlignment = Alignment.Center
                                ) {
                                    AgyGlyph(kind = AgyIconKind.MORE_DOTS, size = 16.dp, tint = tokens.tertiaryText, strokeWidth = 1.75f)
                                }
                                ExpressiveMenu(
                                    expanded = menuHostId == host.id,
                                    onDismissRequest = { menuHostId = null }
                                ) {
                                    ExpressiveMenuItem(
                                        text = { Text("编辑设备") },
                                        leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                                        onClick = {
                                            menuHostId = null
                                            editingHost = host
                                        }
                                    )
                                    ExpressiveMenuItem(
                                        destructive = true,
                                        text = { Text("删除设备") },
                                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
                                        onClick = {
                                            menuHostId = null
                                            deletingHost = host
                                        }
                                    )
                                }
                            }
                        }

                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth().settingSurface()
                        .clickable { showAddDevicePairing = true }
                        .padding(horizontal = 14.dp, vertical = 12.5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = tokens.accentText,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "新建设备",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = tokens.accentText,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = tokens.tertiaryText,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            SectionHeader("通知与实时推送")
            SettingsCard(grouped = true) { IslandSettings(appState) }

            SectionHeader("模型与偏好")
            SettingsCard(grouped = true) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth().settingSurface()
                        .clickable { showModelSheet = true }
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("默认模型与思考强度", fontSize = 15.sp, color = tokens.primaryText, modifier = Modifier.weight(1f))
                    OfficialModelLogo(model = prefs.defaultModel, size = 17.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = modelSummary,
                        fontSize = 13.sp,
                        color = tokens.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = tokens.tertiaryText,
                        modifier = Modifier.padding(start = 4.dp).size(18.dp)
                    )
                }

                Box {
                    SettingsPickerRow(
                        title = "工具执行策略",
                        value = prefs.permissionPreset.title,
                        onClick = { showPermissionMenu = true }
                    )
                    ExpressiveMenu(expanded = showPermissionMenu, onDismissRequest = { showPermissionMenu = false }) {
                        ToolPermissionPreset.entries.forEach { preset ->
                            ExpressiveMenuItem(
                                text = { Text(preset.title) },
                                selected = preset == prefs.permissionPreset,
                                onClick = {
                                    appState.updatePreferences { it.copy(permissionPresetRaw = preset.rawValue) }
                                    showPermissionMenu = false
                                }
                            )
                        }
                    }
                }
            }

            // 4. 界面与阅读
            SectionHeader("界面与阅读")
            SettingsCard(grouped = true) {
                Box {
                    SettingsPickerRow(
                        title = "外观模式",
                        value = prefs.appearanceMode.title,
                        onClick = { showAppearanceMenu = true }
                    )
                    ExpressiveMenu(expanded = showAppearanceMenu, onDismissRequest = { showAppearanceMenu = false }) {
                        AppAppearanceMode.entries.forEach { mode ->
                            ExpressiveMenuItem(
                                text = { Text(mode.title) },
                                selected = mode == prefs.appearanceMode,
                                onClick = {
                                    appState.updatePreferences { it.copy(appearanceModeRaw = mode.rawValue) }
                                    showAppearanceMenu = false
                                }
                            )
                        }
                    }
                }

                if (Build.VERSION.SDK_INT >= 31) {
                    SettingsToggleRow("动态取色 · Dynamic Color", prefs.dynamicColor) { enabled ->
                        appState.updatePreferences { it.copy(dynamicColor = enabled) }
                    }
                }
                Box {
                    SettingsPickerRow(
                        title = "界面胶囊材质",
                        value = prefs.surfaceMaterial.title,
                        onClick = { showMaterialMenu = true }
                    )
                    ExpressiveMenu(expanded = showMaterialMenu, onDismissRequest = { showMaterialMenu = false }) {
                        SurfaceMaterialPreference.entries.forEach { mat ->
                            ExpressiveMenuItem(
                                text = { Text(mat.title) },
                                selected = mat == prefs.surfaceMaterial,
                                onClick = {
                                    appState.updatePreferences { it.copy(surfaceMaterialRaw = mat.rawValue) }
                                    showMaterialMenu = false
                                }
                            )
                        }
                    }
                }

                SettingsToggleRow(
                    title = "网络切换自动重连",
                    checked = prefs.autoReconnect,
                    onCheckedChange = { checked -> appState.updatePreferences { it.copy(autoReconnect = checked) } }
                )

                SettingsToggleRow(
                    title = "代码块显示行号",
                    checked = prefs.showCodeLineNumbers,
                    onCheckedChange = { checked -> appState.updatePreferences { it.copy(showCodeLineNumbers = checked) } }
                )

                SettingsToggleRow(
                    title = "显示配额状态徽标",
                    checked = prefs.showQuotaPaceBadges,
                    onCheckedChange = { checked -> appState.updatePreferences { it.copy(showQuotaPaceBadges = checked) } }
                )
            }

            // 5. 版本与维护
            SectionHeader("版本与维护")
            SettingsCard(grouped = true) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth().settingSurface()
                        .clickable(enabled = !isCheckingUpdate) {
                            isCheckingUpdate = true
                            scope.launch {
                                val (title, msg, dlUrl) = performGitHubUpdateCheck(appState)
                                updateDialogTitle = title
                                updateDialogMessage = msg
                                updateDownloadUrl = dlUrl
                                isCheckingUpdate = false
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isCheckingUpdate) "正在检查 GitHub 更新…" else "检查 GitHub 更新",
                        fontSize = 15.sp,
                        color = tokens.primaryText,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        fontSize = 13.sp,
                        color = tokens.secondaryText
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth().settingSurface()
                        .clickable { showClearCacheConfirm = true }
                        .padding(horizontal = 14.dp, vertical = 14.dp)
                ) {
                    Text(
                        text = "清理本地会话缓存",
                        fontSize = 15.sp,
                        color = AntigravityColors.DangerRed,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
        Spacer(
            Modifier.fillMaxWidth()
                .graphicsLayer { alpha = (scroll.value / 24.dp.toPx()).coerceIn(0f, 1f) }
                .background(Brush.verticalGradient(listOf(
                    tokens.canvasBackground, tokens.canvasBackground.copy(alpha = 0.86f), Color.Transparent
                )))
                .windowInsetsTopHeight(WindowInsets.statusBars)
        )
    }

    updateDialogTitle?.let { title ->
        AlertDialog(
            onDismissRequest = { updateDialogTitle = null },
            title = { Text(title) },
            text = { Text(updateDialogMessage) },
            confirmButton = {
                val dl = updateDownloadUrl
                if (!dl.isNullOrBlank()) {
                    TextButton(onClick = {
                        updateDialogTitle = null
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(dl)))
                        }
                    }) {
                        Text("前往 GitHub 下载")
                    }
                } else {
                    TextButton(onClick = { updateDialogTitle = null }) {
                        Text("好")
                    }
                }
            },
            dismissButton = if (!updateDownloadUrl.isNullOrBlank()) {
                {
                    TextButton(onClick = { updateDialogTitle = null }) {
                        Text("稍后")
                    }
                }
            } else null
        )
    }

    if (showModelSheet) {
        ModelAndEffortSheet(
            selectedModel = prefs.defaultModel,
            selectedEffort = prefs.defaultEffort,
            selectedOrchestratorPlanner = prefs.defaultOrchestratorPlanner,
            availablePlanners = appState.availableOrchestratorPlanners,
            onSelectModel = { m ->
                appState.updatePreferences { old ->
                    val clamped = m.clampedEffort(old.defaultEffort, old.defaultOrchestratorPlanner)
                    old.copy(defaultModelRaw = m.id, defaultEffortLevel = clamped.levelValue)
                }
            },
            onSelectEffort = { eff ->
                appState.updatePreferences { it.copy(defaultEffortLevel = eff.levelValue) }
            },
            onSelectOrchestratorPlanner = { p ->
                appState.updatePreferences { old ->
                    val clamped = p.clampedEffort(old.defaultEffort)
                    old.copy(defaultOrchestratorPlannerRaw = p.id, defaultEffortLevel = clamped.levelValue)
                }
            },
            onDismiss = { showModelSheet = false }
        )
    }

    if (showAddDevicePairing) {
        AddHostPairingSheet(
            appState = appState,
            onDismiss = { showAddDevicePairing = false }
        )
    }

    editingHost?.let { host ->
        HostEditorSheet(
            appState = appState,
            existingHost = host,
            onDismiss = { editingHost = null }
        )
    }

    deletingHost?.let { host ->
        AlertDialog(
            onDismissRequest = { deletingHost = null },
            title = { Text("删除设备「${host.name}」？") },
            text = { Text("将同时清除该设备保存在系统 Keystore 中的访问令牌。") },
            confirmButton = {
                TextButton(onClick = {
                    appState.deleteHost(host)
                    deletingHost = null
                }) {
                    Text("删除", color = AntigravityColors.DangerRed, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingHost = null }) { Text("取消") }
            }
        )
    }

    if (showClearCacheConfirm) {
        AlertDialog(
            onDismissRequest = { showClearCacheConfirm = false },
            title = { Text("清理本地会话缓存？") },
            text = { Text("仅清理手机端本地内存与磁盘缓存，不会影响电脑上的会话与主机配置。") },
            confirmButton = {
                TextButton(onClick = {
                    appState.clearLocalCache()
                    showClearCacheConfirm = false
                }) {
                    Text("确认清理", color = AntigravityColors.DangerRed, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearCacheConfirm = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun IslandSettings(appState: AppState) {
    val context = LocalContext.current
    val tokens = LocalSurfaceTokens.current
    val island = appState.island
    val enabled = appState.preferences.liveIslandEnabled
    var testAfterGrant by rememberSaveable { mutableStateOf(false) }
    var taskTestAfterGrant by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        island.refreshPermissions()
        onPauseOrDispose { }
    }

    fun openSettings(promote: Boolean) {
        val actions = buildList {
            if (promote && Build.VERSION.SDK_INT >= 36) add(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
            add(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            add(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        }
        for (action in actions) {
            val intent = Intent(action).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            if (action == Settings.ACTION_APPLICATION_DETAILS_SETTINGS) {
                intent.data = Uri.fromParts("package", context.packageName, null)
            }
            if (runCatching { context.startActivity(intent) }.isSuccess) return
        }
        appState.showBanner("请在系统设置中打开应用通知")
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        island.refreshPermissions()
        if (granted && testAfterGrant) island.test(true)
        if (granted && taskTestAfterGrant) appState.testTaskAlert()
        taskTestAfterGrant = false
        if (!granted) openSettings(false)
        testAfterGrant = false
    }
    fun authorize(test: Boolean, taskTest: Boolean = false, taskPermission: Boolean = false) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            taskTestAfterGrant = taskTest
            testAfterGrant = test
            request.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openSettings(!taskPermission && island.allowed)
        }
    }

    val status = when {
        island.testing -> "测试运行中"
        !enabled -> "已关闭"
        !island.allowed || island.promotionAllowed == false -> "已开启 · 待授权"
        island.paused -> "已开启 · 已暂停"
        island.promotionAllowed == true -> "已开启 · 实时更新就绪"
        else -> "已开启 · 普通通知"
    }
    IslandSettingsMenu(enabled, status, onToggle = { value ->
        appState.updatePreferences { it.copy(liveIslandEnabled = value) }
        if (value && !island.allowed) authorize(false)
    }) {
        TextButton(onClick = { authorize(false) }, modifier = Modifier.fillMaxWidth().settingSurface()) {
            Text(when {
                !island.allowed -> "允许通知"
                island.promotionAllowed == false -> "允许实时更新"
                island.promotionAllowed == true -> "实时更新设置"
                else -> "系统通知设置"
            })
        }
        TextButton(
            enabled = enabled,
            onClick = {
                if (island.testing) island.test(false)
                else if (island.allowed) island.test(true)
                else authorize(true)
            },
            modifier = Modifier.fillMaxWidth().settingSurface()
        ) {
            Text(if (island.testing) "停止测试" else "测试上岛（模拟 2 个运行中任务）")
        }
        if (island.paused && !island.testing) {
            TextButton(onClick = island::resume, modifier = Modifier.fillMaxWidth().settingSurface()) {
                Text("恢复当前任务通知")
            }
        }
        Column(
            Modifier.fillMaxWidth().settingSurface().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IslandPermissionBadges(island.allowed, island.promotionAllowed,
                onRequest = { authorize(false) }, onPromote = { openSettings(true) })
            IslandBadge("hasPromotableCharacteristics()",
                island.promotable?.toString() ?: if (Build.VERSION.SDK_INT < 36) "需 Android 16" else "未发送",
                island.promotable)
            if (Build.VERSION.SDK_INT >= 36) {
                IslandBadge("系统已提升 · FLAG_PROMOTED_ONGOING",
                    island.postedAsPromoted?.toString() ?: "待检测", island.postedAsPromoted)
            }
            Text(
                if (island.testing) "正在模拟两个任务，点按通知可查看演示。"
                else "通知会显示会话标题。断开连接只停止本批任务的通知同步。",
                fontSize = 12.sp, color = tokens.secondaryText
            )
        }
    }
    val alerts = appState.preferences.taskAlertsEnabled
    Row(
        Modifier.fillMaxWidth().settingSurface()
            .toggleable(value = alerts, role = Role.Switch, onValueChange = { value ->
                appState.updatePreferences { it.copy(taskAlertsEnabled = value) }
                if (value && !island.taskAlertsAllowed) authorize(false, taskPermission = true)
            })
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text("任务完成与待决策推送", style = MaterialTheme.typography.bodyLarge)
            Text(when {
                !alerts -> "已关闭"
                !island.taskAlertsAllowed -> "已开启 · 待授权"
                appState.fcmReady -> "已开启 · FCM 远程唤醒就绪"
                else -> "已开启 · 本地通知"
            }, style = MaterialTheme.typography.bodySmall, color = tokens.secondaryText)
        }
        Switch(checked = alerts, onCheckedChange = null)
    }
    TextButton(
        onClick = {
            if (island.taskAlertsAllowed) appState.testTaskAlert() else authorize(false, taskTest = true, taskPermission = true)
        },
        modifier = Modifier.fillMaxWidth().settingSurface()
    ) { Text("发送测试推送") }
}

@Composable
internal fun IslandSettingsMenu(
    enabled: Boolean,
    status: String,
    onToggle: (Boolean) -> Unit,
    details: @Composable () -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val rotation by animateFloatAsState(
        if (expanded) 180f else 0f, ExpressiveMotion.spatial(), label = "island details"
    )
    val action = if (expanded) "收起灵动岛详情与设置" else "展开灵动岛详情与设置"
    Row(
        Modifier.fillMaxWidth().settingSurface().padding(end = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier.weight(1f).heightIn(min = 56.dp)
                .clickable(role = Role.Button, onClickLabel = action) { expanded = !expanded }
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("灵动岛实时通知", style = MaterialTheme.typography.bodyLarge)
                Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(
                Icons.Rounded.KeyboardArrowDown, contentDescription = null,
                modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = rotation }
            )
        }
        Switch(
            checked = enabled,
            onCheckedChange = onToggle,
            modifier = Modifier.semantics { contentDescription = "灵动岛实时通知开关" }
        )
    }
    AnimatedVisibility(
        visible = expanded,
        enter = expandVertically(ExpressiveMotion.spatial()) + fadeIn(ExpressiveMotion.effects()),
        exit = shrinkVertically(ExpressiveMotion.spatial()) + fadeOut(ExpressiveMotion.effects())
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { details() }
    }
}

@Composable
internal fun IslandPermissionBadges(
    allowed: Boolean, promotionAllowed: Boolean?, onRequest: () -> Unit, onPromote: () -> Unit
) {
    IslandBadge("通知权限", if (allowed) "已允许" else "未开启", allowed,
        onClick = if (allowed) null else onRequest, onClickLabel = "申请通知权限")
    IslandBadge("canPostPromotedNotifications()", promotionAllowed?.toString() ?: "需 Android 16",
        promotionAllowed, onClick = if (promotionAllowed == false) onPromote else null,
        onClickLabel = "允许实时更新")
}

@Composable
private fun IslandBadge(
    label: String, value: String, ok: Boolean?,
    onClick: (() -> Unit)? = null, onClickLabel: String? = null
) {
    val tokens = LocalSurfaceTokens.current
    val bg = when (ok) {
        true -> tokens.successBg
        false -> tokens.dangerBg
        null -> tokens.subtleFill
    }
    val fg = when (ok) {
        true -> tokens.successText
        false -> tokens.dangerText
        null -> tokens.secondaryText
    }
    val action = if (onClick == null) Modifier else Modifier
        .clickable(onClickLabel = onClickLabel, onClick = onClick).heightIn(min = 48.dp)
    Row(Modifier.fillMaxWidth().then(action), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, color = tokens.secondaryText, modifier = Modifier.weight(1f))
        Text(value, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = fg,
            modifier = Modifier.background(bg, CircleShape).padding(horizontal = 9.dp, vertical = 3.dp))
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp)
    )
}

@Composable
private fun SettingsCard(grouped: Boolean = false, content: @Composable () -> Unit) {
    val background = if (grouped) Color.Transparent else MaterialTheme.colorScheme.surfaceContainer
    Column(
        modifier = Modifier.fillMaxWidth().clip(groupedShape(true, true)).background(background),
        verticalArrangement = Arrangement.spacedBy(if (grouped) 2.dp else 0.dp)
    ) {
        content()
    }
}

@Composable
private fun Modifier.settingSurface() = this
    .clip(MaterialTheme.shapes.extraSmall)
    .background(MaterialTheme.colorScheme.surfaceContainerLow)
    .heightIn(min = 56.dp)

@Composable
private fun SettingsPickerRow(
    title: String,
    value: String,
    leadingIcon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth().settingSurface()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = tokens.primaryText, modifier = Modifier.weight(1f))
        if (leadingIcon != null) {
            leadingIcon()
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(value, fontSize = 14.sp, color = tokens.secondaryText)
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = null,
            tint = tokens.tertiaryText,
            modifier = Modifier
                .padding(start = 4.dp)
                .size(18.dp)
        )
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth().settingSurface()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = tokens.primaryText, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

private suspend fun performGitHubUpdateCheck(appState: AppState): Triple<String, String, String?> = withContext(Dispatchers.IO) {
    val current = BuildConfig.VERSION_NAME
    val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    val base = appState.effectiveBaseURL?.trimEnd('/')
    val host = appState.selectedHost
    if (!base.isNullOrBlank() && host != null) {
        val tok = appState.token(host)
        val reqBuilder = Request.Builder().url("$base/api/v1/update/check?force=1")
        if (tok.isNotBlank()) reqBuilder.header("Authorization", "Bearer $tok")
        val bridgeRes = runCatching {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.isSuccessful) JSONObject(resp.body?.string().orEmpty()) else null
            }
        }.getOrNull()
        if (bridgeRes != null) {
            val hasUpdate = bridgeRes.optBoolean("hasUpdate", false)
            val latest = bridgeRes.optString("latestVersion")
            val notes = bridgeRes.optString("releaseNotes").trim()
            val msg = bridgeRes.optString("message").ifBlank { "当前已是最新版本 v$current" }
            val dl = bridgeRes.optString("releaseUrl").takeIf { it.isNotBlank() }
            return@withContext Triple(
                if (hasUpdate) "发现新版本 v$latest" else "版本检查",
                if (hasUpdate && notes.isNotBlank()) notes else msg,
                if (hasUpdate) dl else null
            )
        }
    }

    val repo = "miracle09140327/GravityRemote"
    val req = Request.Builder()
        .url("https://api.github.com/repos/$repo/releases/latest")
        .header("Accept", "application/vnd.github+json")
        .header("User-Agent", "GravityRemote/$current")
        .build()
    runCatching {
        client.newCall(req).execute().use { resp ->
            when {
                resp.code == 404 -> Triple("版本检查", "当前版本 v$current（GitHub 尚未发布更高公开版本）", null)
                resp.isSuccessful -> {
                    val obj = JSONObject(resp.body?.string().orEmpty())
                    val latest = obj.optString("tag_name").trim().trimStart('v', 'V')
                    val newer = compareSemver(latest, current) > 0
                    val notes = obj.optString("body").trim().take(300)
                    val dl = obj.optString("html_url").takeIf { it.isNotBlank() }
                    if (newer) {
                        Triple("发现新版本 v$latest", notes.ifBlank { "前往 GitHub 下载最新版 GravityRemote。" }, dl)
                    } else {
                        Triple("已是最新版本", "当前已是最新版本 v$current。", null)
                    }
                }
                else -> Triple("检查失败", "暂时无法连接到 GitHub（HTTP ${resp.code}），请稍后重试。", null)
            }
        }
    }.getOrElse {
        Triple("检查失败", "暂时无法连接到 GitHub，请确认网络后重试。", null)
    }
}

private fun compareSemver(a: String, b: String): Int {
    val pa = Regex("\\d+").findAll(a).map { it.value.toIntOrNull() ?: 0 }.toList()
    val pb = Regex("\\d+").findAll(b).map { it.value.toIntOrNull() ?: 0 }.toList()
    val len = maxOf(pa.size, pb.size)
    for (i in 0 until len) {
        val va = pa.getOrElse(i) { 0 }
        val vb = pb.getOrElse(i) { 0 }
        if (va != vb) return va.compareTo(vb)
    }
    return 0
}
