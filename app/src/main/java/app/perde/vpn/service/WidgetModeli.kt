package app.perde.vpn.service

import app.perde.vpn.core.filter.FilterSettings
import app.perde.vpn.core.filter.FilterUiState
import app.perde.vpn.core.tunnel.TunnelStatus
import app.perde.vpn.core.tunnel.TunnelUiState
import java.text.NumberFormat
import java.util.Locale

enum class WidgetIsi { BAGLAN, KES, IZIN_ISTE }

/** Widget'ta ne yazacağı ve ne çizileceği; Android'e bağlı değildir. */
data class WidgetModeli(
    val baslik: String,
    val alt: String,
    val dugme: String,
    val isi: WidgetIsi,
    /** Perde kapalıysa (bağlı) kumaş bütün widget'ı örter. */
    val perdeKapali: Boolean,
) {
    val anlatim: String get() = "Kadife, $baslik, $alt"
}

private val TR: Locale = Locale.forLanguageTag("tr-TR")
internal fun binlik(n: Int): String = NumberFormat.getIntegerInstance(TR).format(n)

/** Cihazdaki süzgeç gerçekten çalışıyor ve sayıyor mu? */
fun sayiGosterilirMi(tunel: TunnelUiState, ayar: FilterSettings, suzgec: FilterUiState): Boolean =
    tunel.status is TunnelStatus.Connected && suzgec.destek && ayar.acik && suzgec.ozelDns == null

fun widgetModeli(
    tunel: TunnelUiState,
    ayar: FilterSettings,
    suzgec: FilterUiState,
    izinVar: Boolean,
): WidgetModeli {
    val baglan = if (izinVar) WidgetIsi.BAGLAN else WidgetIsi.IZIN_ISTE
    return when (tunel.status) {
        is TunnelStatus.Connected ->
            if (sayiGosterilirMi(tunel, ayar, suzgec)) {
                WidgetModeli(binlik(suzgec.ozet.engel), "bugün durduruldu", "Kes", WidgetIsi.KES, true)
            } else {
                WidgetModeli("Bağlı", "trafik şifreli", "Kes", WidgetIsi.KES, true)
            }
        is TunnelStatus.Connecting -> WidgetModeli("Bağlanıyor", "birkaç saniye sürer", "Vazgeç", WidgetIsi.KES, true)
        is TunnelStatus.Error -> WidgetModeli("Olmadı", "yeniden dene", "Bağlan", baglan, false)
        TunnelStatus.Disconnected -> WidgetModeli("Kapalı", "IP'n ve reklamlar açıkta", "Bağlan", baglan, false)
    }
}

/** Bildirim başlığı ve metni. */
fun bildirimYazisi(tunel: TunnelUiState, ayar: FilterSettings, suzgec: FilterUiState): Pair<String, String> {
    val colo = tunel.trace?.colo?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
    val n = suzgec.ozet.engel
    val baslik =
        if (sayiGosterilirMi(tunel, ayar, suzgec) && n > 0) "${binlik(n)} reklam ve izleyici durduruldu" else "Kadife bağlı"
    return baslik to "${tunel.activeProfileName}$colo, trafik şifreli"
}
