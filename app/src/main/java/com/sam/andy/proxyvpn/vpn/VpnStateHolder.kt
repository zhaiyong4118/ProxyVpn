package com.sam.andy.proxyvpn.vpn

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.TileService
import com.sam.andy.proxyvpn.model.ProxyEngineMode
import com.sam.andy.proxyvpn.model.ProxyProfile
import com.sam.andy.proxyvpn.model.VpnConnectionState
import com.sam.andy.proxyvpn.model.VpnRuntimeStatus
import com.sam.andy.proxyvpn.tile.ProxyTileService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object VpnStateHolder {

    private val _status = MutableStateFlow(VpnRuntimeStatus())
    val status: StateFlow<VpnRuntimeStatus> = _status.asStateFlow()

    val currentStatus: VpnRuntimeStatus
        get() = _status.value

    fun setConnecting(context: Context, profile: ProxyProfile, engineMode: ProxyEngineMode) {
        _status.value = VpnRuntimeStatus(
            state = VpnConnectionState.CONNECTING,
            activeProfile = profile,
            engineMode = engineMode,
            connectedSinceMs = null,
            localBridgePort = null,
            errorMessage = null,
        )
        requestTileRefresh(context)
    }

    fun setConnected(
        context: Context,
        profile: ProxyProfile,
        engineMode: ProxyEngineMode,
        localBridgePort: Int?,
    ) {
        _status.value = VpnRuntimeStatus(
            state = VpnConnectionState.CONNECTED,
            activeProfile = profile,
            engineMode = engineMode,
            connectedSinceMs = System.currentTimeMillis(),
            localBridgePort = localBridgePort,
            errorMessage = null,
        )
        requestTileRefresh(context)
    }

    fun setDisconnected(context: Context) {
        _status.value = VpnRuntimeStatus(
            state = VpnConnectionState.DISCONNECTED,
            activeProfile = null,
            engineMode = _status.value.engineMode,
            connectedSinceMs = null,
            localBridgePort = null,
            errorMessage = null,
        )
        requestTileRefresh(context)
    }

    fun setError(context: Context, profile: ProxyProfile?, engineMode: ProxyEngineMode, message: String) {
        _status.value = VpnRuntimeStatus(
            state = VpnConnectionState.ERROR,
            activeProfile = profile,
            engineMode = engineMode,
            connectedSinceMs = null,
            localBridgePort = null,
            errorMessage = message,
        )
        requestTileRefresh(context)
    }

    fun requestTileRefresh(context: Context) {
        runCatching {
            TileService.requestListeningState(
                context.applicationContext,
                ComponentName(context.applicationContext, ProxyTileService::class.java),
            )
        }
    }
}
