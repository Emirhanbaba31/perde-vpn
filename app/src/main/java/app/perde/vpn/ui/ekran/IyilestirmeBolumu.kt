package app.perde.vpn.ui.ekran

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.perde.vpn.core.network.AgOlcumu
import app.perde.vpn.core.tunnel.Iyilestirme
import app.perde.vpn.core.tunnel.IyilestirmeAdimi
import app.perde.vpn.core.tunnel.IyilestirmeSonucu
import app.perde.vpn.core.tunnel.Oneri
import app.perde.vpn.core.tunnel.RttMeasurement
import app.perde.vpn.core.tunnel.SorunYeri
import app.perde.vpn.core.tunnel.TunnelStatus
import app.perde.vpn.core.tunnel.TunnelUiState
import app.perde.vpn.ui.PerdeViewModel
import app.perde.vpn.ui.kadife.IlmekSirasi
import app.perde.vpn.ui.kadife.KadifeRenk
import app.perde.vpn.ui.kadife.KadifeYazi
import app.perde.vpn.ui.kadife.SatinDugme

private val Adimlar = listOf("Ölçüm", "Rota", "Denetim")

private fun sinyalYaz(dbm: Int) = when {
    dbm >= -55 -> "Çok güçlü"
    dbm >= -65 -> "Güçlü"
    dbm > -70 -> "Orta"
    else -> "Zayıf"
}

private fun bantYaz(mhz: Int) = when (mhz) {
    in 2400..2500 -> "2,4 GHz"
    in 4900..5900 -> "5 GHz"
    in 5925..7125 -> "6 GHz"
    else -> "$mhz MHz"
}

private fun Oneri.yazi() = when (this) {
    Oneri.MODEME_YAKLAS -> "Sinyal zayıf. Modeme yaklaş ya da araya giren duvarı azalt."
    Oneri.BES_GHZ -> "2,4 GHz'desin. Modeminin 5 GHz ağı varsa ona geç."
    Oneri.MODEM_YOGUN -> "Modem geç yanıt veriyor. Büyük indirmeleri durdur, olmazsa modemi yeniden başlat."
    Oneri.INTERNET_YAVAS -> "Gecikme internet tarafında. Sürerse servis sağlayıcına sor."
}

private fun Iyilestirme.baslik() = when (sonuc) {
    IyilestirmeSonucu.IYILESTI -> "Daha iyi"
    IyilestirmeSonucu.ZATEN_IYI -> "Zaten en iyi yolda"
    IyilestirmeSonucu.YALNIZ_OLCUM -> "Ölçüldü"
    IyilestirmeSonucu.DURDU -> "Durduruldu"
    IyilestirmeSonucu.OLCULEMEDI -> "Ölçülemedi"
    null -> ""
}

private fun Iyilestirme.aciklama(bagli: Boolean): String {
    val yerYazi = when (yer) {
        SorunYeri.WIFI -> "Yavaşlık Wi-Fi tarafında."
        SorunYeri.INTERNET -> if (ag?.wifi == true) "Wi-Fi iyi, yavaşlık internet tarafında." else "Yavaşlık internet tarafında."
        SorunYeri.YOK, SorunYeri.BILINMIYOR -> null
    }
    val ana = when (sonuc) {
        IyilestirmeSonucu.IYILESTI ->
            if (hizlandi) "Daha hızlı rota seçildi, Hız ayarı Hızlı yapıldı." else "Daha hızlı rota seçildi."
        IyilestirmeSonucu.ZATEN_IYI -> "Diğer rotalar belirgin kazanç vermedi. Hiçbir ayar değişmedi."
        IyilestirmeSonucu.YALNIZ_OLCUM ->
            if (bagli) "Özel profilde rota değiştirilmez." else "Rotayı da iyileştirmek için önce bağlan."
        IyilestirmeSonucu.DURDU -> "Hız ayarın değişmedi."
        IyilestirmeSonucu.OLCULEMEDI -> "Yanıt gelmedi. İnternetini denetleyip yeniden dene."
        null -> null
    }
    return listOfNotNull(ana, yerYazi).joinToString(" ")
}

private fun wifiPaneli(c: Context) {
    val i = Intent(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS)
    runCatching { c.startActivity(i) }.onFailure { runCatching { c.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) } }
}

