package com.sam.andy.proxyvpn

import com.sam.andy.proxyvpn.vpn.LocalHttpToSocks5Bridge
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

class LocalHttpToSocks5BridgeTest {

    @Test
    fun parseConnectTarget_handlesDomainIpv4AndIpv6() {
        assertEquals("api.example.com" to 443, LocalHttpToSocks5Bridge.parseConnectTarget("api.example.com:443"))
        assertEquals("192.168.1.5" to 8443, LocalHttpToSocks5Bridge.parseConnectTarget("192.168.1.5:8443"))
        assertEquals("::1" to 443, LocalHttpToSocks5Bridge.parseConnectTarget("[::1]:443"))
        assertNull(LocalHttpToSocks5Bridge.parseConnectTarget("bad.host:99999"))
    }

    @Test
    fun readHttpHeaderBlock_stopsExactlyAfterHeadersWithoutConsumingBody() {
        val raw = "POST http://example.com/submit HTTP/1.1\r\nHost: example.com\r\n\r\nBODY_BYTES"
        val stream = ByteArrayInputStream(raw.toByteArray(StandardCharsets.ISO_8859_1))

        val headers = LocalHttpToSocks5Bridge.readHttpHeaderBlock(stream)
        val remaining = String(stream.readBytes(), StandardCharsets.ISO_8859_1)

        assertEquals("POST http://example.com/submit HTTP/1.1\r\nHost: example.com\r\n\r\n", headers)
        assertEquals("BODY_BYTES", remaining)
    }

    @Test
    fun rewritePlainHttpRequest_rewritesAbsoluteUrlAndStripsProxyConnection() {
        val rewritten = LocalHttpToSocks5Bridge.rewritePlainHttpRequest(
            method = "GET",
            target = "http://api.example.com:8080/v1/items?page=2",
            version = "HTTP/1.1",
            headerLines = listOf(
                "Host: api.example.com:8080",
                "Proxy-Connection: keep-alive",
                "User-Agent: ProxyVpnTest",
            ),
        )

        assertNotNull(rewritten)
        assertEquals("api.example.com", rewritten!!.host)
        assertEquals(8080, rewritten.port)
        assertTrue(rewritten.rawHeaders.startsWith("GET /v1/items?page=2 HTTP/1.1\r\n"))
        assertFalse(rewritten.rawHeaders.contains("Proxy-Connection", ignoreCase = true))
        assertTrue(rewritten.rawHeaders.contains("Connection: close\r\n\r\n"))
    }

    @Test
    fun buildSocks5ConnectRequest_encodesIpv4AndDomainCorrectly() {
        val ipv4Packet = LocalHttpToSocks5Bridge.buildSocks5ConnectRequest("127.0.0.1", 8080)
        assertArrayEquals(
            byteArrayOf(0x05, 0x01, 0x00, 0x01, 127, 0, 0, 1, 0x1F, 0x90.toByte()),
            ipv4Packet,
        )

        val domainPacket = LocalHttpToSocks5Bridge.buildSocks5ConnectRequest("a.io", 443)
        assertArrayEquals(
            byteArrayOf(0x05, 0x01, 0x00, 0x03, 4, 'a'.code.toByte(), '.'.code.toByte(), 'i'.code.toByte(), 'o'.code.toByte(), 0x01, 0xBB.toByte()),
            domainPacket,
        )
    }
}
