package com.sam.andy.proxyvpn

import com.sam.andy.proxyvpn.vpn.ForwardTargetMatcher
import com.sam.andy.proxyvpn.vpn.HevSocks5TunBackend
import com.sam.andy.proxyvpn.vpn.Ipv4Route
import com.sam.andy.proxyvpn.vpn.TunRoutePlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForwardTargetMatcherTest {

    @Test
    fun parseAndMatch_exactIpv4AndPort() {
        val rule = ForwardTargetMatcher.parseRule("192.168.4.1:2018")
        assertNotNull(rule)
        assertTrue(rule!!.matches("192.168.4.1", 2018))
        assertFalse(rule.matches("192.168.4.1", 80))
        assertFalse(rule.matches("192.168.4.2", 2018))
        assertFalse(rule.matches("api.example.com", 2018))
    }

    @Test
    fun parseAndMatch_ipv4CidrWithHostBitsNormalized() {
        val rule = ForwardTargetMatcher.parseRule("192.168.1.55/24:2018")
        assertNotNull(rule)
        assertTrue(rule!!.matches("192.168.1.1", 2018))
        assertTrue(rule.matches("192.168.1.254", 2018))
        assertFalse(rule.matches("192.168.1.254", 443))
        assertFalse(rule.matches("192.168.2.1", 2018))

        val plan = ForwardTargetMatcher.buildTunRoutePlan(listOf(rule))
        assertEquals(
            TunRoutePlan.SpecificIpv4Only(listOf(Ipv4Route("192.168.1.0", 24))),
            plan,
        )
    }

    @Test
    fun parseAndMatch_wildcardPortAndShorthandPort() {
        val wildcard = ForwardTargetMatcher.parseRule("*:2018")
        val shorthand = ForwardTargetMatcher.parseRule(":2018")
        assertNotNull(wildcard)
        assertNotNull(shorthand)

        assertTrue(wildcard!!.matches("192.168.4.1", 2018))
        assertTrue(wildcard.matches("iot.example.com", 2018))
        assertFalse(wildcard.matches("api.example.com", 443))

        assertTrue(shorthand!!.matches("10.0.0.8", 2018))
        assertFalse(shorthand.matches("10.0.0.8", 80))
    }

    @Test
    fun parseAndMatch_exactAndWildcardDomains() {
        val exact = ForwardTargetMatcher.parseRule("iot.local:2018")
        val wildcard = ForwardTargetMatcher.parseRule("*.device.local")
        assertNotNull(exact)
        assertNotNull(wildcard)

        assertTrue(exact!!.matches("IOT.LOCAL", 2018))
        assertFalse(exact.matches("sub.iot.local", 2018))
        assertFalse(exact.matches("iot.local", 80))

        assertTrue(wildcard!!.matches("a.device.local", 2018))
        assertTrue(wildcard.matches("device.local", 9000))
        assertFalse(wildcard.matches("otherdevice.local", 2018))
    }

    @Test
    fun parseRule_rejectsInvalidSyntax() {
        val invalidInputs = listOf(
            "",
            "   ",
            "192.168.4.1:0",
            "192.168.4.1:70000",
            "192.168.4.1:abc",
            "192.168.4.1:",
            "192.168.1.0/33",
            "192.168.1.0/abc",
            "not-an-ip/24",
            "*.*:2018",
        )
        for (raw in invalidInputs) {
            assertNull("Expected null for invalid rule '$raw'", ForwardTargetMatcher.parseRule(raw))
        }
    }

    @Test
    fun buildTunRoutePlan_selectsSpecificRoutesOnlyWhenAllRulesAreIpv4Subnets() {
        val ipRules = ForwardTargetMatcher.parseRules(
            listOf("192.168.4.1:2018", "192.168.4.1:2019", "10.0.0.0/16")
        )
        assertEquals(
            TunRoutePlan.SpecificIpv4Only(
                listOf(
                    Ipv4Route("192.168.4.1", 32),
                    Ipv4Route("10.0.0.0", 16),
                )
            ),
            ForwardTargetMatcher.buildTunRoutePlan(ipRules),
        )

        // Mixing in a wildcard port or domain falls back to FullWithMapDns.
        val mixedWithWildcard = ForwardTargetMatcher.parseRules(listOf("192.168.4.1:2018", "*:2018"))
        assertEquals(TunRoutePlan.FullWithMapDns, ForwardTargetMatcher.buildTunRoutePlan(mixedWithWildcard))

        val mixedWithDomain = ForwardTargetMatcher.parseRules(listOf("192.168.4.1:2018", "iot.local:2018"))
        assertEquals(TunRoutePlan.FullWithMapDns, ForwardTargetMatcher.buildTunRoutePlan(mixedWithDomain))

        val zeroPrefix = ForwardTargetMatcher.parseRules(listOf("0.0.0.0/0:2018"))
        assertEquals(TunRoutePlan.FullWithMapDns, ForwardTargetMatcher.buildTunRoutePlan(zeroPrefix))

        assertEquals(TunRoutePlan.FullWithMapDns, ForwardTargetMatcher.buildTunRoutePlan(emptyList()))
    }

    @Test
    fun buildHevTunnelYaml_omitsMapdnsWhenDisabled() {
        val yaml = HevSocks5TunBackend.buildHevTunnelYaml(
            mtu = 8500,
            socksHost = "127.0.0.1",
            socksPort = 45678,
            enableMapDns = false,
        )
        assertTrue(yaml.contains("address: '127.0.0.1'"))
        assertTrue(yaml.contains("port: 45678"))
        assertFalse(yaml.contains("mapdns:"))
    }
}
