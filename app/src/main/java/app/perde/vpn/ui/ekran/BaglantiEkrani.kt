package app.perde.vpn.ui.ekran

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.perde.vpn.core.tunnel.AppSettings
import app.perde.vpn.core.tunnel.DpiPreset
import app.perde.vpn.core.tunnel.PingOptimizationProgress
import app.perde.vpn.core.tunnel.SpeedBoostPreset
import app.perde.vpn.core.tunnel.TunnelStatus
import app.perde.vpn.core.tunnel.TunnelUiState
import app.perde.vpn.core.tunnel.WarpTraceState
import app.perde.vpn.ui.PerdeViewModel
import app.perde.vpn.ui.kadife.DikisKademe
import app.perde.vpn.ui.kadife.GecikmeCizgisi
import app.perde.vpn.ui.kadife.KadifeRenk
import app.perde.vpn.ui.kadife.KadifeYazi
import app.perde.vpn.ui.kadife.RotaYarisi
import app.perde.vpn.ui.kadife.SatinDugme
import kotlinx.coroutines.delay
import java.util.Locale

private val TR: Locale = Locale.forLanguageTag("tr-TR")

private fun baytYaz(b: Long): String = when {
    b < 1024 -> "$b B"
    b < 1024 * 1024 -> "${b / 1024} KB"
    b < 1024L * 1024 * 1024 -> "%.1f MB".format(TR, b / 1048576.0)
    else -> "%.2f GB".format(TR, b / 1073741824.0)
}

private fun hizNotu(p: SpeedBoostPreset) = when (p) {
    SpeedBoostPreset.OFF -> "Standart kurtarma süreleri."
    SpeedBoostPreset.BALANCED -> "Kopmada biraz daha çabuk toparlar."
    SpeedBoostPreset.FAST -> "Hafif gizlemeyle başlar, bağlantı daha hızlı kurulur."
    SpeedBoostPreset.TURBO -> "En hızlı toparlama. Pili biraz daha çok kullanır."
    SpeedBoostPreset.GAMING -> "Ping oynamasını azaltır, ağ geçişinde acele etmez."
}

