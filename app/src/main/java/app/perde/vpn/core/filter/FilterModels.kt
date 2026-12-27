package app.perde.vpn.core.filter

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.DayOfWeek

@Serializable
data class FilterSettings(
    val acik: Boolean = true,
    val seviye: Int = 1,
    /** alan adı -> bitiş (unix sn); 0 süresiz */
    val izin: Map<String, Long> = emptyMap(),
    val engel: Set<String> = emptySet(),
    /** Tünelde kalıp süzülmeyen uygulamalar */
    val muaf: Set<String> = emptySet(),
    val yalnizWifi: Boolean = true,
    /** Listeler hazır değilken DNS geçici olarak AdGuard'a gider. */
    val yedekDns: Boolean = false,
)

@Serializable
data class FilterEvent(
    @SerialName("s") val sira: Long,
    @SerialName("t") val zaman: Long,
    @SerialName("d") val ad: String,
    @SerialName("k") val tur: Int,
    @SerialName("u") val uid: Int = -1,
)

@Serializable
data class TopDomain(@SerialName("d") val ad: String, @SerialName("n") val sayi: Int)

/** Bugün en çok engellenen uygulamalar; 1000 bütün sistem hizmetleridir. */
@Serializable
data class AppCount(@SerialName("u") val uid: Int, @SerialName("n") val sayi: Int)

@Serializable
data class FilterSnapshot(
    val sira: Long = 0,
    val engel: Int = 0,
    val toplam: Int = 0,
    val adet: Int = 0,
    val onceki: List<Int> = emptyList(),
    val enCok: List<TopDomain> = emptyList(),
    val uyg: List<AppCount> = emptyList(),
    val olay: List<FilterEvent> = emptyList(),
)

/** [sayi] null ise o gün için kayıt yok (uygulama daha kurulu değildi). */
data class GunSayisi(val gun: DayOfWeek, val sayi: Int?)

/** Bugün sonda olmak üzere son yedi gün. */
fun FilterSnapshot.sonYediGun(bugun: DayOfWeek): List<GunSayisi> =
    (6 downTo 0).map { geri ->
        GunSayisi(bugun.minus(geri.toLong()), if (geri == 0) engel else onceki.getOrNull(geri - 1))
    }

data class FilterUiState(
    val destek: Boolean = false,
    val ozet: FilterSnapshot = FilterSnapshot(),
    /** Yeniden eskiye son istekler */
    val olaylar: List<FilterEvent> = emptyList(),
    val sonGuncelleme: Long = 0,
    val listeIniyor: Boolean = false,
    /** Android'de elle seçilmiş Özel DNS süzgeci atlar. */
    val ozelDns: String? = null,
)

/** Her satır: çekirdeğe giden tür, dosya adı, adres, kabul için en az satır. */
data class Blocklist(val tur: Int, val ad: String, val adres: String, val enAz: Int)

object Blocklists {
    private const val H = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/"
    private fun h(tur: Int, ad: String, enAz: Int) = Blocklist(tur, ad, "$H$ad-onlydomains.txt", enAz)

    private val doh = h(4, "doh", 500)
    private val turkce = Blocklist(
        1, "turk-adlist", "https://raw.githubusercontent.com/bkrucarci/turk-adlist/master/hosts", 300,
    )

    fun of(seviye: Int): List<Blocklist> = when (seviye) {
        0 -> listOf(h(1, "light", 30_000), turkce, doh)
        1 -> listOf(h(1, "pro", 60_000), turkce, h(2, "tif.mini", 20_000), doh)
        else -> listOf(
            h(1, "ultimate", 80_000), turkce, h(1, "popupads", 10_000), h(2, "tif.medium", 50_000),
            h(3, "native.xiaomi", 50), h(3, "native.samsung", 30), h(3, "native.huawei", 20),
            h(3, "native.oppo-realme", 50), h(3, "native.vivo", 30), h(3, "native.tiktok", 50), doh,
        )
    }
}

fun buildRules(s: FilterSettings, nowSec: Long, uids: Collection<Int>): String = buildString {
    s.izin.forEach { (ad, bitis) -> if (bitis == 0L || bitis > nowSec) appendLine("a $ad $bitis") }
    s.engel.forEach { appendLine("d $it 0") }
    uids.forEach { appendLine("u $it") }
}
