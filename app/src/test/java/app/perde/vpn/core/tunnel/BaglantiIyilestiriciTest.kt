package app.perde.vpn.core.tunnel

import app.perde.vpn.core.network.AgOlcumu
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class BaglantiIyilestiriciTest {
    private val bagli = TunnelStatus.Connected(0L, "eski:2408", DpiPreset.BALANCED, "wifi:ev")

    private inner class SahteRota(private val kapsam: TestScope, durum: TunnelStatus, warp: Boolean = true) : RotaKontrol {
        override val state = MutableStateFlow(TunnelUiState(status = durum, isBuiltinWarp = warp))
        val donulen = mutableListOf<Pair<String, DpiPreset>>()
        var aramaSayisi = 0
        var arama: Job? = null
        var iptal = 0

        fun yol(endpoint: String, preset: DpiPreset) = state.value.let {
            state.value = it.copy(status = (it.status as TunnelStatus.Connected).copy(activeEndpoint = endpoint, activePreset = preset))
        }

        override fun findLowestPingRoute(): Job {
            aramaSayisi++
            return kapsam.launch { delay(1000); yol("yeni:2408", DpiPreset.LIGHT) }.also { arama = it }
        }

        override fun cancelPingOptimization() { iptal++; arama?.cancel() }
        override fun restoreRoute(endpoint: String, preset: DpiPreset): Job {
            donulen += endpoint to preset
            return kapsam.launch { yol(endpoint, preset) }
        }
    }

    private class Kurulum(kapsam: TestScope, val rota: RotaKontrol, olcumler: List<Long?>, var ayar: AppSettings = AppSettings()) {
        private val sira = olcumler.iterator()
        val i = BaglantiIyilestirici(
            rota = rota,
            ayarOku = { ayar },
            ayarYaz = { d -> ayar = d(ayar) },
            agOlc = { delay(100); AgOlcumu(wifi = true, rssi = -50, frekans = 5180, modemMs = 3, modemOynamaMs = 1) },
            gecikmeOlc = {
                delay(200)
                val ms = sira.next() ?: throw IOException("yanıt yok")
                RttMeasurement(ms, 2, ms, ms, 7, "IST")
            },
            scope = kapsam,
        )
    }

    @Test
    fun kazancVarsaYeniYolVeHizliAyarKalir() = runTest {
        val r = SahteRota(this, bagli)
        val k = Kurulum(this, r, listOf(60L, 25L))
        k.i.basla()
        advanceUntilIdle()
        val d = k.i.durum.value
        assertEquals(IyilestirmeSonucu.IYILESTI, d.sonuc)
        assertEquals(60L to 25L, d.once!!.medianMs to d.sonra!!.medianMs)
        assertTrue(d.hizlandi)
        assertEquals(SpeedBoostPreset.FAST, k.ayar.speedBoostPreset)
        assertTrue(r.donulen.isEmpty())

        k.i.geriAl()
        advanceUntilIdle()
        assertEquals(listOf("eski:2408" to DpiPreset.BALANCED), r.donulen)
        assertEquals(SpeedBoostPreset.OFF, k.ayar.speedBoostPreset)
        assertEquals(Iyilestirme(), k.i.durum.value)
    }

    @Test
    fun kazancYoksaEskiYolaDonerVeAyaraDokunmaz() = runTest {
        for (sonra in listOf<Long?>(29L, 80L, null)) {
            val r = SahteRota(this, bagli)
            val k = Kurulum(this, r, listOf(30L, sonra))
            k.i.basla()
            advanceUntilIdle()
            assertEquals(IyilestirmeSonucu.ZATEN_IYI, k.i.durum.value.sonuc)
            assertEquals(listOf("eski:2408" to DpiPreset.BALANCED), r.donulen)
            assertEquals(AppSettings(), k.ayar)
        }
    }

    @Test
    fun ilkOlcumYoksaCalisanYolIyilesmedir() = runTest {
        val r = SahteRota(this, bagli)
        val k = Kurulum(this, r, listOf(null, 40L))
        k.i.basla()
        advanceUntilIdle()
        assertEquals(IyilestirmeSonucu.IYILESTI, k.i.durum.value.sonuc)
        assertTrue(r.donulen.isEmpty())
    }

    @Test
    fun hicOlculemezseEskiYolaDoner() = runTest {
        val r = SahteRota(this, bagli)
        val k = Kurulum(this, r, listOf(null, null))
        k.i.basla()
        advanceUntilIdle()
        assertEquals(IyilestirmeSonucu.OLCULEMEDI, k.i.durum.value.sonuc)
        assertEquals(1, r.donulen.size)
    }

    @Test
    fun kapaliykenVeOzelProfildeYalnizOlcer() = runTest {
        for (r in listOf(SahteRota(this, TunnelStatus.Disconnected), SahteRota(this, bagli.copy(activePreset = null), warp = false))) {
            val k = Kurulum(this, r, listOf(30L))
            k.i.basla()
            advanceUntilIdle()
            assertEquals(IyilestirmeSonucu.YALNIZ_OLCUM, k.i.durum.value.sonuc)
            assertEquals(0, r.aramaSayisi)
        }
    }

    @Test
    fun aramadaDurdurmaAramayaBirakilir() = runTest {
        val r = SahteRota(this, bagli)
        val k = Kurulum(this, r, listOf(60L, 25L))
        k.i.basla()
        advanceTimeBy(600)
        assertEquals(IyilestirmeAdimi.ROTA, k.i.durum.value.adim)
        k.i.durdur()
        advanceUntilIdle()
        assertEquals(1, r.iptal)
        assertEquals(IyilestirmeSonucu.DURDU, k.i.durum.value.sonuc)
        assertEquals(AppSettings(), k.ayar)
    }

    @Test
    fun denetimdeDurdurmaEskiYolaDoner() = runTest {
        val r = SahteRota(this, bagli)
        val k = Kurulum(this, r, listOf(60L, 25L))
        k.i.basla()
        advanceTimeBy(1400)
        assertEquals(IyilestirmeAdimi.DENETIM, k.i.durum.value.adim)
        k.i.durdur()
        advanceUntilIdle()
        assertEquals(listOf("eski:2408" to DpiPreset.BALANCED), r.donulen)
        assertEquals(IyilestirmeSonucu.DURDU, k.i.durum.value.sonuc)
        assertEquals(AppSettings(), k.ayar)
    }

    @Test
    fun baglantiKesilirYaDaAgDegisirseTakilmaz() = runTest {
        val degisimler = listOf<(SahteRota) -> Unit>(
            { it.arama!!.cancel(); it.state.value = TunnelUiState() },
            { it.state.value = it.state.value.copy(status = bagli.copy(networkKey = "cell:28601")) },
        )
        for (degisim in degisimler) {
            val r = SahteRota(this, bagli)
            val k = Kurulum(this, r, listOf(60L, 25L))
            k.i.basla()
            advanceTimeBy(600)
            degisim(r)
            advanceUntilIdle()
            assertEquals(IyilestirmeSonucu.DURDU, k.i.durum.value.sonuc)
            assertTrue("Yeni ağın yoluna dokunulmamalı", r.donulen.isEmpty())
            k.i.basla()
            assertTrue(k.i.durum.value.suruyor)
            k.i.durdur()
            advanceUntilIdle()
        }
    }

    @Test
    fun ikinciDokunusYeniIsBaslatmaz() = runTest {
        val r = SahteRota(this, bagli)
        val k = Kurulum(this, r, listOf(60L, 25L))
        k.i.basla()
        k.i.basla()
        advanceUntilIdle()
        assertEquals(1, r.aramaSayisi)
        assertFalse(k.i.durum.value.suruyor)
    }
}
