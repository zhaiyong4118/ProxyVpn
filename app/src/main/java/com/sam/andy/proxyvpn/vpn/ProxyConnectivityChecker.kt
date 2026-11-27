package com.sam.andy.proxyvpn.vpn

import com.sam.andy.proxyvpn.model.ConnectivityCheckResult
import com.sam.andy.proxyvpn.model.ProxyProfile
import com.sam.andy.proxyvpn.model.ProxyProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException

object ProxyConnectivityChecker {

    private const val TIMEOUT_MS = 3_000

    suspend fun check(profile: ProxyProfile): ConnectivityCheckResult = withContext(Dispatchers.IO) {
        checkEndpoint(profile.host, profile.port, profile.protocol)
    }

    suspend fun checkEndpoint(
        host: String,
        port: Int,
        protocol: ProxyProtocol,
    ): ConnectivityCheckResult = withContext(Dispatchers.IO) {
        val trimmedHost = host.trim()
        if (trimmedHost.isEmpty() || port !in 1..65535) {
            return@withContext ConnectivityCheckResult.Unreachable("地址或端口无效")
        }

        val startNs = System.nanoTime()
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(trimmedHost, port), TIMEOUT_MS)
            socket.soTimeout = TIMEOUT_MS

            if (protocol == ProxyProtocol.SOCKS5) {
                val out = socket.getOutputStream()
                val input = DataInputStream(socket.getInputStream())
                out.write(byteArrayOf(0x05, 0x01, 0x00))
                out.flush()
                val ver = input.readUnsignedByte()
                val method = input.readUnsignedByte()
                if (ver != 0x05) {
                    return@withContext ConnectivityCheckResult.Unreachable("目标端口不是 SOCKS5 服务")
                }
                if (method == 0xFF) {
                    return@withContext ConnectivityCheckResult.Unreachable("SOCKS5 服务需要鉴权")
                }
            }

            val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            val detail = when (protocol) {
                ProxyProtocol.HTTP -> "TCP 可达"
                ProxyProtocol.SOCKS5 -> "SOCKS5 握手成功"
            }
            ConnectivityCheckResult.Reachable(latencyMs = latencyMs, detail = detail)
        } catch (_: UnknownHostException) {
            ConnectivityCheckResult.Unreachable("无法解析主机名")
        } catch (_: SocketTimeoutException) {
            ConnectivityCheckResult.Unreachable("连接超时（检查同一局域网/防火墙）")
        } catch (e: Exception) {
            val msg = e.message?.take(48) ?: e.javaClass.simpleName
            ConnectivityCheckResult.Unreachable("连接失败: $msg")
        } finally {
            runCatching { socket.close() }
        }
    }
}
