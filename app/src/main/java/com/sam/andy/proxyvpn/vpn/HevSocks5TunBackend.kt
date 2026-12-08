package com.sam.andy.proxyvpn.vpn

import android.content.Context
import com.wgtunnel.hevtunnel.TProxyService
import java.io.File

/**
 * Native L3 TUN-to-SOCKS5 backend powered by `hev-socks5-tunnel` (`com.wgtunnel:hevtunnel`).
 *
 * Uses `mapdns` (Fake-IP DNS responder at 198.18.0.2:53 -> pool 100.64.0.0/10) so apps resolve
 * domains through the TUN interface and `hev-socks5-tunnel` forwards original hostnames via
 * SOCKS5 DOMAINNAME requests—ensuring capture tools like Proxyman/Charles see real domain names
 * even for HTTP-only proxies without UDP support.
 */
class HevSocks5TunBackend : TunPacketBackend {

    override fun start(
        context: Context,
        tunFd: Int,
        socksHost: String,
        socksPort: Int,
        mtu: Int,
        enableMapDns: Boolean,
    ) {
        // Ensure any stale native tunnel instance is cleanly stopped before restarting.
        stopInternal()

        val configFile = File(context.cacheDir, CONFIG_FILE_NAME)
        val yaml = buildHevTunnelYaml(
            mtu = mtu,
            socksHost = socksHost,
            socksPort = socksPort,
            enableMapDns = enableMapDns,
        )
        configFile.writeText(yaml)

        val started = TProxyService.TProxyStartService(configFile.absolutePath, tunFd)
        if (!started) {
            throw IllegalStateException("hev-socks5-tunnel 原生引擎启动失败 (TProxyStartService 返回 false)")
        }
    }

    override fun stop() {
        stopInternal()
    }

    private fun stopInternal() {
        runCatching {
            if (TProxyService.TProxyIsRunning()) {
                TProxyService.TProxyStopService()
                // Give native event loop a brief moment to exit before closing the TUN fd.
                val deadline = System.nanoTime() + STOP_WAIT_NS
                while (TProxyService.TProxyIsRunning() && System.nanoTime() < deadline) {
                    Thread.sleep(10L)
                }
            }
        }
    }

    companion object {
        private const val CONFIG_FILE_NAME = "hev_tproxy.yml"
        private const val TASK_STACK_SIZE = 81920
        private const val STOP_WAIT_NS = 300_000_000L

        const val TUN_MTU = 8500
        const val TUN_IPV4_ADDRESS = "10.215.174.1"
        const val MAPDNS_ADDRESS = "198.18.0.2"
        const val MAPDNS_PORT = 53
        const val MAPDNS_NETWORK = "100.64.0.0"
        const val MAPDNS_NETMASK = "255.192.0.0"
        const val MAPDNS_CACHE_SIZE = 10_000

        internal fun buildHevTunnelYaml(
            mtu: Int,
            socksHost: String,
            socksPort: Int,
            enableMapDns: Boolean = true,
        ): String {
            return buildString {
                appendLine("misc:")
                appendLine("  task-stack-size: $TASK_STACK_SIZE")
                appendLine("tunnel:")
                appendLine("  mtu: $mtu")
                appendLine("  ipv4: $TUN_IPV4_ADDRESS")
                appendLine("socks5:")
                appendLine("  port: $socksPort")
                appendLine("  address: '$socksHost'")
                appendLine("  udp: 'udp'")
                if (enableMapDns) {
                    appendLine("mapdns:")
                    appendLine("  address: $MAPDNS_ADDRESS")
                    appendLine("  port: $MAPDNS_PORT")
                    appendLine("  network: $MAPDNS_NETWORK")
                    appendLine("  netmask: $MAPDNS_NETMASK")
                    appendLine("  cache-size: $MAPDNS_CACHE_SIZE")
                }
            }
        }
    }
}
