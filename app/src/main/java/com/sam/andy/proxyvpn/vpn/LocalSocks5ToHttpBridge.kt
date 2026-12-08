package com.sam.andy.proxyvpn.vpn

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight loopback RFC 1928 SOCKS5 server that forwards every TCP CONNECT request to an
 * upstream HTTP proxy using `HTTP CONNECT host:port HTTP/1.1` (or connects directly for bypassed
 * hosts). This allows `hev-socks5-tunnel` to work seamlessly with HTTP-only desktop capture tools
 * such as Proxyman, Charles, and Whistle.
 */
class LocalSocks5ToHttpBridge(
    private val upstreamHost: String,
    private val upstreamPort: Int,
    private val bypassHosts: List<String> = emptyList(),
    private val protectSocket: (Socket) -> Unit = {},
) : LocalProxyBridge {
    private val running = AtomicBoolean(false)
    private val executor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "ProxyVpn-HttpTunBridge").apply { isDaemon = true }
    }
    private val activeSockets: MutableSet<Socket> = Collections.synchronizedSet(HashSet())

    @Volatile
    private var serverSocket: ServerSocket? = null

    override val localPort: Int
        get() = serverSocket?.localPort ?: -1

    override fun start(): Int {
        if (!running.compareAndSet(false, true)) {
            return localPort
        }
        val server = ServerSocket(0, 128, InetAddress.getByName("127.0.0.1"))
        serverSocket = server
        executor.execute { acceptLoop(server) }
        return server.localPort
    }

    override fun stop() {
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
                    // Best-effort local relay; individual connection failures are non-fatal.
                } finally {
                    activeSockets.remove(client)
                    runCatching { client.close() }
                }
            }
        }
    }

    private fun handleClient(client: Socket) {
        client.soTimeout = HANDSHAKE_TIMEOUT_MS
        client.tcpNoDelay = true
        val clientIn = DataInputStream(client.getInputStream())
        val clientOut = client.getOutputStream()

        // 1. SOCKS5 Greeting: VER | NMETHODS | METHODS...
        val ver = clientIn.readUnsignedByte()
        if (ver != 0x05) return
        val nMethods = clientIn.readUnsignedByte()
        val methods = ByteArray(nMethods)
        clientIn.readFully(methods)

        if (!methods.contains(0x00.toByte())) {
            clientOut.write(byteArrayOf(0x05, 0xFF.toByte()))
            clientOut.flush()
            return
        }
        clientOut.write(byteArrayOf(0x05, 0x00))
        clientOut.flush()

        // 2. SOCKS5 Request: VER | CMD | RSV | ATYP | DST.ADDR | DST.PORT
        val request = parseSocks5ConnectRequest(clientIn)
        if (request == null) {
            sendSocks5Reply(clientOut, REP_GENERAL_FAILURE)
            return
        }
        if (request.command != CMD_CONNECT) {
            sendSocks5Reply(clientOut, REP_COMMAND_NOT_SUPPORTED)
            return
        }

        // 3. Connect upstream (directly if bypassed, otherwise via HTTP CONNECT tunnel)
        val upstream = if (matchesBypassHost(request.host, bypassHosts)) {
            openDirectConnection(request.host, request.port)
        } else {
            openHttpConnectTunnel(request.host, request.port)
        }

        if (upstream == null) {
            sendSocks5Reply(clientOut, REP_CONNECTION_REFUSED)
            return
        }

        activeSockets.add(upstream)
        try {
            client.soTimeout = 0
            upstream.soTimeout = 0
            sendSocks5Reply(clientOut, REP_SUCCEEDED)
            relayBidirectional(client, upstream)
        } finally {
            activeSockets.remove(upstream)
            runCatching { upstream.close() }
        }
    }

    private fun openDirectConnection(targetHost: String, targetPort: Int): Socket? {
        val socket = Socket()
        return try {
            protectSocket(socket)
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(targetHost, targetPort), UPSTREAM_CONNECT_TIMEOUT_MS)
            socket
        } catch (_: Exception) {
            runCatching { socket.close() }
            null
        }
    }

    private fun openHttpConnectTunnel(targetHost: String, targetPort: Int): Socket? {
        val socket = Socket()
        return try {
            protectSocket(socket)
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(upstreamHost, upstreamPort), UPSTREAM_CONNECT_TIMEOUT_MS)
            socket.soTimeout = HANDSHAKE_TIMEOUT_MS

            val authority = formatAuthority(targetHost, targetPort)
            val connectRequest = buildString {
                append("CONNECT ").append(authority).append(" HTTP/1.1\r\n")
                append("Host: ").append(authority).append("\r\n")
                append("Proxy-Connection: keep-alive\r\n")
                append("User-Agent: ProxyVpn/1.0\r\n\r\n")
            }

            val out = socket.getOutputStream()
            out.write(connectRequest.toByteArray(StandardCharsets.ISO_8859_1))
            out.flush()

            val responseHeaders = readHttpResponseHeaderBlock(socket.getInputStream())
            if (responseHeaders == null || !isHttpConnectSuccess(responseHeaders)) {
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

    private fun sendSocks5Reply(output: OutputStream, rep: Int) {
        runCatching {
            output.write(
                byteArrayOf(
                    0x05,
                    rep.toByte(),
                    0x00,
                    0x01, // IPv4 BND.ADDR = 0.0.0.0:0
                    0x00, 0x00, 0x00, 0x00,
                    0x00, 0x00,
                )
            )
            output.flush()
        }
    }

    internal data class Socks5Request(
        val command: Int,
        val host: String,
        val port: Int,
    )

    companion object {
        private const val CMD_CONNECT = 0x01
        private const val ATYP_IPV4 = 0x01
        private const val ATYP_DOMAIN = 0x03
        private const val ATYP_IPV6 = 0x04

        private const val REP_SUCCEEDED = 0x00
        private const val REP_GENERAL_FAILURE = 0x01
        private const val REP_CONNECTION_REFUSED = 0x05
        private const val REP_COMMAND_NOT_SUPPORTED = 0x07

        private const val HANDSHAKE_TIMEOUT_MS = 10_000
        private const val UPSTREAM_CONNECT_TIMEOUT_MS = 8_000
        private const val MAX_HEADER_BYTES = 32 * 1024

        internal fun parseSocks5ConnectRequest(input: DataInputStream): Socks5Request? {
            return runCatching {
                val ver = input.readUnsignedByte()
                if (ver != 0x05) return null
                val cmd = input.readUnsignedByte()
                input.readUnsignedByte() // RSV
                val atyp = input.readUnsignedByte()

                val host = when (atyp) {
                    ATYP_IPV4 -> {
                        val addr = ByteArray(4)
                        input.readFully(addr)
                        InetAddress.getByAddress(addr).hostAddress ?: return null
                    }

                    ATYP_DOMAIN -> {
                        val len = input.readUnsignedByte()
                        val domainBytes = ByteArray(len)
                        input.readFully(domainBytes)
                        String(domainBytes, StandardCharsets.UTF_8)
                    }

                    ATYP_IPV6 -> {
                        val addr = ByteArray(16)
                        input.readFully(addr)
                        InetAddress.getByAddress(addr).hostAddress ?: return null
                    }

                    else -> return null
                }

                val port = input.readUnsignedShort()
                if (host.isBlank() || port !in 1..65535) return null
                Socks5Request(command = cmd, host = host, port = port)
            }.getOrNull()
        }

        internal fun formatAuthority(host: String, port: Int): String {
            return if (host.contains(':') && !host.startsWith("[")) {
                "[$host]:$port"
            } else {
                "$host:$port"
            }
        }

        internal fun readHttpResponseHeaderBlock(input: InputStream): String? {
            val out = ByteArrayOutputStream(256)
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

        internal fun isHttpConnectSuccess(headerBlock: String): Boolean {
            val statusLine = headerBlock.lineSequence().firstOrNull()?.trim() ?: return false
            if (!statusLine.startsWith("HTTP/", ignoreCase = true)) return false
            val statusCode = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: return false
            return statusCode in 200..299
        }

        internal fun matchesBypassHost(host: String, bypassHosts: List<String>): Boolean {
            if (bypassHosts.isEmpty()) return false
            val normalized = host.trim().lowercase()
            return bypassHosts.any { rawRule ->
                val rule = rawRule.trim().lowercase()
                when {
                    rule.isEmpty() -> false
                    rule.startsWith("*.") -> {
                        val suffix = rule.removePrefix("*")
                        normalized.endsWith(suffix) || normalized == rule.removePrefix("*.")
                    }
                    else -> normalized == rule
                }
            }
        }
    }
}
