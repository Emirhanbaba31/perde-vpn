package app.perde.vpn.core.tunnel

import kotlinx.serialization.Serializable

const val BUILTIN_WARP_ID = "__builtin_warp__"

@Serializable
enum class DpiPreset(val jc: Int, val jmin: Int, val jmax: Int) {
    OFF(0, 0, 0),
    LIGHT(4, 40, 70),
    BALANCED(40, 25, 450),
    AGGRESSIVE(120, 23, 911),
    ;

    fun cappedAt(max: DpiPreset): DpiPreset = if (ordinal <= max.ordinal) this else max
}

@Serializable
enum class DataSaverPreset(
    val forceMetered: Boolean,
    val blockAdsViaDns: Boolean,
    val maxDpiPreset: DpiPreset,
    val keepaliveSec: Int,
) {
    OFF(
        forceMetered = false,
        blockAdsViaDns = false,
        maxDpiPreset = DpiPreset.AGGRESSIVE,
        keepaliveSec = 25,
    ),
    LIGHT(
        forceMetered = false,
        blockAdsViaDns = true,
        maxDpiPreset = DpiPreset.AGGRESSIVE,
        keepaliveSec = 25,
    ),
    BALANCED(
        forceMetered = true,
        blockAdsViaDns = true,
        maxDpiPreset = DpiPreset.BALANCED,
        keepaliveSec = 25,
    ),
    AGGRESSIVE(
        forceMetered = true,
        blockAdsViaDns = true,
        maxDpiPreset = DpiPreset.LIGHT,
        keepaliveSec = 25,
    ),
    ULTRA(
        forceMetered = true,
        blockAdsViaDns = true,
        maxDpiPreset = DpiPreset.LIGHT,
        keepaliveSec = 0,
    ),
}

@Serializable
enum class DnsPreset(val servers: List<String>) {
    CLOUDFLARE_FAST(listOf("1.1.1.1", "1.0.0.1")),
    CLOUDFLARE_SECURITY(listOf("1.1.1.2", "1.0.0.2")),
    ADGUARD(listOf("94.140.14.14", "94.140.15.15")),
    CUSTOM(emptyList()),
}

@Serializable
data class WarpIdentity(
    val deviceId: String,
    val token: String,
    val privateKey: String,
    val publicKey: String,
    val peerPublicKey: String,
    val ipv4Address: String,
    val ipv6Address: String,
    val licenseKey: String = "",
    val clientId: String = "",
    val warpPlus: Boolean = false,
)

@Serializable
data class CustomProfile(
    val id: String,
    val name: String,
    val rawConf: String,
    val createdAtMs: Long,
)

@Serializable
data class WorkingEndpointRecord(
    val endpoint: String,
    val preset: DpiPreset,
    val lastSuccessEpochMs: Long,
)

@Serializable
enum class AppSplitMode {
    EXCLUDE,
    INCLUDE,
}

@Serializable
data class AppSettings(
    val activeProfileId: String = BUILTIN_WARP_ID,
    val dpiPreset: DpiPreset = DpiPreset.BALANCED,
    val dataSaverPreset: DataSaverPreset = DataSaverPreset.OFF,
    val dnsPreset: DnsPreset = DnsPreset.CLOUDFLARE_FAST,
    val customDns: String = "",
    val lanBypassEnabled: Boolean = true,
    val appSplitMode: AppSplitMode = AppSplitMode.EXCLUDE,
    val excludedPackages: Set<String> = emptySet(),
    val includedPackages: Set<String> = emptySet(),
) {
    fun resolveDnsServers(): List<String> {
        if (dnsPreset != DnsPreset.CUSTOM) return dnsPreset.servers
        val parsed = customDns
            .split(",", ";", " ", "\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() && isLikelyIpLiteral(it) }
        return parsed.ifEmpty { DnsPreset.CLOUDFLARE_FAST.servers }
    }

    fun isDnsOverriddenByDataSaver(): Boolean {
        return dataSaverPreset.blockAdsViaDns &&
            dnsPreset != DnsPreset.CUSTOM &&
            dnsPreset != DnsPreset.ADGUARD
    }

    fun effectiveDnsServers(): List<String> {
        if (dataSaverPreset.blockAdsViaDns && dnsPreset != DnsPreset.CUSTOM) {
            return DnsPreset.ADGUARD.servers
        }
        return resolveDnsServers()
    }

    fun effectiveDpiPreset(): DpiPreset {
        return dpiPreset.cappedAt(dataSaverPreset.maxDpiPreset)
    }

    companion object {
        private val IPV4_REGEX = Regex(
            "^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$",
        )
        private val IPV6_REGEX = Regex("^[0-9a-fA-F:]+$")

        fun isLikelyIpLiteral(value: String): Boolean {
            return IPV4_REGEX.matches(value) || (value.contains(":") && IPV6_REGEX.matches(value))
        }
    }
}

enum class WarpTraceState {
    ON,
    PLUS,
    OFF,
    UNKNOWN,
}

data class TraceResult(
    val ip: String,
    val warpState: WarpTraceState,
    val colo: String,
    val loc: String,
)

data class TunnelStats(
    val rxBytes: Long = 0L,
    val txBytes: Long = 0L,
    val latestHandshakeEpochMs: Long = 0L,
)

sealed class TunnelStatus {
    data object Disconnected : TunnelStatus()
    data class Connecting(
        val message: String,
        val attempt: Int = 0,
        val totalAttempts: Int = 0,
    ) : TunnelStatus()

    data class Connected(
        val connectedAtEpochMs: Long,
        val activeEndpoint: String,
        val activePreset: DpiPreset?,
        val networkKey: String,
    ) : TunnelStatus()

    data class Error(
        val message: String,
        val suggestImportFallback: Boolean = false,
    ) : TunnelStatus()
}

data class TunnelUiState(
    val status: TunnelStatus = TunnelStatus.Disconnected,
    val isBuiltinWarp: Boolean = true,
    val activeProfileName: String = "Otomatik WARP",
    val trace: TraceResult? = null,
    val traceLoading: Boolean = false,
    val stats: TunnelStats = TunnelStats(),
    val rxBytesPerSec: Long = 0L,
    val txBytesPerSec: Long = 0L,
    val isAlwaysOn: Boolean? = null,
    val isLockdown: Boolean? = null,
)

sealed class ImportResult {
    data class Valid(val suggestedName: String, val normalizedConf: String) : ImportResult()
    data object AmneziaUriUnsupported : ImportResult()
    data class Invalid(val reason: String) : ImportResult()
}
