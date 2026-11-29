package com.sam.andy.proxyvpn.ui

import com.sam.andy.proxyvpn.model.AppFilterMode
import com.sam.andy.proxyvpn.model.ConnectivityCheckResult
import com.sam.andy.proxyvpn.model.InstalledAppInfo
import com.sam.andy.proxyvpn.model.LocalLanIpInfo
import com.sam.andy.proxyvpn.model.ProxyConfigState
import com.sam.andy.proxyvpn.model.ProxyEngineMode
import com.sam.andy.proxyvpn.model.ProxyProfile
import com.sam.andy.proxyvpn.model.ProxyProtocol
import com.sam.andy.proxyvpn.model.VpnRuntimeStatus
import com.sam.andy.proxyvpn.vpn.TunForwardEngine

/**
 * MVI State: single immutable snapshot rendered by [ProxyHomeScreen].
 */
data class ProxyUiState(
    val config: ProxyConfigState = ProxyConfigState(),
    val vpnStatus: VpnRuntimeStatus = VpnRuntimeStatus(),
    val localLanIp: LocalLanIpInfo = LocalLanIpInfo(),
    val connectivityResults: Map<String, ConnectivityCheckResult> = emptyMap(),
    val isTestingAll: Boolean = false,
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val isLoadingApps: Boolean = false,
    val isTunBackendAvailable: Boolean = TunForwardEngine.isBackendAvailable,
    val isProfileEditorVisible: Boolean = false,
    val editingProfile: ProxyProfile? = null,
    val draftConnectivityResult: ConnectivityCheckResult = ConnectivityCheckResult.Idle,
    val isAppFilterVisible: Boolean = false,
    val pendingDeleteProfile: ProxyProfile? = null,
)

/**
 * MVI Event (Intent): all user interactions and system callbacks flow through [ProxyViewModel.onEvent].
 */
sealed class ProxyEvent {
    // VPN control
    data object ToggleVpn : ProxyEvent()
    data object AutoConnectFromTile : ProxyEvent()
    data object VpnConsentGranted : ProxyEvent()

    // Profile list & connectivity checks
    data class SelectProfile(val profileId: String) : ProxyEvent()
    data object TestAllProfiles : ProxyEvent()
    data class ReorderProfiles(val orderedIds: List<String>) : ProxyEvent()

    // Profile editor bottom sheet
    data object OpenAddProfileEditor : ProxyEvent()
    data class OpenEditProfileEditor(val profile: ProxyProfile) : ProxyEvent()
    data object DismissProfileEditor : ProxyEvent()
    data class SaveProfile(val profile: ProxyProfile) : ProxyEvent()
    data class TestDraftEndpoint(
        val host: String,
        val port: Int,
        val protocol: ProxyProtocol,
    ) : ProxyEvent()
    data object ResetDraftTestResult : ProxyEvent()

    // Profile deletion confirmation
    data class RequestDeleteProfile(val profile: ProxyProfile) : ProxyEvent()
    data object DismissDeleteDialog : ProxyEvent()
    data object ConfirmDeleteProfile : ProxyEvent()

    // Engine mode
    data class ChangeEngineMode(val mode: ProxyEngineMode) : ProxyEvent()

    // Per-app split tunneling sheet
    data object OpenAppFilter : ProxyEvent()
    data object DismissAppFilter : ProxyEvent()
    data class ChangeAppFilterMode(val mode: AppFilterMode) : ProxyEvent()
    data class ToggleAppPackage(val packageName: String) : ProxyEvent()
    data object ClearSelectedAppPackages : ProxyEvent()
}

/**
 * MVI One-shot Effect: host-level actions (e.g., Activity VPN consent dialog) triggered by ViewModel.
 */
sealed class ProxyEffect {
    data object RequestVpnConsent : ProxyEffect()
}
