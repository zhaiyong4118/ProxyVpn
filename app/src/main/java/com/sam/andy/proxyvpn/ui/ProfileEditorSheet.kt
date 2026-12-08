package com.sam.andy.proxyvpn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.sam.andy.proxyvpn.R
import com.sam.andy.proxyvpn.model.ConnectivityCheckResult
import com.sam.andy.proxyvpn.model.ProxyConfigState
import com.sam.andy.proxyvpn.model.ProxyProfile
import com.sam.andy.proxyvpn.model.ProxyProtocol
import com.sam.andy.proxyvpn.model.VpnConnectionState
import com.sam.andy.proxyvpn.model.VpnRuntimeStatus
import com.sam.andy.proxyvpn.ui.theme.ProxyVpnTheme
import com.sam.andy.proxyvpn.ui.theme.StatusConnectedContainerDark
import com.sam.andy.proxyvpn.ui.theme.StatusConnectedContainerLight
import com.sam.andy.proxyvpn.ui.theme.StatusConnectedDark
import com.sam.andy.proxyvpn.ui.theme.StatusConnectedLight
import com.sam.andy.proxyvpn.vpn.ForwardTargetMatcher
import com.sam.andy.proxyvpn.vpn.TunRoutePlan

private data class QuickToolPreset(
    val label: String,
    val defaultName: String,
    val port: Int,
    val protocol: ProxyProtocol,
)

private val QUICK_PRESETS = listOf(
    QuickToolPreset("Proxyman :9090", "Proxyman", 9090, ProxyProtocol.HTTP),
    QuickToolPreset("Charles :8888", "Charles", 8888, ProxyProtocol.HTTP),
    QuickToolPreset("Whistle :8899", "Whistle", 8899, ProxyProtocol.HTTP),
    QuickToolPreset("SOCKS5 :1080", "SOCKS5 代理", 1080, ProxyProtocol.SOCKS5),
    QuickToolPreset("TCP 透传 :9000", "TCP 透传", 9000, ProxyProtocol.RAW_TCP),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileEditorSheet(
    editingProfile: ProxyProfile?,
    testResult: ConnectivityCheckResult,
    onEvent: (ProxyEvent) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = { onEvent(ProxyEvent.DismissProfileEditor) },
        sheetState = sheetState,
    ) {
        ProfileEditorSheetContent(
            editingProfile = editingProfile,
            testResult = testResult,
            onEvent = onEvent,
        )
    }
}

