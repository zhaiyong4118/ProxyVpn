package com.sam.andy.proxyvpn.model

import java.util.UUID

enum class ProxyProtocol(val displayName: String, val shortName: String) {
    HTTP("HTTP / HTTPS", "HTTP"),
    SOCKS5("SOCKS5", "SOCKS5"),
    RAW_TCP("TCP 透传", "TCP");

    companion object {
        fun fromName(name: String?): ProxyProtocol =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: HTTP
    }
}

enum class ProxyEngineMode(val displayName: String, val subtitle: String) {
    SYSTEM_PROXY(
        displayName = "轻量系统代理",
        subtitle = "基于 VpnService.setHttpProxy（Android 10+），零转发损耗，SOCKS5 自动走本地桥接"
    ),
    TUN_FORWARD(
        displayName = "TUN 全流量接管",
        subtitle = "基于 hev-socks5-tunnel 原生引擎 + mapdns，可强制捕获 Flutter 及 Proxy.NO_PROXY 流量"
    );

    companion object {
        fun fromName(name: String?): ProxyEngineMode =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: SYSTEM_PROXY
    }
}

enum class AppFilterMode(val displayName: String, val description: String) {
    ALL_APPS("全部应用", "代理除本应用外的全部流量"),
    ALLOW_LIST("选中应用", "仅勾选的调试 App 走代理，其余直连"),
    DISALLOW_LIST("反选应用", "代理全部应用，但跳过勾选的应用");

    companion object {
        fun fromName(name: String?): AppFilterMode =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: ALL_APPS
    }
}

data class ProxyProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val host: String,
    val port: Int,
    val protocol: ProxyProtocol = ProxyProtocol.HTTP,
    val bypassHosts: List<String> = DEFAULT_BYPASS_HOSTS,
    val forwardTargets: List<String> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val endpoint: String
        get() = "$host:$port"

    companion object {
        val DEFAULT_BYPASS_HOSTS: List<String> = listOf("localhost", "127.0.0.1")
    }
}

data class AppFilterConfig(
    val mode: AppFilterMode = AppFilterMode.ALL_APPS,
    val selectedPackages: Set<String> = emptySet(),
) {
    fun summaryText(): String = when (mode) {
        AppFilterMode.ALL_APPS -> "全部应用"
        AppFilterMode.ALLOW_LIST -> if (selectedPackages.isEmpty()) {
            "仅代理选中（未选择）"
        } else {
            "仅代理 ${selectedPackages.size} 个应用"
        }
        AppFilterMode.DISALLOW_LIST -> if (selectedPackages.isEmpty()) {
            "排除模式（未排除）"
        } else {
            "已排除 ${selectedPackages.size} 个应用"
        }
    }
}

data class ProxyConfigState(
    val profiles: List<ProxyProfile> = emptyList(),
    val selectedProfileId: String? = null,
    val engineMode: ProxyEngineMode = ProxyEngineMode.SYSTEM_PROXY,
    val appFilter: AppFilterConfig = AppFilterConfig(),
) {
    val selectedProfile: ProxyProfile?
        get() = profiles.firstOrNull { it.id == selectedProfileId } ?: profiles.firstOrNull()
}

enum class VpnConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR,
}

data class VpnRuntimeStatus(
    val state: VpnConnectionState = VpnConnectionState.DISCONNECTED,
    val activeProfile: ProxyProfile? = null,
    val engineMode: ProxyEngineMode = ProxyEngineMode.SYSTEM_PROXY,
    val connectedSinceMs: Long? = null,
    val localBridgePort: Int? = null,
    val errorMessage: String? = null,
) {
    val isActive: Boolean
        get() = state == VpnConnectionState.CONNECTED || state == VpnConnectionState.CONNECTING
}

sealed interface ConnectivityCheckResult {
    data object Idle : ConnectivityCheckResult
    data object Checking : ConnectivityCheckResult
    data class Reachable(val latencyMs: Long, val detail: String) : ConnectivityCheckResult
    data class Unreachable(val reason: String) : ConnectivityCheckResult
}

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val isSystemApp: Boolean,
)

enum class LanTransport(val label: String) {
    WIFI("Wi-Fi"),
    ETHERNET("以太网"),
}

data class LocalLanIpInfo(
    val ipAddress: String? = null,
    val transport: LanTransport = LanTransport.WIFI,
) {
    val isConnected: Boolean
        get() = !ipAddress.isNullOrBlank()

    val displayText: String
        get() = if (isConnected) {
            "${transport.label} · $ipAddress"
        } else {
            "Wi-Fi · 未连接"
        }
}
