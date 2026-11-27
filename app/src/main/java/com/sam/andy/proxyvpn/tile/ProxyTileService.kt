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
import com.sam.andy.proxyvpn.model.VpnConnectionState
import com.sam.andy.proxyvpn.vpn.ProxyVpnService
import com.sam.andy.proxyvpn.vpn.VpnStateHolder

class ProxyTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val runtime = VpnStateHolder.currentStatus
        if (runtime.isActive) {
            ProxyVpnService.stop(this)
            refreshTile()
            return
        }

        val selectedProfile = ProxyConfigRepository.getInstance(this).currentState.selectedProfile
        if (selectedProfile == null) {
            openMainActivity(autoConnect = false)
            return
        }

        // VpnService.prepare returns null when VPN consent is already granted.
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent == null) {
            ProxyVpnService.start(this, selectedProfile)
            refreshTile()
        } else {
            openMainActivity(autoConnect = true)
        }
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val runtime = VpnStateHolder.currentStatus
        val selectedProfile = ProxyConfigRepository.getInstance(this).currentState.selectedProfile

        tile.label = getString(R.string.tile_label)

        when (runtime.state) {
            VpnConnectionState.CONNECTED -> {
                tile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = runtime.activeProfile?.let { "${it.name} · ${it.port}" } ?: "已连接"
                }
            }

            VpnConnectionState.CONNECTING -> {
                tile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "连接中..."
                }
            }

            VpnConnectionState.DISCONNECTED, VpnConnectionState.ERROR -> {
                tile.state = if (selectedProfile != null) Tile.STATE_INACTIVE else Tile.STATE_UNAVAILABLE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = selectedProfile?.let { "${it.name} · ${it.port}" } ?: "未配置"
                }
            }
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
