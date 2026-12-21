package app.perde.vpn.ui.ekran

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.perde.vpn.core.filter.FilterEvent
import app.perde.vpn.core.filter.FilterSettings
import app.perde.vpn.core.filter.FilterUiState
import app.perde.vpn.ui.PerdeViewModel
import app.perde.vpn.ui.kadife.DikisKademe
import app.perde.vpn.ui.kadife.DokumaSecici
import app.perde.vpn.ui.kadife.Dugum
import app.perde.vpn.ui.kadife.IplikCubugu
import app.perde.vpn.ui.kadife.KadifeRenk
import app.perde.vpn.ui.kadife.KadifeYazi
import app.perde.vpn.ui.kadife.SatinDugme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

private val TR: Locale = Locale.forLanguageTag("tr-TR")
private fun saatYaz(ms: Long) = SimpleDateFormat("HH.mm", TR).format(Date(ms))
private fun sayiYaz(n: Int): String = NumberFormat.getIntegerInstance(TR).format(n)

private val SeviyeNotlari = listOf(
    "Bilinen reklam ağları. Uygulamaları bozma olasılığı en düşük.",
    "Reklam, izleyici ve zararlı siteler. Günlük kullanım için.",
    "Üretici telemetrisi de durur. Bazı uygulamalarda izin vermen gerekebilir.",
)

private fun turAdi(t: Int) = when (t) {
    0 -> "İzin verildi"
    1 -> "Reklam ya da izleyici"
    2 -> "Zararlı site"
    3 -> "Üretici telemetrisi"
    4 -> "Şifreli DNS"
    else -> "Senin engellediğin"
}

@Composable
fun ReklamEkrani(
    vm: PerdeViewModel,
    ayar: FilterSettings,
    durum: FilterUiState,
    bagli: Boolean,
    ust: Dp,
    onUygulamalar: () -> Unit,
) {
    val context = LocalContext.current
    SayfaGovdesi(ust) {
        Giris(0) {
            if (!durum.destek) {
                Aciklama(
                    "Bu sürümde cihaz içi süzgeç yok. Reklamlar AdGuard DNS ile süzülüyor.",
                    Modifier.padding(top = 20.dp),
                    KadifeRenk.hit,
                )
            }
            durum.ozelDns?.let { ad ->
                Aciklama(
                    "Android'de Özel DNS açık ($ad). Sorgular süzgece uğramadan gidiyor. Engelleme için onu kapat ya da Otomatik yap.",
                    Modifier.padding(top = 20.dp),
                    KadifeRenk.hit,
                )
                SatinDugme(
                    "Ağ ayarlarını aç",
                    { runCatching { context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } },
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    koyu = true,
                )
            }
            AnahtarSatiri("Reklam engelleme", if (bagli) null else "VPN bağlıyken çalışır", ayar.acik) { a ->
                vm.updateFilter { it.copy(acik = a) }
            }
        }
        Giris(1) {
            BolumBasligi("Süzme gücü")
            val seviye = ayar.seviye.coerceIn(0, 2)
            val adet = when {
                !ayar.acik -> ""
                durum.listeIniyor -> "İniyor"
                durum.ozet.adet > 0 -> "${sayiYaz(durum.ozet.adet)} kayıt"
                else -> ""
            }
            DokumaSecici(
                secili = seviye,
                basliklar = SeviyeAdlari,
                altlar = List(3) { if (it == seviye) adet else "" },
                onSec = { s -> vm.updateFilter { it.copy(seviye = s, acik = true) } },
                modifier = Modifier.fillMaxWidth(),
            )
            Aciklama(SeviyeNotlari[seviye], Modifier.padding(top = 12.dp))
        }
        Giris(2) {
            if (durum.ozet.enCok.isNotEmpty()) {
                BolumBasligi("En çok durdurulan")
                val enBuyuk = durum.ozet.enCok.first().sayi.toFloat()
                durum.ozet.enCok.forEachIndexed { i, t ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 60.dp).altCizgi().padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 16.dp)) {
                            Text(t.ad, style = KadifeYazi.govde, color = KadifeRenk.ink, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                            IplikCubugu(t.sayi / enBuyuk, i, Modifier.fillMaxWidth().padding(top = 8.dp))
                        }
                        Text(sayiYaz(t.sayi), style = KadifeYazi.sayi, color = KadifeRenk.ink)
                    }
                }
            }
        }
        Giris(3) {
            BolumBasligi("Son istekler")
            var suz by rememberSaveable { mutableIntStateOf(0) }
            DikisKademe(listOf("Hepsi", "Durdurulan", "İzinli"), suz, { suz = it }, Modifier.fillMaxWidth())
            var acik by remember { mutableStateOf<Long?>(null) }
            val liste = durum.olaylar.filter { suz == 0 || (it.tur > 0) == (suz == 1) }.take(40)
            if (liste.isEmpty()) {
                Aciklama(
                    if (bagli) "Henüz istek yok." else "Bağlanınca istekler burada görünür.",
                    Modifier.padding(vertical = 16.dp),
                )
            }
            liste.forEach { o ->
                key(o.sira) {
                    IstekSatiri(
                        o, ayar, acik == o.sira, vm,
                        onAc = { acik = if (acik == o.sira) null else o.sira },
                        onBitti = { acik = null },
                    )
                }
            }
            if (durum.olaylar.isNotEmpty()) {
                SatinDugme("Bugünün kaydını sil", vm::clearFilterHistory, Modifier.fillMaxWidth().padding(top = 18.dp), koyu = true)
            }
        }
        Giris(4) {
            BolumBasligi("Uygulamalar")
            Satir(
                "Uygulama başına süzme",
                if (ayar.muaf.isEmpty()) "Hepsi süzülüyor" else "${ayar.muaf.size} uygulamada kapalı",
                "Seç",
                onUygulamalar,
            )
            val simdi = System.currentTimeMillis() / 1000
            val izinler = ayar.izin.filterValues { it == 0L || it > simdi }
            if (izinler.isNotEmpty() || ayar.engel.isNotEmpty()) {
                BolumBasligi("Kuralların")
                izinler.forEach { (ad, bitis) ->
                    val alt = if (bitis == 0L) "Her zaman izinli" else "${saatYaz(bitis * 1000)} saatine kadar izinli"
                    Satir(ad, alt, "Kaldır") { vm.forgetDomainRule(ad) }
                }
                ayar.engel.forEach { ad -> Satir(ad, "Her zaman engelli", "Kaldır") { vm.forgetDomainRule(ad) } }
            }
        }
    }
}

