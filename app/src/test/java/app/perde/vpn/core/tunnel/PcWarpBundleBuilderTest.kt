package app.perde.vpn.core.tunnel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PcWarpBundleBuilderTest {

    private val pcIdentity = WarpIdentity(
        deviceId = "pc-dev-1",
        token = "pc-token-1",
        privateKey = "PC_PRIVATE_KEY_BASE64_AAAAAAAAAAAAAAAAAAAAAA=",
        publicKey = "PC_PUBLIC_KEY_BASE64_BBBBBBBBBBBBBBBBBBBBBBB=",
        peerPublicKey = "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=",
        ipv4Address = "172.16.0.2/32",
        ipv6Address = "2606:4700:110::2/128",
        clientId = "pc-cid",
    )

    @Test
    fun `builds three distinct DPI-resilient full-tunnel profiles sharing dedicated PC key`() {
        val entries = PcWarpBundleBuilder.buildThreeProfileBundle(
            pcIdentity = pcIdentity,
            preferredEndpoint = "162.159.195.1:2408",
            dnsServers = DnsPreset.ADGUARD.servers,
        )

        assertEquals(3, entries.size)
        assertEquals(
            listOf("Kadife-1-Hizli.conf", "Kadife-2-Yedek.conf", "Kadife-3-Agresif.conf"),
            entries.map { it.fileName },
        )
        assertEquals(3, entries.map { it.endpoint }.toSet().size)
        assertEquals("162.159.195.1:2408", entries[0].endpoint)
        assertEquals(DpiPreset.BALANCED, entries[0].dpiPreset)
        assertEquals(DpiPreset.BALANCED, entries[1].dpiPreset)
        assertEquals(DpiPreset.AGGRESSIVE, entries[2].dpiPreset)

        for (entry in entries) {
            assertTrue(entry.confText.contains("PrivateKey = ${pcIdentity.privateKey}"))
            assertTrue(entry.confText.contains("AllowedIPs = 0.0.0.0/0, ::/0"))
            assertTrue(entry.confText.contains("DNS = 94.140.14.14, 94.140.15.15"))
            assertTrue(entry.confText.contains("MTU = 1280"))
            assertTrue(entry.confText.contains("S1 = 0"))
            assertTrue(entry.confText.contains("S2 = 0"))
            assertTrue(entry.confText.contains("H1 = 1"))
            assertTrue(entry.confText.contains("H4 = 4"))
            assertTrue(entry.confText.contains("Endpoint = ${entry.endpoint}"))
        }
        assertTrue(entries[2].confText.contains("Jc = 120"))
    }

    @Test
    fun `avoids duplicate endpoints when preferred endpoint matches secondary or tertiary default`() {
        val entriesSecondary = PcWarpBundleBuilder.buildThreeProfileBundle(
            pcIdentity = pcIdentity,
            preferredEndpoint = "162.159.193.1:500",
            dnsServers = DnsPreset.CLOUDFLARE_FAST.servers,
        )
        assertEquals(3, entriesSecondary.map { it.endpoint }.toSet().size)

        val entriesTertiary = PcWarpBundleBuilder.buildThreeProfileBundle(
            pcIdentity = pcIdentity,
            preferredEndpoint = "188.114.97.1:4500",
            dnsServers = DnsPreset.CLOUDFLARE_FAST.servers,
        )
        assertEquals(3, entriesTertiary.map { it.endpoint }.toSet().size)
    }
}
