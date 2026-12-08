package com.sam.andy.proxyvpn.vpn

/**
 * Parses and matches target forwarding rules for [com.sam.andy.proxyvpn.model.ProxyProtocol.RAW_TCP].
 *
 * Supported rule formats (case-insensitive):
 * - `192.168.4.1:2018`      -> exact IPv4 + port (eligible for precision `/32` TUN route)
 * - `192.168.4.1`           -> exact IPv4, any port (eligible for precision `/32` TUN route)
 * - `192.168.1.0/24:2018`   -> IPv4 CIDR + port (eligible for precision CIDR TUN route)
 * - `192.168.1.0/24`        -> IPv4 CIDR, any port (eligible for precision CIDR TUN route)
 * - `*:2018` or `:2018`     -> any host + exact port (requires full route + bridge filter)
 * - `iot.local:2018`        -> exact domain + port (requires full route + mapdns)
 * - `*.iot.local:2018`      -> wildcard domain + port (requires full route + mapdns)
 * - `iot.local`             -> exact domain, any port (requires full route + mapdns)
 * - `*`                     -> any host, any port
 */
data class ForwardTargetRule(
    val raw: String,
    val hostPattern: HostPattern,
    val port: Int?,
) {
    sealed interface HostPattern {
        data object Any : HostPattern

        data class Ipv4Cidr(
            val networkAddress: String,
            val networkInt: Int,
            val prefixLength: Int,
        ) : HostPattern {
            val mask: Int = if (prefixLength == 0) 0 else (-1 shl (32 - prefixLength))

            fun matchesIpv4(ipInt: Int): Boolean = (ipInt and mask) == networkInt
        }

        data class ExactHost(val hostLower: String) : HostPattern

        data class WildcardDomain(val baseDomainLower: String) : HostPattern
    }

    fun matches(targetHost: String, targetPort: Int): Boolean {
        if (port != null && port != targetPort) return false
        val normalizedHost = targetHost.trim().lowercase()
        return when (hostPattern) {
            HostPattern.Any -> true
            is HostPattern.Ipv4Cidr -> {
                val ipInt = ForwardTargetMatcher.parseIpv4ToInt(normalizedHost) ?: return false
                hostPattern.matchesIpv4(ipInt)
            }

            is HostPattern.ExactHost -> normalizedHost == hostPattern.hostLower
            is HostPattern.WildcardDomain -> {
                normalizedHost == hostPattern.baseDomainLower ||
                    normalizedHost.endsWith(".${hostPattern.baseDomainLower}")
            }
        }
    }
}

data class Ipv4Route(
    val address: String,
    val prefixLength: Int,
)

sealed interface TunRoutePlan {
    /** Route all IPv4 traffic (`0.0.0.0/0`) into TUN with `mapdns` enabled. */
    data object FullWithMapDns : TunRoutePlan

    /** Route ONLY specific IPv4 hosts/subnets into TUN; keep other traffic & system DNS untouched. */
    data class SpecificIpv4Only(val routes: List<Ipv4Route>) : TunRoutePlan
}

object ForwardTargetMatcher {

    fun splitRawInput(input: String): List<String> = input
        .split(",", "，", "\n", " ")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()

    fun parseRules(rawRules: List<String>): List<ForwardTargetRule> =
        rawRules.mapNotNull { parseRule(it) }

    fun findInvalidRules(rawRules: List<String>): List<String> =
        rawRules.filter { it.isNotBlank() && parseRule(it) == null }

    fun parseRule(raw: String): ForwardTargetRule? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        val (hostPartRaw, portPart) = splitHostAndPort(trimmed) ?: return null
        val port = if (portPart != null) {
            val parsed = portPart.toIntOrNull() ?: return null
            if (parsed !in 1..65535) return null
            parsed
        } else {
            null
        }

