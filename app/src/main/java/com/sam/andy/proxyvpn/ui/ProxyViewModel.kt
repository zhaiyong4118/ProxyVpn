package com.sam.andy.proxyvpn.ui

import android.app.Application
import android.content.pm.ApplicationInfo
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sam.andy.proxyvpn.data.LocalIpMonitor
import com.sam.andy.proxyvpn.data.ProxyConfigRepository
import com.sam.andy.proxyvpn.model.AppFilterMode
import com.sam.andy.proxyvpn.model.ConnectivityCheckResult
import com.sam.andy.proxyvpn.model.InstalledAppInfo
import com.sam.andy.proxyvpn.model.LocalLanIpInfo
import com.sam.andy.proxyvpn.model.ProxyEngineMode
import com.sam.andy.proxyvpn.model.ProxyProfile
import com.sam.andy.proxyvpn.model.ProxyProtocol
import com.sam.andy.proxyvpn.model.VpnRuntimeStatus
import com.sam.andy.proxyvpn.vpn.ProxyConnectivityChecker
import com.sam.andy.proxyvpn.vpn.ProxyVpnService
import com.sam.andy.proxyvpn.vpn.TunForwardEngine
import com.sam.andy.proxyvpn.vpn.VpnStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal interface ProxyVpnBridge {
    fun start(profile: ProxyProfile)
    fun stop()
    fun switchProfile(profileId: String)
    fun requestTileRefresh()
}

/**
 * Pure-Kotlin MVI state machine backing [ProxyViewModel] so all profile selection,
 * VPN interaction, batch connectivity checks, and drag-reorder flows are unit-testable on JVM.
 */
