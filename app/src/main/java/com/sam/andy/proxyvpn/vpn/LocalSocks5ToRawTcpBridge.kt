package com.sam.andy.proxyvpn.vpn

import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight loopback RFC 1928 SOCKS5 server that strips the SOCKS5 handshake from
 * `hev-socks5-tunnel` and forwards raw TCP bytes directly to an upstream custom TCP endpoint
 * without sending any HTTP CONNECT or SOCKS5 headers.
 *
 * Routing modes:
 * - When [forwardTargetRules] is non-empty (whitelist mode, recommended for IoT device mocking),
 *   ONLY connections matching a rule are redirected to `upstreamHost:upstreamPort`; every other
 *   connection is forwarded directly to its original destination (`request.host:request.port`).
 * - When [forwardTargetRules] is empty (catch-all mode), all connections except [bypassHosts]
 *   are redirected to `upstreamHost:upstreamPort`.
 */
class LocalSocks5ToRawTcpBridge(
    private val upstreamHost: String,
    private val upstreamPort: Int,
    private val bypassHosts: List<String> = emptyList(),
    private val forwardTargetRules: List<ForwardTargetRule> = emptyList(),
    private val protectSocket: (Socket) -> Unit = {},
) : LocalProxyBridge {
    private val running = AtomicBoolean(false)
    private val executor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "ProxyVpn-RawTcpTunBridge").apply { isDaemon = true }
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
        val request = LocalSocks5ToHttpBridge.parseSocks5ConnectRequest(clientIn)
        if (request == null) {
            sendSocks5Reply(clientOut, REP_GENERAL_FAILURE)
            return
        }
        if (request.command != CMD_CONNECT) {
            sendSocks5Reply(clientOut, REP_COMMAND_NOT_SUPPORTED)
            return
        }

        // 3. Redirect to upstream only when target matches whitelist rules (or not bypassed in catch-all mode)
        val upstream = if (shouldRedirectToUpstream(request.host, request.port, forwardTargetRules, bypassHosts)) {
            openRawTcpConnection(upstreamHost, upstreamPort)
        } else {
            openRawTcpConnection(request.host, request.port)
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

    private fun openRawTcpConnection(targetHost: String, targetPort: Int): Socket? {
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

    companion object {
        private const val CMD_CONNECT = 0x01
        private const val REP_SUCCEEDED = 0x00
        private const val REP_GENERAL_FAILURE = 0x01
        private const val REP_CONNECTION_REFUSED = 0x05
        private const val REP_COMMAND_NOT_SUPPORTED = 0x07

        private const val HANDSHAKE_TIMEOUT_MS = 10_000
        private const val UPSTREAM_CONNECT_TIMEOUT_MS = 8_000

        internal fun shouldRedirectToUpstream(
            targetHost: String,
            targetPort: Int,
            forwardTargetRules: List<ForwardTargetRule>,
            bypassHosts: List<String>,
        ): Boolean {
            return if (forwardTargetRules.isNotEmpty()) {
                ForwardTargetMatcher.matches(targetHost, targetPort, forwardTargetRules)
            } else {
                !LocalSocks5ToHttpBridge.matchesBypassHost(targetHost, bypassHosts)
            }
        }
    }
}