@Composable
private fun ProfileEditorSheetContent(
    editingProfile: ProxyProfile?,
    testResult: ConnectivityCheckResult,
    onEvent: (ProxyEvent) -> Unit,
) {
    var name by remember(editingProfile) { mutableStateOf(editingProfile?.name.orEmpty()) }
    var host by remember(editingProfile) { mutableStateOf(editingProfile?.host.orEmpty()) }
    var portText by remember(editingProfile) {
        mutableStateOf(editingProfile?.port?.toString() ?: "9090")
    }
    var protocol by remember(editingProfile) {
        mutableStateOf(editingProfile?.protocol ?: ProxyProtocol.HTTP)
    }
    var bypassText by remember(editingProfile) {
        mutableStateOf(
            (editingProfile?.bypassHosts ?: ProxyProfile.DEFAULT_BYPASS_HOSTS).joinToString(", ")
        )
    }
    var forwardTargetsText by remember(editingProfile) {
        mutableStateOf(editingProfile?.forwardTargets.orEmpty().joinToString(", "))
    }
    var hostError by remember { mutableStateOf<String?>(null) }
    var portError by remember { mutableStateOf<String?>(null) }
    var targetError by remember { mutableStateOf<String?>(null) }

    fun validateEndpoint(): Pair<String, Int>? {
        val trimmedHost = host.trim()
        val parsedPort = portText.trim().toIntOrNull()
        hostError = if (trimmedHost.isEmpty()) "请输入代理主机 IP 或域名" else null
        portError = if (parsedPort == null || parsedPort !in 1..65535) "端口需在 1-65535 之间" else null
        return if (hostError == null && portError == null && parsedPort != null) {
            trimmedHost to parsedPort
        } else {
            null
        }
    }

    fun validateForwardTargets(): List<String>? {
        val targets = ForwardTargetMatcher.splitRawInput(forwardTargetsText)
        if (protocol != ProxyProtocol.RAW_TCP) {
            targetError = null
            return targets
        }
        val invalid = ForwardTargetMatcher.findInvalidRules(targets)
        return if (invalid.isNotEmpty()) {
            targetError = "无效规则: ${invalid.joinToString(", ")}（示例: 192.168.4.1:2018 或 *:2018）"
            null
        } else {
            targetError = null
            targets
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .consumeUpwardSheetOverscroll()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .navigationBarsPadding()
            .imePadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
            Text(
                text = if (editingProfile == null) "新增代理配置" else "编辑代理配置",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )

            // Quick presets for popular desktop debugging tools
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "常用抓包端口预设",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QUICK_PRESETS.forEach { preset ->
                        AssistChip(
                            onClick = {
                                portText = preset.port.toString()
                                protocol = preset.protocol
                                if (name.isBlank()) {
                                    name = preset.defaultName
                                }
                                portError = null
                                onEvent(ProxyEvent.ResetDraftTestResult)
                            },
                            label = { Text(preset.label) },
                        )
                    }
                }
            }

            // Protocol selector
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ProxyProtocol.entries.forEach { item ->
                    FilterChip(
                        selected = protocol == item,
                        onClick = {
                            protocol = item
                            onEvent(ProxyEvent.ResetDraftTestResult)
                        },
                        label = { Text(item.displayName) },
                    )
                }
            }

            if (protocol == ProxyProtocol.RAW_TCP) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                ) {
                    Text(
                        text = "纯 TCP 透传：不发送 HTTP / SOCKS5 握手头，直接转发原始字节流（需配合「TUN 接管」模式）。填写下方拦截目标后，仅命中目标重定向到此端口，其他 HTTP/HTTPS 流量不受影响。",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("配置名称（如：Mac mini · 公司）") },
                singleLine = true,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                OutlinedTextField(
                    value = host,
                    onValueChange = {
                        host = it
                        hostError = null
                        onEvent(ProxyEvent.ResetDraftTestResult)
                    },
                    modifier = Modifier.weight(1.7f),
                    label = { Text("代理 IP / 域名") },
                    placeholder = { Text("192.168.1.100") },
                    isError = hostError != null,
                    supportingText = hostError?.let { msg -> { Text(msg) } },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                    singleLine = true,
                )

                OutlinedTextField(
                    value = portText,
                    onValueChange = { input ->
                        portText = input.filter { it.isDigit() }.take(5)
                        portError = null
                        onEvent(ProxyEvent.ResetDraftTestResult)
                    },
                    modifier = Modifier.weight(1f),
                    label = { Text("端口") },
                    placeholder = { Text("9090") },
                    isError = portError != null,
                    supportingText = portError?.let { msg -> { Text(msg) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                    singleLine = true,
                )
            }

            if (protocol == ProxyProtocol.RAW_TCP) {
                val rawTargets = remember(forwardTargetsText) {
                    ForwardTargetMatcher.splitRawInput(forwardTargetsText)
                }
                val invalidPreview = remember(rawTargets) {
                    ForwardTargetMatcher.findInvalidRules(rawTargets)
                }
                val routePlanPreview = remember(rawTargets, invalidPreview) {
                    if (invalidPreview.isEmpty()) {
                        ForwardTargetMatcher.buildTunRoutePlan(ForwardTargetMatcher.parseRules(rawTargets))
                    } else {
                        null
                    }
                }
                val helperText = when {
                    targetError != null -> targetError!!
                    rawTargets.isEmpty() -> "留空会转发全部 TCP；建议填目标如 192.168.4.1:2018、192.168.1.0/24:2018 或 *:2018"
                    invalidPreview.isNotEmpty() -> "规则格式无效: ${invalidPreview.first()}（示例: 192.168.4.1:2018 或 *:2018）"
                    routePlanPreview is TunRoutePlan.SpecificIpv4Only ->
                        "精准路由模式：仅目标 IP 进入 VPN，App 其他 HTTP/HTTPS 流量零损耗直连"
                    else ->
                        "规则过滤模式：仅命中规则的连接转至此端口，其余连接原样直连"
                }

                OutlinedTextField(
                    value = forwardTargetsText,
                    onValueChange = {
                        forwardTargetsText = it
                        targetError = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("拦截转发目标（逗号分隔）") },
                    placeholder = { Text("192.168.4.1:2018, *:2018") },
                    isError = targetError != null || invalidPreview.isNotEmpty(),
                    supportingText = { Text(helperText) },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    singleLine = true,
                )
            } else {
                OutlinedTextField(
                    value = bypassText,
                    onValueChange = { bypassText = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("绕过域名 / IP（逗号分隔）") },
                    placeholder = { Text("localhost, 127.0.0.1") },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    singleLine = true,
                )
            }

            // Inline connectivity feedback
            if (testResult != ConnectivityCheckResult.Idle) {
                ConnectivityResultBanner(result = testResult)
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        val valid = validateEndpoint() ?: return@OutlinedButton
                        onEvent(ProxyEvent.TestDraftEndpoint(valid.first, valid.second, protocol))
                    },
                    modifier = Modifier.weight(1f),
                    enabled = testResult != ConnectivityCheckResult.Checking,
                ) {
                    if (testResult == ConnectivityCheckResult.Checking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.ic_speed),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("测试连通性")
                }

                Button(
                    onClick = {
                        val valid = validateEndpoint() ?: return@Button
                        val validatedTargets = validateForwardTargets() ?: return@Button
                        val bypassList = bypassText
                            .split(",", "，", " ")
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .ifEmpty { ProxyProfile.DEFAULT_BYPASS_HOSTS }
                        val profile = if (editingProfile != null) {
                            editingProfile.copy(
                                name = name.trim().ifEmpty { "${valid.first}:${valid.second}" },
                                host = valid.first,
                                port = valid.second,
                                protocol = protocol,
                                bypassHosts = bypassList,
                                forwardTargets = validatedTargets,
                            )
                        } else {
                            ProxyProfile(
                                name = name.trim().ifEmpty { "${valid.first}:${valid.second}" },
                                host = valid.first,
                                port = valid.second,
                                protocol = protocol,
                                bypassHosts = bypassList,
                                forwardTargets = validatedTargets,
                            )
                        }
                        onEvent(ProxyEvent.SaveProfile(profile))
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("保存配置")
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Preview(showBackground = true)
@Composable
private fun ProfileEditorSheetPreview() {
    val sampleProfile = ProxyProfile(
        id = "2",
        name = "MacBook Pro · Proxyman",
        host = "192.168.1.102",
        port = 9090,
        protocol = ProxyProtocol.HTTP,
        bypassHosts = listOf("localhost", "127.0.0.1"),
    )
    ProxyVpnTheme {
        Box(modifier = Modifier.fillMaxSize()) {
            ProxyHomeScreen(
                uiState = ProxyUiState(
                    config = ProxyConfigState(
                        profiles = listOf(sampleProfile),
                        selectedProfileId = sampleProfile.id,
                    ),
                    vpnStatus = VpnRuntimeStatus(state = VpnConnectionState.DISCONNECTED),
                ),
                onEvent = {},
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.32f)),
            )
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 1.dp,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    BottomSheetDefaults.DragHandle()
                    ProfileEditorSheetContent(
                        editingProfile = sampleProfile,
                        testResult = ConnectivityCheckResult.Reachable(9, "HTTP 代理可用"),
                        onEvent = {},
                    )
                }
            }
        }
    }
}

@Composable
internal fun ConnectivityResultBanner(
    result: ConnectivityCheckResult,
    modifier: Modifier = Modifier,
) {
    val isDark = isSystemInDarkTheme()
    when (result) {
        ConnectivityCheckResult.Idle -> Unit
        ConnectivityCheckResult.Checking -> {
            Surface(
                modifier = modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    Text(
                        text = "正在检测代理连通性...",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        is ConnectivityCheckResult.Reachable -> {
            val container = if (isDark) StatusConnectedContainerDark else StatusConnectedContainerLight
            val content = if (isDark) StatusConnectedDark else StatusConnectedLight
            Surface(
                modifier = modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = container,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_check_network),
                        contentDescription = null,
                        tint = content,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "${result.detail} · ${result.latencyMs} ms",
                        style = MaterialTheme.typography.bodySmall,
                        color = content,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }

        is ConnectivityCheckResult.Unreachable -> {
            Surface(
                modifier = modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Text(
                    text = result.reason,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}