internal class ProxyActionController(
    private val repository: ProxyConfigRepository,
    private val vpnStatusFlow: StateFlow<VpnRuntimeStatus>,
    private val vpnBridge: ProxyVpnBridge,
    private val scope: CoroutineScope,
    private val connectivityProbe: suspend (String, Int, ProxyProtocol) -> ConnectivityCheckResult,
    private val installedAppsLoader: suspend () -> List<InstalledAppInfo> = { emptyList() },
    localLanIpFlow: Flow<LocalLanIpInfo> = MutableStateFlow(LocalLanIpInfo()),
    private val isTunBackendAvailable: Boolean = true,
    sharingStarted: SharingStarted = SharingStarted.WhileSubscribed(5_000),
) {
    private data class LocalUiState(
        val connectivityResults: Map<String, ConnectivityCheckResult> = emptyMap(),
        val isTestingAll: Boolean = false,
        val installedApps: List<InstalledAppInfo> = emptyList(),
        val isLoadingApps: Boolean = false,
        val isProfileEditorVisible: Boolean = false,
        val editingProfile: ProxyProfile? = null,
        val draftConnectivityResult: ConnectivityCheckResult = ConnectivityCheckResult.Idle,
        val isAppFilterVisible: Boolean = false,
        val pendingDeleteProfile: ProxyProfile? = null,
    )

    private val localState = MutableStateFlow(LocalUiState())
    private val _effects = Channel<ProxyEffect>(Channel.BUFFERED)
    private var draftTestJob: Job? = null
    private var testAllJob: Job? = null
    private var testAllSeq: Long = 0L

    val effects: Flow<ProxyEffect> = _effects.receiveAsFlow()

    val uiState: StateFlow<ProxyUiState> = combine(
        repository.state,
        vpnStatusFlow,
        localLanIpFlow,
        localState,
    ) { config, status, lanIp, local ->
        ProxyUiState(
            config = config,
            vpnStatus = status,
            localLanIp = lanIp,
            connectivityResults = local.connectivityResults,
            isTestingAll = local.isTestingAll,
            installedApps = local.installedApps,
            isLoadingApps = local.isLoadingApps,
            isTunBackendAvailable = isTunBackendAvailable,
            isProfileEditorVisible = local.isProfileEditorVisible,
            editingProfile = local.editingProfile,
            draftConnectivityResult = local.draftConnectivityResult,
            isAppFilterVisible = local.isAppFilterVisible,
            pendingDeleteProfile = local.pendingDeleteProfile,
        )
    }.stateIn(
        scope = scope,
        started = sharingStarted,
        initialValue = ProxyUiState(
            config = repository.currentState,
            vpnStatus = vpnStatusFlow.value,
            isTunBackendAvailable = isTunBackendAvailable,
        ),
    )

    fun onEvent(event: ProxyEvent) {
        when (event) {
            ProxyEvent.ToggleVpn -> handleToggleVpn()
            ProxyEvent.AutoConnectFromTile -> handleAutoConnectFromTile()
            ProxyEvent.VpnConsentGranted -> startVpnNow()

            is ProxyEvent.SelectProfile -> selectProfile(event.profileId)
            ProxyEvent.TestAllProfiles -> testAllProfiles()
            is ProxyEvent.ReorderProfiles -> reorderProfiles(event.orderedIds)

            ProxyEvent.OpenAddProfileEditor -> openProfileEditor(profile = null)
            is ProxyEvent.OpenEditProfileEditor -> openProfileEditor(profile = event.profile)
            ProxyEvent.DismissProfileEditor -> dismissProfileEditor()
            is ProxyEvent.SaveProfile -> saveProfile(event.profile)
            is ProxyEvent.TestDraftEndpoint -> testDraftEndpoint(event.host, event.port, event.protocol)
            ProxyEvent.ResetDraftTestResult -> resetDraftTestResult()

            is ProxyEvent.RequestDeleteProfile -> {
                localState.update { it.copy(pendingDeleteProfile = event.profile) }
            }
            ProxyEvent.DismissDeleteDialog -> {
                localState.update { it.copy(pendingDeleteProfile = null) }
            }
            ProxyEvent.ConfirmDeleteProfile -> confirmDeleteProfile()

            is ProxyEvent.ChangeEngineMode -> setEngineMode(event.mode)

            ProxyEvent.OpenAppFilter -> openAppFilter()
            ProxyEvent.DismissAppFilter -> dismissAppFilter()
            is ProxyEvent.ChangeAppFilterMode -> setAppFilterMode(event.mode)
            is ProxyEvent.ToggleAppPackage -> toggleAppPackage(event.packageName)
            ProxyEvent.ClearSelectedAppPackages -> clearSelectedAppPackages()
        }
    }

    private fun handleToggleVpn() {
        if (vpnStatusFlow.value.isActive) {
            vpnBridge.stop()
        } else if (repository.currentState.selectedProfile != null) {
            _effects.trySend(ProxyEffect.RequestVpnConsent)
        }
    }

    private fun handleAutoConnectFromTile() {
        if (!vpnStatusFlow.value.isActive && repository.currentState.selectedProfile != null) {
            _effects.trySend(ProxyEffect.RequestVpnConsent)
        }
    }

    private fun startVpnNow() {
        val profile = repository.currentState.selectedProfile ?: return
        vpnBridge.start(profile)
    }

    private fun selectProfile(profileId: String) {
        repository.selectProfile(profileId)
        vpnBridge.requestTileRefresh()
        val runtime = vpnStatusFlow.value
        if (runtime.isActive && runtime.activeProfile?.id != profileId) {
            vpnBridge.switchProfile(profileId)
        }
    }

    private fun reorderProfiles(orderedIds: List<String>) {
        repository.reorderProfiles(orderedIds)
    }

    private fun openProfileEditor(profile: ProxyProfile?) {
        draftTestJob?.cancel()
        localState.update {
            it.copy(
                isProfileEditorVisible = true,
                editingProfile = profile,
                draftConnectivityResult = ConnectivityCheckResult.Idle,
            )
        }
    }

    private fun dismissProfileEditor() {
        draftTestJob?.cancel()
        localState.update {
            it.copy(
                isProfileEditorVisible = false,
                editingProfile = null,
                draftConnectivityResult = ConnectivityCheckResult.Idle,
            )
        }
    }

    private fun saveProfile(profile: ProxyProfile) {
        val saved = repository.upsertProfile(profile, selectAfterSave = false)
        vpnBridge.requestTileRefresh()
        draftTestJob?.cancel()
        localState.update {
            it.copy(
                connectivityResults = it.connectivityResults - saved.id,
                isProfileEditorVisible = false,
                editingProfile = null,
                draftConnectivityResult = ConnectivityCheckResult.Idle,
            )
        }
        val runtime = vpnStatusFlow.value
        if (runtime.isActive && runtime.activeProfile?.id == saved.id) {
            vpnBridge.switchProfile(saved.id)
        }
    }

    private fun confirmDeleteProfile() {
        val target = localState.value.pendingDeleteProfile ?: return
        val runtime = vpnStatusFlow.value
        repository.deleteProfile(target.id)
        localState.update {
            it.copy(
                connectivityResults = it.connectivityResults - target.id,
                pendingDeleteProfile = null,
            )
        }
        if (runtime.isActive && runtime.activeProfile?.id == target.id) {
            vpnBridge.stop()
        } else {
            vpnBridge.requestTileRefresh()
        }
    }

    private fun setEngineMode(mode: ProxyEngineMode) {
        if (repository.currentState.engineMode == mode) return
        repository.setEngineMode(mode)
        val runtime = vpnStatusFlow.value
        val activeId = runtime.activeProfile?.id ?: repository.currentState.selectedProfile?.id
        if (runtime.isActive && activeId != null) {
            vpnBridge.switchProfile(activeId)
        }
    }

    private fun openAppFilter() {
        localState.update { it.copy(isAppFilterVisible = true) }
        loadInstalledAppsIfNeeded()
    }

    private fun dismissAppFilter() {
        localState.update { it.copy(isAppFilterVisible = false) }
        reapplyActiveVpnIfRunning()
    }

    private fun setAppFilterMode(mode: AppFilterMode) {
        repository.setAppFilterMode(mode)
    }

    private fun toggleAppPackage(packageName: String) {
        repository.togglePackageSelection(packageName)
    }

    private fun clearSelectedAppPackages() {
        repository.setSelectedPackages(emptySet())
    }

    private fun reapplyActiveVpnIfRunning() {
        val runtime = vpnStatusFlow.value
        val activeId = runtime.activeProfile?.id ?: repository.currentState.selectedProfile?.id
        if (runtime.isActive && activeId != null) {
            vpnBridge.switchProfile(activeId)
        }
    }

    private fun testAllProfiles() {
        val profiles = repository.currentState.profiles
        if (profiles.isEmpty()) return

        val seq = ++testAllSeq
        testAllJob?.cancel()
        val checkingMap = profiles.associate { it.id to ConnectivityCheckResult.Checking }
        localState.update {
            it.copy(
                connectivityResults = checkingMap,
                isTestingAll = true,
            )
        }
        testAllJob = scope.launch {
            try {
                coroutineScope {
                    for (profile in profiles) {
                        launch {
                            val result = connectivityProbe(profile.host, profile.port, profile.protocol)
                            if (testAllSeq == seq) {
                                localState.update { current ->
                                    if (repository.currentState.profiles.any { it.id == profile.id }) {
                                        current.copy(
                                            connectivityResults = current.connectivityResults + (profile.id to result)
                                        )
                                    } else {
                                        current
                                    }
                                }
                            }
                        }
                    }
                }
            } finally {
                if (testAllSeq == seq) {
                    localState.update { it.copy(isTestingAll = false) }
                }
            }
        }
    }

    private fun testDraftEndpoint(host: String, port: Int, protocol: ProxyProtocol) {
        draftTestJob?.cancel()
        localState.update { it.copy(draftConnectivityResult = ConnectivityCheckResult.Checking) }
        draftTestJob = scope.launch {
            val result = connectivityProbe(host, port, protocol)
            localState.update { it.copy(draftConnectivityResult = result) }
        }
    }

    private fun resetDraftTestResult() {
        if (localState.value.draftConnectivityResult != ConnectivityCheckResult.Idle) {
            draftTestJob?.cancel()
            localState.update { it.copy(draftConnectivityResult = ConnectivityCheckResult.Idle) }
        }
    }

    private fun loadInstalledAppsIfNeeded() {
        val current = localState.value
        if (current.installedApps.isNotEmpty() || current.isLoadingApps) return
        localState.update { it.copy(isLoadingApps = true) }
        scope.launch {
            val apps = installedAppsLoader()
            localState.update {
                it.copy(
                    installedApps = apps,
                    isLoadingApps = false,
                )
            }
        }
    }
}

