package com.sam.andy.proxyvpn.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.sam.andy.proxyvpn.R
import com.sam.andy.proxyvpn.model.AppFilterConfig
import com.sam.andy.proxyvpn.model.AppFilterMode
import com.sam.andy.proxyvpn.model.ConnectivityCheckResult
import com.sam.andy.proxyvpn.model.ProxyConfigState
import com.sam.andy.proxyvpn.model.ProxyEngineMode
import com.sam.andy.proxyvpn.model.ProxyProfile
import com.sam.andy.proxyvpn.model.ProxyProtocol
import com.sam.andy.proxyvpn.model.VpnConnectionState
import com.sam.andy.proxyvpn.model.VpnRuntimeStatus
import com.sam.andy.proxyvpn.ui.theme.ProxyVpnTheme
import com.sam.andy.proxyvpn.ui.theme.StatusConnectedContainerDark
import com.sam.andy.proxyvpn.ui.theme.StatusConnectedContainerLight
import com.sam.andy.proxyvpn.ui.theme.StatusConnectedDark
import com.sam.andy.proxyvpn.ui.theme.StatusConnectedLight
import com.sam.andy.proxyvpn.ui.theme.StatusWarningContainerDark
import com.sam.andy.proxyvpn.ui.theme.StatusWarningContainerLight
import com.sam.andy.proxyvpn.ui.theme.StatusWarningDark
import com.sam.andy.proxyvpn.ui.theme.StatusWarningLight
import kotlinx.coroutines.delay
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProxyHomeScreen(
    uiState: ProxyUiState,
    onToggleVpn: () -> Unit,
    onSelectProfile: (String) -> Unit,
    onSaveProfile: (ProxyProfile) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onTestProfile: (ProxyProfile) -> Unit,
    onTestDraftEndpoint: suspend (host: String, port: Int, protocol: ProxyProtocol) -> ConnectivityCheckResult,
    onEngineModeChange: (ProxyEngineMode) -> Unit,
    onLoadInstalledApps: () -> Unit,
    onAppFilterModeChange: (AppFilterMode) -> Unit,
    onToggleAppPackage: (String) -> Unit,
    onClearAppSelection: () -> Unit,
    onAppFilterClosed: () -> Unit,
) {
    var showProfileEditor by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<ProxyProfile?>(null) }
    var showAppFilterSheet by remember { mutableStateOf(false) }
    var pendingDeleteProfile by remember { mutableStateOf<ProxyProfile?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "ProxyVpn",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "多环境抓包代理一键开关",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    editingProfile = null
                    showProfileEditor = true
                },
                icon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_add),
                        contentDescription = null,
                    )
                },
                text = { Text("新增配置") },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "hero") {
                ConnectionHeroCard(
                    vpnStatus = uiState.vpnStatus,
                    selectedProfile = uiState.config.selectedProfile,
                    appFilter = uiState.config.appFilter,
                    onToggleVpn = onToggleVpn,
                )
            }

            item(key = "controls") {
                EngineAndFilterCard(
                    engineMode = uiState.config.engineMode,
                    isTunBackendAvailable = uiState.isTunBackendAvailable,
                    appFilter = uiState.config.appFilter,
                    onEngineModeChange = onEngineModeChange,
                    onOpenAppFilter = { showAppFilterSheet = true },
                )
            }

            item(key = "profiles_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "代理配置 (${uiState.config.profiles.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val selected = uiState.config.selectedProfile
                    if (selected != null) {
                        TextButton(onClick = { onTestProfile(selected) }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_speed),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("测试当前配置")
                        }
                    }
                }
            }

            if (uiState.config.profiles.isEmpty()) {
                item(key = "empty") {
                    EmptyProfilesCard(
                        onAddClick = {
                            editingProfile = null
                            showProfileEditor = true
                        },
                    )
                }
            } else {
                items(uiState.config.profiles, key = { it.id }) { profile ->
                    val isSelected = profile.id == uiState.config.selectedProfile?.id
                    val isRunning = uiState.vpnStatus.state == VpnConnectionState.CONNECTED &&
                        uiState.vpnStatus.activeProfile?.id == profile.id
                    ProfileCard(
                        profile = profile,
                        isSelected = isSelected,
                        isRunning = isRunning,
                        checkResult = uiState.connectivityResults[profile.id] ?: ConnectivityCheckResult.Idle,
                        onSelect = { onSelectProfile(profile.id) },
                        onTest = { onTestProfile(profile) },
                        onEdit = {
                            editingProfile = profile
                            showProfileEditor = true
                        },
                        onDelete = { pendingDeleteProfile = profile },
                    )
                }
            }
        }
    }

    if (showProfileEditor) {
        ProfileEditorSheet(
            editingProfile = editingProfile,
            onDismiss = { showProfileEditor = false },
            onSave = { saved ->
                onSaveProfile(saved)
                showProfileEditor = false
            },
            onTestEndpoint = onTestDraftEndpoint,
        )
    }

    if (showAppFilterSheet) {
        AppFilterSheet(
            appFilter = uiState.config.appFilter,
            installedApps = uiState.installedApps,
            isLoadingApps = uiState.isLoadingApps,
            onLoadApps = onLoadInstalledApps,
            onModeChange = onAppFilterModeChange,
            onTogglePackage = onToggleAppPackage,
            onClearSelection = onClearAppSelection,
            onDismiss = {
                showAppFilterSheet = false
                onAppFilterClosed()
            },
        )
    }

    pendingDeleteProfile?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteProfile = null },
            title = { Text("删除配置") },
            text = { Text("确定删除「${target.name}」(${target.endpoint}) 吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteProfile(target.id)
                        pendingDeleteProfile = null
                    },
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteProfile = null }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun ConnectionHeroCard(
    vpnStatus: VpnRuntimeStatus,
    selectedProfile: ProxyProfile?,
    appFilter: AppFilterConfig,
    onToggleVpn: () -> Unit,
) {
    val isDark = isSystemInDarkTheme()
    val connectedColor = if (isDark) StatusConnectedDark else StatusConnectedLight
    val connectedContainer = if (isDark) StatusConnectedContainerDark else StatusConnectedContainerLight
    val warningColor = if (isDark) StatusWarningDark else StatusWarningLight
    val warningContainer = if (isDark) StatusWarningContainerDark else StatusWarningContainerLight

    val targetContainerColor = when (vpnStatus.state) {
        VpnConnectionState.CONNECTED -> connectedContainer
        VpnConnectionState.CONNECTING -> warningContainer
        VpnConnectionState.ERROR -> MaterialTheme.colorScheme.errorContainer
        VpnConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val containerColor by animateColorAsState(targetContainerColor, label = "heroBg")

    val accentColor = when (vpnStatus.state) {
        VpnConnectionState.CONNECTED -> connectedColor
        VpnConnectionState.CONNECTING -> warningColor
        VpnConnectionState.ERROR -> MaterialTheme.colorScheme.error
        VpnConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.primary
    }

    var elapsedSeconds by remember(vpnStatus.connectedSinceMs, vpnStatus.state) {
        mutableLongStateOf(0L)
    }
    LaunchedEffect(vpnStatus.connectedSinceMs, vpnStatus.state) {
        val startMs = vpnStatus.connectedSinceMs
        if (vpnStatus.state == VpnConnectionState.CONNECTED && startMs != null) {
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - startMs) / 1000L).coerceAtLeast(0L)
                delay(1_000L)
            }
        } else {
            elapsedSeconds = 0L
        }
    }

    val displayProfile = vpnStatus.activeProfile ?: selectedProfile

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatusBadge(
                            text = when (vpnStatus.state) {
                                VpnConnectionState.CONNECTED -> "代理运行中 · ${formatDuration(elapsedSeconds)}"
                                VpnConnectionState.CONNECTING -> "正在建立代理..."
                                VpnConnectionState.ERROR -> "启动失败"
                                VpnConnectionState.DISCONNECTED -> "未连接"
                            },
                            color = accentColor,
                        )
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    Text(
                        text = displayProfile?.name ?: "尚未配置代理",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    if (displayProfile != null) {
                        Text(
                            text = "${displayProfile.endpoint}  ·  ${displayProfile.protocol.shortName}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Text(
                            text = "点击右下角「新增配置」添加电脑抓包地址",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                // Big 1-tap Power Toggle Button
                val buttonEnabled = vpnStatus.isActive || selectedProfile != null
                Surface(
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .clickable(enabled = buttonEnabled, onClick = onToggleVpn),
                    shape = CircleShape,
                    color = if (buttonEnabled) accentColor else MaterialTheme.colorScheme.surfaceVariant,
                    shadowElevation = if (buttonEnabled) 4.dp else 0.dp,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (vpnStatus.state == VpnConnectionState.CONNECTING) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                color = Color.White,
                                strokeWidth = 3.dp,
                            )
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.ic_power),
                                contentDescription = if (vpnStatus.isActive) "断开代理" else "开启代理",
                                tint = if (buttonEnabled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(32.dp),
                            )
                        }
                    }
                }
            }

            if (vpnStatus.state == VpnConnectionState.CONNECTED) {
                val bridgeNote = vpnStatus.localBridgePort?.let { " · 本地 SOCKS5 桥接 :$it" }.orEmpty()
                Text(
                    text = "${vpnStatus.engineMode.displayName}$bridgeNote · 分流：${appFilter.summaryText()}",
                    style = MaterialTheme.typography.labelMedium,
                    color = accentColor,
                )
            }

            if (vpnStatus.state == VpnConnectionState.ERROR && !vpnStatus.errorMessage.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                ) {
                    Text(
                        text = vpnStatus.errorMessage,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun EngineAndFilterCard(
    engineMode: ProxyEngineMode,
    isTunBackendAvailable: Boolean,
    appFilter: AppFilterConfig,
    onEngineModeChange: (ProxyEngineMode) -> Unit,
    onOpenAppFilter: () -> Unit,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "转发引擎模式",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ProxyEngineMode.entries.forEach { mode ->
                        val suffix = if (mode == ProxyEngineMode.TUN_FORWARD && !isTunBackendAvailable) {
                            " (预留)"
                        } else {
                            ""
                        }
                        FilterChip(
                            selected = engineMode == mode,
                            onClick = { onEngineModeChange(mode) },
                            label = { Text("${mode.displayName}$suffix") },
                        )
                    }
                }
                Text(
                    text = engineMode.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenAppFilter)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(
                        modifier = Modifier.size(36.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(R.drawable.ic_apps),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "按 App 分流",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = appFilter.summaryText(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                TextButton(onClick = onOpenAppFilter) {
                    Text("设置")
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Text(
                    text = "提示：可在系统下拉控制中心添加「抓包代理」快捷磁贴，无需打开 App 一键开关。",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ProfileCard(
    profile: ProxyProfile,
    isSelected: Boolean,
    isRunning: Boolean,
    checkResult: ConnectivityCheckResult,
    onSelect: () -> Unit,
    onTest: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val isDark = isSystemInDarkTheme()
    val connectedColor = if (isDark) StatusConnectedDark else StatusConnectedLight
    val border = when {
        isRunning -> BorderStroke(1.5.dp, connectedColor)
        isSelected -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    OutlinedCard(
        onClick = onSelect,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        border = border,
        colors = CardDefaults.outlinedCardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.18f)
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = isSelected,
                    onClick = onSelect,
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = profile.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        ProtocolChip(protocol = profile.protocol)
                        if (isRunning) {
                            StatusBadge(text = "运行中", color = connectedColor)
                        }
                    }

                    Text(
                        text = profile.endpoint,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (profile.note.isNotBlank()) {
                        Text(
                            text = profile.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (checkResult != ConnectivityCheckResult.Idle) {
                ConnectivityResultBanner(
                    result = checkResult,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onTest,
                    enabled = checkResult != ConnectivityCheckResult.Checking,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_speed),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("测速")
                }

                IconButton(onClick = onEdit) {
                    Icon(
                        painter = painterResource(R.drawable.ic_edit),
                        contentDescription = "编辑 ${profile.name}",
                        modifier = Modifier.size(20.dp),
                    )
                }

                IconButton(onClick = onDelete) {
                    Icon(
                        painter = painterResource(R.drawable.ic_delete),
                        contentDescription = "删除 ${profile.name}",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyProfilesCard(onAddClick: () -> Unit) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "还没有保存代理配置",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "把常用的 Mac mini、MacBook Pro 或测试环境 IP:Port 存下来，以后一键切换抓包。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = onAddClick) {
                Text("立即新增")
            }
        }
    }
}

@Composable
private fun ProtocolChip(protocol: ProxyProtocol) {
    val bg = if (protocol == ProxyProtocol.HTTP) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.tertiaryContainer
    }
    val fg = if (protocol == ProxyProtocol.HTTP) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onTertiaryContainer
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = bg,
    ) {
        Text(
            text = protocol.shortName,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun StatusBadge(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.14f),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

@Preview(showBackground = true)
@Composable
private fun ProxyHomeScreenPreview() {
    val sampleProfiles = listOf(
        ProxyProfile(
            id = "1",
            name = "MacBook Pro · Proxyman",
            host = "192.168.1.102",
            port = 9090,
            protocol = ProxyProtocol.HTTP,
            note = "公司工位主力机",
        ),
        ProxyProfile(
            id = "2",
            name = "Mac mini · SOCKS5",
            host = "192.168.1.200",
            port = 1080,
            protocol = ProxyProtocol.SOCKS5,
            note = "家里调试机",
        ),
    )
    ProxyVpnTheme {
        ProxyHomeScreen(
            uiState = ProxyUiState(
                config = ProxyConfigState(
                    profiles = sampleProfiles,
                    selectedProfileId = "1",
                    engineMode = ProxyEngineMode.SYSTEM_PROXY,
                    appFilter = AppFilterConfig(
                        mode = AppFilterMode.ALLOW_LIST,
                        selectedPackages = setOf("com.example.debugapp", "com.android.chrome"),
                    ),
                ),
                vpnStatus = VpnRuntimeStatus(
                    state = VpnConnectionState.CONNECTED,
                    activeProfile = sampleProfiles.first(),
                    engineMode = ProxyEngineMode.SYSTEM_PROXY,
                    connectedSinceMs = System.currentTimeMillis() - 125_000L,
                ),
                connectivityResults = mapOf(
                    "1" to ConnectivityCheckResult.Reachable(9, "TCP 可达"),
                ),
            ),
            onToggleVpn = {},
            onSelectProfile = {},
            onSaveProfile = {},
            onDeleteProfile = {},
            onTestProfile = {},
            onTestDraftEndpoint = { _, _, _ -> ConnectivityCheckResult.Idle },
            onEngineModeChange = {},
            onLoadInstalledApps = {},
            onAppFilterModeChange = {},
            onToggleAppPackage = {},
            onClearAppSelection = {},
            onAppFilterClosed = {},
        )
    }
}
