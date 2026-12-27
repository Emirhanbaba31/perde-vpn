package app.perde.vpn.service

import app.perde.vpn.core.filter.FilterSettings
import app.perde.vpn.core.filter.FilterSnapshot
import app.perde.vpn.core.filter.FilterUiState
import app.perde.vpn.core.tunnel.DpiPreset
import app.perde.vpn.core.tunnel.TraceResult
import app.perde.vpn.core.tunnel.TunnelStatus
import app.perde.vpn.core.tunnel.TunnelUiState
import app.perde.vpn.core.tunnel.WarpTraceState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetModeliTest {
    private val bagli = TunnelUiState(
        status = TunnelStatus.Connected(0L, "x:1", DpiPreset.LIGHT, "wifi:ev"),
        trace = TraceResult("1.2.3.4", WarpTraceState.ON, "IST", "TR"),
    )
    private val suzgec = FilterUiState(destek = true, ozet = FilterSnapshot(engel = 1240))
    private val ayar = FilterSettings()

    @Test
    fun bagliykenBugunkuSayiyiGosterir() {
        val m = widgetModeli(bagli, ayar, suzgec, izinVar = true)
        assertEquals("1.240", m.baslik)
        assertEquals(WidgetIsi.KES, m.isi)
        assertTrue(m.perdeKapali)
        assertEquals("Kadife, 1.240, bugün durduruldu", m.anlatim)
    }

    @Test
    fun suzgecCalismiyorsaSayiGostermez() {
        for (s in listOf(suzgec.copy(destek = false), suzgec.copy(ozelDns = "dns.google"))) {
            assertEquals("Bağlı", widgetModeli(bagli, ayar, s, true).baslik)
            assertEquals("Kadife bağlı", bildirimYazisi(bagli, ayar, s).first)
        }
        assertEquals("Bağlı", widgetModeli(bagli, ayar.copy(acik = false), suzgec, true).baslik)
    }

    @Test
    fun kapaliykenBaglanirIzinYoksaUygulamayiAcar() {
        val kapali = widgetModeli(TunnelUiState(), ayar, suzgec, izinVar = true)
        assertEquals(WidgetIsi.BAGLAN to "Kapalı", kapali.isi to kapali.baslik)
        assertFalse(kapali.perdeKapali)
        assertEquals(WidgetIsi.IZIN_ISTE, widgetModeli(TunnelUiState(), ayar, suzgec, izinVar = false).isi)
        assertEquals(WidgetIsi.IZIN_ISTE, widgetModeli(TunnelUiState(TunnelStatus.Error("x")), ayar, suzgec, false).isi)
    }

    @Test
    fun baglanirkenVazgecilebilir() {
        val m = widgetModeli(TunnelUiState(TunnelStatus.Connecting("...")), ayar, suzgec, true)
        assertEquals("Vazgeç" to WidgetIsi.KES, m.dugme to m.isi)
    }

    @Test
    fun bildirimSayiyiVeCikisiYazar() {
        assertEquals("1.240 reklam ve izleyici durduruldu" to "Otomatik WARP (IST), trafik şifreli", bildirimYazisi(bagli, ayar, suzgec))
        assertEquals("Kadife bağlı", bildirimYazisi(bagli, ayar, FilterUiState(destek = true)).first)
    }
}
