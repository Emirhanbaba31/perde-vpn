package app.perde.vpn.core.tunnel

import app.perde.vpn.core.network.AgOlcumu
import app.perde.vpn.core.tunnel.IyilestirmeKarari.belirginIyi
import app.perde.vpn.core.tunnel.IyilestirmeKarari.hizliyaGecilsinMi
import app.perde.vpn.core.tunnel.IyilestirmeKarari.oneriler
import app.perde.vpn.core.tunnel.IyilestirmeKarari.sorunYeri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IyilestirmeKarariTest {
    private fun rtt(ms: Long, oynama: Long = 0) = RttMeasurement(ms, oynama, ms, ms, 7, "IST")
    private val iyiAg = AgOlcumu(wifi = true, rssi = -50, frekans = 5180, hizMbps = 433, modemMs = 3, modemOynamaMs = 1)

    @Test
    fun olcumGurultusuIyilesmeSayilmaz() {
        assertFalse(belirginIyi(rtt(12), rtt(10)))
        assertTrue(belirginIyi(rtt(12), rtt(9)))
        assertFalse(belirginIyi(rtt(100), rtt(91)))
        assertTrue(belirginIyi(rtt(100), rtt(90)))
        assertFalse(belirginIyi(rtt(30), rtt(40)))
    }

    @Test
    fun yalnizOynamaninDusmesiDeIyilesmedir() = assertTrue(belirginIyi(rtt(30, 20), rtt(31, 4)))

    @Test
    fun zayifIkiDortteBesGhzOnerilmez() {
        assertEquals(listOf(Oneri.MODEME_YAKLAS), oneriler(iyiAg.copy(rssi = -78, frekans = 2437), rtt(20)))
        assertEquals(listOf(Oneri.BES_GHZ), oneriler(iyiAg.copy(frekans = 2437), rtt(20)))
    }

    @Test
    fun yavasModemVeInternetAyrilir() {
        val yogun = iyiAg.copy(modemMs = 40)
        assertEquals(listOf(Oneri.MODEM_YOGUN), oneriler(yogun, rtt(120)))
        assertEquals(SorunYeri.WIFI, sorunYeri(yogun, rtt(120)))
        assertEquals(listOf(Oneri.INTERNET_YAVAS), oneriler(iyiAg, rtt(120)))
        assertEquals(SorunYeri.INTERNET, sorunYeri(iyiAg, rtt(120)))
    }

    @Test
    fun iyiAgdaVeMobildeWifiOnerisiYok() {
        assertEquals(emptyList<Oneri>(), oneriler(iyiAg, rtt(20)))
        assertEquals(SorunYeri.YOK, sorunYeri(iyiAg, rtt(20)))
        assertEquals(emptyList<Oneri>(), oneriler(AgOlcumu(), rtt(30)))
        assertEquals(SorunYeri.BILINMIYOR, sorunYeri(AgOlcumu(), null))
    }

    @Test
    fun okunamayanDegerlerOneriUretmez() = assertEquals(emptyList<Oneri>(), oneriler(AgOlcumu(wifi = true), null))

    @Test
    fun hizAyariKullanicininSecimleriniEzmez() {
        assertTrue(hizliyaGecilsinMi(AppSettings()))
        assertFalse(hizliyaGecilsinMi(AppSettings(dnsPreset = DnsPreset.CLOUDFLARE_SECURITY)))
        assertFalse(hizliyaGecilsinMi(AppSettings(dnsPreset = DnsPreset.ADGUARD)))
        assertFalse(hizliyaGecilsinMi(AppSettings(dataSaverPreset = DataSaverPreset.LIGHT)))
        assertFalse(hizliyaGecilsinMi(AppSettings(speedBoostPreset = SpeedBoostPreset.GAMING)))
        val ozel = AppSettings(dnsPreset = DnsPreset.CUSTOM, customDns = "9.9.9.9")
        assertTrue(hizliyaGecilsinMi(ozel))
        assertEquals(listOf("9.9.9.9"), ozel.copy(speedBoostPreset = SpeedBoostPreset.FAST).effectiveDnsServers())
    }
}
