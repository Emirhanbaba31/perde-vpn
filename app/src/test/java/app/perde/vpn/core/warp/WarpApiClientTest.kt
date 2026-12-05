package app.perde.vpn.core.warp

import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.UnknownHostException

class WarpApiClientTest {

    @Test
    fun fallbackDnsUsesSystemDnsWhenAvailable() {
        val systemAddr = listOf(InetAddress.getByName("198.51.100.7"))
        val dns = FallbackWarpDns(
            systemDns = Dns { systemAddr },
        )

        val resolved = dns.lookup("api.cloudflareclient.com")
        assertEquals(systemAddr, resolved)
    }

    @Test
    fun fallbackDnsReturnsCloudflareLiteralsWhenSystemDnsBlocked() {
        val dns = FallbackWarpDns(
            systemDns = Dns { throw UnknownHostException("Blocked by Lockdown Mode") },
        )

        val resolved = dns.lookup("api.cloudflareclient.com")
        assertEquals(
            FallbackWarpDns.DEFAULT_FALLBACK_IPS.getValue("api.cloudflareclient.com"),
            resolved.map { it.hostAddress },
        )
    }

    @Test
    fun fallbackDnsCanBypassSystemDnsForPoisoningRecovery() {
        var systemCalled = false
        val dns = FallbackWarpDns(
            systemDns = Dns {
                systemCalled = true
                listOf(InetAddress.getByName("127.0.0.1"))
            },
            skipSystemDns = true,
        )

        val resolved = dns.lookup("api.cloudflareclient.com")
        assertTrue(!systemCalled)
        assertEquals(
            FallbackWarpDns.DEFAULT_FALLBACK_IPS.getValue("api.cloudflareclient.com"),
            resolved.map { it.hostAddress },
        )
    }

    @Test(expected = UnknownHostException::class)
    fun fallbackDnsThrowsForUnknownHostWhenSystemDnsFails() {
        val dns = FallbackWarpDns(
            systemDns = Dns { throw UnknownHostException("no dns") },
        )
        dns.lookup("unknown.example.invalid")
    }
}
