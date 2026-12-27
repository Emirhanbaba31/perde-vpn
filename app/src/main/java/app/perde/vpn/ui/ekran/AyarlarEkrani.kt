package app.perde.vpn.ui.ekran

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.perde.vpn.BuildConfig
import app.perde.vpn.core.filter.FilterUiState
import app.perde.vpn.core.tunnel.AppSettings
import app.perde.vpn.core.tunnel.DataSaverPreset
import app.perde.vpn.core.tunnel.DnsPreset
import app.perde.vpn.core.tunnel.TunnelStatus
import app.perde.vpn.core.tunnel.TunnelUiState
import app.perde.vpn.core.tunnel.WarpIdentity
import app.perde.vpn.core.update.UpdateState
import app.perde.vpn.service.KadifeWidget
import app.perde.vpn.ui.PerdeViewModel
import app.perde.vpn.ui.kadife.DikisKademe
import app.perde.vpn.ui.kadife.IplikCubugu
import app.perde.vpn.ui.kadife.KadifeRenk
import app.perde.vpn.ui.kadife.SatinDugme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Pencere { YOK, DNS, WARP_PLUS, KIMLIK }

private val VeriNotlari = listOf(
    "Veri kullanımı kısılmaz.",
    "Reklam trafiği azalır, hız aynı kalır.",
    "Android bağlantıyı sınırlı sayar, arka plan indirmeleri durur.",
    "Gizleme trafiği de küçülür.",
    "En az veri. Boşta bağlantı uyur, ilk istek biraz gecikebilir.",
)

private val zamanFormat = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat("d MMMM HH.mm", Locale.forLanguageTag("tr-TR"))
}
private fun zamanYaz(ms: Long): String = zamanFormat.get()!!.format(Date(ms))

@Composable
fun AyarlarEkrani(
    vm: PerdeViewModel,
    tunel: TunnelUiState,
    ayar: AppSettings,
    suzgec: FilterUiState,
    guncelleme: UpdateState,
    kimlik: WarpIdentity?,
    agSayisi: Int,
    ust: Dp,
    onGit: (Ekran) -> Unit,
) {
    val context = LocalContext.current
    var pencere by remember { mutableStateOf(Pencere.YOK) }
    val bagli = tunel.status is TunnelStatus.Connected

    SayfaGovdesi(ust) {
        Giris(0) {
            BolumBasligi("Güncelleme")
            val suruyor = guncelleme as? UpdateState.Suruyor
            SatinDugme(
                suruyor?.yazi ?: "Her şeyi güncelle",
                vm::updateEverything,
                Modifier.fillMaxWidth(),
                acik = suruyor == null,
            )
            suruyor?.oran?.let { IplikCubugu(it, 0, Modifier.fillMaxWidth().padding(top = 12.dp)) }
            Aciklama(
                when (guncelleme) {
                    is UpdateState.Hata -> guncelleme.yazi
                    is UpdateState.Tamam -> guncelleme.yazi
                    UpdateState.OnayBekliyor -> "Android'in kurulum onayını bekliyor."
                    else -> {
                        val liste = if (suzgec.sonGuncelleme > 0) zamanYaz(suzgec.sonGuncelleme) else "henüz inmedi"
                        "Uygulama ${BuildConfig.VERSION_NAME}. Engelleme listeleri: $liste"
                    }
                },
                Modifier.padding(top = 12.dp),
                if (guncelleme is UpdateState.Hata) KadifeRenk.hit else KadifeRenk.dim,
            )
            AnahtarSatiri("Listeleri yalnız Wi-Fi'de yenile", "Günde bir kendiliğinden denetlenir", ayar.filter.yalnizWifi) { a ->
                vm.updateFilter { it.copy(yalnizWifi = a) }
            }
        }
        Giris(1) {
            BolumBasligi("Ağ")
            Satir(
                "DNS",
                if (ayar.filter.acik) "Süzgeçten geçen sorgular buraya gider" else null,
                when (ayar.dnsPreset) {
                    DnsPreset.CLOUDFLARE_FAST -> "Cloudflare"
                    DnsPreset.CLOUDFLARE_SECURITY -> "Güvenlik"
                    DnsPreset.ADGUARD -> "AdGuard"
                    DnsPreset.CUSTOM -> "Özel"
                },
            ) { pencere = Pencere.DNS }
            Satir("Uygulamalar", "Tünelde, süzmesiz ya da tünel dışında", "Seç") { onGit(Ekran.UYGULAMALAR) }
            AnahtarSatiri("Yerel ağ erişimi", "Yazıcı, modem ve Chromecast çalışsın", ayar.lanBypassEnabled, vm::setLanBypass)
            Satir(
                "Sızıntı koruması",
                when {
                    bagli && tunel.isLockdown == true -> "Açık: VPN yokken internet kapalı"
                    bagli && tunel.isAlwaysOn == true -> "Her zaman açık VPN etkin"
                    else -> "Android VPN ayarından açılır"
                },
                "Aç",
            ) { runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) } }
        }
        Giris(2) {
            BolumBasligi("Veri tasarrufu")
            DikisKademe(
                listOf("Kapalı", "Hafif", "Dengeli", "Güçlü", "En az"),
                ayar.dataSaverPreset.ordinal,
                { vm.updateDataSaverPreset(DataSaverPreset.entries[it]) },
                Modifier.fillMaxWidth(),
            )
            Aciklama(VeriNotlari[ayar.dataSaverPreset.ordinal])
        }
        Giris(3) {
            BolumBasligi("WARP")
            Satir("WARP+ anahtarı", "İsteğe bağlı", if (kimlik?.warpPlus == true) "Etkin" else "Ekle") { pencere = Pencere.WARP_PLUS }
            Satir("Kimliği yenile", "Bağlantı sürekli başarısızsa dene", "Yenile") { pencere = Pencere.KIMLIK }
            Satir(
                "Ağ hafızası",
                "$agSayisi ağın çalışan yolu kayıtlı",
                if (agSayisi > 0) "Sil" else null,
                if (agSayisi > 0) vm::clearNetworkMemory else null,
            )
        }
        if (KadifeWidget.eklenebilirMi(context)) {
            Giris(4) {
                BolumBasligi("Ana ekran")
                Satir("Kadife widget'ı", "Durum, bugünkü sayı ve Bağlan düğmesi", "Ekle") {
                    if (!KadifeWidget.eklemeIste(context)) vm.showMessage("Ana ekranın widget eklemeyi desteklemiyor.")
                }
            }
        }
        Giris(5) {
            BolumBasligi("Kayıt")
            Satir("Bağlantı günlüğü", "Yalnız bu telefonda tutulur", "Göster") { onGit(Ekran.GUNLUK) }
        }
    }

    val kapat = { pencere = Pencere.YOK }
    when (pencere) {
        Pencere.DNS -> DnsPenceresi(ayar, { p, ozel -> vm.updateDns(p, ozel); kapat() }, kapat)
        Pencere.WARP_PLUS -> WarpPlusPenceresi({ vm.applyWarpPlusLicense(it); kapat() }, kapat)
        Pencere.KIMLIK -> OnayPenceresi(
            "Kimliği yenile",
            "Yeni bir anonim WARP kimliği alınır. Bağlantı kısa süre yenilenir.",
            "Yenile",
            { vm.refreshWarpIdentity(); kapat() },
            kapat,
        )
        Pencere.YOK -> Unit
    }
}
