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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

private val TR: Locale = Locale.forLanguageTag("tr-TR")
private val saatFormat = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat("HH.mm", TR)
}
private val sayiFormat = object : ThreadLocal<NumberFormat>() {
    override fun initialValue(): NumberFormat = NumberFormat.getIntegerInstance(TR)
}
private fun saatYaz(ms: Long): String = saatFormat.get()!!.format(Date(ms))
private fun sayiYaz(n: Int): String = sayiFormat.get()!!.format(n)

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
    var girisGecti by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(900)
        girisGecti = true
    }
    var suz by rememberSaveable { mutableIntStateOf(0) }
    var acik by remember { mutableStateOf<Long?>(null) }
    val liste = remember(durum.olaylar, suz) {
        durum.olaylar.filter { suz == 0 || (it.tur > 0) == (suz == 1) }.take(40)
    }
    val simdi = System.currentTimeMillis() / 1000

    LazyColumn(
        Modifier.fillMaxSize().padding(top = ust).ustSolma(),
        contentPadding = PaddingValues(horizontal = KenarBosluk),
    ) {
        item(key = "ust") {
            Giris(0, atla = girisGecti) {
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
        }
        item(key = "seviye") {
            Giris(1, atla = girisGecti) {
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
        }
        if (durum.ozet.enCok.isNotEmpty()) {
            item(key = "encok") {
                Giris(2, atla = girisGecti) {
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
        }
        item(key = "istek_baslik") {
            Giris(3, atla = girisGecti) {
                BolumBasligi("Son istekler")
                DikisKademe(listOf("Hepsi", "Durdurulan", "İzinli"), suz, { suz = it }, Modifier.fillMaxWidth())
                if (liste.isEmpty()) {
                    Aciklama(
                        if (bagli) "Henüz istek yok." else "Bağlanınca istekler burada görünür.",
                        Modifier.padding(vertical = 16.dp),
                    )
                }
            }
        }
        items(liste, key = { it.sira }) { o ->
            IstekSatiri(
                o, ayar, simdi, acik == o.sira, vm,
                onAc = { acik = if (acik == o.sira) null else o.sira },
                onBitti = { acik = null },
            )
        }
        if (durum.olaylar.isNotEmpty()) {
            item(key = "sil") {
                SatinDugme("Bugünün kaydını sil", vm::clearFilterHistory, Modifier.fillMaxWidth().padding(top = 18.dp), koyu = true)
            }
        }
        item(key = "uygulamalar") {
            Giris(4, atla = girisGecti) {
                BolumBasligi("Uygulamalar")
                Satir(
                    "Uygulama başına süzme",
                    if (ayar.muaf.isEmpty()) "Hepsi süzülüyor" else "${ayar.muaf.size} uygulamada kapalı",
                    "Seç",
                    onUygulamalar,
                )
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
        item(key = "alt_bosluk") {
            Spacer(Modifier.height(40.dp))
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
    }
}

@Composable
private fun IstekSatiri(
    o: FilterEvent,
    ayar: FilterSettings,
    simdi: Long,
    acik: Boolean,
    vm: PerdeViewModel,
    onAc: () -> Unit,
    onBitti: () -> Unit,
) {
    val context = LocalContext.current
    val onbellek = remember(o.uid) { adlar[o.uid] }
    val uygulama by produceState<String?>(onbellek?.ifEmpty { null }, o.uid) {
        if (onbellek == null) {
            value = withContext(Dispatchers.IO) { uygulamaAdi(context, o.uid) }
        }
    }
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
                .semantics { stateDescription = if (acik) "Açık" else "Kapalı" }
                .clickable(
                    role = Role.Button,
                    onClickLabel = if (acik) "Seçenekleri gizle" else "Seçenekleri göster",
                    onClick = onAc,
                ).padding(vertical = 10.dp),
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
