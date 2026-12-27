package app.perde.vpn.core.filter

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek

class FilterModelsTest {

    @Test
    fun buildRulesKeepsPermanentAndUnexpiredAllowsDropsExpiredAndEmitsBlocksAndUids() {
        val settings = FilterSettings(
            izin = mapOf(
                "kalici.example" to 0L,
                "gelecek.example" to 2_000L,
                "tam-sinir.example" to 1_000L,
                "eski.example" to 999L,
            ),
            engel = setOf("reklam.example", "izleyici.example"),
        )

        val rules = buildRules(settings, nowSec = 1_000L, uids = listOf(1024, 2048))
        val lines = rules.lines().filter { it.isNotBlank() }

        assertTrue(lines.contains("a kalici.example 0"))
        assertTrue(lines.contains("a gelecek.example 2000"))
        assertFalse(lines.any { it.contains("tam-sinir.example") })
        assertFalse(lines.any { it.contains("eski.example") })
        assertTrue(lines.contains("d reklam.example 0"))
        assertTrue(lines.contains("d izleyici.example 0"))
        assertTrue(lines.contains("u 1024"))
        assertTrue(lines.contains("u 2048"))
        assertEquals(6, lines.size)
    }

    @Test
    fun filterSnapshotDecodesNativeCoreJsonFormat() {
        val json = Json { ignoreUnknownKeys = true }
        val raw = """{"sira":3,"engel":1,"toplam":2,"adet":9,"onceki":[4],"enCok":[{"d":"a.com","n":2}],"olay":[{"s":3,"t":1,"d":"a.com","k":1,"u":-1}]}"""

        val snapshot = json.decodeFromString<FilterSnapshot>(raw)

        assertEquals(3L, snapshot.sira)
        assertEquals(1, snapshot.engel)
        assertEquals(2, snapshot.toplam)
        assertEquals(9, snapshot.adet)
        assertEquals(listOf(4), snapshot.onceki)
        assertEquals(listOf(TopDomain(ad = "a.com", sayi = 2)), snapshot.enCok)
        assertEquals(
            listOf(FilterEvent(sira = 3L, zaman = 1L, ad = "a.com", tur = 1, uid = -1)),
            snapshot.olay,
        )
    }

    @Test
    fun filterSnapshotUsesDefaultUidAndIgnoresUnknownKeys() {
        val json = Json { ignoreUnknownKeys = true }
        val raw = """{"sira":7,"ekstra":true,"olay":[{"s":7,"t":42,"d":"b.com","k":0}]}"""

        val snapshot = json.decodeFromString<FilterSnapshot>(raw)

        assertEquals(7L, snapshot.sira)
        assertEquals(listOf(FilterEvent(sira = 7L, zaman = 42L, ad = "b.com", tur = 0, uid = -1)), snapshot.olay)
    }

    @Test
    fun birlestirReturnsExistingListWhenNewIsEmpty() {
        val eski = listOf(FilterEvent(sira = 2L, zaman = 200L, ad = "a.com", tur = 0))
        assertEquals(eski, FilterController.birlestir(eski, emptyList()))
    }

    @Test
    fun birlestirPrependsNewestDeduplicatesAndReplacesCnameAllowedEventsWithinWindow() {
        val eski = listOf(
            FilterEvent(sira = 10L, zaman = 1_000L, ad = "cname.example", tur = 0),
            FilterEvent(sira = 9L, zaman = 1_000L, ad = "old.example", tur = 0),
            FilterEvent(sira = 8L, zaman = 500L, ad = "keep.example", tur = 0),
        )
        val yeni = listOf(
            FilterEvent(sira = 10L, zaman = 1_000L, ad = "cname.example", tur = 0),
            FilterEvent(sira = 11L, zaman = 5_000L, ad = "cname.example", tur = 1),
            FilterEvent(sira = 12L, zaman = 16_000L, ad = "old.example", tur = 1),
        )

        val merged = FilterController.birlestir(eski, yeni)

        // yeni reversed comes first, cname.example allowed within <15_000ms is dropped,
        // old.example at 16_000 - 1_000 == 15_000ms is kept, duplicate sira=10 is removed.
        assertEquals(listOf(12L, 11L, 10L, 9L, 8L), merged.map { it.sira })

        val withoutDupAllowed = FilterController.birlestir(
            eski = listOf(
                FilterEvent(sira = 10L, zaman = 1_000L, ad = "cname.example", tur = 0),
                FilterEvent(sira = 9L, zaman = 1_000L, ad = "old.example", tur = 0),
            ),
            yeni = listOf(
                FilterEvent(sira = 11L, zaman = 5_000L, ad = "cname.example", tur = 1),
                FilterEvent(sira = 12L, zaman = 16_000L, ad = "old.example", tur = 1),
            ),
        )
        assertEquals(listOf(12L, 11L, 9L), withoutDupAllowed.map { it.sira })
    }

    @Test
    fun sonYediGunPutsTodayLastAndMarksMissingDays() {
        val gunler = FilterSnapshot(engel = 5, onceki = listOf(40, 0, 20)).sonYediGun(DayOfWeek.MONDAY)
        assertEquals(listOf(null, null, null, 20, 0, 40, 5), gunler.map { it.sayi })
        assertEquals(DayOfWeek.TUESDAY, gunler.first().gun)
        assertEquals(DayOfWeek.SUNDAY, gunler[5].gun)
        assertEquals(DayOfWeek.MONDAY, gunler.last().gun)
    }

    @Test
    fun sonYediGunIgnoresTheEighthDay() {
        val gunler = FilterSnapshot(engel = 1, onceki = listOf(2, 3, 4, 5, 6, 7, 8)).sonYediGun(DayOfWeek.FRIDAY)
        assertEquals(listOf(7, 6, 5, 4, 3, 2, 1), gunler.map { it.sayi })
    }

    @Test
    fun snapshotReadsAppCountsAndOlderCoreOutput() {
        val json = Json { ignoreUnknownKeys = true }
        val yeni = json.decodeFromString<FilterSnapshot>("""{"sira":3,"engel":2,"uyg":[{"u":10200,"n":2}]}""")
        assertEquals(listOf(AppCount(10200, 2)), yeni.uyg)
        assertEquals(emptyList<AppCount>(), json.decodeFromString<FilterSnapshot>("""{"sira":3,"engel":2}""").uyg)
    }

    @Test
    fun birlestirCapsHistoryAtTwoHundredItems() {
        val eski = (100L downTo 1L).map { FilterEvent(sira = it, zaman = it * 100L, ad = "e$it.com", tur = 0) }
        val yeni = (101L..250L).map { FilterEvent(sira = it, zaman = it * 100L, ad = "y$it.com", tur = 0) }

        val merged = FilterController.birlestir(eski, yeni)

        assertEquals(200, merged.size)
        assertEquals(250L, merged.first().sira)
        assertEquals(51L, merged.last().sira)
    }
}
