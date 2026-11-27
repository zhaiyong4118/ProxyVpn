package com.sam.andy.proxyvpn.ui

import android.app.Application
import android.content.pm.ApplicationInfo
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sam.andy.proxyvpn.data.ProxyConfigRepository
import com.sam.andy.proxyvpn.model.AppFilterMode
import com.sam.andy.proxyvpn.model.ConnectivityCheckResult
import com.sam.andy.proxyvpn.model.InstalledAppInfo
import com.sam.andy.proxyvpn.model.ProxyConfigState
import com.sam.andy.proxyvpn.model.ProxyEngineMode
import com.sam.andy.proxyvpn.model.ProxyProfile
import com.sam.andy.proxyvpn.model.ProxyProtocol
import com.sam.andy.proxyvpn.model.VpnRuntimeStatus
import com.sam.andy.proxyvpn.vpn.ProxyConnectivityChecker
import com.sam.andy.proxyvpn.vpn.ProxyVpnService
import com.sam.andy.proxyvpn.vpn.TunForwardEngine
import com.sam.andy.proxyvpn.vpn.VpnStateHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ProxyUiState(
    val config: ProxyConfigState = ProxyConfigState(),
    val vpnStatus: VpnRuntimeStatus = VpnRuntimeStatus(),
    val connectivityResults: Map<String, ConnectivityCheckResult> = emptyMap(),
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val isLoadingApps: Boolean = false,
    val isTunBackendAvailable: Boolean = TunForwardEngine.isBackendAvailable,
)

class ProxyViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ProxyConfigRepository.getInstance(application)
    private val connectivityResults = MutableStateFlow<Map<String, ConnectivityCheckResult>>(emptyMap())
    private val installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val isLoadingApps = MutableStateFlow(false)

    val uiState: StateFlow<ProxyUiState> = combine(
        repository.state,
        VpnStateHolder.status,
        connectivityResults,
        installedApps,
        isLoadingApps,
    ) { config, status, checks, apps, loading ->
        ProxyUiState(
            config = config,
            vpnStatus = status,
            connectivityResults = checks,
            installedApps = apps,
            isLoadingApps = loading,
            isTunBackendAvailable = TunForwardEngine.isBackendAvailable,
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

    fun selectProfile(profileId: String) {
        repository.selectProfile(profileId)
        VpnStateHolder.requestTileRefresh(getApplication())
        val runtime = VpnStateHolder.currentStatus
        if (runtime.isActive && runtime.activeProfile?.id != profileId) {
            ProxyVpnService.switchProfile(getApplication(), profileId)
        }
    }

    fun saveProfile(profile: ProxyProfile) {
        val saved = repository.upsertProfile(profile, selectAfterSave = true)
        VpnStateHolder.requestTileRefresh(getApplication())
        // Clear stale connectivity badge for this profile after editing.
        connectivityResults.update { it - saved.id }
        val runtime = VpnStateHolder.currentStatus
        if (runtime.isActive && runtime.activeProfile?.id == saved.id) {
            ProxyVpnService.switchProfile(getApplication(), saved.id)
        }
    }

    fun deleteProfile(profileId: String) {
        val runtime = VpnStateHolder.currentStatus
        repository.deleteProfile(profileId)
        connectivityResults.update { it - profileId }
        if (runtime.isActive && runtime.activeProfile?.id == profileId) {
            ProxyVpnService.stop(getApplication())
        } else {
            VpnStateHolder.requestTileRefresh(getApplication())
        }
    }

    fun setEngineMode(mode: ProxyEngineMode) {
        if (repository.currentState.engineMode == mode) return
        repository.setEngineMode(mode)
        val runtime = VpnStateHolder.currentStatus
        val activeId = runtime.activeProfile?.id ?: repository.currentState.selectedProfile?.id
        if (runtime.isActive && activeId != null) {
            ProxyVpnService.switchProfile(getApplication(), activeId)
        }
    }

    fun setAppFilterMode(mode: AppFilterMode) {
        repository.setAppFilterMode(mode)
    }

    fun toggleAppPackage(packageName: String) {
        repository.togglePackageSelection(packageName)
    }

    fun clearSelectedAppPackages() {
        repository.setSelectedPackages(emptySet())
    }

    /**
     * Re-applies active VPN configuration when the user finishes editing per-app split rules.
     */
    fun reapplyActiveVpnIfRunning() {
        val runtime = VpnStateHolder.currentStatus
        val activeId = runtime.activeProfile?.id ?: repository.currentState.selectedProfile?.id
        if (runtime.isActive && activeId != null) {
            ProxyVpnService.switchProfile(getApplication(), activeId)
        }
    }

    fun startVpnNow() {
        val profile = repository.currentState.selectedProfile ?: return
        ProxyVpnService.start(getApplication(), profile)
    }

    fun stopVpnNow() {
        ProxyVpnService.stop(getApplication())
    }

    fun checkProfileConnectivity(profile: ProxyProfile) {
        connectivityResults.update { it + (profile.id to ConnectivityCheckResult.Checking) }
        viewModelScope.launch {
            val result = ProxyConnectivityChecker.check(profile)
            connectivityResults.update { it + (profile.id to result) }
        }
    }

    suspend fun testDraftEndpoint(
        host: String,
        port: Int,
        protocol: ProxyProtocol,
    ): ConnectivityCheckResult = ProxyConnectivityChecker.checkEndpoint(host, port, protocol)

    fun loadInstalledAppsIfNeeded() {
        if (installedApps.value.isNotEmpty() || isLoadingApps.value) return
        isLoadingApps.value = true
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
            installedApps.value = apps
            isLoadingApps.value = false
        }
    }
}
