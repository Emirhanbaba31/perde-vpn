package app.perde.vpn.core.tunnel

import org.amnezia.awg.config.Config
import org.amnezia.awg.crypto.KeyPair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YerindeYolTest {
    private val kimlik = WarpIdentity(
        deviceId = "d", token = "t", privateKey = KeyPair().privateKey.toBase64(), publicKey = "",
        peerPublicKey = KeyPair().publicKey.toBase64(), ipv4Address = "172.16.0.2", ipv6Address = "2606:4700:110:8bd5::2",
    )

    private fun ayar(
        uc: String = "162.159.192.1:2408",
        dpi: DpiPreset = DpiPreset.BALANCED,
        a: AppSettings = AppSettings(),
        haric: Set<String> = emptySet(),
    ): Config = PerdeConfigCodec.parseToAwgConfig(
        confText = PerdeConfigCodec.buildWarpRuntimeConf(kimlik, uc, dpi, a),
        excludedPackages = haric,
        selfPackageName = "app.perde.vpn",
        appSplitMode = AppSplitMode.EXCLUDE,
        includedPackages = emptySet(),
    )

    @Test
    fun sunucuVeGizlemeTunelKapanmadanDegisir() {
        val satirlar = YerindeYol.istek(ayar(), ayar("188.114.96.1:500", DpiPreset.LIGHT))!!.trim().lines()
        assertEquals(listOf("jc=4", "jmin=40", "jmax=70", "replace_peers=true"), satirlar.take(4))
        assertTrue(satirlar[4].matches(Regex("public_key=[0-9a-f]{64}")))
        assertTrue("endpoint=188.114.96.1:500" in satirlar)
        assertTrue("persistent_keepalive_interval=25" in satirlar)
        assertEquals(ayar().peers.single().allowedIps.size, satirlar.count { it.startsWith("allowed_ip=") })
    }

    @Test
    fun ipv6SunucuKoseliParantezleYazilir() {
        val istek = YerindeYol.istek(ayar(), ayar("[2606:4700:d0::a29f:c001]:2408"))
        assertNotNull(istek)
        assertTrue(istek!!.lines().any { it.startsWith("endpoint=[2606:4700:d0:") && it.endsWith("]:2408") })
    }

    @Test
    fun arayuzuDegistirenAyarlarYerindeYapilmaz() {
        val eski = ayar()
        assertNull(YerindeYol.istek(eski, ayar(a = AppSettings(dnsPreset = DnsPreset.CLOUDFLARE_SECURITY))))
        assertNull(YerindeYol.istek(eski, ayar(a = AppSettings(lanBypassEnabled = false))))
        assertNull(YerindeYol.istek(eski, ayar(haric = setOf("com.ornek.banka"))))
    }

    @Test
    fun alanAdiVeKapaliGizlemeYerindeYapilmaz() {
        assertNull(YerindeYol.istek(ayar(), ayar("engage.cloudflareclient.com:2408")))
        assertNull(YerindeYol.istek(ayar(), ayar(dpi = DpiPreset.OFF)))
    }
}
