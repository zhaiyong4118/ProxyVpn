package com.sam.andy.proxyvpn.ui

import android.app.Application
import android.content.pm.ApplicationInfo
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sam.andy.proxyvpn.data.ProxyConfigRepository
import com.sam.andy.proxyvpn.model.AppFilterMode
import com.sam.andy.proxyvpn.model.ConnectivityCheckResult
import com.sam.andy.proxyvpn.model.InstalledAppInfo
import com.sam.andy.proxyvpn.model.ProxyEngineMode
import com.sam.andy.proxyvpn.model.ProxyProfile
import com.sam.andy.proxyvpn.model.ProxyProtocol
import com.sam.andy.proxyvpn.vpn.ProxyConnectivityChecker
import com.sam.andy.proxyvpn.vpn.ProxyVpnService
import com.sam.andy.proxyvpn.vpn.TunForwardEngine
import com.sam.andy.proxyvpn.vpn.VpnStateHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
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

class ProxyViewModel(application: Application) : AndroidViewModel(application) {

    private data class LocalUiState(
        val connectivityResults: Map<String, ConnectivityCheckResult> = emptyMap(),
        val installedApps: List<InstalledAppInfo> = emptyList(),
        val isLoadingApps: Boolean = false,
        val isProfileEditorVisible: Boolean = false,
        val editingProfile: ProxyProfile? = null,
        val draftConnectivityResult: ConnectivityCheckResult = ConnectivityCheckResult.Idle,
        val isSettingsVisible: Boolean = false,
        val isAppFilterVisible: Boolean = false,
        val pendingDeleteProfile: ProxyProfile? = null,
    )

    private val repository = ProxyConfigRepository.getInstance(application)
    private val localState = MutableStateFlow(LocalUiState())
    private val _effects = Channel<ProxyEffect>(Channel.BUFFERED)
    private var draftTestJob: Job? = null

    val effects: Flow<ProxyEffect> = _effects.receiveAsFlow()

