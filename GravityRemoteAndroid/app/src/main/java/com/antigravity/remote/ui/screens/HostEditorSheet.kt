package com.antigravity.remote.ui.screens

import androidx.compose.material3.MaterialTheme
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.antigravity.remote.model.DiscoveredHost
import com.antigravity.remote.model.HostProfile
import com.antigravity.remote.service.ConversationServiceClient
import com.antigravity.remote.state.AppState
import com.antigravity.remote.ui.theme.AntigravityColors
import com.antigravity.remote.ui.theme.LocalSurfaceTokens
import java.net.URI
import kotlinx.coroutines.launch
import org.json.JSONObject

private data class ProbeResultRow(
    val label: String,
    val ok: Boolean,
    val message: String
)

private enum class PairingMode(val title: String) {
    AUTO_DISCOVERY("自动发现"),
    MANUAL("手动配置")
}

/**
 * 统一「新建设备」配对向导（1:1 对齐 iOS AddHostPairingSheet）：
 * 仅在用户主动点击「新建设备」时展开，平时完全收起不打扰设置主界面。
 * 打开即自动开启局域网 mDNS 扫描，支持一键切手动配置，关闭自动停扫释放多播锁。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddHostPairingSheet(
    appState: AppState,
    onDismiss: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var mode by remember { mutableStateOf(PairingMode.AUTO_DISCOVERY) }
    val discoveredHosts by appState.nsdDiscovery.discoveredHosts.collectAsState()
    val isScanning by appState.nsdDiscovery.isScanning.collectAsState()
    val scanError by appState.nsdDiscovery.lastError.collectAsState()

    var adoptingDiscovered by remember { mutableStateOf<DiscoveredHost?>(null) }
    var adoptTokenDraft by remember { mutableStateOf("") }

    // 手动配置表单状态
    var name by remember { mutableStateOf("") }
    var baseURLString by remember { mutableStateOf("") }
    var remoteURLString by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var useTLS by remember { mutableStateOf(false) }
    var isTesting by remember { mutableStateOf(false) }
    var testResults by remember { mutableStateOf<List<ProbeResultRow>>(emptyList()) }

    val tokenHasInvalidChars = ConversationServiceClient.hasInvalidTokenChars(token)
    val canManualSave = (baseURLString.trim().isNotEmpty() || remoteURLString.trim().isNotEmpty()) && !tokenHasInvalidChars

    LaunchedEffect(mode) {
        if (mode == PairingMode.AUTO_DISCOVERY) {
            appState.nsdDiscovery.startScanning()
        } else {
            appState.nsdDiscovery.stopScanning()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            appState.nsdDiscovery.stopScanning()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tokens.canvasBackground,
        contentColor = tokens.primaryText
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()

                .padding(bottom = 20.dp)
        ) {
            // 顶栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text("取消", color = tokens.secondaryText)
                }
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        text = "新建设备",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.primaryText
                    )
                }
                if (mode == PairingMode.MANUAL) {
                    TextButton(
                        enabled = canManualSave,
                        onClick = {
                            val cleanName = name.trim().ifEmpty { "我的电脑" }
                            val cleanURL = baseURLString.trim()
                            val cleanRemote = remoteURLString.trim().ifEmpty { null }
                            val profile = HostProfile(
                                name = cleanName,
                                baseURLString = cleanURL,
                                remoteURLString = cleanRemote,
                                useTLS = useTLS
                            )
                            appState.saveHost(profile, ConversationServiceClient.sanitizeAuthToken(token))
                            onDismiss()
                        }
                    ) {
                        Text("保存", fontWeight = FontWeight.SemiBold, color = tokens.accentColor)
                    }
                } else {
                    TextButton(onClick = { appState.nsdDiscovery.startScanning() }) {
                        Icon(Icons.Rounded.Refresh, null, tint = tokens.accentColor, modifier = Modifier.size(16.dp))
                        Text("重扫", fontWeight = FontWeight.Medium, color = tokens.accentColor)
                    }
                }
            }

            // 分段模式切换：自动发现 / 手动配置
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(tokens.subtleFill)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                PairingMode.entries.forEach { tab ->
                    val sel = mode == tab
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.5.dp))
                            .background(if (sel) tokens.cardSurface else Color.Transparent)
                            .heightIn(min = 48.dp).selectable(selected = sel, role = Role.Tab) { mode = tab }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tab.title,
                            fontSize = 13.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (sel) tokens.primaryText else tokens.secondaryText
                        )
                    }
                }
            }

            if (mode == PairingMode.AUTO_DISCOVERY) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val cardShape = RoundedCornerShape(16.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(cardShape)
                            .background(tokens.cardSurface)
                            .border(0.7.dp, tokens.cardBorder, cardShape)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (isScanning) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = tokens.accentColor)
                            } else {
                                Icon(Icons.Rounded.Radar, null, tint = tokens.accentColor, modifier = Modifier.size(18.dp))
                            }
                            Text(
                                text = when {
                                    isScanning && discoveredHosts.isEmpty() -> "正在同一 Wi-Fi 下扫描电脑端服务…"
                                    isScanning -> "已发现 ${discoveredHosts.size} 台电脑，持续扫描中…"
                                    discoveredHosts.isNotEmpty() -> "已发现 ${discoveredHosts.size} 台电脑"
                                    else -> "扫描已停止"
                                },
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = tokens.primaryText,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (!scanError.isNullOrBlank()) {
                            HorizontalDivider(color = tokens.cardBorder)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.Warning, null, tint = AntigravityColors.DangerRed, modifier = Modifier.size(16.dp))
                                Text(scanError!!, fontSize = 12.5.sp, color = AntigravityColors.DangerRed)
                            }
                        }

                        discoveredHosts.forEach { disc ->
                            HorizontalDivider(color = tokens.cardBorder)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp).clickable {
                                        adoptTokenDraft = ""
                                        adoptingDiscovered = disc
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Rounded.Computer, null, tint = tokens.accentColor, modifier = Modifier.size(20.dp))
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(disc.name, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, color = tokens.primaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(disc.addressString, fontSize = 11.5.sp, color = tokens.tertiaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Text(
                                    text = "配对",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = tokens.accentText,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(tokens.accentSubtleBg)
                                        .padding(horizontal = 11.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = "请确保电脑已启动 GravityRemote 服务且与手机在同一局域网；若在外部网络，请切至「手动配置」填写或粘贴电脑配对码。",
                        fontSize = 12.sp,
                        color = tokens.secondaryText,
                        lineHeight = 18.sp
                    )

                    OutlinedButton(
                        onClick = { mode = PairingMode.MANUAL },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("没扫到？改用手动配置", fontWeight = FontWeight.Medium)
                    }
                }
            } else {
                HostManualFormContent(
                    appState = appState,
                    name = name,
                    onNameChange = { name = it },
                    baseURLString = baseURLString,
                    onBaseURLChange = { baseURLString = it },
                    remoteURLString = remoteURLString,
                    onRemoteURLChange = { remoteURLString = it },
                    token = token,
                    onTokenChange = { token = it },
                    useTLS = useTLS,
                    onUseTLSChange = { useTLS = it },
                    tokenHasInvalidChars = tokenHasInvalidChars,
                    canTestOrSave = canManualSave,
                    isTesting = isTesting,
                    testResults = testResults,
                    onRunTest = {
                        isTesting = true
                        testResults = emptyList()
                        scope.launch {
                            testResults = probeHostEndpoints(appState, baseURLString, remoteURLString, useTLS, token)
                            isTesting = false
                        }
                    }
                )
            }
        }
    }

    adoptingDiscovered?.let { disc ->
        val adoptTokenInvalid = ConversationServiceClient.hasInvalidTokenChars(adoptTokenDraft)
        AlertDialog(
            onDismissRequest = { adoptingDiscovered = null },
            title = { Text("配对「${disc.name}」") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("地址：${disc.addressString}", fontSize = 12.5.sp, color = tokens.secondaryText)
                    OutlinedTextField(
                        value = adoptTokenDraft,
                        onValueChange = { adoptTokenDraft = it },
                        label = { Text("电脑访问令牌") },
                        singleLine = true,
                        isError = adoptTokenInvalid,
                        supportingText = if (adoptTokenInvalid) {
                            {
                                Text(
                                    text = "令牌仅允许可见 ASCII 字符，请勿包含中文、空格或换行",
                                    color = AntigravityColors.DangerRed,
                                    fontSize = 11.5.sp
                                )
                            }
                        } else null,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !adoptTokenInvalid,
                    onClick = {
                        appState.adoptDiscoveredHost(disc, ConversationServiceClient.sanitizeAuthToken(adoptTokenDraft))
                        appState.nsdDiscovery.stopScanning()
                        adoptingDiscovered = null
                        onDismiss()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.primaryActionBg,
                        contentColor = tokens.primaryActionContent
                    )
                ) {
                    Text("保存并连接", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { adoptingDiscovered = null }) { Text("取消") }
            }
        )
    }
}

private suspend fun probeHostEndpoints(
    appState: AppState,
    baseURLString: String,
    remoteURLString: String,
    useTLS: Boolean,
    token: String
): List<ProbeResultRow> {
    val probe = HostProfile(
        name = "probe",
        baseURLString = baseURLString,
        remoteURLString = remoteURLString.trim().ifEmpty { null },
        useTLS = useTLS
    )
    val eps = probe.probeEndpoints().distinctBy { it.url }
    val results = mutableListOf<ProbeResultRow>()
    for (ep in eps) {
        val parsedUri = try { URI(ep.url) } catch (_: Exception) { null }
        val hostName = parsedUri?.host ?: if (ep.isRemote) "remote" else "lan"
        val scheme = parsedUri?.scheme?.uppercase() ?: ""
        val label = if (ep.isRemote) "外网 $scheme ($hostName)" else "局域网 $scheme ($hostName)"
        val res = appState.testSingleEndpoint(
            url = ep.url,
            token = token,
            timeoutSeconds = if (ep.isRemote) 5.0 else 2.5
        )
        res.fold(
            onSuccess = { (health, ms) ->
                val agTip = if (health.antigravityOnline == true) "桌面端在线" else "桌面端未运行"
                results.add(ProbeResultRow(label, true, "已连通，延迟 $ms 毫秒（$agTip）"))
            },
            onFailure = { err ->
                results.add(ProbeResultRow(label, false, err.message ?: "连接失败"))
            }
        )
    }
    if (results.isEmpty()) {
        results.add(ProbeResultRow("地址校验", false, "请输入有效的局域网或外网地址"))
    }
    return results
}

@Composable
private fun HostManualFormContent(
    appState: AppState,
    name: String,
    onNameChange: (String) -> Unit,
    baseURLString: String,
    onBaseURLChange: (String) -> Unit,
    remoteURLString: String,
    onRemoteURLChange: (String) -> Unit,
    token: String,
    onTokenChange: (String) -> Unit,
    useTLS: Boolean,
    onUseTLSChange: (Boolean) -> Unit,
    tokenHasInvalidChars: Boolean,
    canTestOrSave: Boolean,
    isTesting: Boolean,
    testResults: List<ProbeResultRow>,
    onRunTest: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val clipboard = LocalClipboard.current.nativeClipboard
    var pasteFeedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    fun applyClipboardPairingCode() {
        val raw = clipboard.primaryClip?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
        if (raw.isEmpty()) {
            pasteFeedback = false to "剪贴板为空，请先在电脑端控制台复制配对码。"
            return
        }
        if (raw.startsWith("gravityremote://", ignoreCase = true)) {
            val uri = runCatching { Uri.parse(raw) }.getOrNull()
            if (uri != null) {
                uri.getQueryParameter("name")?.takeIf { it.isNotBlank() }?.let(onNameChange)
                uri.getQueryParameter("lan")?.takeIf { it.isNotBlank() }?.let(onBaseURLChange)
                uri.getQueryParameter("remote")?.takeIf { it.isNotBlank() }?.let(onRemoteURLChange)
                uri.getQueryParameter("token")?.takeIf { it.isNotBlank() }?.let(onTokenChange)
                if (!uri.getQueryParameter("lan").isNullOrBlank() || !uri.getQueryParameter("remote").isNullOrBlank()) {
                    pasteFeedback = true to "已自动填入电脑地址与访问令牌，可直接保存连接。"
                    return
                }
            }
        }
        val obj = runCatching { JSONObject(raw) }.getOrNull()
        if (obj != null) {
            obj.optString("name").takeIf { it.isNotBlank() }?.let(onNameChange)
            val lan = obj.optString("lan").ifBlank { obj.optString("lanURL") }
            val remote = obj.optString("remote").ifBlank { obj.optString("remoteURL") }
            val tok = obj.optString("token")
            if (lan.isNotBlank()) onBaseURLChange(lan)
            if (remote.isNotBlank()) onRemoteURLChange(remote)
            if (tok.isNotBlank()) onTokenChange(tok)
            if (lan.isNotBlank() || remote.isNotBlank()) {
                pasteFeedback = true to "已自动填入电脑地址与访问令牌，可直接保存连接。"
                return
            }
        }
        pasteFeedback = false to "未识别到有效的 GravityRemote 配对码。"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        OutlinedButton(
            onClick = { applyClipboardPairingCode() },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.ContentPaste, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.size(6.dp))
            Text("粘贴电脑端一键配对码", fontWeight = FontWeight.Medium)
        }
        pasteFeedback?.let { (ok, msg) ->
            Text(
                text = msg,
                fontSize = 11.5.sp,
                color = if (ok) AntigravityColors.OnlineGreen else AntigravityColors.DangerRed
            )
        }

        Text("主机信息", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = tokens.secondaryText)

        OutlinedTextField(
            value = name,
            onValueChange = onNameChange,
            label = { Text("设备名称（例如 我的 Mac / Win）") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = baseURLString,
            onValueChange = onBaseURLChange,
            label = { Text("局域网地址（例如 192.168.1.100:8765）") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = remoteURLString,
            onValueChange = onRemoteURLChange,
            label = { Text("外网访问地址（例如 Tailscale Funnel 域名）") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(tokens.cardSurface)
                .border(0.7.dp, tokens.cardBorder, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("局域网启用 HTTPS 加密", fontSize = 14.5.sp, color = tokens.primaryText, modifier = Modifier.weight(1f))
            Switch(checked = useTLS, onCheckedChange = onUseTLSChange)
        }

        Text(
            text = "在家连上局域网后，App 会自动同步电脑的外网地址；出门切换移动网络时自动无感切换。",
            fontSize = 11.5.sp,
            color = tokens.secondaryText
        )

        Text("鉴权凭证", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = tokens.secondaryText)
        OutlinedTextField(
            value = token,
            onValueChange = onTokenChange,
            label = { Text("访问令牌（加密保存于本机）") },
            singleLine = true,
            isError = tokenHasInvalidChars,
            supportingText = if (tokenHasInvalidChars) {
                {
                    Text(
                        text = "令牌仅允许输入英文字母、数字及可见 ASCII 符号（不能包含中文、空格或换行）",
                        color = AntigravityColors.DangerRed,
                        fontSize = 11.5.sp
                    )
                }
            } else null,
            visualTransformation = PasswordVisualTransformation(),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )

        val shape = RoundedCornerShape(16.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(tokens.cardSurface)
                .border(0.7.dp, tokens.cardBorder, shape)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp).clickable(enabled = canTestOrSave && !isTesting, onClick = onRunTest)
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isTesting) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = AntigravityColors.BrandBlue)
                } else {
                    Icon(Icons.Rounded.NetworkCheck, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                }
                Text(
                    text = if (isTesting) "正在并发测试双通道…" else "测试局域网与外网连接",
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (canTestOrSave) MaterialTheme.colorScheme.primary else tokens.tertiaryText
                )
            }

            testResults.forEach { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (item.ok) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = if (item.ok) AntigravityColors.OnlineGreen else AntigravityColors.DangerRed,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "${item.label}：${item.message}",
                        fontSize = 12.5.sp,
                        color = if (item.ok) AntigravityColors.OnlineGreen else AntigravityColors.DangerRed
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostEditorSheet(
    appState: AppState,
    existingHost: HostProfile?,
    onDismiss: () -> Unit
) {
    val tokens = LocalSurfaceTokens.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var name by remember(existingHost) { mutableStateOf(existingHost?.name.orEmpty()) }
    var baseURLString by remember(existingHost) { mutableStateOf(existingHost?.baseURLString.orEmpty()) }
    var remoteURLString by remember(existingHost) { mutableStateOf(existingHost?.remoteURLString.orEmpty()) }
    var token by remember(existingHost) {
        mutableStateOf(existingHost?.let { appState.token(it) }.orEmpty())
    }
    var useTLS by remember(existingHost) { mutableStateOf(existingHost?.useTLS ?: false) }
    var isTesting by remember { mutableStateOf(false) }
    var testResults by remember { mutableStateOf<List<ProbeResultRow>>(emptyList()) }

    val tokenHasInvalidChars = ConversationServiceClient.hasInvalidTokenChars(token)
    val canTestOrSave = (baseURLString.trim().isNotEmpty() || remoteURLString.trim().isNotEmpty()) && !tokenHasInvalidChars

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tokens.canvasBackground,
        contentColor = tokens.primaryText
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()

                .padding(bottom = 20.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text("取消", color = tokens.secondaryText)
                }
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        text = if (existingHost == null) "添加主机" else "编辑主机",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.primaryText
                    )
                }
                TextButton(
                    enabled = canTestOrSave,
                    onClick = {
                        val cleanName = name.trim().ifEmpty { "我的电脑" }
                        val cleanURL = baseURLString.trim()
                        val cleanRemote = remoteURLString.trim().ifEmpty { null }
                        val profile = (existingHost ?: HostProfile(
                            name = cleanName,
                            baseURLString = cleanURL,
                            remoteURLString = cleanRemote,
                            useTLS = useTLS
                        )).copy(
                            name = cleanName,
                            baseURLString = cleanURL,
                            remoteURLString = cleanRemote,
                            useTLS = useTLS
                        )
                        appState.saveHost(profile, ConversationServiceClient.sanitizeAuthToken(token))
                        onDismiss()
                    }
                ) {
                    Text("保存", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("主机信息", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = tokens.secondaryText)

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("设备名称（例如 我的工作站）") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = baseURLString,
                    onValueChange = { baseURLString = it },
                    label = { Text("局域网地址（例如 192.168.1.100:8765）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = remoteURLString,
                    onValueChange = { remoteURLString = it },
                    label = { Text("外网访问地址（例如 Tailscale Funnel 域名）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(tokens.cardSurface)
                        .border(0.7.dp, tokens.cardBorder, RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("局域网启用 HTTPS 加密", fontSize = 14.5.sp, color = tokens.primaryText, modifier = Modifier.weight(1f))
                    Switch(checked = useTLS, onCheckedChange = { useTLS = it })
                }

                Text(
                    text = "在家连上局域网后，App 会自动同步电脑的外网地址；出门切换移动网络时自动无感切换。",
                    fontSize = 11.5.sp,
                    color = tokens.secondaryText
                )

                Text("鉴权凭证", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = tokens.secondaryText)
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("访问令牌（加密保存于本机）") },
                    singleLine = true,
                    isError = tokenHasInvalidChars,
                    supportingText = if (tokenHasInvalidChars) {
                        {
                            Text(
                                text = "令牌仅允许输入英文字母、数字及可见 ASCII 符号（不能包含中文、空格或换行）",
                                color = AntigravityColors.DangerRed,
                                fontSize = 11.5.sp
                            )
                        }
                    } else null,
                    visualTransformation = PasswordVisualTransformation(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                // 测试连接按钮与结果
                val shape = RoundedCornerShape(16.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(tokens.cardSurface)
                        .border(0.7.dp, tokens.cardBorder, shape)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp).clickable(enabled = canTestOrSave && !isTesting) {
                                isTesting = true
                                testResults = emptyList()
                                scope.launch {
                                    val probe = HostProfile(
                                        name = "probe",
                                        baseURLString = baseURLString,
                                        remoteURLString = remoteURLString.trim().ifEmpty { null },
                                        useTLS = useTLS
                                    )
                                    val eps = probe.probeEndpoints().distinctBy { it.url }
                                    val results = mutableListOf<ProbeResultRow>()
                                    for (ep in eps) {
                                        val parsedUri = try { URI(ep.url) } catch (_: Exception) { null }
                                        val hostName = parsedUri?.host ?: if (ep.isRemote) "remote" else "lan"
                                        val scheme = parsedUri?.scheme?.uppercase() ?: ""
                                        val label = if (ep.isRemote) "外网 $scheme ($hostName)" else "局域网 $scheme ($hostName)"
                                        val res = appState.testSingleEndpoint(
                                            url = ep.url,
                                            token = token,
                                            timeoutSeconds = if (ep.isRemote) 5.0 else 2.5
                                        )
                                        res.fold(
                                            onSuccess = { (health, ms) ->
                                                val agTip = if (health.antigravityOnline == true) "桌面端在线" else "桌面端未运行"
                                                results.add(ProbeResultRow(label, true, "已连通，延迟 $ms 毫秒（$agTip）"))
                                            },
                                            onFailure = { err ->
                                                results.add(ProbeResultRow(label, false, err.message ?: "连接失败"))
                                            }
                                        )
                                    }
                                    if (results.isEmpty()) {
                                        results.add(ProbeResultRow("地址校验", false, "请输入有效的局域网或外网地址"))
                                    }
                                    testResults = results
                                    isTesting = false
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (isTesting) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = AntigravityColors.BrandBlue)
                        } else {
                            Icon(Icons.Rounded.NetworkCheck, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        }
                        Text(
                            text = if (isTesting) "正在并发测试双通道…" else "测试局域网与外网连接",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (canTestOrSave) MaterialTheme.colorScheme.primary else tokens.tertiaryText
                        )
                    }

                    testResults.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (item.ok) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = if (item.ok) AntigravityColors.OnlineGreen else AntigravityColors.DangerRed,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "${item.label}：${item.message}",
                                fontSize = 12.5.sp,
                                color = if (item.ok) AntigravityColors.OnlineGreen else AntigravityColors.DangerRed
                            )
                        }
                    }
                }
            }
        }
    }
}