@Composable
private fun IstekSatiri(
    o: FilterEvent,
    ayar: FilterSettings,
    acik: Boolean,
    vm: PerdeViewModel,
    onAc: () -> Unit,
    onBitti: () -> Unit,
) {
    val context = LocalContext.current
    val uygulama by produceState<String?>(null, o.uid) {
        value = withContext(Dispatchers.IO) { uygulamaAdi(context, o.uid) }
    }
    val simdi = System.currentTimeMillis() / 1000
    val izin = ayar.izin[o.ad]?.takeIf { it == 0L || it > simdi }
    val engelli = izin == null && (o.ad in ayar.engel || o.tur > 0)
    val alt = when {
        izin == 0L -> "Artık her zaman izinli"
        izin != null -> "${saatYaz(izin * 1000)} saatine kadar izinli"
        o.tur == 0 && o.ad in ayar.engel -> "Bundan sonra engelli"
        else -> listOfNotNull(turAdi(o.tur), uygulama).joinToString(", ")
    }
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).altCizgi()
                .clickable(role = Role.Button, onClick = onAc).padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Dugum(engelli)
            Column(Modifier.weight(1f)) {
                Text(o.ad, style = KadifeYazi.govde, color = KadifeRenk.ink, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                Text(alt, style = KadifeYazi.kucuk, color = KadifeRenk.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(saatYaz(o.zaman), style = KadifeYazi.kucuk, color = KadifeRenk.dim)
        }
        AnimatedVisibility(acik, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (engelli) {
                    SatinDugme("15 dakika izin ver", { vm.allowDomain(o.ad, 15); onBitti() }, Modifier.weight(1f))
                    SatinDugme("Her zaman", { vm.allowDomain(o.ad, null); onBitti() }, Modifier.weight(1f), koyu = true)
                } else {
                    SatinDugme("Bunu engelle", { vm.blockDomain(o.ad); onBitti() }, Modifier.weight(1f), koyu = true)
                }
            }
        }
    }
}

private val adlar = ConcurrentHashMap<Int, String>()

private fun uygulamaAdi(c: Context, uid: Int): String? {
    if (uid < 0) return null
    if (uid < 10000) return "Sistem"
    return adlar.getOrPut(uid) {
        val pm = c.packageManager
        pm.getPackagesForUid(uid)?.firstOrNull()?.let { p ->
            runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrNull()
        }.orEmpty()
    }.ifEmpty { null }
}
