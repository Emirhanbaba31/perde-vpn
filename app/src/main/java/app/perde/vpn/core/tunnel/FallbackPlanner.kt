package app.perde.vpn.core.tunnel

data class FallbackCandidate(
    val endpoint: String,
    val preset: DpiPreset,
)

object FallbackPlanner {

    // IPv4 literals first so reconnects & cold-start Always-On work even under Android Lockdown Mode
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

        // 1. Always try the remembered working combination for this network first (capped by data saver).
        if (remembered != null && remembered.endpoint.isNotBlank()) {
            result += FallbackCandidate(remembered.endpoint, remembered.preset.cappedAt(maxDpiPreset))
        }

        // 2. Try primary endpoints with user's effective DPI preset.
        for (ep in curatedEndpoints.take(3)) {
            if (result.size >= maxAttempts) break
            result += FallbackCandidate(ep, effectivePreferred)
        }

        // 3. Escalate DPI preset across distinct endpoints/ports up to maxDpiPreset.
        val escalationOrder = buildEscalationOrder(effectivePreferred)
            .map { it.cappedAt(maxDpiPreset) }
            .distinct()
            .filter { it != effectivePreferred }
        var epIdx = 1
        for (preset in escalationOrder) {
            for (offset in 0 until 2) {
                if (result.size >= maxAttempts) break
                val endpoint = curatedEndpoints[(epIdx + offset) % curatedEndpoints.size]
                result += FallbackCandidate(endpoint, preset)
            }
            epIdx += 2
        }

        // 4. Fill any remaining slots with alternative IP-literal endpoints under the cap.
        val fillPreset = DpiPreset.AGGRESSIVE.cappedAt(maxDpiPreset)
        for (ep in curatedEndpoints) {
            if (result.size >= maxAttempts) break
            result += FallbackCandidate(ep, fillPreset)
        }

        return result.take(maxAttempts)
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
