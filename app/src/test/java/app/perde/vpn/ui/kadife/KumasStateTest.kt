package app.perde.vpn.ui.kadife

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KumasStateTest {
    private fun KumasState.ilerle(saniye: Float, az: Boolean = false) {
        repeat((saniye / 0.02f).toInt()) { adim(0.02f, az) }
    }

    @Test
    fun altiSaniyeDolmadanDalgalanir() {
        val k = KumasState()
        k.ilerle(5f)
        val once = k.time
        k.ilerle(0.5f)
        assertEquals(0.5f, k.time - once, 0.02f)
        assertFalse(k.dinleniyor)
    }

    @Test
    fun bostaDururVeZamanIlerlemez() {
        val k = KumasState()
        k.ilerle(10f)
        assertTrue(k.dinleniyor)
        val once = k.time
        k.ilerle(3f)
        assertEquals(once, k.time, 0f)
    }

    @Test
    fun yavasCihazdaGercekSureyleDinlenir() {
        val k = KumasState()
        repeat(45) { k.adim(0.33f, false) } // saniyede 3 kare, 15 sn
        assertTrue(k.dinleniyor)
    }

    @Test
    fun engellemeVeDokunusUyandirir() {
        for (hareket in listOf<(KumasState) -> Unit>({ it.darbe(0.5f, 0.5f) }, { it.bas(0.5f, 0.5f, true) }, { it.hedef(1f, 0f, 0f, 0f, 1f, 0f) })) {
            val k = KumasState()
            k.ilerle(10f)
            val once = k.time
            hareket(k)
            assertFalse(k.dinleniyor)
            k.ilerle(2f)
            assertTrue(k.time > once + 0.8f)
        }
    }

    @Test
    fun isikCizdirirAmaDalgalandirmaz() {
        val k = KumasState()
        k.ilerle(10f)
        val once = k.time
        k.isik(0.9f, 0.6f)
        assertFalse(k.dinleniyor)
        k.ilerle(4f)
        assertEquals(once, k.time, 0f)
        assertEquals(0.9f, k.lightX.v, 0.001f)
        assertTrue(k.dinleniyor)
    }

    @Test
    fun azHarekettteYaylarOturuncaDurur() {
        val k = KumasState()
        k.hedef(1f, 0f, 0f, 0f, 1f, 0f)
        k.ilerle(3f, az = true)
        assertTrue(k.dinleniyor)
        assertEquals(0f, k.time, 0f)
    }
}
