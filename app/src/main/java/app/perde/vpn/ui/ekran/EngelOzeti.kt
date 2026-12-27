package app.perde.vpn.ui.ekran

import android.content.Context
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import app.perde.vpn.core.filter.AppCount
import app.perde.vpn.core.filter.FilterSnapshot
import app.perde.vpn.core.filter.sonYediGun
import app.perde.vpn.ui.kadife.DonenSayi
import app.perde.vpn.ui.kadife.Dugum
import app.perde.vpn.ui.kadife.HaftaDokumasi
import app.perde.vpn.ui.kadife.HaftaSeridi
import app.perde.vpn.ui.kadife.IplikCubugu
import app.perde.vpn.ui.kadife.KadifeRenk
import app.perde.vpn.ui.kadife.KadifeYazi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

private val TR: Locale = Locale.forLanguageTag("tr-TR")
private const val BUGUN = 6

private fun gunAdi(g: DayOfWeek) = g.getDisplayName(TextStyle.FULL, TR)
private fun gunKisa(g: DayOfWeek) = g.getDisplayName(TextStyle.SHORT, TR)

/** Son yedi günün engelleme sayıları; bir güne dokununca o günün sayısı yazılır. */
@Composable
fun HaftaOzeti(ozet: FilterSnapshot) {
    val view = LocalView.current
    val gunler = ozet.sonYediGun(LocalDate.now().dayOfWeek)
    var secili by rememberSaveable { mutableIntStateOf(BUGUN) }
    val enBuyuk = gunler.maxOf { it.sayi ?: 0 }.coerceAtLeast(1).toFloat()
    val toplam = gunler.sumOf { it.sayi ?: 0 }

    BolumBasligi("Son 7 gün")
    if (toplam == 0) {
        Aciklama("Henüz bir şey durdurulmadı. Her günün sayısı burada birikir.")
        return
    }
    val g = gunler[secili]
    val gunYazi = if (secili == BUGUN) "bugün durduruldu" else "${gunAdi(g.gun)} günü durduruldu"
    Row(
        Modifier.semantics(mergeDescendants = true) {
            contentDescription = "${sayiYaz(g.sayi ?: 0)} $gunYazi"
            liveRegion = LiveRegionMode.Polite
        },
    ) {
        Box(Modifier.alignByBaseline().clearAndSetSemantics { }) {
            DonenSayi(g.sayi ?: 0, KadifeYazi.dev.copy(fontSize = 52.sp, lineHeight = 58.sp, color = KadifeRenk.ink))
        }
        Text(
            gunYazi,
            style = KadifeYazi.govde,
            color = KadifeRenk.altYazi,
            modifier = Modifier.alignByBaseline().padding(start = 12.dp).clearAndSetSemantics { },
        )
    }
    HaftaDokumasi(
        gunler = gunler.mapIndexed { i, x ->
            val ad = if (i == BUGUN) "Bugün" else gunAdi(x.gun)
            HaftaSeridi(
                etiket = if (i == BUGUN) "Bugün" else gunKisa(x.gun),
                anlatim = x.sayi?.let { "$ad, ${sayiYaz(it)} durduruldu" } ?: "$ad, kayıt yok",
                oran = x.sayi?.let { it / enBuyuk },
            )
        },
        secili = secili,
        onSec = {
            if (it != secili) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            secili = it
        },
        modifier = Modifier.padding(top = 14.dp),
    )
    Aciklama("Yedi günde toplam ${sayiYaz(toplam)}")
}

/** Android 10'dan önce bir isteğin hangi uygulamadan geldiği öğrenilemez. */
fun uygulamaSayisiVar(ozet: FilterSnapshot) = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && ozet.uyg.isNotEmpty()

@Composable
fun UygulamaOzeti(uyg: List<AppCount>) {
    BolumBasligi("En çok deneyen uygulamalar")
    val enBuyuk = uyg.first().sayi.coerceAtLeast(1).toFloat()
    uyg.forEachIndexed { i, u -> UygulamaSatiri(u, u.sayi / enBuyuk, i) }
}

@Composable
private fun UygulamaSatiri(u: AppCount, oran: Float, sira: Int) {
    val context = LocalContext.current
    val bilgi by produceState(uygulamalar[u.uid], u.uid) {
        if (value == null) value = withContext(Dispatchers.IO) { uygulamaBilgisi(context, u.uid) }
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).altCizgi().padding(vertical = 10.dp).semantics(mergeDescendants = true) { },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
            val simge = bilgi?.simge
            if (simge != null) Image(simge, null, Modifier.size(36.dp)) else Dugum(true)
        }
        Column(Modifier.weight(1f)) {
            Text(
                bilgi?.ad.orEmpty(),
                style = KadifeYazi.govde, color = KadifeRenk.ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            IplikCubugu(oran, sira, Modifier.fillMaxWidth().padding(top = 8.dp))
        }
        Text(sayiYaz(u.sayi), style = KadifeYazi.sayi, color = KadifeRenk.ink)
    }
}

internal class UygulamaBilgisi(val ad: String, val simge: ImageBitmap?)

private val uygulamalar = ConcurrentHashMap<Int, UygulamaBilgisi>()

/** Adı ve simgesi; uid'nin uygulaması silinmişse adı "Silinmiş uygulama" olur. */
internal fun uygulamaBilgisi(c: Context, uid: Int): UygulamaBilgisi = uygulamalar.getOrPut(uid) {
    if (uid < 10000) return@getOrPut UygulamaBilgisi("Sistem", null)
    val pm = c.packageManager
    pm.getPackagesForUid(uid)?.firstNotNullOfOrNull { p ->
        runCatching {
            val i = pm.getApplicationInfo(p, 0)
            val px = (36 * c.resources.displayMetrics.density).toInt()
            UygulamaBilgisi(
                pm.getApplicationLabel(i).toString(),
                runCatching { pm.getApplicationIcon(i).toBitmap(px, px).asImageBitmap() }.getOrNull(),
            )
        }.getOrNull()
    } ?: UygulamaBilgisi("Silinmiş uygulama", null)
}
