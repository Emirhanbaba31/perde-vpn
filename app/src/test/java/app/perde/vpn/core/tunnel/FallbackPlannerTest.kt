package app.perde.vpn.core.tunnel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FallbackPlannerTest {

    @Test
    fun rememberedEndpointIsAlwaysFirstAttemptAndIpLiteralsPrecedeHostname() {
        val remembered = WorkingEndpointRecord(
            endpoint = "188.114.97.1:2408",
            preset = DpiPreset.AGGRESSIVE,
            lastSuccessEpochMs = 1000L,
        )
        val plan = FallbackPlanner.planAttempts(
            preferredPreset = DpiPreset.BALANCED,
            remembered = remembered,
            maxAttempts = 6,
        )

        assertEquals(6, plan.size)
        assertEquals("188.114.97.1:2408", plan.first().endpoint)
        assertEquals(DpiPreset.AGGRESSIVE, plan.first().preset)

        // Ensure IPv4 literal endpoints come before hostname fallback
        val firstHostIdx = FallbackPlanner.curatedEndpoints.indexOfFirst { it.contains("cloudflareclient.com") }
        assertTrue("Hostname fallback must be at the end", firstHostIdx == FallbackPlanner.curatedEndpoints.lastIndex)
        assertFalse(FallbackPlanner.curatedEndpoints.first().contains("cloudflareclient.com"))
    }

    @Test
    fun planIsCappedAtSixAndEscalatesDpiPreset() {
        val plan = FallbackPlanner.planAttempts(
            preferredPreset = DpiPreset.LIGHT,
            remembered = null,
            maxAttempts = 6,
        )

        assertEquals(6, plan.size)
        assertEquals(DpiPreset.LIGHT, plan.first().preset)
        assertTrue(
            "Plan should escalate DPI preset across attempts",
            plan.any { it.preset == DpiPreset.BALANCED || it.preset == DpiPreset.AGGRESSIVE },
        )
        assertEquals("Plan should not contain duplicate candidates", plan.size, plan.toSet().size)
    }
}
