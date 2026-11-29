package com.sam.andy.proxyvpn

import com.sam.andy.proxyvpn.data.NetworkIpCandidate
import com.sam.andy.proxyvpn.data.inferLanTransportFromInterfaceName
import com.sam.andy.proxyvpn.data.isPrivateLanIpv4
import com.sam.andy.proxyvpn.data.isValidLanIpv4
import com.sam.andy.proxyvpn.data.selectBestLanIp
import com.sam.andy.proxyvpn.model.LanTransport
import com.sam.andy.proxyvpn.model.LocalLanIpInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalIpMonitorTest {

    @Test
    fun selectBestLanIp_ignoresVpnEvenWhenListedFirstAndPicksWifi() {
        val result = selectBestLanIp(
            listOf(
                NetworkIpCandidate(
                    transport = LanTransport.WIFI,
                    isVpn = true,
                    interfaceName = "tun0",
                    ipv4Addresses = listOf("10.233.233.1"),
                ),
                NetworkIpCandidate(
                    transport = LanTransport.WIFI,
                    isVpn = false,
                    interfaceName = "wlan0",
                    ipv4Addresses = listOf("fe80::1", "192.168.1.56"),
                ),
            ),
        )

        assertTrue(result.isConnected)
        assertEquals(LanTransport.WIFI, result.transport)
        assertEquals("192.168.1.56", result.ipAddress)
        assertEquals("Wi-Fi · 192.168.1.56", result.displayText)
    }

    @Test
    fun selectBestLanIp_excludesVirtualInterfaceNames() {
        val result = selectBestLanIp(
            listOf(
                NetworkIpCandidate(
                    transport = LanTransport.WIFI,
                    isVpn = false,
                    interfaceName = "tun0",
                    ipv4Addresses = listOf("10.233.233.1"),
                ),
                NetworkIpCandidate(
                    transport = LanTransport.ETHERNET,
                    isVpn = false,
                    interfaceName = "rmnet_data0",
                    ipv4Addresses = listOf("10.88.1.2"),
                ),
            ),
        )

        assertFalse(result.isConnected)
        assertNull(result.ipAddress)
        assertEquals("Wi-Fi · 未连接", result.displayText)
    }

    @Test
    fun selectBestLanIp_returnsDisconnectedWhenOnlyCellularOrEmpty() {
        val cellularOnly = selectBestLanIp(
            listOf(
                NetworkIpCandidate(
                    transport = null,
                    isVpn = false,
                    interfaceName = "rmnet0",
                    ipv4Addresses = listOf("10.12.34.56"),
                ),
            ),
        )
        assertEquals(LocalLanIpInfo(), cellularOnly)
        assertEquals("Wi-Fi · 未连接", cellularOnly.displayText)

        val empty = selectBestLanIp(emptyList())
        assertEquals("Wi-Fi · 未连接", empty.displayText)
    }

    @Test
    fun selectBestLanIp_prefersWifiOverEthernetAndFallsBackToEthernet() {
        val ethernet = NetworkIpCandidate(
            transport = LanTransport.ETHERNET,
            isVpn = false,
            interfaceName = "eth0",
            ipv4Addresses = listOf("192.168.10.20"),
        )
        val wifi = NetworkIpCandidate(
            transport = LanTransport.WIFI,
            isVpn = false,
            interfaceName = "wlan0",
            ipv4Addresses = listOf("192.168.1.88"),
        )

        val both = selectBestLanIp(listOf(ethernet, wifi))
        assertEquals(LanTransport.WIFI, both.transport)
        assertEquals("Wi-Fi · 192.168.1.88", both.displayText)

        val ethernetOnly = selectBestLanIp(listOf(ethernet))
        assertEquals(LanTransport.ETHERNET, ethernetOnly.transport)
        assertEquals("以太网 · 192.168.10.20", ethernetOnly.displayText)
    }

    @Test
    fun selectBestLanIp_prefersPrivateLanIpv4OverOtherRoutableIpv4() {
        val result = selectBestLanIp(
            listOf(
                NetworkIpCandidate(
                    transport = LanTransport.WIFI,
                    isVpn = false,
                    interfaceName = "wlan0",
                    ipv4Addresses = listOf("169.254.10.1", "127.0.0.1", "100.64.1.5", "192.168.31.12"),
                ),
            ),
        )

        assertEquals("192.168.31.12", result.ipAddress)
    }

    @Test
    fun ipv4Validators_filterInvalidAndIdentifyPrivateSubnets() {
        assertTrue(isValidLanIpv4("192.168.0.10"))
        assertTrue(isValidLanIpv4("10.0.2.15"))
        assertTrue(isValidLanIpv4("172.16.5.2"))
        assertTrue(isValidLanIpv4("100.64.0.1"))

        assertFalse(isValidLanIpv4("127.0.0.1"))
        assertFalse(isValidLanIpv4("0.0.0.0"))
        assertFalse(isValidLanIpv4("169.254.1.9"))
        assertFalse(isValidLanIpv4("224.0.0.1"))
        assertFalse(isValidLanIpv4("255.255.255.255"))
        assertFalse(isValidLanIpv4("fe80::1%wlan0"))
        assertFalse(isValidLanIpv4("192.168.01.1"))
        assertFalse(isValidLanIpv4("999.1.1.1"))

        assertTrue(isPrivateLanIpv4("192.168.1.1"))
        assertTrue(isPrivateLanIpv4("10.1.2.3"))
        assertTrue(isPrivateLanIpv4("172.16.0.1"))
        assertTrue(isPrivateLanIpv4("172.31.255.254"))
        assertFalse(isPrivateLanIpv4("172.15.0.1"))
        assertFalse(isPrivateLanIpv4("172.32.0.1"))
        assertFalse(isPrivateLanIpv4("100.64.1.1"))
    }

    @Test
    fun inferLanTransportFromInterfaceName_mapsKnownLanAndExcludesVirtual() {
        assertEquals(LanTransport.WIFI, inferLanTransportFromInterfaceName("wlan0"))
        assertEquals(LanTransport.WIFI, inferLanTransportFromInterfaceName("swlan0"))
        assertEquals(LanTransport.ETHERNET, inferLanTransportFromInterfaceName("eth0"))
        assertNull(inferLanTransportFromInterfaceName("tun0"))
        assertNull(inferLanTransportFromInterfaceName("rmnet_data1"))
        assertNull(inferLanTransportFromInterfaceName("lo"))
        assertNull(inferLanTransportFromInterfaceName(null))
    }
}
