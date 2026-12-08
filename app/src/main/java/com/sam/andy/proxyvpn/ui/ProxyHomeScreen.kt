package com.sam.andy.proxyvpn.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.sam.andy.proxyvpn.R
import com.sam.andy.proxyvpn.model.AppFilterConfig
import com.sam.andy.proxyvpn.model.AppFilterMode
import com.sam.andy.proxyvpn.model.ConnectivityCheckResult
import com.sam.andy.proxyvpn.model.LanTransport
import com.sam.andy.proxyvpn.model.LocalLanIpInfo
import com.sam.andy.proxyvpn.model.ProxyConfigState
import com.sam.andy.proxyvpn.model.ProxyEngineMode
import com.sam.andy.proxyvpn.model.ProxyProfile
import com.sam.andy.proxyvpn.model.ProxyProtocol
import com.sam.andy.proxyvpn.model.VpnConnectionState
import com.sam.andy.proxyvpn.model.VpnRuntimeStatus
import com.sam.andy.proxyvpn.ui.theme.ActionCapsuleContainerDark
import com.sam.andy.proxyvpn.ui.theme.ActionCapsuleContainerLight
import com.sam.andy.proxyvpn.ui.theme.ActionCapsuleContentDark
import com.sam.andy.proxyvpn.ui.theme.ActionCapsuleContentLight
import com.sam.andy.proxyvpn.ui.theme.HeroConnectedLiveDot
import com.sam.andy.proxyvpn.ui.theme.HeroConnectedSurfaceDark
import com.sam.andy.proxyvpn.ui.theme.HeroConnectedSurfaceLight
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
                    TopBarTitleWithLanIp(lanIp = uiState.localLanIp)
                },
                actions = {
                    TopBarStatusPill(state = uiState.vpnStatus.state, modifier = Modifier.padding(end = 12.dp))
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        bottomBar = {
            if (uiState.config.profiles.isNotEmpty()) {
                val isDark = isSystemInDarkTheme()
                val capsuleBg = if (isDark) ActionCapsuleContainerDark else ActionCapsuleContainerLight
                val capsuleFg = if (isDark) ActionCapsuleContentDark else ActionCapsuleContentLight
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Button(
                            onClick = { onEvent(ProxyEvent.TestAllProfiles) },
                            enabled = !uiState.isTestingAll,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = capsuleBg,
                                contentColor = capsuleFg,
                                disabledContainerColor = capsuleBg.copy(alpha = 0.55f),
                                disabledContentColor = capsuleFg.copy(alpha = 0.85f),
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                                .height(48.dp),
                        ) {
                            if (uiState.isTestingAll) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = capsuleFg,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("测试中...")
                            } else {
                                Icon(
                                    painter = painterResource(R.drawable.ic_speed),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("测试全部")
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        val listState = rememberLazyListState()
        val dragDropState = rememberProfileDragDropState(
            lazyListState = listState,
            items = uiState.config.profiles,
            onCommitOrder = { orderedIds -> onEvent(ProxyEvent.ReorderProfiles(orderedIds)) },
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ConnectionHeroCard(
                    vpnStatus = uiState.vpnStatus,
                    hasSelectedProfile = uiState.config.selectedProfile != null,
                    onEvent = onEvent,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )

                EngineAndFilterQuickBar(
                    engineMode = uiState.config.engineMode,
                    appFilter = uiState.config.appFilter,
                    onEvent = onEvent,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )

                HorizontalDivider(thickness = 8.dp, color = MaterialTheme.colorScheme.surfaceContainer)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "代理配置 (${uiState.config.profiles.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (uiState.config.profiles.size > 1) {
                            Text(
                                text = "长按拖动排序",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    TextButton(
                        onClick = { onEvent(ProxyEvent.OpenAddProfileEditor) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_add),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("新增配置")
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .profileListDragToReorder(dragDropState),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (dragDropState.displayItems.isEmpty()) {
                    item(key = "empty") {
                        EmptyProfilesCard(onEvent = onEvent)
                    }
                } else {
                    items(dragDropState.displayItems, key = { it.id }) { profile ->
                        val isSelected = profile.id == uiState.config.selectedProfile?.id
                        val isDragging = dragDropState.draggedItemId == profile.id
                        val itemModifier = if (isDragging) {
                            Modifier
                                .zIndex(1f)
                                .graphicsLayer {
                                    translationY = dragDropState.translationYFor(profile.id)
                                    scaleX = 1.02f
                                    scaleY = 1.02f
                                }
                        } else {
                            Modifier.animateItem()
                        }
                        ProfileCard(
                            profile = profile,
                            isSelected = isSelected,
                            isDragging = isDragging,
                            checkResult = uiState.connectivityResults[profile.id] ?: ConnectivityCheckResult.Idle,
                            onSelect = {
                                if (!dragDropState.shouldSuppressClick()) {
                                    onEvent(ProxyEvent.SelectProfile(profile.id))
                                }
                            },
                            onEdit = { onEvent(ProxyEvent.OpenEditProfileEditor(profile)) },
                            onDelete = { onEvent(ProxyEvent.RequestDeleteProfile(profile)) },
                            modifier = itemModifier,
                        )
                    }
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
private fun TopBarTitleWithLanIp(
    lanIp: LocalLanIpInfo,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = "ProxyVpn",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Text(
            text = lanIp.displayText,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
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
    hasSelectedProfile: Boolean,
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
        VpnConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.surfaceContainer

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
        VpnConnectionState.CONNECTING -> MaterialTheme.colorScheme.onSurface
        VpnConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.error
    }

    var elapsedSeconds by remember(vpnStatus.connectedSinceMs, vpnStatus.state) {
        val initial = if (vpnStatus.state == VpnConnectionState.CONNECTED && vpnStatus.connectedSinceMs != null) {
            ((System.currentTimeMillis() - vpnStatus.connectedSinceMs) / 1000L).coerceAtLeast(0L)
        } else {
            0L
        }
        mutableLongStateOf(initial)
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

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        border = borderStroke,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isConnected) 6.dp else 0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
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
                }

                Spacer(modifier = Modifier.width(12.dp))

                HeroPowerButton(
                    state = vpnStatus.state,
                    enabled = vpnStatus.isActive || hasSelectedProfile,
                    connectedSurface = connectedSurface,
                    warningColor = warningColor,
                    onClick = { onEvent(ProxyEvent.ToggleVpn) },
                )
            }

            if (vpnStatus.state == VpnConnectionState.ERROR) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                ) {
                    Text(
                        text = vpnStatus.errorMessage?.takeIf { it.isNotBlank() } ?: "代理启动失败，请检查配置后重试",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun EngineAndFilterQuickBar(
    engineMode: ProxyEngineMode,
    appFilter: AppFilterConfig,
    onEvent: (ProxyEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isCustomFilterActive = appFilter.mode != AppFilterMode.ALL_APPS && appFilter.selectedPackages.isNotEmpty()
    val filterLabel = when {
        appFilter.mode == AppFilterMode.ALLOW_LIST && appFilter.selectedPackages.isNotEmpty() ->
            "仅 ${appFilter.selectedPackages.size} 个"

        appFilter.mode == AppFilterMode.DISALLOW_LIST && appFilter.selectedPackages.isNotEmpty() ->
            "排除 ${appFilter.selectedPackages.size} 个"

        else -> "全部应用"
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                EngineModeSegmentButton(
                    label = "系统代理",
                    selected = engineMode == ProxyEngineMode.SYSTEM_PROXY,
                    onClick = { onEvent(ProxyEvent.ChangeEngineMode(ProxyEngineMode.SYSTEM_PROXY)) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                EngineModeSegmentButton(
                    label = "TUN 接管",
                    selected = engineMode == ProxyEngineMode.TUN_FORWARD,
                    onClick = { onEvent(ProxyEvent.ChangeEngineMode(ProxyEngineMode.TUN_FORWARD)) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxHeight()
                .clip(RoundedCornerShape(14.dp))
                .background(
                    if (isCustomFilterActive) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    }
                )
                .clickable { onEvent(ProxyEvent.OpenAppFilter) }
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_apps),
                    contentDescription = "按 App 分流",
                    modifier = Modifier.size(16.dp),
                    tint = if (isCustomFilterActive) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Text(
                    text = filterLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isCustomFilterActive) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isCustomFilterActive) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun EngineModeSegmentButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        label = "engineSegmentBg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "engineSegmentFg",
    )

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(bgColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
    }
}

@Composable
private fun ProfileCard(
    profile: ProxyProfile,
    isSelected: Boolean,
    isDragging: Boolean,
    checkResult: ConnectivityCheckResult,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = isSystemInDarkTheme()
    val connectedSurface = if (isDark) HeroConnectedSurfaceDark else HeroConnectedSurfaceLight
    val selectedContainer = if (isDark) {
        StatusConnectedContainerDark.copy(alpha = 0.65f)
    } else {
        StatusConnectedContainerLight.copy(alpha = 0.65f)
    }
    val border = when {
        isDragging -> BorderStroke(2.dp, connectedSurface)
        isSelected -> BorderStroke(1.5.dp, connectedSurface)
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    OutlinedCard(
        onClick = onSelect,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        border = border,
        colors = CardDefaults.outlinedCardColors(
            containerColor = if (isSelected) {
                selectedContainer
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
        elevation = CardDefaults.outlinedCardElevation(
            defaultElevation = if (isDragging) 8.dp else 0.dp,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = profile.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    CompactConnectivityBadge(result = checkResult)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ProtocolChip(protocol = profile.protocol)
                    val endpointSummary = if (
                        profile.protocol == ProxyProtocol.RAW_TCP &&
                        profile.forwardTargets.isNotEmpty()
                    ) {
                        "${profile.forwardTargets.joinToString(", ")} → ${profile.endpoint}"
                    } else {
                        profile.endpoint
                    }
                    Text(
                        text = endpointSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Spacer(modifier = Modifier.width(4.dp))

            ProfileMoreMenuButton(
                profileName = profile.name,
                onEdit = onEdit,
                onDelete = onDelete,
            )
        }
    }
}

@Composable
private fun ProfileMoreMenuButton(
    profileName: String,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Box {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .semantics { contentDescription = "更多操作 $profileName" }
                .clickable(role = Role.Button) { menuExpanded = true },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(2.5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val dotColor = MaterialTheme.colorScheme.onSurfaceVariant
                repeat(3) {
                    Box(
                        modifier = Modifier
                            .size(3.5.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                }
            }
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
        ) {
            DropdownMenuItem(
                text = { Text("编辑") },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_edit),
                        contentDescription = "编辑 $profileName",
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = {
                    menuExpanded = false
                    onEdit()
                },
            )
            DropdownMenuItem(
                text = { Text("删除", color = MaterialTheme.colorScheme.error) },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_delete),
                        contentDescription = "删除 $profileName",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = {
                    menuExpanded = false
                    onDelete()
                },
            )
        }
    }
}

@Composable
private fun CompactConnectivityBadge(result: ConnectivityCheckResult) {
    val isDark = isSystemInDarkTheme()
    when (result) {
        ConnectivityCheckResult.Idle -> Unit
        ConnectivityCheckResult.Checking -> {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
            )
        }

        is ConnectivityCheckResult.Reachable -> {
            val container = if (isDark) StatusConnectedContainerDark else StatusConnectedContainerLight
            val content = if (isDark) StatusConnectedDark else StatusConnectedLight
            val label = if (result.detail.contains("407")) {
                "需鉴权 ${result.latencyMs}ms"
            } else {
                "${result.latencyMs}ms"
            }
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = container,
            ) {
                Text(
                    text = label,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = content,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }

        is ConnectivityCheckResult.Unreachable -> {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Text(
                    text = compactUnreachableLabel(result.reason),
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

internal fun compactUnreachableLabel(reason: String): String = when {
    reason.contains("超时") -> "超时"
    reason.contains("拒绝") -> "被拒绝"
    reason.contains("解析") -> "无法解析"
    reason.contains("断开") || reason.contains("中断") -> "连接中断"
    reason.contains("无响应") -> "无响应"
    reason.contains("非 HTTP") || reason.contains("不是 SOCKS5") -> "协议异常"
    reason.contains("鉴权") -> "需鉴权"
    reason.contains("无效") -> "地址无效"
    else -> "不可达"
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
    val bg = when (protocol) {
        ProxyProtocol.HTTP -> MaterialTheme.colorScheme.secondaryContainer
        ProxyProtocol.SOCKS5 -> MaterialTheme.colorScheme.tertiaryContainer
        ProxyProtocol.RAW_TCP -> MaterialTheme.colorScheme.primaryContainer
    }
    val fg = when (protocol) {
        ProxyProtocol.HTTP -> MaterialTheme.colorScheme.onSecondaryContainer
        ProxyProtocol.SOCKS5 -> MaterialTheme.colorScheme.onTertiaryContainer
        ProxyProtocol.RAW_TCP -> MaterialTheme.colorScheme.onPrimaryContainer
    }
    Surface(
        shape = RoundedCornerShape(5.dp),
        color = bg,
    ) {
        Text(
            text = protocol.shortName,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
            style = MaterialTheme.typography.labelSmall,
            color = fg,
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
            name = "adb-reverse-9090",
            host = "127.0.0.1",
            port = 9090,
            protocol = ProxyProtocol.HTTP,
        ),
        ProxyProfile(
            id = "2",
            name = "MacBook Pro · Proxyman",
            host = "192.168.1.102",
            port = 9090,
            protocol = ProxyProtocol.HTTP,
        ),
        ProxyProfile(
            id = "3",
            name = "Mac mini · SOCKS5",
            host = "192.168.1.200",
            port = 1080,
            protocol = ProxyProtocol.SOCKS5,
        ),
        ProxyProfile(
            id = "4",
            name = "测试环境 Whistle",
            host = "192.168.1.88",
            port = 8899,
            protocol = ProxyProtocol.HTTP,
        ),
        ProxyProfile(
            id = "5",
            name = "QA 公共 Charles",
            host = "10.0.2.15",
            port = 8888,
            protocol = ProxyProtocol.HTTP,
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
                localLanIp = LocalLanIpInfo(
                    ipAddress = "192.168.1.56",
                    transport = LanTransport.WIFI,
                ),
                connectivityResults = mapOf(
                    "1" to ConnectivityCheckResult.Reachable(8, "HTTP 代理可用"),
                    "2" to ConnectivityCheckResult.Reachable(14, "HTTP 代理可用"),
                    "3" to ConnectivityCheckResult.Unreachable("连接超时（目标未启动服务）"),
                    "4" to ConnectivityCheckResult.Unreachable("连接被拒绝（目标端口未启动服务）"),
                    "5" to ConnectivityCheckResult.Checking,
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
            name = "adb-reverse-9090",
            host = "127.0.0.1",
            port = 9090,
            protocol = ProxyProtocol.HTTP,
        ),
        ProxyProfile(
            id = "2",
            name = "MacBook Pro · Proxyman",
            host = "192.168.1.102",
            port = 9090,
            protocol = ProxyProtocol.HTTP,
        ),
    )
    ProxyVpnTheme {
        ProxyHomeScreen(
            uiState = ProxyUiState(
                config = ProxyConfigState(
                    profiles = sampleProfiles,
                    selectedProfileId = "1",
                    engineMode = ProxyEngineMode.TUN_FORWARD,
                    appFilter = AppFilterConfig(),
                ),
                vpnStatus = VpnRuntimeStatus(state = VpnConnectionState.DISCONNECTED),
            ),
            onEvent = {},
        )
    }
}