        val hostPart = hostPartRaw.trim().lowercase()
        val pattern: ForwardTargetRule.HostPattern = when {
            hostPart.isEmpty() -> {
                // Allow shorthand ":2018" only when a port is present.
                if (port == null) return null
                ForwardTargetRule.HostPattern.Any
            }

            hostPart == "*" -> ForwardTargetRule.HostPattern.Any

            hostPart.contains('/') -> parseIpv4Cidr(hostPart) ?: return null

            hostPart.startsWith("*.") -> {
                val base = hostPart.removePrefix("*.")
                if (base.isEmpty() || base.contains('*') || base.contains('/') || base.any { it.isWhitespace() }) {
                    return null
                }
                ForwardTargetRule.HostPattern.WildcardDomain(base)
            }

            else -> {
                val ipv4 = parseIpv4ToInt(hostPart)
                if (ipv4 != null) {
                    ForwardTargetRule.HostPattern.Ipv4Cidr(
                        networkAddress = formatIpv4(ipv4),
                        networkInt = ipv4,
                        prefixLength = 32,
                    )
                } else {
                    if (hostPart.contains('*') || hostPart.any { it.isWhitespace() }) return null
                    ForwardTargetRule.HostPattern.ExactHost(hostPart)
                }
            }
        }

        return ForwardTargetRule(
            raw = trimmed,
            hostPattern = pattern,
            port = port,
        )
    }

    fun matches(targetHost: String, targetPort: Int, rules: List<ForwardTargetRule>): Boolean =
        rules.any { it.matches(targetHost, targetPort) }

    /**
     * Chooses the narrowest safe Android TUN routing plan for [rules]:
     * - If non-empty and every rule targets a specific IPv4 host or non-zero CIDR subnet,
     *   returns [TunRoutePlan.SpecificIpv4Only] so unrelated app traffic never enters the VPN.
     * - Otherwise falls back to [TunRoutePlan.FullWithMapDns] so wildcard ports (`*:2018`) and
     *   domain rules (`iot.local:2018`) can be matched at the local bridge layer.
     */
    fun buildTunRoutePlan(rules: List<ForwardTargetRule>): TunRoutePlan {
        if (rules.isEmpty()) return TunRoutePlan.FullWithMapDns

        val routes = LinkedHashSet<Ipv4Route>(rules.size)
        for (rule in rules) {
            val cidr = rule.hostPattern as? ForwardTargetRule.HostPattern.Ipv4Cidr
                ?: return TunRoutePlan.FullWithMapDns
            if (cidr.prefixLength !in 1..32) {
                return TunRoutePlan.FullWithMapDns
            }
            routes.add(Ipv4Route(cidr.networkAddress, cidr.prefixLength))
        }
        return TunRoutePlan.SpecificIpv4Only(routes.toList())
    }

    private fun splitHostAndPort(text: String): Pair<String, String?>? {
        if (text.startsWith("[")) {
            val closing = text.indexOf(']')
            if (closing <= 1) return null
            val host = text.substring(1, closing)
            return when {
                closing == text.lastIndex -> host to null
                text[closing + 1] == ':' -> {
                    val port = text.substring(closing + 2)
                    if (port.isEmpty()) null else host to port
                }

                else -> null
            }
        }

        val firstColon = text.indexOf(':')
        if (firstColon == -1) {
            return text to null
        }
        val lastColon = text.lastIndexOf(':')
        if (firstColon != lastColon) {
            // Unbracketed IPv6 literal without port.
            return text to null
        }
        val host = text.substring(0, lastColon)
        val port = text.substring(lastColon + 1)
        if (port.isEmpty()) return null
        return host to port
    }

    private fun parseIpv4Cidr(cidrText: String): ForwardTargetRule.HostPattern.Ipv4Cidr? {
        val parts = cidrText.split('/')
        if (parts.size != 2) return null
        val ipInt = parseIpv4ToInt(parts[0]) ?: return null
        val prefix = parts[1].toIntOrNull() ?: return null
        if (prefix !in 0..32) return null
        val mask = if (prefix == 0) 0 else (-1 shl (32 - prefix))
        val networkInt = ipInt and mask
        return ForwardTargetRule.HostPattern.Ipv4Cidr(
            networkAddress = formatIpv4(networkInt),
            networkInt = networkInt,
            prefixLength = prefix,
        )
    }

    internal fun parseIpv4ToInt(host: String): Int? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        var acc = 0
        for (part in parts) {
            if (part.isEmpty() || part.length > 3) return null
            val num = part.toIntOrNull() ?: return null
            if (num !in 0..255) return null
            acc = (acc shl 8) or num
        }
        return acc
    }

    private fun formatIpv4(ipInt: Int): String = buildString(15) {
        append((ipInt ushr 24) and 0xFF).append('.')
        append((ipInt ushr 16) and 0xFF).append('.')
        append((ipInt ushr 8) and 0xFF).append('.')
        append(ipInt and 0xFF)
    }
}
