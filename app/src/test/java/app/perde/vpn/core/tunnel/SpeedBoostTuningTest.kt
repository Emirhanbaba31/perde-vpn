package app.perde.vpn.core.tunnel

import app.perde.vpn.core.filter.FilterSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedBoostTuningTest {

    @Test
    fun offTierPreservesDefaultTimingsAndUserPreferences() {
        val settings = AppSettings(
            dpiPreset = DpiPreset.BALANCED,
            dataSaverPreset = DataSaverPreset.OFF,
            speedBoostPreset = SpeedBoostPreset.OFF,
            dnsPreset = DnsPreset.CLOUDFLARE_SECURITY,
        )
        val tuning = settings.effectiveTuning()

        assertEquals(4_500L, tuning.watchdogTimeoutMs)
        assertEquals(300L, tuning.watchdogPollMs)
        assertEquals(1_500L, tuning.networkSwitchDebounceMs)
        assertEquals(3_500L, tuning.networkStallCheckMs)
        assertEquals(25, tuning.keepaliveSec)
        assertEquals(DpiPreset.BALANCED, tuning.effectivePreferredDpi)
        assertEquals(DnsPreset.CLOUDFLARE_SECURITY.servers, tuning.dnsServers)
        assertFalse(tuning.dnsOverriddenBySpeedBoost)
        assertFalse(tuning.dnsOverriddenByDataSaver)
    }

    @Test
    fun tiersTightenTimingsMonotonicallyAndApplyHonestParameters() {
        val off = SpeedBoostPreset.OFF
        val balanced = SpeedBoostPreset.BALANCED
        val fast = SpeedBoostPreset.FAST
        val turbo = SpeedBoostPreset.TURBO

        assertTrue(off.watchdogTimeoutMs > balanced.watchdogTimeoutMs)
        assertTrue(balanced.watchdogTimeoutMs > fast.watchdogTimeoutMs)
        assertTrue(fast.watchdogTimeoutMs > turbo.watchdogTimeoutMs)

        assertTrue(off.networkSwitchDebounceMs > balanced.networkSwitchDebounceMs)
        assertTrue(balanced.networkSwitchDebounceMs > fast.networkSwitchDebounceMs)
        assertTrue(fast.networkSwitchDebounceMs > turbo.networkSwitchDebounceMs)

        assertEquals(15, turbo.keepaliveSec)
        assertTrue(fast.startWithLightDpi)
        assertTrue(turbo.startWithLightDpi)
        assertFalse(balanced.startWithLightDpi)
    }

    @Test
    fun dataSaverWinsOnDataCostingControlsWhileSpeedBoostKeepsTimings() {
        val withFilterActive = AppSettings(
            dpiPreset = DpiPreset.AGGRESSIVE,
            dataSaverPreset = DataSaverPreset.ULTRA,
            speedBoostPreset = SpeedBoostPreset.TURBO,
            dnsPreset = DnsPreset.CLOUDFLARE_FAST,
            filter = FilterSettings(acik = true, yedekDns = false),
        )
        val activeTuning = withFilterActive.effectiveTuning()

        // Data Saver still wins on non-DNS data-costing controls
        assertTrue(activeTuning.forceMetered)
        assertEquals(0, activeTuning.keepaliveSec)
        assertEquals(DpiPreset.LIGHT, activeTuning.maxDpiPreset)
        // On-device filter handles ad blocking so Data Saver must not force AdGuard DNS
        assertEquals(DnsPreset.CLOUDFLARE_FAST.servers, activeTuning.dnsServers)
        assertFalse(activeTuning.dnsOverriddenByDataSaver)
        assertFalse(activeTuning.dnsOverriddenBySpeedBoost)
        // Speed Boost still controls zero-data timing knobs
        assertEquals(3_000L, activeTuning.watchdogTimeoutMs)
        assertEquals(150L, activeTuning.watchdogPollMs)
        assertEquals(750L, activeTuning.networkSwitchDebounceMs)
        assertEquals(2_500L, activeTuning.networkStallCheckMs)

        // When filter is disabled, Data Saver falls back to forcing AdGuard DNS
        val filterOffTuning = withFilterActive.copy(
            filter = FilterSettings(acik = false),
        ).effectiveTuning()
        assertEquals(DnsPreset.ADGUARD.servers, filterOffTuning.dnsServers)
        assertTrue(filterOffTuning.dnsOverriddenByDataSaver)
        assertFalse(filterOffTuning.dnsOverriddenBySpeedBoost)
        assertEquals(3_000L, filterOffTuning.watchdogTimeoutMs)

        // When filter is enabled but lists are not ready (yedekDns = true), DNS also falls back to AdGuard
        val fallbackTuning = withFilterActive.copy(
            filter = FilterSettings(acik = true, yedekDns = true),
        ).effectiveTuning()
        assertEquals(DnsPreset.ADGUARD.servers, fallbackTuning.dnsServers)
        assertTrue(fallbackTuning.dnsOverriddenByDataSaver)
        assertFalse(fallbackTuning.dnsOverriddenBySpeedBoost)
    }

    @Test
    fun dataSaverKeepsUserDnsWhenOnDeviceFilterIsActive() {
        val settings = AppSettings(
            dataSaverPreset = DataSaverPreset.BALANCED,
            speedBoostPreset = SpeedBoostPreset.OFF,
            dnsPreset = DnsPreset.CLOUDFLARE_SECURITY,
            filter = FilterSettings(acik = true, yedekDns = false),
        )
        val tuning = settings.effectiveTuning()

        assertTrue(tuning.forceMetered)
        assertEquals(DpiPreset.BALANCED, tuning.maxDpiPreset)
        assertEquals(DnsPreset.CLOUDFLARE_SECURITY.servers, tuning.dnsServers)
        assertFalse(tuning.dnsOverriddenByDataSaver)
        assertFalse(tuning.dnsOverriddenBySpeedBoost)
    }

    @Test
    fun speedBoostRespectsCustomDnsAndDpiOff() {
        val settings = AppSettings(
            dpiPreset = DpiPreset.OFF,
            dataSaverPreset = DataSaverPreset.OFF,
            speedBoostPreset = SpeedBoostPreset.TURBO,
            dnsPreset = DnsPreset.CUSTOM,
            customDns = "9.9.9.9",
        )
        val tuning = settings.effectiveTuning()

        assertEquals(listOf("9.9.9.9"), tuning.dnsServers)
        assertFalse(tuning.dnsOverriddenBySpeedBoost)
        assertEquals(DpiPreset.OFF, tuning.effectivePreferredDpi)
        assertEquals(15, tuning.keepaliveSec)
    }

    @Test
    fun speedBoostTurboPreservesExplicitAggressiveDpiForStrictIspRetry() {
        val settings = AppSettings(
            dpiPreset = DpiPreset.AGGRESSIVE,
            dataSaverPreset = DataSaverPreset.OFF,
            speedBoostPreset = SpeedBoostPreset.TURBO,
        )
        val tuning = settings.effectiveTuning()

        assertEquals(DpiPreset.AGGRESSIVE, tuning.effectivePreferredDpi)
        val attempts = FallbackPlanner.planAttempts(
            preferredPreset = tuning.effectivePreferredDpi,
            remembered = null,
            maxAttempts = 6,
            maxDpiPreset = tuning.maxDpiPreset,
        )
        assertEquals(DpiPreset.AGGRESSIVE, attempts.first().preset)
        assertFalse(attempts.first().endpoint.startsWith("["))
    }

    @Test
    fun gamingPresetUsesLightDpiStartWarmKeepaliveAntiFlapAndFastDns() {
        val settings = AppSettings(
            dpiPreset = DpiPreset.BALANCED,
            dataSaverPreset = DataSaverPreset.OFF,
            speedBoostPreset = SpeedBoostPreset.GAMING,
            dnsPreset = DnsPreset.ADGUARD,
        )
        val tuning = settings.effectiveTuning()

        assertEquals(DpiPreset.LIGHT, tuning.effectivePreferredDpi)
        assertEquals(15, tuning.keepaliveSec)
        assertEquals(DnsPreset.CLOUDFLARE_FAST.servers, tuning.dnsServers)
        assertTrue(tuning.dnsOverriddenBySpeedBoost)
        assertEquals(3_000L, tuning.watchdogTimeoutMs)
        assertEquals(2_500L, tuning.networkSwitchDebounceMs)
        assertEquals(4_000L, tuning.networkStallCheckMs)
    }

    @Test
    fun gamingProbeEndpointsPreservesActivePortAcrossFourDistinctRanges() {
        val candidates = FallbackPlanner.gamingProbeEndpoints("162.159.193.1:500")
        assertEquals(4, candidates.size)
        assertEquals("162.159.193.1:500", candidates.first())
        assertTrue(candidates.all { it.endsWith(":500") })
        assertEquals(4, candidates.map { it.substringBefore(":") }.toSet().size)

        val ipv6Fallback = FallbackPlanner.gamingProbeEndpoints(FallbackPlanner.IPV6_FALLBACK_ENDPOINT)
        assertEquals(4, ipv6Fallback.size)
        assertTrue(ipv6Fallback.all { it.endsWith(":2408") })
    }

    @Test
    fun rttStatsComputesMedianAndMadJitterAccurately() {
        val stats = app.perde.vpn.core.warp.WarpApiClient.computeRttStats(
            timings = listOf(42L, 28L, 31L, 30L, 95L),
            colo = "IST",
            endpoint = "162.159.193.1:2408",
        )
        assertEquals(31L, stats.medianMs)
        assertEquals(3L, stats.jitterMs)
        assertEquals(28L, stats.minMs)
        assertEquals(95L, stats.maxMs)
        assertEquals(5, stats.sampleCount)
        assertEquals("IST", stats.colo)
    }
}
