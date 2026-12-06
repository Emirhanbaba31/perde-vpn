package app.perde.vpn.core.tunnel

data class FallbackCandidate(
    val endpoint: String,
    val preset: DpiPreset,
)

object FallbackPlanner {

    const val IPV6_FALLBACK_ENDPOINT = "[2606:4700:d0::a29f:c001]:2408"

    // IP literals first so reconnects & cold-start Always-On work even under Android Lockdown Mode
    // where pre-tunnel DNS resolution is blocked; hostname sits last as final fallback.
    val curatedEndpoints: List<String> = listOf(
        "162.159.192.1:2408",
        "162.159.192.1:500",
        "162.159.192.1:1701",
        "162.159.192.1:4500",
        "162.159.193.1:2408",
        "162.159.193.1:500",
        "162.159.195.1:2408",
        "188.114.96.1:2408",
        "188.114.97.1:2408",
        "188.114.98.1:2408",
        "188.114.99.1:2408",
        IPV6_FALLBACK_ENDPOINT,
        "engage.cloudflareclient.com:2408",
    )

    fun planAttempts(
        preferredPreset: DpiPreset,
        remembered: WorkingEndpointRecord?,
        maxAttempts: Int = 6,
        maxDpiPreset: DpiPreset = DpiPreset.AGGRESSIVE,
    ): List<FallbackCandidate> {
        val result = LinkedHashSet<FallbackCandidate>()
        val effectivePreferred = preferredPreset.cappedAt(maxDpiPreset)
        val reserveIpv6Slot = maxAttempts >= 6 && remembered?.endpoint != IPV6_FALLBACK_ENDPOINT
        val ipv4Budget = if (reserveIpv6Slot) maxAttempts - 1 else maxAttempts

        // 1. Always try the remembered working combination for this network first (capped by data saver).
        if (remembered != null && remembered.endpoint.isNotBlank()) {
            result += FallbackCandidate(remembered.endpoint, remembered.preset.cappedAt(maxDpiPreset))
        }

        // 2. Try primary IPv4 endpoints with user's effective DPI preset.
        for (ep in curatedEndpoints.take(3)) {
            if (result.size >= ipv4Budget) break
            result += FallbackCandidate(ep, effectivePreferred)
        }

        // 3. Escalate DPI preset across distinct IPv4 endpoints/ports up to maxDpiPreset.
        val escalationOrder = buildEscalationOrder(effectivePreferred)
            .map { it.cappedAt(maxDpiPreset) }
            .distinct()
            .filter { it != effectivePreferred }
        val ipv4Endpoints = curatedEndpoints.filter { it != IPV6_FALLBACK_ENDPOINT }
        var epIdx = 1
        for (preset in escalationOrder) {
            for (offset in 0 until 2) {
                if (result.size >= ipv4Budget) break
                val endpoint = ipv4Endpoints[(epIdx + offset) % ipv4Endpoints.size]
                result += FallbackCandidate(endpoint, preset)
            }
            epIdx += 2
        }

        // 4. Fill remaining IPv4 slots, then append the IPv6 literal fallback as the final attempt
        // so IPv4-UDP-throttled mobile networks still get an IPv6 attempt without growing latency.
        val fillPreset = DpiPreset.AGGRESSIVE.cappedAt(maxDpiPreset)
        for (ep in ipv4Endpoints) {
            if (result.size >= ipv4Budget) break
            result += FallbackCandidate(ep, fillPreset)
        }
        if (reserveIpv6Slot && result.size < maxAttempts) {
            result += FallbackCandidate(IPV6_FALLBACK_ENDPOINT, fillPreset)
        }

        return result.take(maxAttempts)
    }

    /**
     * Returns up to 4 distinct Cloudflare WARP IPv4 address ranges on the currently working port
     * so lowest-ping optimization compares actual ISP routing paths (e.g. IST vs SOF/FRA)
     * without switching away from an unthrottled UDP port.
     */
    fun gamingProbeEndpoints(currentEndpoint: String): List<String> {
        val port = extractIpv4Port(currentEndpoint) ?: "2408"
        val distinctHosts = listOf(
            "162.159.192.1",
            "162.159.193.1",
            "162.159.195.1",
            "188.114.96.1",
        )
        val result = LinkedHashSet<String>()
        if (currentEndpoint.isNotBlank() && !currentEndpoint.startsWith("[")) {
            result += currentEndpoint.trim()
        }
        for (host in distinctHosts) {
            if (result.size >= 4) break
            result += "$host:$port"
        }
        return result.toList()
    }

    private fun extractIpv4Port(endpoint: String): String? {
        val trimmed = endpoint.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("[")) return null
        val port = trimmed.substringAfterLast(":", "")
        val portNum = port.toIntOrNull() ?: return null
        return if (portNum in 1..65535) port else null
    }

    private fun buildEscalationOrder(preferred: DpiPreset): List<DpiPreset> {
        return when (preferred) {
            DpiPreset.OFF -> listOf(DpiPreset.LIGHT, DpiPreset.BALANCED, DpiPreset.AGGRESSIVE)
            DpiPreset.LIGHT -> listOf(DpiPreset.BALANCED, DpiPreset.AGGRESSIVE)
            DpiPreset.BALANCED -> listOf(DpiPreset.AGGRESSIVE, DpiPreset.LIGHT)
            DpiPreset.AGGRESSIVE -> listOf(DpiPreset.BALANCED, DpiPreset.LIGHT)
        }
    }
}
