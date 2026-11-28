package com.sam.andy.proxyvpn.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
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
import com.sam.andy.proxyvpn.ui.theme.HeroConnectedLiveDot
import com.sam.andy.proxyvpn.ui.theme.HeroConnectedSurfaceDark
import com.sam.andy.proxyvpn.ui.theme.HeroConnectedSurfaceLight
import com.sam.andy.proxyvpn.ui.theme.ProxyVpnTheme
import com.sam.andy.proxyvpn.ui.theme.StatusConnectedDark
import com.sam.andy.proxyvpn.ui.theme.StatusConnectedLight
import com.sam.andy.proxyvpn.ui.theme.StatusWarningContainerDark
import com.sam.andy.proxyvpn.ui.theme.StatusWarningContainerLight
import com.sam.andy.proxyvpn.ui.theme.StatusWarningDark
import com.sam.andy.proxyvpn.ui.theme.StatusWarningLight
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProxyHomeScreen(
    uiState: ProxyUiState,
    onEvent: (ProxyEvent) -> Unit,
) {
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
                actions = {
                    TopBarStatusPill(
                        state = uiState.vpnStatus.state,
                        modifier = Modifier.padding(end = 4.dp),
                    )
                    IconButton(onClick = { onEvent(ProxyEvent.OpenSettings) }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_settings),
                            contentDescription = "转发与分流设置",
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                shape = CircleShape,
                onClick = { onEvent(ProxyEvent.OpenAddProfileEditor) },
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_add),
                    contentDescription = null,
                )
            }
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
                    engineMode = uiState.config.engineMode,
                    appFilter = uiState.config.appFilter,
                    onEvent = onEvent,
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
                        TextButton(onClick = { onEvent(ProxyEvent.TestProfileConnectivity(selected)) }) {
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
                    EmptyProfilesCard(onEvent = onEvent)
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
                        onEvent = onEvent,
                    )
                }
            }
        }
    }

    if (uiState.isProfileEditorVisible) {
        ProfileEditorSheet(
            editingProfile = uiState.editingProfile,
            testResult = uiState.draftConnectivityResult,
            onEvent = onEvent,
        )
    }

    if (uiState.isSettingsVisible) {
        ProxySettingsSheet(
            engineMode = uiState.config.engineMode,
            isTunBackendAvailable = uiState.isTunBackendAvailable,
            appFilter = uiState.config.appFilter,
            onEvent = onEvent,
        )
    }

    if (uiState.isAppFilterVisible) {
        AppFilterSheet(
            appFilter = uiState.config.appFilter,
            installedApps = uiState.installedApps,
            isLoadingApps = uiState.isLoadingApps,
            onEvent = onEvent,
        )
    }

    uiState.pendingDeleteProfile?.let { target ->
        AlertDialog(
            onDismissRequest = { onEvent(ProxyEvent.DismissDeleteDialog) },
            title = { Text("删除配置") },
            text = { Text("确定删除「${target.name}」(${target.endpoint}) 吗？") },
            confirmButton = {
                TextButton(onClick = { onEvent(ProxyEvent.ConfirmDeleteProfile) }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { onEvent(ProxyEvent.DismissDeleteDialog) }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun TopBarStatusPill(
    state: VpnConnectionState,
    modifier: Modifier = Modifier,
) {
    val isDark = isSystemInDarkTheme()
    val connectedSurface = if (isDark) HeroConnectedSurfaceDark else HeroConnectedSurfaceLight
    val warningColor = if (isDark) StatusWarningDark else StatusWarningLight
    val warningContainer = if (isDark) StatusWarningContainerDark else StatusWarningContainerLight

    val containerColor: Color
    val contentColor: Color
    val dotColor: Color
    val label: String
    val border: BorderStroke?

    when (state) {
        VpnConnectionState.CONNECTED -> {
            containerColor = connectedSurface
            contentColor = Color.White
            dotColor = HeroConnectedLiveDot
            label = "已启动"
            border = null
        }

        VpnConnectionState.CONNECTING -> {
            containerColor = warningContainer
            contentColor = warningColor
            dotColor = warningColor
            label = "启动中"
            border = null
        }

        VpnConnectionState.ERROR -> {
            containerColor = MaterialTheme.colorScheme.errorContainer
            contentColor = MaterialTheme.colorScheme.onErrorContainer
            dotColor = MaterialTheme.colorScheme.error
            label = "启动失败"
            border = null
        }

        VpnConnectionState.DISCONNECTED -> {
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
            dotColor = MaterialTheme.colorScheme.outline
            label = "未启动"
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        }
    }

    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor,
        border = border,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun ConnectionHeroCard(
    vpnStatus: VpnRuntimeStatus,
    selectedProfile: ProxyProfile?,
    engineMode: ProxyEngineMode,
    appFilter: AppFilterConfig,
    onEvent: (ProxyEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = isSystemInDarkTheme()
    val connectedSurface = if (isDark) HeroConnectedSurfaceDark else HeroConnectedSurfaceLight
    val warningColor = if (isDark) StatusWarningDark else StatusWarningLight
    val warningContainer = if (isDark) StatusWarningContainerDark else StatusWarningContainerLight
    val isConnected = vpnStatus.state == VpnConnectionState.CONNECTED

    val targetContainerColor = when (vpnStatus.state) {
        VpnConnectionState.CONNECTED -> connectedSurface
        VpnConnectionState.CONNECTING -> warningContainer
        VpnConnectionState.ERROR -> MaterialTheme.colorScheme.errorContainer
        VpnConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val containerColor by animateColorAsState(targetContainerColor, label = "heroBg")

    val borderStroke = when (vpnStatus.state) {
        VpnConnectionState.CONNECTED -> null
        VpnConnectionState.CONNECTING -> BorderStroke(1.5.dp, warningColor.copy(alpha = 0.45f))
        VpnConnectionState.ERROR -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f))
        VpnConnectionState.DISCONNECTED -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    val titleColor = when (vpnStatus.state) {
        VpnConnectionState.CONNECTED -> Color.White
        VpnConnectionState.ERROR -> MaterialTheme.colorScheme.onErrorContainer
        VpnConnectionState.CONNECTING, VpnConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.onSurface
    }
    val subtitleColor = when (vpnStatus.state) {
        VpnConnectionState.CONNECTED -> Color.White.copy(alpha = 0.86f)
        VpnConnectionState.ERROR -> MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
        VpnConnectionState.CONNECTING, VpnConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    var elapsedSeconds by remember(vpnStatus.connectedSinceMs, vpnStatus.state) {
        mutableLongStateOf(0L)
    }
    LaunchedEffect(vpnStatus.connectedSinceMs, vpnStatus.state) {
        val startMs = vpnStatus.connectedSinceMs
        if (vpnStatus.state == VpnConnectionState.CONNECTED && startMs != null) {
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - startMs) / 1000L).coerceAtLeast(0L)
                delay(1.seconds)
            }
        } else {
            elapsedSeconds = 0L
        }
    }

    val displayProfile = vpnStatus.activeProfile ?: selectedProfile

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        border = borderStroke,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(
            defaultElevation = if (isConnected) 6.dp else 0.dp,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HeroStateChip(
                        state = vpnStatus.state,
                        elapsedSeconds = elapsedSeconds,
                        warningColor = warningColor,
                    )

                    Text(
                        text = when (vpnStatus.state) {
                            VpnConnectionState.CONNECTED -> "代理已开启"
                            VpnConnectionState.CONNECTING -> "正在开启代理..."
                            VpnConnectionState.ERROR -> "代理启动失败"
                            VpnConnectionState.DISCONNECTED -> "代理未启动"
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = titleColor,
                    )

                    if (displayProfile != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = displayProfile.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = titleColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${displayProfile.endpoint}  ·  ${displayProfile.protocol.shortName}",
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                color = subtitleColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        Text(
                            text = "点击右下角「新增配置」添加电脑抓包地址",
                            style = MaterialTheme.typography.bodySmall,
                            color = subtitleColor,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                HeroPowerButton(
                    state = vpnStatus.state,
                    enabled = vpnStatus.isActive || selectedProfile != null,
                    connectedSurface = connectedSurface,
                    warningColor = warningColor,
                    onClick = { onEvent(ProxyEvent.ToggleVpn) },
                )
            }

            val targetBannerColor = when (vpnStatus.state) {
                VpnConnectionState.CONNECTED -> Color.White.copy(alpha = 0.14f)
                VpnConnectionState.CONNECTING -> warningColor.copy(alpha = 0.14f)
                VpnConnectionState.ERROR -> MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)
                VpnConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.surfaceContainerHighest
            }
            val bannerColor by animateColorAsState(targetBannerColor, label = "heroBannerBg")
            val bannerTextColor = when (vpnStatus.state) {
                VpnConnectionState.CONNECTED -> Color.White
                VpnConnectionState.CONNECTING -> warningColor
                VpnConnectionState.ERROR -> MaterialTheme.colorScheme.error
                VpnConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            val bannerText = when (vpnStatus.state) {
                VpnConnectionState.CONNECTED -> {
                    val bridgeNote = vpnStatus.localBridgePort?.let { " · 本地 SOCKS5 桥接 :$it" }.orEmpty()
                    "${vpnStatus.engineMode.displayName}$bridgeNote · 分流：${appFilter.summaryText()}"
                }

                VpnConnectionState.CONNECTING ->
                    "${vpnStatus.engineMode.displayName} · 分流：${appFilter.summaryText()}"

                VpnConnectionState.ERROR ->
                    vpnStatus.errorMessage?.takeIf { it.isNotBlank() } ?: "代理启动失败，请检查配置后重试"

                VpnConnectionState.DISCONNECTED ->
                    "${engineMode.displayName} · 分流：${appFilter.summaryText()}"
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = bannerColor,
            ) {
                Text(
                    text = bannerText,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = bannerTextColor,
                    maxLines = if (vpnStatus.state == VpnConnectionState.ERROR) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun HeroStateChip(
    state: VpnConnectionState,
    elapsedSeconds: Long,
    warningColor: Color,
    modifier: Modifier = Modifier,
) {
    val bgColor: Color
    val fgColor: Color
    val dotColor: Color
    val text: String

    when (state) {
        VpnConnectionState.CONNECTED -> {
            bgColor = Color.White.copy(alpha = 0.18f)
            fgColor = Color.White
            dotColor = HeroConnectedLiveDot
            text = "运行中 · ${formatDuration(elapsedSeconds)}"
        }

        VpnConnectionState.CONNECTING -> {
            bgColor = warningColor.copy(alpha = 0.16f)
            fgColor = warningColor
            dotColor = warningColor
            text = "连接中"
        }

        VpnConnectionState.ERROR -> {
            bgColor = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
            fgColor = MaterialTheme.colorScheme.error
            dotColor = MaterialTheme.colorScheme.error
            text = "连接异常"
        }

        VpnConnectionState.DISCONNECTED -> {
            bgColor = MaterialTheme.colorScheme.surfaceContainerHighest
            fgColor = MaterialTheme.colorScheme.onSurfaceVariant
            dotColor = MaterialTheme.colorScheme.outline
            text = "已停止 · 直连网络"
        }
    }

    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = bgColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = fgColor,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun HeroPowerButton(
    state: VpnConnectionState,
    enabled: Boolean,
    connectedSurface: Color,
    warningColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isConnected = state == VpnConnectionState.CONNECTED
    val isConnecting = state == VpnConnectionState.CONNECTING

    val buttonContainerColor = when {
        !enabled -> MaterialTheme.colorScheme.surfaceVariant
        isConnected -> Color.White
        isConnecting -> warningColor
        state == VpnConnectionState.ERROR -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.surface
    }
    val iconTint = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
        isConnected -> connectedSurface
        isConnecting -> Color.White
        state == VpnConnectionState.ERROR -> MaterialTheme.colorScheme.onError
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val buttonBorder = when {
        isConnected -> null
        !enabled -> null
        state == VpnConnectionState.DISCONNECTED -> BorderStroke(2.dp, MaterialTheme.colorScheme.outline)
        else -> null
    }
    val captionText = when {
        isConnected -> "点击断开"
        isConnecting -> "连接中"
        else -> "点击开启"
    }
    val captionColor = if (isConnected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(76.dp)
                .clip(CircleShape)
                .background(if (isConnected) Color.White.copy(alpha = 0.22f) else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .clickable(enabled = enabled, onClick = onClick),
                shape = CircleShape,
                color = buttonContainerColor,
                border = buttonBorder,
                shadowElevation = if (isConnected) 4.dp else 0.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isConnecting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(26.dp),
                            color = Color.White,
                            strokeWidth = 3.dp,
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.ic_power),
                            contentDescription = captionText,
                            tint = iconTint,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
            }
        }

        Text(
            text = captionText,
            style = MaterialTheme.typography.labelMedium,
            color = captionColor,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProxySettingsSheet(
    engineMode: ProxyEngineMode,
    isTunBackendAvailable: Boolean,
    appFilter: AppFilterConfig,
    onEvent: (ProxyEvent) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = { onEvent(ProxyEvent.DismissSettings) },
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "高级设置",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                TextButton(onClick = { onEvent(ProxyEvent.DismissSettings) }) {
                    Text("完成")
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "转发引擎模式",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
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
                            onClick = { onEvent(ProxyEvent.ChangeEngineMode(mode)) },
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
                    .clickable { onEvent(ProxyEvent.OpenAppFilter) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(
                        modifier = Modifier.size(40.dp),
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

                TextButton(onClick = { onEvent(ProxyEvent.OpenAppFilter) }) {
                    Text("配置")
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Text(
                    text = "提示：可在系统下拉控制中心添加「抓包代理」快捷磁贴，无需打开 App 一键开关。",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodySmall,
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
    onEvent: (ProxyEvent) -> Unit,
) {
    val isDark = isSystemInDarkTheme()
    val connectedColor = if (isDark) StatusConnectedDark else StatusConnectedLight
    val border = when {
        isRunning -> BorderStroke(5.dp, connectedColor)
        isSelected -> BorderStroke(3.dp, MaterialTheme.colorScheme.primary)
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    OutlinedCard(
        onClick = { onEvent(ProxyEvent.SelectProfile(profile.id)) },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        border = border,
        colors = CardDefaults.outlinedCardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = profile.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (isRunning) StatusBadge(text = "运行中", color = connectedColor)
                        Image(
                            painter = painterResource(R.drawable.ic_edit),
                            contentDescription = "编辑 ${profile.name}",
                            colorFilter = ColorFilter.tint(Color.Black),
                            modifier = Modifier
                                .padding(horizontal = 8.dp)
                                .size(20.dp)
                                .clickable(null, null) {
                                    onEvent(ProxyEvent.OpenEditProfileEditor(profile))
                                },
                        )

                        Image(
                            painter = painterResource(R.drawable.ic_delete),
                            contentDescription = "删除 ${profile.name}",
                            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.error),
                            modifier = Modifier
                                .padding(horizontal = 8.dp)
                                .size(20.dp)
                                .clickable(null, null) {
                                    onEvent(ProxyEvent.RequestDeleteProfile(profile))
                                },
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ProtocolChip(protocol = profile.protocol)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = profile.endpoint,
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.weight(1F))
                        TextButton(
                            onClick = { onEvent(ProxyEvent.TestProfileConnectivity(profile)) },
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
                    }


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
                ConnectivityResultBanner(result = checkResult)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
            }
        }
    }
}

@Composable
private fun EmptyProfilesCard(onEvent: (ProxyEvent) -> Unit) {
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
            TextButton(onClick = { onEvent(ProxyEvent.OpenAddProfileEditor) }) {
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
                    "1" to ConnectivityCheckResult.Reachable(9, "HTTP 代理可用"),
                ),
            ),
            onEvent = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ProxyHomeScreenDisconnectedPreview() {
    val sampleProfiles = listOf(
        ProxyProfile(
            id = "1",
            name = "MacBook Pro · Proxyman",
            host = "192.168.1.102",
            port = 9090,
            protocol = ProxyProtocol.HTTP,
            note = "公司工位主力机",
        ),
    )
    ProxyVpnTheme {
        ProxyHomeScreen(
            uiState = ProxyUiState(
                config = ProxyConfigState(
                    profiles = sampleProfiles,
                    selectedProfileId = "1",
                    engineMode = ProxyEngineMode.SYSTEM_PROXY,
                    appFilter = AppFilterConfig(),
                ),
                vpnStatus = VpnRuntimeStatus(state = VpnConnectionState.DISCONNECTED),
            ),
            onEvent = {},
        )
    }
}