@Composable
fun IyilestirmeBolumu(vm: PerdeViewModel, tunel: TunnelUiState, d: Iyilestirme) {
    val context = LocalContext.current
    val view = LocalView.current
    val bagli = tunel.status is TunnelStatus.Connected
    val mobil = remember(tunel.status, d.adim) { vm.mobilAgda() }

    var ilk by remember { mutableStateOf(true) }
    LaunchedEffect(d.adim, d.sonuc) {
        if (!ilk && d.adim != null) {
            view.performHapticFeedback(if (d.sonuc != null) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.CLOCK_TICK)
        }
        ilk = false
    }

    BolumBasligi(if (mobil) "Mobil ağ" else "Wi-Fi")
    if (d.adim == null) {
        Aciklama(
            if (bagli) "Ölçer, en hızlı rotaya geçer, kazanç yoksa eski hâline döner."
            else "Şimdi yalnız ölçer. Rotayı da iyileştirmek için önce bağlan.",
        )
    }
    SatinDugme(
        when {
            d.suruyor -> "Durdur"
            mobil -> "Bağlantıyı iyileştir"
            else -> "Wi-Fi'yi iyileştir"
        },
        { if (d.suruyor) vm.iyilestirmeyiDurdur() else vm.iyilestir() },
        Modifier.fillMaxWidth().padding(top = 14.dp),
        koyu = d.suruyor,
        acik = d.suruyor || (tunel.status !is TunnelStatus.Connecting && tunel.pingOptimization == null),
    )
    AnimatedVisibility(d.adim != null) {
        Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
            val tamam = d.sonuc == IyilestirmeSonucu.IYILESTI || d.sonuc == IyilestirmeSonucu.ZATEN_IYI
            if (d.suruyor || tamam) {
                IlmekSirasi(Adimlar, (d.adim ?: IyilestirmeAdimi.OLCUM).ordinal, d.sonuc != null, Modifier.fillMaxWidth())
            }
            if (d.sonuc != null) Sonuc(vm, d, bagli, context)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Sonuc(vm: PerdeViewModel, d: Iyilestirme, bagli: Boolean, context: Context) {
    val once = d.once
    val sonra = d.sonra
    Text(
        d.baslik(),
        style = KadifeYazi.bolum,
        color = KadifeRenk.ink,
        modifier = Modifier.padding(top = 18.dp).semantics { liveRegion = LiveRegionMode.Polite },
    )
    if (d.sonuc == IyilestirmeSonucu.IYILESTI && sonra != null) {
        val buyuk = KadifeYazi.dev.copy(fontSize = 60.sp, lineHeight = 66.sp)
        Row(
            Modifier.padding(top = 6.dp).semantics(mergeDescendants = true) {
                contentDescription = if (once != null) "Gecikme ${once.medianMs} milisaniyeden ${sonra.medianMs} milisaniyeye indi" else "Gecikme ${sonra.medianMs} milisaniye"
            },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (once != null) {
                Text(
                    "${once.medianMs}",
                    style = buyuk.copy(fontSize = 34.sp, textDecoration = TextDecoration.LineThrough),
                    color = KadifeRenk.dim,
                    modifier = Modifier.alignByBaseline(),
                )
            }
            Text("${sonra.medianMs}", style = buyuk, color = KadifeRenk.ink, modifier = Modifier.alignByBaseline())
            Text("ms", style = KadifeYazi.govde, color = KadifeRenk.dim, modifier = Modifier.alignByBaseline())
        }
        Aciklama(if (once != null) "Oynama ${once.jitterMs} ms'den ${sonra.jitterMs} ms'ye geçti." else "Oynama ${sonra.jitterMs} ms")
    }
    Aciklama(d.aciklama(bagli), Modifier.padding(top = 6.dp))
    val simdiki = if (d.sonuc == IyilestirmeSonucu.IYILESTI) null else once
    Olcumler(d.ag, simdiki)
    d.oneriler.forEach { Aciklama(it.yazi(), Modifier.padding(top = 12.dp), KadifeRenk.altYazi) }

    val wifiOnerisi = d.oneriler.any { it == Oneri.BES_GHZ || it == Oneri.MODEME_YAKLAS }
    val geri = d.sonuc == IyilestirmeSonucu.IYILESTI && bagli
    if (wifiOnerisi || geri) {
        FlowRow(
            Modifier.fillMaxWidth().padding(top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (wifiOnerisi) SatinDugme("Wi-Fi ağlarını aç", { wifiPaneli(context) }, koyu = true)
            if (geri) SatinDugme("Geri al", vm::iyilestirmeyiGeriAl, koyu = true)
        }
    }
}

@Composable
private fun Olcumler(a: AgOlcumu?, rtt: RttMeasurement?) {
    Column(Modifier.padding(top = 8.dp)) {
        rtt?.let { Satir("Gecikme", "Oynama ${it.jitterMs} ms", "${it.medianMs} ms") }
        if (a?.wifi != true) return@Column
        a.rssi?.let { Satir("Sinyal", "$it dBm", sinyalYaz(it)) }
        a.frekans?.let { Satir("Bant", a.hizMbps?.let { h -> "Bağlantı hızı $h Mbps" }, bantYaz(it)) }
        a.modemMs?.let { Satir("Modeme gecikme", a.modemOynamaMs?.let { o -> "Oynama $o ms" }, "$it ms") }
    }
}