class ProxyViewModel(application: Application) : AndroidViewModel(application) {

    private val controller = ProxyActionController(
        repository = ProxyConfigRepository.getInstance(application),
        vpnStatusFlow = VpnStateHolder.status,
        vpnBridge = object : ProxyVpnBridge {
            override fun start(profile: ProxyProfile) {
                ProxyVpnService.start(getApplication(), profile)
            }

            override fun stop() {
                ProxyVpnService.stop(getApplication())
            }

            override fun switchProfile(profileId: String) {
                ProxyVpnService.switchProfile(getApplication(), profileId)
            }

            override fun requestTileRefresh() {
                VpnStateHolder.requestTileRefresh(getApplication())
            }
        },
        scope = viewModelScope,
        connectivityProbe = { host, port, protocol ->
            ProxyConnectivityChecker.checkEndpoint(host, port, protocol)
        },
        installedAppsLoader = { loadInstalledApps(getApplication()) },
        localLanIpFlow = LocalIpMonitor.observeLanIp(application),
        isTunBackendAvailable = TunForwardEngine.isBackendAvailable,
    )

    val effects: Flow<ProxyEffect> = controller.effects
    val uiState: StateFlow<ProxyUiState> = controller.uiState

    fun onEvent(event: ProxyEvent) {
        controller.onEvent(event)
    }

    private suspend fun loadInstalledApps(app: Application): List<InstalledAppInfo> =
        withContext(Dispatchers.IO) {
            val pm = app.packageManager
            val selfPkg = app.packageName
            pm.getInstalledApplications(0)
                .asSequence()
                .filter { it.packageName != selfPkg }
                .map { info ->
                    val label = runCatching { pm.getApplicationLabel(info).toString() }
                        .getOrDefault(info.packageName)
                    val isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    InstalledAppInfo(
                        packageName = info.packageName,
                        label = label,
                        isSystemApp = isSystem,
                    )
                }
                .sortedWith(compareBy<InstalledAppInfo> { it.isSystemApp }.thenBy { it.label.lowercase() })
                .toList()
        }
}
