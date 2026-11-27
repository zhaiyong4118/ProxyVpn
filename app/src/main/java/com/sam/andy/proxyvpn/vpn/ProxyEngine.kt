package com.sam.andy.proxyvpn.vpn

import android.net.ProxyInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import com.sam.andy.proxyvpn.model.AppFilterConfig
import com.sam.andy.proxyvpn.model.AppFilterMode
import com.sam.andy.proxyvpn.model.ProxyEngineMode
import com.sam.andy.proxyvpn.model.ProxyProfile
import com.sam.andy.proxyvpn.model.ProxyProtocol

sealed interface EngineStartResult {
    data class Started(val localBridgePort: Int? = null) : EngineStartResult
    data class Failed(val reason: String) : EngineStartResult
}

/**
 * Dual-mode engine abstraction:
 * 1. [SystemHttpProxyEngine] -> Android 10+ VpnService.Builder.setHttpProxy() (lightweight, immediate).
 * 2. [TunForwardEngine] -> Full L3 TUN capture slot ready for native tun2socks (e.g. hev-socks5-tunnel).
 */
interface ProxyEngine {
    val mode: ProxyEngineMode
    fun start(
        service: VpnService,
        profile: ProxyProfile,
        appFilter: AppFilterConfig,
    ): EngineStartResult

    fun stop()
}

class SystemHttpProxyEngine : ProxyEngine {

    override val mode: ProxyEngineMode = ProxyEngineMode.SYSTEM_PROXY

    private var vpnInterface: ParcelFileDescriptor? = null
    private var socksBridge: LocalHttpToSocks5Bridge? = null

    override fun start(
        service: VpnService,
        profile: ProxyProfile,
        appFilter: AppFilterConfig,
    ): EngineStartResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return EngineStartResult.Failed("轻量系统代理模式需要 Android 10 (API 29) 及以上系统")
        }

        stop()

        var bridgePort: Int? = null
        val targetHost: String
        val targetPort: Int

        if (profile.protocol == ProxyProtocol.SOCKS5) {
            val bridge = LocalHttpToSocks5Bridge(
                upstreamHost = profile.host,
                upstreamPort = profile.port,
                protectSocket = { socket -> service.protect(socket) },
            )
            try {
                bridgePort = bridge.start()
                socksBridge = bridge
                targetHost = "127.0.0.1"
                targetPort = bridgePort
            } catch (e: Exception) {
                bridge.stop()
                return EngineStartResult.Failed("本地 SOCKS5 桥接启动失败: ${e.message ?: "未知错误"}")
            }
        } else {
            targetHost = profile.host
            targetPort = profile.port
        }

        return try {
            val builder = service.Builder()
                .setSession("ProxyVpn · ${profile.name}")
                // Dummy local TUN address + /32 route so real traffic stays on Wi-Fi/cellular.
                .addAddress(DUMMY_TUN_ADDRESS, 32)
                .addRoute(DUMMY_TUN_ADDRESS, 32)
                // Allow IPv4 and IPv6 fall-through to underlying network.
                .allowFamily(OsConstants.AF_INET)
                .allowFamily(OsConstants.AF_INET6)
                .setHttpProxy(
                    ProxyInfo.buildDirectProxy(
                        targetHost,
                        targetPort,
                        profile.bypassHosts.ifEmpty { ProxyProfile.DEFAULT_BYPASS_HOSTS },
                    )
                )

            applyPerAppFilter(builder, service.packageName, appFilter)

            val established = builder.establish()
            if (established == null) {
                stop()
                EngineStartResult.Failed("VPN 建立失败，请确认已授予 VPN 权限且无其他冲突 VPN")
            } else {
                vpnInterface = established
                EngineStartResult.Started(localBridgePort = bridgePort)
            }
        } catch (e: Exception) {
            stop()
            EngineStartResult.Failed("启动代理失败: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    override fun stop() {
        runCatching { socksBridge?.stop() }
        socksBridge = null
        runCatching { vpnInterface?.close() }
        vpnInterface = null
    }

    companion object {
        private const val DUMMY_TUN_ADDRESS = "10.215.173.1"

        internal fun applyPerAppFilter(
            builder: VpnService.Builder,
            selfPackageName: String,
            appFilter: AppFilterConfig,
        ) {
            when (appFilter.mode) {
                AppFilterMode.ALL_APPS -> {
                    runCatching { builder.addDisallowedApplication(selfPackageName) }
                }

                AppFilterMode.ALLOW_LIST -> {
                    val targets = appFilter.selectedPackages
                        .filter { it.isNotBlank() && it != selfPackageName }
                    if (targets.isEmpty()) {
                        // Fall back safely so establish() does not fail with an empty allow list.
                        runCatching { builder.addDisallowedApplication(selfPackageName) }
                    } else {
                        targets.forEach { pkg ->
                            runCatching { builder.addAllowedApplication(pkg) }
                        }
                    }
                }

                AppFilterMode.DISALLOW_LIST -> {
                    runCatching { builder.addDisallowedApplication(selfPackageName) }
                    appFilter.selectedPackages
                        .filter { it.isNotBlank() && it != selfPackageName }
                        .forEach { pkg ->
                            runCatching { builder.addDisallowedApplication(pkg) }
                        }
                }
            }
        }
    }
}

/**
 * Extension point for plugging in a native L3-to-proxy engine (e.g., hev-socks5-tunnel / tun2proxy).
 */
interface TunPacketBackend {
    fun start(tunFd: Int, profile: ProxyProfile)
    fun stop()
}

/**
 * Full-traffic TUN capture engine skeleton. Once a [TunPacketBackend] implementation is registered
 * (for example via JNI wrapping hev-socks5-tunnel), this engine routes 0.0.0.0/0 into the TUN FD
 * and hands the FD to the backend so even Flutter and proxy-ignoring apps are captured.
 */
class TunForwardEngine(
    private val backendProvider: () -> TunPacketBackend? = { registeredBackend },
) : ProxyEngine {

    override val mode: ProxyEngineMode = ProxyEngineMode.TUN_FORWARD

    private var vpnInterface: ParcelFileDescriptor? = null
    private var activeBackend: TunPacketBackend? = null

    override fun start(
        service: VpnService,
        profile: ProxyProfile,
        appFilter: AppFilterConfig,
    ): EngineStartResult {
        val backend = backendProvider()
            ?: return EngineStartResult.Failed(
                "TUN 全流量接管已预留扩展接口（TunPacketBackend），当前未集成原生 tun2socks 内核。请切换为「轻量系统代理」使用，或接入 hev-socks5-tunnel 等原生引擎。"
            )

        stop()

        return try {
            val builder = service.Builder()
                .setSession("ProxyVpn TUN · ${profile.name}")
                .setMtu(1500)
                .addAddress("10.215.174.1", 24)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("8.8.8.8")

            SystemHttpProxyEngine.applyPerAppFilter(builder, service.packageName, appFilter)

            val established = builder.establish()
                ?: return EngineStartResult.Failed("TUN 虚拟网卡创建失败，请检查 VPN 权限")

            vpnInterface = established
            activeBackend = backend
            backend.start(established.fd, profile)
            EngineStartResult.Started()
        } catch (e: Exception) {
            stop()
            EngineStartResult.Failed("TUN 转发启动失败: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    override fun stop() {
        runCatching { activeBackend?.stop() }
        activeBackend = null
        runCatching { vpnInterface?.close() }
        vpnInterface = null
    }

    companion object {
        @Volatile
        var registeredBackend: TunPacketBackend? = null

        val isBackendAvailable: Boolean
            get() = registeredBackend != null
    }
}
