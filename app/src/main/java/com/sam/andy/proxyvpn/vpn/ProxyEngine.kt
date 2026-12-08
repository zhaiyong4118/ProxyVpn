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
interface LocalProxyBridge {
    val localPort: Int
    fun start(): Int
    fun stop()
}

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

        when (profile.protocol) {
            ProxyProtocol.RAW_TCP -> {
                return EngineStartResult.Failed("TCP 透传仅支持「TUN 接管」模式，请在首页切换至 TUN 接管")
            }

            ProxyProtocol.SOCKS5 -> {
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
            }

            ProxyProtocol.HTTP -> {
                targetHost = profile.host
                targetPort = profile.port
            }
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
 * Native L3-to-SOCKS5 engine contract (implemented by [HevSocks5TunBackend]).
 */
interface TunPacketBackend {
    fun start(
        context: android.content.Context,
        tunFd: Int,
        socksHost: String,
        socksPort: Int,
        mtu: Int,
        enableMapDns: Boolean = true,
    )

    fun stop()
}

/**
 * Full-traffic L3 TUN capture engine backed by `hev-socks5-tunnel`.
 *
 * Routes 0.0.0.0/0 and virtual DNS (`198.18.0.2`, handled by `mapdns`) into the TUN interface so
 * Flutter apps, `Proxy.NO_PROXY` clients, and raw TCP sockets are forced through the proxy.
 * - SOCKS5 profiles connect directly from `hev-socks5-tunnel` to the upstream SOCKS5 server.
 * - HTTP/HTTPS profiles automatically spin up [LocalSocks5ToHttpBridge] so `hev-socks5-tunnel`
 *   forwards every connection through `HTTP CONNECT` to Proxyman / Charles / Whistle.
 * - RAW_TCP profiles automatically spin up [LocalSocks5ToRawTcpBridge] so `hev-socks5-tunnel`
 *   forwards raw TCP bytes directly to a custom desktop TCP server without any proxy handshake.
 */
class TunForwardEngine(
    private val backendProvider: () -> TunPacketBackend? = { registeredBackend },
) : ProxyEngine {

    override val mode: ProxyEngineMode = ProxyEngineMode.TUN_FORWARD

    private var vpnInterface: ParcelFileDescriptor? = null
    private var activeBackend: TunPacketBackend? = null
    private var localBridge: LocalProxyBridge? = null

    override fun start(
        service: VpnService,
        profile: ProxyProfile,
        appFilter: AppFilterConfig,
    ): EngineStartResult {
        val backend = backendProvider()
            ?: return EngineStartResult.Failed("未找到 TUN 原生转发引擎实现")

        stop()

        var bridgePort: Int? = null
        val socksHost: String
        val socksPort: Int
        var routePlan: TunRoutePlan = TunRoutePlan.FullWithMapDns

        when (profile.protocol) {
            ProxyProtocol.HTTP -> {
                val bridge = LocalSocks5ToHttpBridge(
                    upstreamHost = profile.host,
                    upstreamPort = profile.port,
                    bypassHosts = profile.bypassHosts,
                    protectSocket = { socket -> service.protect(socket) },
                )
                try {
                    bridgePort = bridge.start()
                    localBridge = bridge
                    socksHost = "127.0.0.1"
                    socksPort = bridgePort
                } catch (e: Exception) {
                    bridge.stop()
                    return EngineStartResult.Failed("本地 HTTP 转发桥接启动失败: ${e.message ?: "未知错误"}")
                }
            }

            ProxyProtocol.RAW_TCP -> {
                val invalidTargets = ForwardTargetMatcher.findInvalidRules(profile.forwardTargets)
                if (invalidTargets.isNotEmpty()) {
                    return EngineStartResult.Failed("转发目标规则无效: ${invalidTargets.joinToString(", ")}")
                }
                val parsedTargets = ForwardTargetMatcher.parseRules(profile.forwardTargets)
                routePlan = ForwardTargetMatcher.buildTunRoutePlan(parsedTargets)

                val bridge = LocalSocks5ToRawTcpBridge(
                    upstreamHost = profile.host,
                    upstreamPort = profile.port,
                    bypassHosts = profile.bypassHosts,
                    forwardTargetRules = parsedTargets,
                    protectSocket = { socket -> service.protect(socket) },
                )
                try {
                    bridgePort = bridge.start()
                    localBridge = bridge
                    socksHost = "127.0.0.1"
                    socksPort = bridgePort
                } catch (e: Exception) {
                    bridge.stop()
                    return EngineStartResult.Failed("本地 TCP 透传桥接启动失败: ${e.message ?: "未知错误"}")
                }
            }

            ProxyProtocol.SOCKS5 -> {
                val resolved = resolveProxyHostToIp(profile.host)
                    ?: return EngineStartResult.Failed("无法解析代理主机地址: ${profile.host}")
                socksHost = resolved
                socksPort = profile.port
            }
        }

        return try {
            val mtu = HevSocks5TunBackend.TUN_MTU
            val builder = service.Builder()
                .setSession("ProxyVpn TUN · ${profile.name}")
                .setMtu(mtu)
                .addAddress(HevSocks5TunBackend.TUN_IPV4_ADDRESS, 24)

            val enableMapDns = when (val plan = routePlan) {
                TunRoutePlan.FullWithMapDns -> {
                    builder
                        .addRoute("0.0.0.0", 0)
                        // Virtual DNS server handled locally inside hev-socks5-tunnel's mapdns module.
                        .addDnsServer(HevSocks5TunBackend.MAPDNS_ADDRESS)
                    true
                }

                is TunRoutePlan.SpecificIpv4Only -> {
                    plan.routes.forEach { route ->
                        builder.addRoute(route.address, route.prefixLength)
                    }
                    // Allow non-matching IPv4 and all IPv6 traffic to fall through to underlying network.
                    builder
                        .allowFamily(OsConstants.AF_INET)
                        .allowFamily(OsConstants.AF_INET6)
                    false
                }
            }

            // Self package is always excluded inside applyPerAppFilter so native sockets & local bridge never loop.
            SystemHttpProxyEngine.applyPerAppFilter(builder, service.packageName, appFilter)

            val established = builder.establish()
            if (established == null) {
                stop()
                return EngineStartResult.Failed("TUN 虚拟网卡创建失败，请检查 VPN 权限且无其他冲突 VPN")
            }

            vpnInterface = established
            activeBackend = backend
            // Pass getFd() (NOT detachFd) because hev-socks5-tunnel never closes an external TUN fd.
            backend.start(
                context = service.applicationContext,
                tunFd = established.fd,
                socksHost = socksHost,
                socksPort = socksPort,
                mtu = mtu,
                enableMapDns = enableMapDns,
            )
            EngineStartResult.Started(localBridgePort = bridgePort)
        } catch (e: Throwable) {
            stop()
            EngineStartResult.Failed("TUN 转发启动失败: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    override fun stop() {
        // Stop native tunnel first so it stops reading before we close the TUN fd.
        runCatching { activeBackend?.stop() }
        activeBackend = null
        runCatching { vpnInterface?.close() }
        vpnInterface = null
        runCatching { localBridge?.stop() }
        localBridge = null
    }

    companion object {
        @Volatile
        var registeredBackend: TunPacketBackend? = HevSocks5TunBackend()

        val isBackendAvailable: Boolean
            get() = registeredBackend != null

        private fun resolveProxyHostToIp(host: String): String? {
            val trimmed = host.trim()
            if (trimmed.isEmpty()) return null
            return runCatching {
                java.net.InetAddress.getByName(trimmed).hostAddress
            }.getOrNull()
        }
    }
}
