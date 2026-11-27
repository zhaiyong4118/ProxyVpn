package com.sam.andy.proxyvpn.vpn

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight loopback HTTP/HTTPS proxy server that forwards every request to an upstream
 * SOCKS5 server (RFC 1928, no-auth). This lets Android's VpnService.Builder.setHttpProxy()
 * seamlessly target SOCKS5 desktop proxies without needing a native tun2socks engine.
 */
class LocalHttpToSocks5Bridge(
    private val upstreamHost: String,
    private val upstreamPort: Int,
    private val protectSocket: (Socket) -> Unit = {},
) {
    private val running = AtomicBoolean(false)
    private val executor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "ProxyVpn-SocksBridge").apply { isDaemon = true }
    }
    private val activeSockets: MutableSet<Socket> = Collections.synchronizedSet(HashSet())

    @Volatile
    private var serverSocket: ServerSocket? = null

    val localPort: Int
        get() = serverSocket?.localPort ?: -1

    fun start(): Int {
        if (!running.compareAndSet(false, true)) {
            return localPort
        }
        val server = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
        serverSocket = server
        executor.execute { acceptLoop(server) }
        return server.localPort
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        runCatching { serverSocket?.close() }
        serverSocket = null
        synchronized(activeSockets) {
            activeSockets.forEach { socket -> runCatching { socket.close() } }
            activeSockets.clear()
        }
        executor.shutdownNow()
    }

    private fun acceptLoop(server: ServerSocket) {
        while (running.get() && !server.isClosed) {
            val client = try {
                server.accept()
            } catch (_: IOException) {
                break
            }
            activeSockets.add(client)
            executor.execute {
                try {
                    handleClient(client)
                } catch (_: Exception) {
                    // Best-effort local relay; individual connection errors are non-fatal.
                } finally {
                    activeSockets.remove(client)
                    runCatching { client.close() }
                }
            }
        }
    }

    private fun handleClient(client: Socket) {
        client.soTimeout = CLIENT_HEADER_TIMEOUT_MS
        val clientIn = client.getInputStream()
        val clientOut = client.getOutputStream()

        val headerText = readHttpHeaderBlock(clientIn) ?: return
        val lines = headerText.split("\r\n")
        val requestLine = lines.firstOrNull().orEmpty().trim()
        val parts = requestLine.split(" ")
        if (parts.size < 3) {
            writeErrorResponse(clientOut, 400, "Bad Request")
            return
        }

        val method = parts[0]
        val target = parts[1]
        val version = parts[2]

        if (method.equals("CONNECT", ignoreCase = true)) {
            val endpoint = parseConnectTarget(target)
            if (endpoint == null) {
                writeErrorResponse(clientOut, 400, "Invalid CONNECT target")
                return
            }
            val upstream = openSocks5Tunnel(endpoint.first, endpoint.second)
            if (upstream == null) {
                writeErrorResponse(clientOut, 502, "Bad Gateway (SOCKS5 connect failed)")
                return
            }
            activeSockets.add(upstream)
            try {
                client.soTimeout = 0
                upstream.soTimeout = 0
                clientOut.write(
                    "HTTP/1.1 200 Connection Established\r\nProxy-Agent: ProxyVpn\r\n\r\n"
                        .toByteArray(StandardCharsets.ISO_8859_1)
                )
                clientOut.flush()
                relayBidirectional(client, upstream)
            } finally {
                activeSockets.remove(upstream)
                runCatching { upstream.close() }
            }
        } else {
            val rewritten = rewritePlainHttpRequest(method, target, version, lines.drop(1))
            if (rewritten == null) {
                writeErrorResponse(clientOut, 400, "Invalid HTTP proxy request")
                return
            }
            val upstream = openSocks5Tunnel(rewritten.host, rewritten.port)
            if (upstream == null) {
                writeErrorResponse(clientOut, 502, "Bad Gateway (SOCKS5 connect failed)")
                return
            }
            activeSockets.add(upstream)
            try {
                client.soTimeout = 0
                upstream.soTimeout = 0
                val upstreamOut = upstream.getOutputStream()
                upstreamOut.write(rewritten.rawHeaders.toByteArray(StandardCharsets.ISO_8859_1))
                upstreamOut.flush()
                relayBidirectional(client, upstream)
            } finally {
                activeSockets.remove(upstream)
                runCatching { upstream.close() }
            }
        }
    }

    private fun openSocks5Tunnel(targetHost: String, targetPort: Int): Socket? {
        val socket = Socket()
        return try {
            protectSocket(socket)
            socket.connect(InetSocketAddress(upstreamHost, upstreamPort), UPSTREAM_CONNECT_TIMEOUT_MS)
            socket.soTimeout = UPSTREAM_HANDSHAKE_TIMEOUT_MS

            val out = socket.getOutputStream()
            val input = DataInputStream(socket.getInputStream())

            // Greeting: VER=5, NMETHODS=1, METHOD=0 (No Auth)
            out.write(byteArrayOf(0x05, 0x01, 0x00))
            out.flush()

            val ver = input.readUnsignedByte()
            val method = input.readUnsignedByte()
            if (ver != 0x05 || method != 0x00) {
                socket.close()
                return null
            }

            // CONNECT request
            val request = buildSocks5ConnectRequest(targetHost, targetPort)
            out.write(request)
            out.flush()

            val replyVer = input.readUnsignedByte()
            val replyCode = input.readUnsignedByte()
            input.readUnsignedByte() // RSV
            val atyp = input.readUnsignedByte()
            when (atyp) {
                0x01 -> input.readFully(ByteArray(4 + 2))
                0x03 -> {
                    val domainLen = input.readUnsignedByte()
                    input.readFully(ByteArray(domainLen + 2))
                }
                0x04 -> input.readFully(ByteArray(16 + 2))
                else -> {
                    socket.close()
                    return null
                }
            }

            if (replyVer != 0x05 || replyCode != 0x00) {
                socket.close()
                return null
            }
            socket
        } catch (_: Exception) {
            runCatching { socket.close() }
            null
        }
    }

    private fun relayBidirectional(client: Socket, upstream: Socket) {
        val upstreamToClient = executor.submit {
            copyStream(upstream.getInputStream(), client.getOutputStream())
            runCatching { client.shutdownOutput() }
        }
        try {
            copyStream(client.getInputStream(), upstream.getOutputStream())
            runCatching { upstream.shutdownOutput() }
        } finally {
            runCatching { upstreamToClient.get() }
        }
    }

    private fun copyStream(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(16 * 1024)
        try {
            while (running.get()) {
                val read = input.read(buffer)
                if (read <= 0) break
                output.write(buffer, 0, read)
                output.flush()
            }
        } catch (_: IOException) {
            // Stream closed or reset.
        }
    }

    private fun writeErrorResponse(output: OutputStream, status: Int, reason: String) {
        runCatching {
            val response = "HTTP/1.1 $status $reason\r\nConnection: close\r\nContent-Length: 0\r\n\r\n"
            output.write(response.toByteArray(StandardCharsets.ISO_8859_1))
            output.flush()
        }
    }

    internal data class RewrittenHttpRequest(
        val host: String,
        val port: Int,
        val rawHeaders: String,
    )

    companion object {
        private const val MAX_HEADER_BYTES = 64 * 1024
        private const val CLIENT_HEADER_TIMEOUT_MS = 15_000
        private const val UPSTREAM_CONNECT_TIMEOUT_MS = 8_000
        private const val UPSTREAM_HANDSHAKE_TIMEOUT_MS = 8_000

        internal fun readHttpHeaderBlock(input: InputStream): String? {
            val out = ByteArrayOutputStream(512)
            var matched = 0
            while (out.size() < MAX_HEADER_BYTES) {
                val b = input.read()
                if (b == -1) return null
                out.write(b)
                matched = when {
                    matched == 0 && b == '\r'.code -> 1
                    matched == 1 && b == '\n'.code -> 2
                    matched == 2 && b == '\r'.code -> 3
                    matched == 3 && b == '\n'.code -> 4
                    b == '\r'.code -> 1
                    else -> 0
                }
                if (matched == 4) {
                    return String(out.toByteArray(), StandardCharsets.ISO_8859_1)
                }
            }
            return null
        }

        internal fun parseConnectTarget(target: String): Pair<String, Int>? {
            val trimmed = target.trim()
            if (trimmed.isEmpty()) return null
            return if (trimmed.startsWith("[")) {
                val closing = trimmed.indexOf(']')
                if (closing <= 1) return null
                val host = trimmed.substring(1, closing)
                val port = if (closing + 1 < trimmed.length && trimmed[closing + 1] == ':') {
                    trimmed.substring(closing + 2).toIntOrNull() ?: return null
                } else {
                    443
                }
                if (port !in 1..65535) null else host to port
            } else {
                val colon = trimmed.lastIndexOf(':')
                if (colon <= 0) {
                    trimmed to 443
                } else {
                    val host = trimmed.substring(0, colon)
                    val port = trimmed.substring(colon + 1).toIntOrNull() ?: return null
                    if (host.isBlank() || port !in 1..65535) null else host to port
                }
            }
        }

        internal fun rewritePlainHttpRequest(
            method: String,
            target: String,
            version: String,
            headerLines: List<String>,
        ): RewrittenHttpRequest? {
            var host: String? = null
            var port = 80
            var path = target

            if (target.startsWith("http://", ignoreCase = true) ||
                target.startsWith("https://", ignoreCase = true)
            ) {
                val uri = runCatching { URI(target) }.getOrNull() ?: return null
                host = uri.host
                port = if (uri.port > 0) uri.port else if (uri.scheme.equals("https", true)) 443 else 80
                val rawPath = uri.rawPath.orEmpty().ifEmpty { "/" }
                path = if (!uri.rawQuery.isNullOrEmpty()) "$rawPath?${uri.rawQuery}" else rawPath
            }

            val filteredHeaders = ArrayList<String>(headerLines.size + 1)
            for (line in headerLines) {
                if (line.isBlank()) continue
                if (line.startsWith("Proxy-Connection:", ignoreCase = true)) continue
                if (line.startsWith("Connection:", ignoreCase = true)) continue
                if (host == null && line.startsWith("Host:", ignoreCase = true)) {
                    val hostValue = line.substringAfter(':').trim()
                    val parsed = parseConnectTarget(hostValue)
                    if (parsed != null) {
                        host = parsed.first
                        port = if (hostValue.contains(':')) parsed.second else 80
                    }
                }
                filteredHeaders.add(line)
            }

            val resolvedHost = host?.takeIf { it.isNotBlank() } ?: return null
            if (port !in 1..65535) return null

            val sb = StringBuilder()
            sb.append(method).append(' ').append(path).append(' ').append(version).append("\r\n")
            for (header in filteredHeaders) {
                sb.append(header).append("\r\n")
            }
            sb.append("Connection: close\r\n\r\n")
            return RewrittenHttpRequest(resolvedHost, port, sb.toString())
        }

        internal fun buildSocks5ConnectRequest(host: String, port: Int): ByteArray {
            val out = ByteArrayOutputStream(32)
            out.write(0x05) // VER
            out.write(0x01) // CMD = CONNECT
            out.write(0x00) // RSV

            val ipv4 = parseIpv4Literal(host)
            if (ipv4 != null) {
                out.write(0x01) // ATYP = IPv4
                out.write(ipv4)
            } else {
                val domainBytes = host.toByteArray(StandardCharsets.UTF_8)
                require(domainBytes.size <= 255) { "Domain name too long for SOCKS5" }
                out.write(0x03) // ATYP = DOMAINNAME
                out.write(domainBytes.size)
                out.write(domainBytes)
            }
            out.write((port ushr 8) and 0xFF)
            out.write(port and 0xFF)
            return out.toByteArray()
        }

        private fun parseIpv4Literal(host: String): ByteArray? {
            val parts = host.split('.')
            if (parts.size != 4) return null
            val bytes = ByteArray(4)
            for (i in 0..3) {
                val num = parts[i].toIntOrNull() ?: return null
                if (num !in 0..255) return null
                bytes[i] = num.toByte()
            }
            return runCatching {
                val addr = InetAddress.getByAddress(bytes)
                if (addr is Inet4Address) addr.address else null
            }.getOrNull()
        }
    }
}
