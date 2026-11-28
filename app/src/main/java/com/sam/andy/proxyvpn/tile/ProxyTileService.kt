package com.sam.andy.proxyvpn.tile

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.sam.andy.proxyvpn.MainActivity
import com.sam.andy.proxyvpn.R
import com.sam.andy.proxyvpn.data.ProxyConfigRepository
import com.sam.andy.proxyvpn.model.ProxyProfile
import com.sam.andy.proxyvpn.model.VpnConnectionState
import com.sam.andy.proxyvpn.model.VpnRuntimeStatus
import com.sam.andy.proxyvpn.vpn.ProxyVpnService
import com.sam.andy.proxyvpn.vpn.VpnStateHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class ProxyTileService : TileService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var listeningJob: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        val repository = ProxyConfigRepository.getInstance(this)
        refreshTile(VpnStateHolder.currentStatus, repository.currentState.selectedProfile)

        // Continuously observe live state while the Quick Settings panel is open,
        // because requestListeningState() may not re-trigger onStartListening() when already listening.
        listeningJob?.cancel()
        listeningJob = serviceScope.launch {
            combine(VpnStateHolder.status, repository.state) { runtime, config ->
                runtime to config.selectedProfile
            }.collect { (runtime, selectedProfile) ->
                refreshTile(runtime, selectedProfile)
            }
        }
    }

    override fun onStopListening() {
        listeningJob?.cancel()
        listeningJob = null
        super.onStopListening()
    }

    override fun onDestroy() {
        listeningJob?.cancel()
        listeningJob = null
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        val runtime = VpnStateHolder.currentStatus
        val selectedProfile = ProxyConfigRepository.getInstance(this).currentState.selectedProfile
        if (runtime.isActive) {
            // Apply immediate optimistic UI feedback before async service stop completes.
            applyTileState(
                state = if (selectedProfile != null) Tile.STATE_INACTIVE else Tile.STATE_UNAVAILABLE,
                subtitle = selectedProfile?.let { "${it.name} · ${it.port}" } ?: "未配置",
            )
            ProxyVpnService.stop(this)
            return
        }

        if (selectedProfile == null) {
            openMainActivity(autoConnect = false)
            return
        }

        // VpnService.prepare returns null when VPN consent is already granted.
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent == null) {
            // Apply immediate optimistic UI feedback while foreground service starts.
            applyTileState(
                state = Tile.STATE_ACTIVE,
                subtitle = "连接中...",
            )
            ProxyVpnService.start(this, selectedProfile)
        } else {
            openMainActivity(autoConnect = true)
        }
    }

    private fun refreshTile(runtime: VpnRuntimeStatus, selectedProfile: ProxyProfile?) {
        when (runtime.state) {
            VpnConnectionState.CONNECTED -> {
                applyTileState(
                    state = Tile.STATE_ACTIVE,
                    subtitle = runtime.activeProfile?.let { "${it.name} · ${it.port}" } ?: "已连接",
                )
            }

            VpnConnectionState.CONNECTING -> {
                applyTileState(
                    state = Tile.STATE_ACTIVE,
                    subtitle = "连接中...",
                )
            }

            VpnConnectionState.DISCONNECTED, VpnConnectionState.ERROR -> {
                applyTileState(
                    state = if (selectedProfile != null) Tile.STATE_INACTIVE else Tile.STATE_UNAVAILABLE,
                    subtitle = selectedProfile?.let { "${it.name} · ${it.port}" } ?: "未配置",
                )
            }
        }
    }

    private fun applyTileState(state: Int, subtitle: String) {
        val tile = qsTile ?: return
        tile.label = getString(R.string.tile_label)
        tile.state = state
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = subtitle
        }
        tile.updateTile()
    }

    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun openMainActivity(autoConnect: Boolean) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_AUTO_CONNECT, autoConnect)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                2001,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            startActivityAndCollapse(intent)
        }
    }
}
