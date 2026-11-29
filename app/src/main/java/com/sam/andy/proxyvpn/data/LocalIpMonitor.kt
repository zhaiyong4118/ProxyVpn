package com.sam.andy.proxyvpn.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.sam.andy.proxyvpn.model.LanTransport
import com.sam.andy.proxyvpn.model.LocalLanIpInfo
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import java.net.Inet4Address
import java.net.NetworkInterface

internal data class NetworkIpCandidate(
    val transport: LanTransport?,
    val isVpn: Boolean,
    val interfaceName: String? = null,
    val ipv4Addresses: List<String>,
)

private val EXCLUDED_INTERFACE_PREFIXES = listOf(
    "tun",
    "tap",
    "ppp",
    "dummy",
    "lo",
    "rmnet",
    "ccmni",
    "pdp",
    "v4-",
    "clat",
)

internal fun isExcludedInterfaceName(interfaceName: String?): Boolean {
    val normalized = interfaceName?.trim()?.lowercase() ?: return false
    if (normalized.isEmpty()) return false
    return EXCLUDED_INTERFACE_PREFIXES.any { prefix -> normalized.startsWith(prefix) }
}

internal fun inferLanTransportFromInterfaceName(interfaceName: String?): LanTransport? {
    val normalized = interfaceName?.trim()?.lowercase() ?: return null
    if (normalized.isEmpty() || isExcludedInterfaceName(normalized)) return null
    return when {
        normalized.startsWith("wlan") || normalized.startsWith("swlan") || normalized.startsWith("wifi") ->
            LanTransport.WIFI

        normalized.startsWith("eth") || normalized.startsWith("en") ->
            LanTransport.ETHERNET

        else -> null
    }
}

internal fun parseIpv4Octets(address: String): IntArray? {
    val trimmed = address.trim()
    if (trimmed.isEmpty() || trimmed.contains(':') || trimmed.contains('%')) return null
    val parts = trimmed.split('.')
    if (parts.size != 4) return null
    val octets = IntArray(4)
    for (i in 0 until 4) {
        val part = parts[i]
        if (part.isEmpty() || (part.length > 1 && part.startsWith('0'))) return null
        val value = part.toIntOrNull() ?: return null
        if (value !in 0..255) return null
        octets[i] = value
    }
    return octets
}

internal fun isValidLanIpv4(address: String): Boolean {
    val octets = parseIpv4Octets(address) ?: return false
    val first = octets[0]
    val second = octets[1]
    // Exclude unspecified (0.0.0.0/8), loopback (127.0.0.0/8), link-local (169.254.0.0/16),
    // multicast (224.0.0.0/4), and reserved/broadcast (240.0.0.0/4).
    if (first == 0 || first == 127 || first >= 224) return false
    if (first == 169 && second == 254) return false
    return true
}

internal fun isPrivateLanIpv4(address: String): Boolean {
    val octets = parseIpv4Octets(address) ?: return false
    val first = octets[0]
    val second = octets[1]
    return when {
        first == 192 && second == 168 -> true
        first == 10 -> true
        first == 172 && second in 16..31 -> true
        else -> false
    }
}

/**
 * Selects the best local LAN IPv4 address from active network candidates.
 *
 * Strictly ignores VPN interfaces/transports so turning ProxyVpn on never leaks the
 * virtual TUN address into the displayed LAN IP. Prefers Wi-Fi over Ethernet and
 * RFC-1918 private LAN addresses over other routable IPv4 addresses.
 */
internal fun selectBestLanIp(candidates: Collection<NetworkIpCandidate>): LocalLanIpInfo {
    var bestEthernet: LocalLanIpInfo? = null

    for (candidate in candidates) {
        if (candidate.isVpn) continue
        if (isExcludedInterfaceName(candidate.interfaceName)) continue
        val transport = candidate.transport ?: continue

        val validIpv4s = candidate.ipv4Addresses
            .map { it.trim() }
            .filter { isValidLanIpv4(it) }
        val chosenIp = validIpv4s.firstOrNull { isPrivateLanIpv4(it) } ?: validIpv4s.firstOrNull() ?: continue

        when (transport) {
            LanTransport.WIFI -> return LocalLanIpInfo(
                ipAddress = chosenIp,
                transport = LanTransport.WIFI,
            )

            LanTransport.ETHERNET -> if (bestEthernet == null) {
                bestEthernet = LocalLanIpInfo(
                    ipAddress = chosenIp,
                    transport = LanTransport.ETHERNET,
                )
            }
        }
    }

    return bestEthernet ?: LocalLanIpInfo()
}

