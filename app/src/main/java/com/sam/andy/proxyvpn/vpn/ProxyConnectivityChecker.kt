package com.sam.andy.proxyvpn.vpn

import com.sam.andy.proxyvpn.model.ConnectivityCheckResult
import com.sam.andy.proxyvpn.model.ProxyProfile
import com.sam.andy.proxyvpn.model.ProxyProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets

object ProxyConnectivityChecker {

    private const val TIMEOUT_MS = 3_000
    private const val RAW_TCP_PEEK_TIMEOUT_MS = 180
    private const val MAX_STATUS_LINE_BYTES = 256

    suspend fun check(profile: ProxyProfile): ConnectivityCheckResult = withContext(Dispatchers.IO) {
        checkEndpoint(profile.host, profile.port, profile.protocol)
    }

    suspend fun checkEndpoint(host: String, port: Int, protocol: ProxyProtocol): ConnectivityCheckResult = withContext(Dispatchers.IO) {
        val trimmedHost = host.trim()
        if (trimmedHost.isEmpty() || port !in 1..65535) {
            return@withContext ConnectivityCheckResult.Unreachable("地址或端口无效")
        }

        val startNs = System.nanoTime()
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(trimmedHost, port), TIMEOUT_MS)
            val connectLatencyMs = elapsedMillis(startNs)
            socket.soTimeout = TIMEOUT_MS

            // Perform an actual application-layer protocol probe rather than trusting TCP connect()
            // alone, because Android Emulator's SLIRP NAT (and host TUN proxies) immediately
            // complete a local TCP handshake even when no service is listening on the target port.
            when (protocol) {
                ProxyProtocol.HTTP -> probeHttpProxy(socket, trimmedHost, port, startNs)
                ProxyProtocol.SOCKS5 -> probeSocks5Proxy(socket, startNs)
                ProxyProtocol.RAW_TCP -> probeRawTcp(socket, connectLatencyMs)
            }
        } catch (_: UnknownHostException) {
            ConnectivityCheckResult.Unreachable("无法解析主机名")
        } catch (_: ConnectException) {
            ConnectivityCheckResult.Unreachable("连接被拒绝（目标端口未启动服务）")
        } catch (_: SocketTimeoutException) {
            ConnectivityCheckResult.Unreachable("连接超时（目标未启动服务、不在同一网段或被防火墙拦截）")
        } catch (_: EOFException) {
            ConnectivityCheckResult.Unreachable("连接已断开（目标端口未启动服务）")
        } catch (e: SocketException) {
            ConnectivityCheckResult.Unreachable("连接中断（目标端口未启动服务: ${e.message ?: "reset"}）")
        } catch (e: Exception) {
            val msg = e.message?.take(48) ?: e.javaClass.simpleName
            ConnectivityCheckResult.Unreachable("连接失败: $msg")
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun probeHttpProxy(
        socket: Socket,
        host: String,
        port: Int,
        startNs: Long,
    ): ConnectivityCheckResult {
        val out = socket.getOutputStream()
        val probe = buildString {
            append("HEAD / HTTP/1.1\r\n")
            append("Host: ").append(host).append(':').append(port).append("\r\n")
            append("User-Agent: ProxyVpn-Probe/1.0\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(probe.toByteArray(StandardCharsets.ISO_8859_1))
        out.flush()

        val statusLine = readBoundedLine(socket.getInputStream())
            ?: return ConnectivityCheckResult.Unreachable("无响应（目标端口未启动服务）")

        if (!statusLine.startsWith("HTTP/", ignoreCase = true)) {
            return ConnectivityCheckResult.Unreachable("目标端口响应非 HTTP 协议")
        }

        val statusCode = statusLine.split(' ').getOrNull(1)?.toIntOrNull()
        val latencyMs = elapsedMillis(startNs)
        val detail = if (statusCode == 407) {
            "HTTP 代理可达（需鉴权 407）"
        } else {
            "HTTP 代理可用"
        }
        return ConnectivityCheckResult.Reachable(latencyMs = latencyMs, detail = detail)
    }

    private fun probeSocks5Proxy(
        socket: Socket,
        startNs: Long,
    ): ConnectivityCheckResult {
        val out = socket.getOutputStream()
        val input = DataInputStream(socket.getInputStream())
        out.write(byteArrayOf(0x05, 0x01, 0x00))
        out.flush()

        val ver = input.readUnsignedByte()
        val method = input.readUnsignedByte()
        if (ver != 0x05) {
            return ConnectivityCheckResult.Unreachable("目标端口不是 SOCKS5 服务")
        }
        if (method == 0xFF) {
            return ConnectivityCheckResult.Unreachable("SOCKS5 服务需要鉴权")
        }

        return ConnectivityCheckResult.Reachable(
            latencyMs = elapsedMillis(startNs),
            detail = "SOCKS5 握手成功",
        )
    }

    private fun probeRawTcp(
        socket: Socket,
        connectLatencyMs: Long,
    ): ConnectivityCheckResult {
        // Wait briefly to catch immediate FIN/RST from emulator SLIRP NAT or dead `adb reverse`
        // forwards without sending any bytes that could confuse a custom TCP server.
        socket.soTimeout = RAW_TCP_PEEK_TIMEOUT_MS
        return try {
            val firstByte = socket.getInputStream().read()
            if (firstByte == -1) {
                ConnectivityCheckResult.Unreachable("连接已断开（目标端口未启动服务）")
            } else {
                ConnectivityCheckResult.Reachable(
                    latencyMs = connectLatencyMs,
                    detail = "TCP 端口可达",
                )
            }
        } catch (_: SocketTimeoutException) {
            // Peer kept the connection open waiting for client data -> valid custom TCP listener.
            ConnectivityCheckResult.Reachable(
                latencyMs = connectLatencyMs,
                detail = "TCP 端口可达",
            )
        }
    }

    private fun elapsedMillis(startNs: Long): Long =
        ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)

    private fun readBoundedLine(input: InputStream): String? {
        val buffer = ByteArrayOutputStream(64)
        while (buffer.size() < MAX_STATUS_LINE_BYTES) {
            val b = input.read()
            if (b == -1) {
                return if (buffer.size() == 0) null else String(buffer.toByteArray(), StandardCharsets.ISO_8859_1).trim()
            }
            if (b == '\n'.code) {
                break
            }
            if (b != '\r'.code) {
                buffer.write(b)
            }
        }
        val text = String(buffer.toByteArray(), StandardCharsets.ISO_8859_1).trim()
        return text.ifEmpty { null }
    }
}
