package app.perde.vpn.core.tunnel

import app.perde.vpn.core.filter.FilterSettings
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
enum class SpeedBoostPreset(
    val watchdogTimeoutMs: Long,
    val watchdogPollMs: Long,
    val networkSwitchDebounceMs: Long,
    val networkStallCheckMs: Long,
    val keepaliveSec: Int,
    val preferFastDns: Boolean,
    val startWithLightDpi: Boolean,
) {
    OFF(
        watchdogTimeoutMs = 4_500L,
        watchdogPollMs = 300L,
        networkSwitchDebounceMs = 1_500L,
        networkStallCheckMs = 3_500L,
        keepaliveSec = 25,
        preferFastDns = false,
        startWithLightDpi = false,
    ),
    BALANCED(
        watchdogTimeoutMs = 4_000L,
        watchdogPollMs = 200L,
        networkSwitchDebounceMs = 1_200L,
        networkStallCheckMs = 3_000L,
        keepaliveSec = 25,
        preferFastDns = true,
        startWithLightDpi = false,
    ),
    FAST(
        watchdogTimeoutMs = 3_500L,
        watchdogPollMs = 150L,
        networkSwitchDebounceMs = 1_000L,
        networkStallCheckMs = 2_500L,
        keepaliveSec = 25,
        preferFastDns = true,
        startWithLightDpi = true,
    ),
    TURBO(
        watchdogTimeoutMs = 3_000L,
        watchdogPollMs = 150L,
        networkSwitchDebounceMs = 750L,
        networkStallCheckMs = 2_500L,
        keepaliveSec = 15,
        preferFastDns = true,
        startWithLightDpi = true,
    ),
    GAMING(
        watchdogTimeoutMs = 3_000L,
        watchdogPollMs = 150L,
        networkSwitchDebounceMs = 2_500L,
        networkStallCheckMs = 4_000L,
        keepaliveSec = 15,
        preferFastDns = true,
        startWithLightDpi = true,
    ),
}

data class EffectiveTuning(
    val dnsServers: List<String>,
    val dnsOverriddenByDataSaver: Boolean,
    val dnsOverriddenBySpeedBoost: Boolean,
    val maxDpiPreset: DpiPreset,
    val effectivePreferredDpi: DpiPreset,
    val keepaliveSec: Int,
    val forceMetered: Boolean,
    val watchdogTimeoutMs: Long,
    val watchdogPollMs: Long,
    val networkSwitchDebounceMs: Long,
    val networkStallCheckMs: Long,
)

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
    val speedBoostPreset: SpeedBoostPreset = SpeedBoostPreset.OFF,
    val dnsPreset: DnsPreset = DnsPreset.CLOUDFLARE_FAST,
    val customDns: String = "",
    val lanBypassEnabled: Boolean = true,
    val appSplitMode: AppSplitMode = AppSplitMode.EXCLUDE,
    val excludedPackages: Set<String> = emptySet(),
    val includedPackages: Set<String> = emptySet(),
    val filter: FilterSettings = FilterSettings(),
) {
    fun resolveDnsServers(): List<String> {
        if (dnsPreset != DnsPreset.CUSTOM) return dnsPreset.servers
        val parsed = customDns
            .split(",", ";", " ", "\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() && isLikelyIpLiteral(it) }
        return parsed.ifEmpty { DnsPreset.CLOUDFLARE_FAST.servers }
    }

    /**
     * Single source of truth for resolving Data Saver vs Speed Boost precedence:
     * - Data Saver always wins on data-costing controls (metered flag, AdGuard DNS, DPI cap, keepalive).
     * - Speed Boost always controls timing knobs (watchdog & network-switch recovery) since they cost no data,
     *   and when Data Saver is OFF it also controls fast 1.1.1.1 DNS preference, warm keepalive, and light DPI start.
     */
    fun effectiveTuning(): EffectiveTuning {
        val dataSaverActive = dataSaverPreset != DataSaverPreset.OFF
        // Cihazdaki süzgeç çalışıyorsa reklam için dış DNS'e gerek yok; listeler hazır değilse AdGuard yedektir.
        val adGuardNeeded = if (filter.acik) filter.yedekDns else dataSaverPreset.blockAdsViaDns
        val dnsByDataSaver = adGuardNeeded &&
            dnsPreset != DnsPreset.CUSTOM &&
            dnsPreset != DnsPreset.ADGUARD
        val dnsBySpeedBoost = !adGuardNeeded &&
            speedBoostPreset.preferFastDns &&
            dnsPreset != DnsPreset.CUSTOM &&
            dnsPreset != DnsPreset.CLOUDFLARE_FAST

        val dnsServers = when {
            adGuardNeeded && dnsPreset != DnsPreset.CUSTOM -> DnsPreset.ADGUARD.servers
            speedBoostPreset.preferFastDns && dnsPreset != DnsPreset.CUSTOM -> DnsPreset.CLOUDFLARE_FAST.servers
            else -> resolveDnsServers()
        }

        val maxDpi = dataSaverPreset.maxDpiPreset
        val cappedDpi = dpiPreset.cappedAt(maxDpi)
        val effectivePreferredDpi = if (speedBoostPreset.startWithLightDpi && dpiPreset != DpiPreset.AGGRESSIVE) {
            cappedDpi.cappedAt(DpiPreset.LIGHT)
        } else {
            cappedDpi
        }

        val keepalive = if (dataSaverActive) {
            dataSaverPreset.keepaliveSec
        } else {
            speedBoostPreset.keepaliveSec
        }

        return EffectiveTuning(
            dnsServers = dnsServers,
            dnsOverriddenByDataSaver = dnsByDataSaver,
            dnsOverriddenBySpeedBoost = dnsBySpeedBoost,
            maxDpiPreset = maxDpi,
            effectivePreferredDpi = effectivePreferredDpi,
            keepaliveSec = keepalive,
            forceMetered = dataSaverPreset.forceMetered,
            watchdogTimeoutMs = speedBoostPreset.watchdogTimeoutMs,
            watchdogPollMs = speedBoostPreset.watchdogPollMs,
            networkSwitchDebounceMs = speedBoostPreset.networkSwitchDebounceMs,
            networkStallCheckMs = speedBoostPreset.networkStallCheckMs,
        )
    }

    fun isDnsOverriddenByDataSaver(): Boolean = effectiveTuning().dnsOverriddenByDataSaver

    fun isDnsOverriddenBySpeedBoost(): Boolean = effectiveTuning().dnsOverriddenBySpeedBoost

    fun effectiveDnsServers(): List<String> = effectiveTuning().dnsServers

    fun effectiveDpiPreset(): DpiPreset = dpiPreset.cappedAt(dataSaverPreset.maxDpiPreset)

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

data class RttMeasurement(
    val medianMs: Long,
    val jitterMs: Long,
    val minMs: Long,
    val maxMs: Long,
    val sampleCount: Int,
    val colo: String,
    val endpoint: String = "",
)

data class PingOptimizationProgress(
    val currentIndex: Int,
    val totalCandidates: Int,
    val testingEndpoint: String,
    /** Aday sırasıyla ölçülen gecikme; ölçülmeyen ya da yanıtsız olan null. */
    val results: List<Int?> = emptyList(),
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
        val connectDurationMs: Long = 0L,
        val activeSpeedBoost: SpeedBoostPreset = SpeedBoostPreset.OFF,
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
    val rtt: RttMeasurement? = null,
    val rttLoading: Boolean = false,
    val pingOptimization: PingOptimizationProgress? = null,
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
