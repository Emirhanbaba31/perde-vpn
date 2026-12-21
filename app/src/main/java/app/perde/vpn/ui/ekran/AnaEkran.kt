package app.perde.vpn.ui.ekran

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.perde.vpn.core.filter.FilterUiState
import app.perde.vpn.core.tunnel.AppSettings
import app.perde.vpn.core.tunnel.TunnelStatus
import app.perde.vpn.core.tunnel.TunnelUiState
import app.perde.vpn.ui.kadife.AcilanYazi
import app.perde.vpn.ui.kadife.DonenSayi
import app.perde.vpn.ui.kadife.KadifeRenk
import app.perde.vpn.ui.kadife.KadifeYazi
import app.perde.vpn.ui.kadife.KumasState
import app.perde.vpn.ui.kadife.Kurdele
import app.perde.vpn.ui.kadife.SatinDugme
import kotlinx.coroutines.delay
import kotlin.random.Random

val SeviyeAdlari = listOf("Temel", "Dengeli", "Sıkı")

private data class Etiket(val no: Long, val ad: String, val x: Float, val y: Float)

@Composable
fun AnaEkran(
    tunel: TunnelUiState,
    ayar: AppSettings,
    suzgec: FilterUiState,
    kumas: KumasState,
    onBaglan: () -> Unit,
    onKes: () -> Unit,
    onVazgec: () -> Unit,
    onGucluDene: () -> Unit,
    onGit: (Ekran) -> Unit,
) {
    val durum = tunel.status
    val bagli = durum is TunnelStatus.Connected
    val mesgul = durum is TunnelStatus.Connecting
    val suzuyor = bagli && suzgec.destek && ayar.filter.acik

    var gorulen by remember { mutableLongStateOf(-1L) }
    val etiketler = remember { mutableStateListOf<Etiket>() }
    LaunchedEffect(suzgec.ozet.sira) {
        val onceki = gorulen
        gorulen = suzgec.ozet.sira
        if (onceki < 0 || !bagli) return@LaunchedEffect
        // Her engelleme kumaşa arkadan çarpar; yığılırsa yalnız son birkaçı gösterilir.
        suzgec.olaylar.filter { it.tur > 0 && it.sira > onceki }.take(3).asReversed().forEach { o ->
            val x = 0.26f + Random.nextFloat() * 0.48f
            val y = 0.16f + Random.nextFloat() * 0.28f
            kumas.darbe(x, y)
            if (etiketler.none { it.no == o.sira }) etiketler.add(Etiket(o.sira, o.ad, x, y))
            delay(240)
        }
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().pointerInput(kumas) {
            awaitEachGesture {
                val ilk = awaitFirstDown()
                var son = ilk.position
                fun yaz(acik: Boolean) = kumas.bas(son.x / size.width, son.y / size.height, acik)
                yaz(true)
                while (true) {
                    val c = awaitPointerEvent().changes.firstOrNull { it.id == ilk.id } ?: break
                    son = c.position
                    if (!c.pressed) break
                    yaz(true)
                }
                yaz(false)
            }
        },
    ) {
        val en = maxWidth
        val boy = maxHeight
        Box(
            Modifier.fillMaxWidth().fillMaxHeight(0.58f).align(Alignment.BottomCenter).background(
                Brush.verticalGradient(0f to Color.Transparent, 0.55f to Color(0xB8000000), 1f to Color(0xE0000000)),
            ),
        )
        etiketler.forEach { e ->
            key(e.no) {
                CarpmaEtiketi(e.ad, Modifier.offset(en * e.x - 110.dp, boy * e.y - 10.dp)) { etiketler.remove(e) }
            }
        }

        Column(Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(horizontal = KenarBosluk)) {
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                if (suzuyor) {
                    DonenSayi(suzgec.ozet.engel, KadifeYazi.dev.golgeli().copy(color = KadifeRenk.ink))
                } else {
                    val stil = if (mesgul) KadifeYazi.devKelime.copy(fontSize = 66.sp, lineHeight = 74.sp) else KadifeYazi.devKelime
                    AcilanYazi(
                        when (durum) {
                            is TunnelStatus.Connected -> "Bağlı"
                            is TunnelStatus.Connecting -> "Bağlanıyor"
                            is TunnelStatus.Error -> "Olmadı"
                            TunnelStatus.Disconnected -> "Kapalı"
                        },
                        stil.golgeli().copy(color = KadifeRenk.ink),
                    )
                }
                Text(
                    when (durum) {
                        is TunnelStatus.Connected -> when {
                            !suzuyor && ayar.filter.acik -> "Reklamlar AdGuard DNS ile süzülüyor"
                            !suzuyor -> "Reklam engelleme kapalı"
                            ayar.filter.yedekDns -> "Listeler iniyor, şimdilik AdGuard DNS"
                            else -> "reklam ve izleyici bugün durduruldu"
                        }
                        is TunnelStatus.Connecting -> durum.message
                        is TunnelStatus.Error -> durum.message
                        TunnelStatus.Disconnected -> "IP adresin ve reklamlar açıkta"
                    },
                    style = KadifeYazi.govde.golgeli(),
                    color = KadifeRenk.altYazi,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            if (durum is TunnelStatus.Error && tunel.isBuiltinWarp) {
                SatinDugme("Güçlü gizlemeyle dene", onGucluDene, Modifier.fillMaxWidth().padding(top = 16.dp), koyu = true)
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 22.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val seviye = SeviyeAdlari[ayar.filter.seviye.coerceIn(0, 2)]
                Dizin("Reklamlar", if (ayar.filter.acik) "$seviye süzme" else "Kapalı") { onGit(Ekran.REKLAM) }
                val olcum = if (!bagli) "" else listOfNotNull(
                    tunel.rtt?.let { "${it.medianMs} ms" },
                    tunel.trace?.colo?.ifBlank { null },
                ).joinToString(", ")
                Dizin("Bağlantı", olcum.ifEmpty { tunel.activeProfileName }) { onGit(Ekran.BAGLANTI) }
                Dizin("Ayarlar", "DNS, günlük") { onGit(Ekran.AYARLAR) }
            }
            var saat by remember { mutableLongStateOf(System.currentTimeMillis()) }
            if (bagli) {
                LaunchedEffect(Unit) {
                    while (true) {
                        saat = System.currentTimeMillis()
                        delay(1000)
                    }
                }
            }
            val eylem = { if (bagli) onKes() else if (mesgul) onVazgec() else onBaglan() }
            Kurdele(
                koyu = bagli || mesgul,
                yazi = if (bagli) "Bağlantıyı kes" else if (mesgul) "Vazgeç" else "Bağlan",
                ipucu = when {
                    durum is TunnelStatus.Connected -> sureYaz((saat - durum.connectedAtEpochMs) / 1000)
                    mesgul -> ""
                    else -> "veya aşağı çek"
                },
                onDokun = eylem,
                onCek = { o -> if (!bagli && !mesgul) kumas.hedef(o * 0.55f, 0f, 0f, 0f, 1f, 0f) },
                onBirak = { asti ->
                    kumas.hedef(if (bagli || mesgul) 1f else 0f, 0f, 0f, 0f, 1f, 0f)
                    if (asti) eylem()
                },
                modifier = Modifier.fillMaxWidth().padding(bottom = 18.dp),
            )
        }
    }
}

@Composable
private fun Dizin(baslik: String, alt: String, onClick: () -> Unit) {
    Column(
        Modifier.heightIn(min = 60.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp),
    ) {
        Text(baslik, style = KadifeYazi.dizin.golgeli(), color = KadifeRenk.ink, maxLines = 1)
        Text(alt, style = KadifeYazi.kucuk, color = KadifeRenk.ikincil, maxLines = 1)
    }
}

@Composable
private fun CarpmaEtiketi(ad: String, modifier: Modifier, onBitti: () -> Unit) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        a.animateTo(1f, tween(1700))
        onBitti()
    }
    Text(
        ad,
        style = KadifeYazi.kucuk.golgeli(),
        color = KadifeRenk.etiket,
        maxLines = 1,
        overflow = TextOverflow.MiddleEllipsis,
        textAlign = TextAlign.Center,
        modifier = modifier.width(220.dp).clearAndSetSemantics { }.graphicsLayer {
            val t = a.value
            alpha = if (t < 0.15f) t / 0.15f else if (t > 0.65f) (1f - t) / 0.35f else 1f
            translationY = (0.5f - t) * 20.dp.toPx()
        },
    )
}