/**
 * Observes the device's physical LAN (Wi-Fi / Ethernet) IPv4 address via [ConnectivityManager]
 * without requiring location permissions or external network requests.
 */
object LocalIpMonitor {

    private data class TrackedNetwork(
        val capabilities: NetworkCapabilities? = null,
        val linkProperties: LinkProperties? = null,
    ) {
        fun toCandidate(): NetworkIpCandidate? {
            val caps = capabilities ?: return null
            val links = linkProperties ?: return null
            val isVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            val transport = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> LanTransport.WIFI
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> LanTransport.ETHERNET
                else -> null
            }
            val ipv4s = links.linkAddresses
                .mapNotNull { linkAddress ->
                    val addr = linkAddress.address
                    if (addr is Inet4Address) addr.hostAddress else null
                }
            return NetworkIpCandidate(
                transport = transport,
                isVpn = isVpn,
                interfaceName = links.interfaceName,
                ipv4Addresses = ipv4s,
            )
        }
    }

    fun observeLanIp(context: Context): Flow<LocalLanIpInfo> = callbackFlow {
        val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
        trySend(snapshotFromNetworkInterfaces())

        if (cm == null) {
            awaitClose {}
            return@callbackFlow
        }

        val lock = Any()
        val tracked = LinkedHashMap<Network, TrackedNetwork>()

        fun emitCurrentLocked() {
            val candidates = tracked.values.mapNotNull { it.toCandidate() }
            trySend(selectBestLanIp(candidates))
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val initialCaps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull()
                val initialLinks = runCatching { cm.getLinkProperties(network) }.getOrNull()
                synchronized(lock) {
                    val existing = tracked[network]
                    tracked[network] = TrackedNetwork(
                        capabilities = initialCaps ?: existing?.capabilities,
                        linkProperties = initialLinks ?: existing?.linkProperties,
                    )
                    emitCurrentLocked()
                }
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                synchronized(lock) {
                    val existing = tracked[network]
                    tracked[network] = TrackedNetwork(
                        capabilities = networkCapabilities,
                        linkProperties = existing?.linkProperties,
                    )
                    emitCurrentLocked()
                }
            }

            override fun onLinkPropertiesChanged(
                network: Network,
                linkProperties: LinkProperties,
            ) {
                synchronized(lock) {
                    val existing = tracked[network]
                    tracked[network] = TrackedNetwork(
                        capabilities = existing?.capabilities,
                        linkProperties = linkProperties,
                    )
                    emitCurrentLocked()
                }
            }

            override fun onLost(network: Network) {
                synchronized(lock) {
                    tracked.remove(network)
                    emitCurrentLocked()
                }
            }
        }

        // Request all non-VPN networks (no NET_CAPABILITY_INTERNET so offline lab Wi-Fi still matches).
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        val registered = runCatching {
            cm.registerNetworkCallback(request, callback)
        }.isSuccess

        awaitClose {
            if (registered) {
                runCatching { cm.unregisterNetworkCallback(callback) }
            }
        }
    }.distinctUntilChanged()

    private fun snapshotFromNetworkInterfaces(): LocalLanIpInfo {
        val candidates = runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return LocalLanIpInfo()
            val list = mutableListOf<NetworkIpCandidate>()
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback || nif.isVirtual) continue
                val transport = inferLanTransportFromInterfaceName(nif.name) ?: continue
                val ipv4s = buildList {
                    val addrs = nif.inetAddresses
                    while (addrs.hasMoreElements()) {
                        val addr = addrs.nextElement()
                        if (addr is Inet4Address) {
                            addr.hostAddress?.let { add(it) }
                        }
                    }
                }
                if (ipv4s.isNotEmpty()) {
                    list += NetworkIpCandidate(
                        transport = transport,
                        isVpn = false,
                        interfaceName = nif.name,
                        ipv4Addresses = ipv4s,
                    )
                }
            }
            list
        }.getOrDefault(emptyList())

        return selectBestLanIp(candidates)
    }
}
