package app.perde.vpn.core.tunnel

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
        val settings = AppSettings(
            dpiPreset = DpiPreset.AGGRESSIVE,
            dataSaverPreset = DataSaverPreset.ULTRA,
            speedBoostPreset = SpeedBoostPreset.TURBO,
            dnsPreset = DnsPreset.CLOUDFLARE_FAST,
        )
        val tuning = settings.effectiveTuning()

        // Data Saver wins on data-costing controls
        assertTrue(tuning.forceMetered)
        assertEquals(0, tuning.keepaliveSec)
        assertEquals(DnsPreset.ADGUARD.servers, tuning.dnsServers)
        assertTrue(tuning.dnsOverriddenByDataSaver)
        assertFalse(tuning.dnsOverriddenBySpeedBoost)
        assertEquals(DpiPreset.LIGHT, tuning.maxDpiPreset)

        // Speed Boost still controls zero-data timing knobs
        assertEquals(3_000L, tuning.watchdogTimeoutMs)
        assertEquals(150L, tuning.watchdogPollMs)
        assertEquals(750L, tuning.networkSwitchDebounceMs)
        assertEquals(2_500L, tuning.networkStallCheckMs)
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
}
