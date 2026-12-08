package com.sam.andy.proxyvpn

import com.sam.andy.proxyvpn.vpn.LocalSocks5ToRawTcpBridge
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

class LocalSocks5ToRawTcpBridgeTest {

    @Test
    fun bridge_stripsSocks5HandshakeAndForwardsRawCustomTcpBytesBidirectionally() {
        val clientPayload = byteArrayOf(0xAA.toByte(), 0x55, 0x01, 0x00, 0x04, 0x10, 0x20, 0x30, 0x40)
        val serverReply = byteArrayOf(0xBB.toByte(), 0x66, 0x02, 0x7F.toByte())
        val receivedByUpstream = AtomicReference<ByteArray>(ByteArray(0))

        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { mockRawTcpServer ->
            val serverWorker = thread {
                mockRawTcpServer.accept().use { upstreamClient ->
                    val input = DataInputStream(upstreamClient.getInputStream())
                    val buf = ByteArray(clientPayload.size)
                    input.readFully(buf)
                    receivedByUpstream.set(buf)

                    upstreamClient.getOutputStream().write(serverReply)
                    upstreamClient.getOutputStream().flush()
                }
            }

            val bridge = LocalSocks5ToRawTcpBridge(
                upstreamHost = "127.0.0.1",
                upstreamPort = mockRawTcpServer.localPort,
            )
            val bridgePort = bridge.start()
            try {
                Socket("127.0.0.1", bridgePort).use { client ->
                    client.soTimeout = 3_000
                    val out = client.getOutputStream()
                    val input = DataInputStream(client.getInputStream())

                    // SOCKS5 Greeting
                    out.write(byteArrayOf(0x05, 0x01, 0x00))
                    out.flush()
                    assertEquals(0x05, input.readUnsignedByte())
                    assertEquals(0x00, input.readUnsignedByte())

                    // SOCKS5 CONNECT to custom.target.local:7777
                    val hostBytes = "custom.target.local".toByteArray(StandardCharsets.UTF_8)
                    val connectReq = ByteArrayOutputStream().apply {
                        write(byteArrayOf(0x05, 0x01, 0x00, 0x03, hostBytes.size.toByte()))
                        write(hostBytes)
                        write(byteArrayOf(0x1E, 0x61)) // port 7777
                    }.toByteArray()
                    out.write(connectReq)
                    out.flush()

                    // SOCKS5 Reply
                    val reply = ByteArray(10)
                    input.readFully(reply)
                    assertEquals(0x05, reply[0].toInt() and 0xFF)
                    assertEquals(0x00, reply[1].toInt() and 0xFF)

                    // Send raw custom binary protocol bytes
                    out.write(clientPayload)
                    out.flush()

                    val echoed = ByteArray(serverReply.size)
                    input.readFully(echoed)
                    assertArrayEquals(serverReply, echoed)
                }
            } finally {
                bridge.stop()
                serverWorker.join(2_000)
            }
        }

        // Upstream must receive the exact custom TCP bytes with zero HTTP/SOCKS5 headers prepended.
        assertArrayEquals(clientPayload, receivedByUpstream.get())
    }

    @Test
    fun bridge_connectsDirectlyForBypassedHostsInsteadOfUpstream() {
        val upstreamTouched = AtomicBoolean(false)

        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { mockUpstream ->
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { directTarget ->
                val upstreamWorker = thread {
                    runCatching {
                        mockUpstream.soTimeout = 1_500
                        mockUpstream.accept().use { upstreamTouched.set(true) }
                    }
                }
                val directWorker = thread {
                    directTarget.accept().use { directClient ->
                        val out = directClient.getOutputStream()
                        out.write("DIRECT_OK".toByteArray(StandardCharsets.UTF_8))
                        out.flush()
                    }
                }

                val bridge = LocalSocks5ToRawTcpBridge(
                    upstreamHost = "127.0.0.1",
                    upstreamPort = mockUpstream.localPort,
                    bypassHosts = listOf("127.0.0.1"),
                )
                val bridgePort = bridge.start()
                try {
                    Socket("127.0.0.1", bridgePort).use { client ->
                        client.soTimeout = 3_000
                        val out = client.getOutputStream()
                        val input = DataInputStream(client.getInputStream())

                        // SOCKS5 Greeting
                        out.write(byteArrayOf(0x05, 0x01, 0x00))
                        out.flush()
                        assertEquals(0x05, input.readUnsignedByte())
                        assertEquals(0x00, input.readUnsignedByte())

                        // SOCKS5 CONNECT to bypassed 127.0.0.1:<directTarget.localPort>
                        val port = directTarget.localPort
                        out.write(
                            byteArrayOf(
                                0x05, 0x01, 0x00, 0x01,
                                127, 0, 0, 1,
                                ((port ushr 8) and 0xFF).toByte(),
                                (port and 0xFF).toByte(),
                            )
                        )
                        out.flush()

                        val reply = ByteArray(10)
                        input.readFully(reply)
                        assertEquals(0x00, reply[1].toInt() and 0xFF)

                        val received = ByteArray(9)
                        input.readFully(received)
                        assertEquals("DIRECT_OK", String(received, StandardCharsets.UTF_8))
                    }
                } finally {
                    bridge.stop()
                    directWorker.join(2_000)
                    mockUpstream.close()
                    upstreamWorker.join(2_000)
                }
            }
        }

        assertFalse("Bypassed host should not hit upstream server", upstreamTouched.get())
    }
}
