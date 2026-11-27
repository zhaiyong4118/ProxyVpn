package com.sam.andy.proxyvpn

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.sam.andy.proxyvpn.ui.ProxyEffect
import com.sam.andy.proxyvpn.ui.ProxyEvent
import com.sam.andy.proxyvpn.ui.ProxyHomeScreen
import com.sam.andy.proxyvpn.ui.ProxyViewModel
import com.sam.andy.proxyvpn.ui.theme.ProxyVpnTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: ProxyViewModel by viewModels()

    private val vpnConsentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            viewModel.onEvent(ProxyEvent.VpnConsentGranted)
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ ->
        // Foreground VPN service works even without notification permission; no blocking needed.
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()
        observeEffects()

        setContent {
            ProxyVpnTheme {
                val uiState by viewModel.uiState.collectAsState()
                ProxyHomeScreen(
                    uiState = uiState,
                    onEvent = viewModel::onEvent,
                )
            }
        }

        handleAutoConnectIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAutoConnectIntent(intent)
    }

    private fun observeEffects() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.effects.collect { effect ->
                    when (effect) {
                        ProxyEffect.RequestVpnConsent -> requestVpnStartWithConsent()
                    }
                }
            }
        }
    }

    private fun handleAutoConnectIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_AUTO_CONNECT, false) == true) {
            intent.removeExtra(EXTRA_AUTO_CONNECT)
            viewModel.onEvent(ProxyEvent.AutoConnectFromTile)
        }
    }

    private fun requestVpnStartWithConsent() {
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent != null) {
            vpnConsentLauncher.launch(prepareIntent)
        } else {
            viewModel.onEvent(ProxyEvent.VpnConsentGranted)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    companion object {
        const val EXTRA_AUTO_CONNECT = "extra_auto_connect"
    }
}
