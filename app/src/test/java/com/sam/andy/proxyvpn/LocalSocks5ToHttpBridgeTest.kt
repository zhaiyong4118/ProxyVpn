package com.sam.andy.proxyvpn

import com.sam.andy.proxyvpn.vpn.HevSocks5TunBackend
import com.sam.andy.proxyvpn.vpn.LocalSocks5ToHttpBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

class LocalSocks5ToHttpBridgeTest {

    @Test
    fun parseSocks5ConnectRequest_parsesDomainAndIpv4() {
        val domainBytes = "api.flutter.dev".toByteArray(StandardCharsets.UTF_8)
        val domainPacket = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x05, 0x01, 0x00, 0x03, domainBytes.size.toByte()))
            write(domainBytes)
            write(byteArrayOf(0x01, 0xBB.toByte())) // port 443
        }.toByteArray()

        val parsedDomain = LocalSocks5ToHttpBridge.parseSocks5ConnectRequest(
            DataInputStream(ByteArrayInputStream(domainPacket))
        )
        assertNotNull(parsedDomain)
        assertEquals(0x01, parsedDomain!!.command)
        assertEquals("api.flutter.dev", parsedDomain.host)
        assertEquals(443, parsedDomain.port)

        val ipv4Packet = byteArrayOf(0x05, 0x01, 0x00, 0x01, 192.toByte(), 168.toByte(), 1, 10, 0x1F, 0x90.toByte())
        val parsedIpv4 = LocalSocks5ToHttpBridge.parseSocks5ConnectRequest(
            DataInputStream(ByteArrayInputStream(ipv4Packet))
        )
        assertNotNull(parsedIpv4)
        assertEquals("192.168.1.10", parsedIpv4!!.host)
        assertEquals(8080, parsedIpv4.port)
    }

    @Test
    fun matchesBypassHost_handlesExactAndWildcardRules() {
        val rules = listOf("localhost", "127.0.0.1", "*.internal.corp")
        assertTrue(LocalSocks5ToHttpBridge.matchesBypassHost("localhost", rules))
        assertTrue(LocalSocks5ToHttpBridge.matchesBypassHost("127.0.0.1", rules))
        assertTrue(LocalSocks5ToHttpBridge.matchesBypassHost("api.internal.corp", rules))
        assertTrue(LocalSocks5ToHttpBridge.matchesBypassHost("internal.corp", rules))
        assertFalse(LocalSocks5ToHttpBridge.matchesBypassHost("example.com", rules))
    }

    @Test
    fun buildHevTunnelYaml_includesTunnelSocks5AndMapdns() {
        val yaml = HevSocks5TunBackend.buildHevTunnelYaml(
            mtu = 8500,
            socksHost = "127.0.0.1",
            socksPort = 45678,
        )
        assertTrue(yaml.contains("mtu: 8500"))
        assertTrue(yaml.contains("address: '127.0.0.1'"))
        assertTrue(yaml.contains("port: 45678"))
        assertTrue(yaml.contains("mapdns:"))
        assertTrue(yaml.contains("address: 198.18.0.2"))
        assertTrue(yaml.contains("network: 100.64.0.0"))
    }

    @Test
    fun bridge_relaysSocks5DomainConnectThroughUpstreamHttpConnectProxy() {
        val capturedRequestLine = AtomicReference<String>("")

        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { mockHttpProxy ->
            val proxyWorker = thread {
                mockHttpProxy.accept().use { proxyClient ->
                    val input = proxyClient.getInputStream()
                    val output = proxyClient.getOutputStream()
                    val headers = LocalSocks5ToHttpBridge.readHttpResponseHeaderBlock(input).orEmpty()
                    capturedRequestLine.set(headers.lineSequence().firstOrNull().orEmpty())

                    output.write(
                        "HTTP/1.1 200 Connection Established\r\n\r\n"
                            .toByteArray(StandardCharsets.ISO_8859_1)
                    )
                    output.flush()

                    // Echo payload through the established tunnel
                    val buf = ByteArray(16)
                    val n = input.read(buf)
                    if (n > 0) {
                        output.write(buf, 0, n)
                        output.flush()
                    }
                }
            }

            val bridge = LocalSocks5ToHttpBridge(
                upstreamHost = "127.0.0.1",
                upstreamPort = mockHttpProxy.localPort,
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

                    // SOCKS5 CONNECT to api.example.com:443
                    val hostBytes = "api.example.com".toByteArray(StandardCharsets.UTF_8)
                    val connectReq = ByteArrayOutputStream().apply {
                        write(byteArrayOf(0x05, 0x01, 0x00, 0x03, hostBytes.size.toByte()))
                        write(hostBytes)
                        write(byteArrayOf(0x01, 0xBB.toByte()))
                    }.toByteArray()
                    out.write(connectReq)
                    out.flush()

                    // SOCKS5 Reply (10 bytes for IPv4 bound address)
                    val reply = ByteArray(10)
                    input.readFully(reply)
                    assertEquals(0x05, reply[0].toInt() and 0xFF)
                    assertEquals(0x00, reply[1].toInt() and 0xFF)

                    // Send payload through tunnel and verify echo
                    out.write("PING".toByteArray(StandardCharsets.UTF_8))
                    out.flush()
                    val echoed = ByteArray(4)
                    input.readFully(echoed)
                    assertEquals("PING", String(echoed, StandardCharsets.UTF_8))
                }
            } finally {
                bridge.stop()
                proxyWorker.join(2_000)
            }
        }

        assertEquals("CONNECT api.example.com:443 HTTP/1.1", capturedRequestLine.get())
    }
}