@Composable
fun BaglantiEkrani(vm: PerdeViewModel, tunel: TunnelUiState, ayar: AppSettings, ust: Dp) {
    val bagli = tunel.status is TunnelStatus.Connected
    val arama = tunel.pingOptimization
    val gecmis = remember { mutableStateListOf<Float>() }
    LaunchedEffect(tunel.rtt) {
        tunel.rtt?.let {
            gecmis += it.medianMs.toFloat()
            if (gecmis.size > 24) gecmis.removeAt(0)
        }
    }
    val yasam = LocalLifecycleOwner.current
    val iyilestirme by vm.iyilestirme.collectAsStateWithLifecycle()
    val olc = bagli && arama == null && !iyilestirme.suruyor
    LaunchedEffect(olc) {
        if (olc) {
            yasam.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    vm.measureLiveRtt()
                    delay(8000)
                }
            }
        }
    }
    // Arama bitince sonuç kaybolmasın: son hâl ekranda kalır, en iyi ip gerilir.
    var son by remember { mutableStateOf<PingOptimizationProgress?>(null) }
    LaunchedEffect(arama) { if (arama != null) son = arama }
    var ipAcik by rememberSaveable { mutableStateOf(false) }

    SayfaGovdesi(ust) {
        Giris(0) { IyilestirmeBolumu(vm, tunel, iyilestirme) }
        Giris(1) {
            BolumBasligi("Gecikme")
            val rtt = tunel.rtt.takeIf { bagli }
            if (rtt != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        rtt.medianMs.toString(),
                        style = KadifeYazi.dev.copy(fontSize = 80.sp, lineHeight = 84.sp),
                        color = KadifeRenk.ink,
                    )
                    Text("ms", style = KadifeYazi.govde, color = KadifeRenk.dim, modifier = Modifier.padding(start = 8.dp, end = 18.dp))
                    if (gecmis.size > 1) GecikmeCizgisi(gecmis.toList(), Modifier.weight(1f).height(64.dp))
                }
            }
            Aciklama(if (!bagli) "Bağlanınca ölçülür." else tunel.rtt?.let { "Oynama ${it.jitterMs} ms" } ?: "Ölçülüyor")
            if (tunel.isBuiltinWarp) {
                SatinDugme(
                    if (arama != null && !iyilestirme.suruyor) "${arama.currentIndex}/${arama.totalCandidates} deneniyor, durdur" else "En düşük pingli rotayı bul",
                    { if (arama != null) vm.cancelPingOptimization() else vm.findLowestPingRoute() },
                    Modifier.fillMaxWidth().padding(top = 18.dp),
                    acik = bagli && !iyilestirme.suruyor,
                )
                AnimatedVisibility(son != null && bagli) {
                    son?.let { p ->
                        val sonuclar = p.results.ifEmpty { List(p.totalCandidates) { null } }
                        val enIyi = if (arama != null) null else sonuclar.withIndex().filter { it.value != null }.minByOrNull { it.value!! }?.index
                        RotaYarisi(
                            p.currentIndex, p.totalCandidates, sonuclar, enIyi,
                            Modifier.fillMaxWidth().padding(top = 18.dp).height((p.totalCandidates * 15 + 10).dp),
                        )
                    }
                }
            }
        }
        Giris(2) {
            BolumBasligi("Çıkış")
            val iz = tunel.trace
            Satir(
                "IP adresin",
                if (iz != null) "Sitelerin gördüğü adres" else null,
                when {
                    !bagli -> "Gizli değil"
                    iz == null -> if (tunel.traceLoading) "Denetleniyor" else "Denetle"
                    ipAcik -> iz.ip
                    else -> gizle(iz.ip)
                },
            ) { if (iz == null) vm.refreshVerification() else ipAcik = !ipAcik }
            if (iz != null) {
                Satir("Çıkış noktası", "Cloudflare en yakınını kendi seçer", listOf(iz.colo, iz.loc).filter { it.isNotBlank() }.joinToString(", "))
                if (tunel.isBuiltinWarp) {
                    Satir(
                        "Tünel denetimi",
                        null,
                        when (iz.warpState) {
                            WarpTraceState.ON -> "WARP çalışıyor"
                            WarpTraceState.PLUS -> "WARP+ çalışıyor"
                            WarpTraceState.OFF -> "WARP görünmüyor"
                            WarpTraceState.UNKNOWN -> "Belirsiz"
                        },
                    )
                }
            }
            if (bagli) {
                Satir("İndirme", baytYaz(tunel.stats.rxBytes) + " toplam", baytYaz(tunel.rxBytesPerSec) + "/sn")
                Satir("Yükleme", baytYaz(tunel.stats.txBytes) + " toplam", baytYaz(tunel.txBytesPerSec) + "/sn")
            }
        }
        Giris(3) {
            BolumBasligi("Gizleme gücü")
            DikisKademe(
                listOf("Kapalı", "Hafif", "Dengeli", "Güçlü"),
                ayar.dpiPreset.ordinal,
                { vm.updateDpiPreset(DpiPreset.entries[it]) },
                Modifier.fillMaxWidth(),
                tunel.isBuiltinWarp,
            )
            Aciklama(if (tunel.isBuiltinWarp) "Operatör VPN'i engelliyorsa artır." else "Özel profil kendi ayarını kullanır.")
        }
        Giris(4) {
            BolumBasligi("Hız")
            DikisKademe(
                listOf("Normal", "Dengeli", "Hızlı", "Turbo", "Oyun"),
                ayar.speedBoostPreset.ordinal,
                { vm.updateSpeedBoostPreset(SpeedBoostPreset.entries[it]) },
                Modifier.fillMaxWidth(),
            )
            Aciklama(hizNotu(ayar.speedBoostPreset))
        }
        Giris(5) {
            BolumBasligi("Profiller")
            ProfilBolumu(vm)
        }
    }
}

private fun gizle(ip: String): String =
    if (':' in ip) ip.split(':').take(2).joinToString(":") + ":•••"
    else ip.split('.').take(2).joinToString(".") + ".•••.•••"