    val uiState: StateFlow<ProxyUiState> = combine(
        repository.state,
        VpnStateHolder.status,
        localState,
    ) { config, status, local ->
        ProxyUiState(
            config = config,
            vpnStatus = status,
            connectivityResults = local.connectivityResults,
            installedApps = local.installedApps,
            isLoadingApps = local.isLoadingApps,
            isTunBackendAvailable = TunForwardEngine.isBackendAvailable,
            isProfileEditorVisible = local.isProfileEditorVisible,
            editingProfile = local.editingProfile,
            draftConnectivityResult = local.draftConnectivityResult,
            isSettingsVisible = local.isSettingsVisible,
            isAppFilterVisible = local.isAppFilterVisible,
            pendingDeleteProfile = local.pendingDeleteProfile,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ProxyUiState(
            config = repository.currentState,
            vpnStatus = VpnStateHolder.currentStatus,
            isTunBackendAvailable = TunForwardEngine.isBackendAvailable,
        ),
    )

    fun onEvent(event: ProxyEvent) {
        when (event) {
            ProxyEvent.ToggleVpn -> handleToggleVpn()
            ProxyEvent.AutoConnectFromTile -> handleAutoConnectFromTile()
            ProxyEvent.VpnConsentGranted -> startVpnNow()

            is ProxyEvent.SelectProfile -> selectProfile(event.profileId)
            is ProxyEvent.TestProfileConnectivity -> checkProfileConnectivity(event.profile)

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

            ProxyEvent.OpenSettings -> localState.update { it.copy(isSettingsVisible = true) }
            ProxyEvent.DismissSettings -> localState.update { it.copy(isSettingsVisible = false) }
            is ProxyEvent.ChangeEngineMode -> setEngineMode(event.mode)

            ProxyEvent.OpenAppFilter -> openAppFilter()
            ProxyEvent.DismissAppFilter -> dismissAppFilter()
            is ProxyEvent.ChangeAppFilterMode -> setAppFilterMode(event.mode)
            is ProxyEvent.ToggleAppPackage -> toggleAppPackage(event.packageName)
            ProxyEvent.ClearSelectedAppPackages -> clearSelectedAppPackages()
        }
    }

    private fun handleToggleVpn() {
        if (VpnStateHolder.currentStatus.isActive) {
            ProxyVpnService.stop(getApplication())
        } else if (repository.currentState.selectedProfile != null) {
            _effects.trySend(ProxyEffect.RequestVpnConsent)
        }
    }

    private fun handleAutoConnectFromTile() {
        if (!VpnStateHolder.currentStatus.isActive && repository.currentState.selectedProfile != null) {
            _effects.trySend(ProxyEffect.RequestVpnConsent)
        }
    }

    private fun startVpnNow() {
        val profile = repository.currentState.selectedProfile ?: return
        ProxyVpnService.start(getApplication(), profile)
    }

    private fun selectProfile(profileId: String) {
        repository.selectProfile(profileId)
        VpnStateHolder.requestTileRefresh(getApplication())
        val runtime = VpnStateHolder.currentStatus
        if (runtime.isActive && runtime.activeProfile?.id != profileId) {
            ProxyVpnService.switchProfile(getApplication(), profileId)
        }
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
        val saved = repository.upsertProfile(profile, selectAfterSave = true)
        VpnStateHolder.requestTileRefresh(getApplication())
        draftTestJob?.cancel()
        localState.update {
            it.copy(
                connectivityResults = it.connectivityResults - saved.id,
                isProfileEditorVisible = false,
                editingProfile = null,
                draftConnectivityResult = ConnectivityCheckResult.Idle,
            )
        }
        val runtime = VpnStateHolder.currentStatus
        if (runtime.isActive && runtime.activeProfile?.id == saved.id) {
            ProxyVpnService.switchProfile(getApplication(), saved.id)
        }
    }

    private fun confirmDeleteProfile() {
        val target = localState.value.pendingDeleteProfile ?: return
        val runtime = VpnStateHolder.currentStatus
        repository.deleteProfile(target.id)
        localState.update {
            it.copy(
                connectivityResults = it.connectivityResults - target.id,
                pendingDeleteProfile = null,
            )
        }
        if (runtime.isActive && runtime.activeProfile?.id == target.id) {
            ProxyVpnService.stop(getApplication())
        } else {
            VpnStateHolder.requestTileRefresh(getApplication())
        }
    }

    private fun setEngineMode(mode: ProxyEngineMode) {
        if (repository.currentState.engineMode == mode) return
        repository.setEngineMode(mode)
        val runtime = VpnStateHolder.currentStatus
        val activeId = runtime.activeProfile?.id ?: repository.currentState.selectedProfile?.id
        if (runtime.isActive && activeId != null) {
            ProxyVpnService.switchProfile(getApplication(), activeId)
        }
    }

    private fun openAppFilter() {
        localState.update { it.copy(isSettingsVisible = false, isAppFilterVisible = true) }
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
        val runtime = VpnStateHolder.currentStatus
        val activeId = runtime.activeProfile?.id ?: repository.currentState.selectedProfile?.id
        if (runtime.isActive && activeId != null) {
            ProxyVpnService.switchProfile(getApplication(), activeId)
        }
    }

    private fun checkProfileConnectivity(profile: ProxyProfile) {
        localState.update {
            it.copy(connectivityResults = it.connectivityResults + (profile.id to ConnectivityCheckResult.Checking))
        }
        viewModelScope.launch {
            val result = ProxyConnectivityChecker.check(profile)
            localState.update {
                it.copy(connectivityResults = it.connectivityResults + (profile.id to result))
            }
        }
    }

    private fun testDraftEndpoint(host: String, port: Int, protocol: ProxyProtocol) {
        draftTestJob?.cancel()
        localState.update { it.copy(draftConnectivityResult = ConnectivityCheckResult.Checking) }
        draftTestJob = viewModelScope.launch {
            val result = ProxyConnectivityChecker.checkEndpoint(host, port, protocol)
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
        viewModelScope.launch {
            val apps = withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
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
            localState.update {
                it.copy(
                    installedApps = apps,
                    isLoadingApps = false,
                )
            }
        }
    }
}
