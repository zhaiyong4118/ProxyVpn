package com.sam.andy.proxyvpn

import com.sam.andy.proxyvpn.model.ConnectivityCheckResult
import com.sam.andy.proxyvpn.model.ProxyProtocol
import com.sam.andy.proxyvpn.vpn.ProxyConnectivityChecker
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import kotlin.concurrent.thread

class ProxyConnectivityCheckerTest {

    @Test
    fun httpProbe_returnsUnreachableWhenPeerClosesImmediatelyLikeEmulatorSlirp() = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val worker = thread {
                server.accept().use { /* Immediately close without HTTP response */ }
            }
            val result = ProxyConnectivityChecker.checkEndpoint("127.0.0.1", server.localPort, ProxyProtocol.HTTP)
            worker.join(2_000)
            assertTrue("Expected Unreachable but got $result", result is ConnectivityCheckResult.Unreachable)
        }
    }

    @Test
    fun httpProbe_returnsReachableForValidHttpProxyResponse() = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val worker = thread {
                server.accept().use { client ->
                    client.getInputStream().read(ByteArray(256))
                    client.getOutputStream().write(
                        "HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\n\r\n"
                            .toByteArray(StandardCharsets.ISO_8859_1)
                    )
                    client.getOutputStream().flush()
                }
            }
            val result = ProxyConnectivityChecker.checkEndpoint("127.0.0.1", server.localPort, ProxyProtocol.HTTP)
            worker.join(2_000)
            assertTrue("Expected Reachable but got $result", result is ConnectivityCheckResult.Reachable)
        }
    }

    @Test
    fun httpProbe_returnsUnreachableForNonHttpService() = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val worker = thread {
                server.accept().use { client ->
                    client.getOutputStream().write("SSH-2.0-OpenSSH_9.0\r\n".toByteArray(StandardCharsets.ISO_8859_1))
                    client.getOutputStream().flush()
                }
            }
            val result = ProxyConnectivityChecker.checkEndpoint("127.0.0.1", server.localPort, ProxyProtocol.HTTP)
            worker.join(2_000)
            assertTrue("Expected Unreachable but got $result", result is ConnectivityCheckResult.Unreachable)
        }
    }

    @Test
    fun socks5Probe_returnsReachableForValidHandshakeAndUnreachableOnEof() = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val worker = thread {
                server.accept().use { client ->
                    client.getInputStream().read(ByteArray(3))
                    client.getOutputStream().write(byteArrayOf(0x05, 0x00))
                    client.getOutputStream().flush()
                }
            }
            val ok = ProxyConnectivityChecker.checkEndpoint("127.0.0.1", server.localPort, ProxyProtocol.SOCKS5)
            worker.join(2_000)
            assertTrue("Expected Reachable but got $ok", ok is ConnectivityCheckResult.Reachable)
        }

        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val worker = thread {
                server.accept().use { /* EOF */ }
            }
            val fail = ProxyConnectivityChecker.checkEndpoint("127.0.0.1", server.localPort, ProxyProtocol.SOCKS5)
            worker.join(2_000)
            assertTrue("Expected Unreachable but got $fail", fail is ConnectivityCheckResult.Unreachable)
        }
    }

    @Test
    fun rawTcpProbe_returnsReachableWhenServerKeepsConnectionOpenWaitingForClient() = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val worker = thread {
                server.accept().use { client ->
                    // Custom TCP server waiting for client to send first (does not close immediately).
                    runCatching { client.getInputStream().read() }
                }
            }
            val result = ProxyConnectivityChecker.checkEndpoint("127.0.0.1", server.localPort, ProxyProtocol.RAW_TCP)
            worker.join(2_000)
            assertTrue("Expected Reachable but got $result", result is ConnectivityCheckResult.Reachable)
        }
    }

    @Test
    fun rawTcpProbe_returnsReachableWhenServerSendsCustomBannerImmediately() = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val worker = thread {
                server.accept().use { client ->
                    client.getOutputStream().write(byteArrayOf(0xAA.toByte(), 0x55))
                    client.getOutputStream().flush()
                    runCatching { client.getInputStream().read() }
                }
            }
            val result = ProxyConnectivityChecker.checkEndpoint("127.0.0.1", server.localPort, ProxyProtocol.RAW_TCP)
            worker.join(2_000)
            assertTrue("Expected Reachable but got $result", result is ConnectivityCheckResult.Reachable)
        }
    }

    @Test
    fun rawTcpProbe_returnsUnreachableWhenPeerClosesImmediatelyLikeDeadForward() = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val worker = thread {
                server.accept().use { /* Immediately close without data */ }
            }
            val result = ProxyConnectivityChecker.checkEndpoint("127.0.0.1", server.localPort, ProxyProtocol.RAW_TCP)
            worker.join(2_000)
            assertTrue("Expected Unreachable but got $result", result is ConnectivityCheckResult.Unreachable)
        }
    }
}
