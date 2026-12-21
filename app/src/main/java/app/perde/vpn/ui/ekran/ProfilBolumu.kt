package app.perde.vpn.ui.ekran

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.perde.vpn.core.tunnel.BUILTIN_WARP_ID
import app.perde.vpn.core.tunnel.CustomProfile
import app.perde.vpn.core.tunnel.ImportResult
import app.perde.vpn.core.tunnel.PcWarpBundleEntry
import app.perde.vpn.service.PcBundleShareHelper
import app.perde.vpn.service.QrCodeHelper
import app.perde.vpn.ui.PerdeViewModel
import app.perde.vpn.ui.kadife.Dugum
import app.perde.vpn.ui.kadife.KadifeRenk
import app.perde.vpn.ui.kadife.KadifeYazi
import app.perde.vpn.ui.kadife.SatinDugme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException

private const val MAX_CONF_IMPORT_BYTES = 64 * 1024
private const val PC_PAKET_ID = "__pc_paket__"

@Composable
fun ProfilBolumu(viewModel: PerdeViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val warpIdentity by viewModel.warpIdentity.collectAsStateWithLifecycle()
    val pcWarpIdentity by viewModel.pcWarpIdentity.collectAsStateWithLifecycle()
    val pcBundleLoading by viewModel.pcBundleLoading.collectAsStateWithLifecycle()
    val customProfiles by viewModel.customProfiles.collectAsStateWithLifecycle()

    var acikSatirId by remember { mutableStateOf<String?>(null) }
    var ekleMenuAcik by remember { mutableStateOf(false) }
    var yapistirAcik by remember { mutableStateOf(false) }
    var qrDisaAktar by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) }
    var pcPaketHazir by remember { mutableStateOf<List<PcWarpBundleEntry>?>(null) }
    var pcYenileOnay by remember { mutableStateOf(false) }
    var silinecekProfil by remember { mutableStateOf<CustomProfile?>(null) }
    var onbellekPcVar by remember { mutableStateOf(PcBundleShareHelper.hasCachedExports(context)) }

    DisposableEffect(lifecycleOwner, context) {
        val gozlemci = LifecycleEventObserver { _, olay ->
            if (olay == Lifecycle.Event.ON_RESUME) {
                PcBundleShareHelper.clearStaleCachedExports(context)
                onbellekPcVar = PcBundleShareHelper.hasCachedExports(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(gozlemci)
        onDispose { lifecycleOwner.lifecycle.removeObserver(gozlemci) }
    }

    val dosyaSecici = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val sonuc = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(4096)
                        var toplam = 0
                        while (true) {
                            val okunan = input.read(buf)
                            if (okunan < 0) break
                            toplam += okunan
                            if (toplam > MAX_CONF_IMPORT_BYTES) {
                                throw IOException("Dosya en fazla 64 KB olabilir.")
                            }
                            out.write(buf, 0, okunan)
                        }
                        out.toByteArray()
                    } ?: throw IOException("Dosya açılamadı.")
                    val icerik = bytes.toString(Charsets.UTF_8)
                    val dosyaAdi = uri.lastPathSegment?.substringAfterLast("/")?.removeSuffix(".conf")
                    icerik to dosyaAdi
                }
            }
            sonuc.onSuccess { (icerik, ad) ->
                viewModel.importConfig(icerik, ad)
                ekleMenuAcik = false
            }.onFailure {
                viewModel.showMessage("Dosya okunamadı: ${it.message ?: "Hata"}")
            }
        }
    }

    val warpSecili = settings.activeProfileId == BUILTIN_WARP_ID

    Column(modifier = Modifier.fillMaxWidth()) {
        // Otomatik WARP
        ProfilSatiri(
            baslik = if (warpIdentity?.warpPlus == true) "Otomatik WARP+" else "Otomatik WARP",
            alt = if (warpIdentity != null) {
                "Cloudflare, DPI korumalı"
            } else {
                "İlk bağlantıda kimlik oluşur"
            },
            deger = if (warpSecili) "Kullanılıyor" else "Seç",
            secili = warpSecili,
            acik = acikSatirId == BUILTIN_WARP_ID,
            onClick = {
                acikSatirId = if (acikSatirId == BUILTIN_WARP_ID) null else BUILTIN_WARP_ID
            },
        ) {
            if (!warpSecili) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SatinDugme(
                        yazi = "Seç",
                        onClick = {
                            viewModel.selectProfile(BUILTIN_WARP_ID)
                            acikSatirId = null
                        },
                        modifier = Modifier.weight(1f),
                    )
                    SatinDugme(
                        yazi = "QR",
                        onClick = {
                            val cikti = viewModel.buildExportConfForProfile(BUILTIN_WARP_ID)
                            if (cikti == null) {
                                viewModel.showMessage("Önce WARP ile bir kez bağlan.")
                            } else {
                                qrDisaAktar = Triple(cikti.first, cikti.second, true)
                            }
                        },
                        koyu = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(10.dp))
                SatinDugme(
                    yazi = ".conf paylaş",
                    onClick = {
                        val cikti = viewModel.buildExportConfForProfile(BUILTIN_WARP_ID)
                        if (cikti == null) {
                            viewModel.showMessage("Önce WARP ile bir kez bağlan.")
                        } else {
                            viewModel.showMessage("Ortak kimlik: iki cihazda aynı anda kullanma.")
                            paylasConfMetni(context, cikti.first, cikti.second, viewModel::showMessage)
                        }
                    },
                    koyu = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SatinDugme(
                        yazi = "QR",
                        onClick = {
                            val cikti = viewModel.buildExportConfForProfile(BUILTIN_WARP_ID)
                            if (cikti == null) {
                                viewModel.showMessage("Önce WARP ile bir kez bağlan.")
                            } else {
                                qrDisaAktar = Triple(cikti.first, cikti.second, true)
                            }
                        },
                        koyu = true,
                        modifier = Modifier.weight(1f),
                    )
                    SatinDugme(
                        yazi = ".conf paylaş",
                        onClick = {
                            val cikti = viewModel.buildExportConfForProfile(BUILTIN_WARP_ID)
                            if (cikti == null) {
                                viewModel.showMessage("Önce WARP ile bir kez bağlan.")
                            } else {
                                viewModel.showMessage("Ortak kimlik: iki cihazda aynı anda kullanma.")
                                paylasConfMetni(context, cikti.first, cikti.second, viewModel::showMessage)
                            }
                        },
                        koyu = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Özel profiller
        customProfiles.forEach { profil ->
            val secili = settings.activeProfileId == profil.id
            ProfilSatiri(
                baslik = profil.name,
                alt = "WireGuard, içe aktarıldı",
                deger = if (secili) "Kullanılıyor" else "Seç",
                secili = secili,
                acik = acikSatirId == profil.id,
                onClick = {
                    acikSatirId = if (acikSatirId == profil.id) null else profil.id
                },
            ) {
                if (!secili) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SatinDugme(
                            yazi = "Seç",
                            onClick = {
                                viewModel.selectProfile(profil.id)
                                acikSatirId = null
                            },
                            modifier = Modifier.weight(1f),
                        )
                        SatinDugme(
                            yazi = "QR",
                            onClick = {
                                viewModel.buildExportConfForProfile(profil.id)?.let { (ad, conf) ->
                                    qrDisaAktar = Triple(ad, conf, false)
                                }
                            },
                            koyu = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SatinDugme(
                            yazi = ".conf paylaş",
                            onClick = {
                                viewModel.buildExportConfForProfile(profil.id)?.let { (ad, conf) ->
                                    paylasConfMetni(context, ad, conf, viewModel::showMessage)
                                }
                            },
                            koyu = true,
                            modifier = Modifier.weight(1f),
                        )
                        SatinDugme(
                            yazi = "Sil",
                            onClick = { silinecekProfil = profil },
                            koyu = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SatinDugme(
                            yazi = "QR",
                            onClick = {
                                viewModel.buildExportConfForProfile(profil.id)?.let { (ad, conf) ->
                                    qrDisaAktar = Triple(ad, conf, false)
                                }
                            },
                            koyu = true,
                            modifier = Modifier.weight(1f),
                        )
                        SatinDugme(
                            yazi = ".conf paylaş",
                            onClick = {
                                viewModel.buildExportConfForProfile(profil.id)?.let { (ad, conf) ->
                                    paylasConfMetni(context, ad, conf, viewModel::showMessage)
                                }
                            },
                            koyu = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    SatinDugme(
                        yazi = "Sil",
                        onClick = { silinecekProfil = profil },
                        koyu = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        // PC paketi
        ProfilSatiri(
            baslik = "PC paketi",
            alt = when {
                pcBundleLoading -> "Hazırlanıyor"
                pcWarpIdentity != null -> "Ayrı kimlik hazır, 3 yedekli profil"
                else -> "Bilgisayar için ayrı kimlik oluşturur"
            },
            deger = when {
                pcBundleLoading -> "Bekle"
                pcWarpIdentity != null -> "Hazır"
                else -> "Oluştur"
            },
            secili = false,
            acik = acikSatirId == PC_PAKET_ID,
            onClick = {
                acikSatirId = if (acikSatirId == PC_PAKET_ID) null else PC_PAKET_ID
            },
        ) {
            SatinDugme(
                yazi = when {
                    pcBundleLoading -> "Hazırlanıyor"
                    pcWarpIdentity != null -> "3 profili paylaş"
                    else -> "PC paketi oluştur"
                },
                onClick = {
                    viewModel.preparePcWarpBundle { entries ->
                        pcPaketHazir = entries
                    }
                },
                acik = !pcBundleLoading,
                modifier = Modifier.fillMaxWidth(),
            )
            if (pcWarpIdentity != null) {
                Spacer(Modifier.height(10.dp))
                SatinDugme(
                    yazi = "PC kimliğini yenile",
                    onClick = { pcYenileOnay = true },
                    koyu = true,
                    acik = !pcBundleLoading,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (onbellekPcVar) {
                Spacer(Modifier.height(10.dp))
                SatinDugme(
                    yazi = "Geçici dosyaları temizle",
                    onClick = {
                        PcBundleShareHelper.clearCachedExports(context)
                        onbellekPcVar = PcBundleShareHelper.hasCachedExports(context)
                        viewModel.showMessage("Geçici dosyalar temizlendi.")
                    },
                    koyu = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        SatinDugme(
            yazi = "Profil ekle",
            onClick = { ekleMenuAcik = !ekleMenuAcik },
            koyu = true,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
        )

        AnimatedVisibility(visible = ekleMenuAcik) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            ) {
                EkleSecenekSatiri(
                    baslik = "Dosyadan",
                    alt = ".conf dosyası seç",
                    onClick = {
                        dosyaSecici.launch(arrayOf("text/*", "application/octet-stream", "*/*"))
                    },
                )
                EkleSecenekSatiri(
                    baslik = "QR okut",
                    alt = "Kamera ile profil aktar",
                    onClick = {
                        val activity = context as? Activity
                        if (activity == null) {
                            viewModel.showMessage("QR tarayıcı açılamadı.")
                        } else {
                            QrCodeHelper.scanQrCode(
                                activity = activity,
                                onResult = { raw ->
                                    viewModel.importConfig(raw, null)
                                    ekleMenuAcik = false
                                },
                                onUnavailable = {
                                    viewModel.showMessage("QR servisi yok; dosya veya metin kullan.")
                                    ekleMenuAcik = false
                                    yapistirAcik = true
                                },
                                onError = viewModel::showMessage,
                            )
                        }
                    },
                )
                EkleSecenekSatiri(
                    baslik = "Metin yapıştır",
                    alt = "Yapılandırma metnini gir",
                    onClick = {
                        ekleMenuAcik = false
                        yapistirAcik = true
                    },
                )
            }
        }
    }

    if (yapistirAcik) {
        YapistirPenceresi(
            onKapat = { yapistirAcik = false },
            onEkle = { ad, metin ->
                val sonuc = viewModel.importConfig(metin, ad)
                if (sonuc is ImportResult.Valid) {
                    yapistirAcik = false
                }
            },
        )
    }

    qrDisaAktar?.let { (dosyaAdi, confMetni, ortakKimlikUyarisi) ->
        QrPenceresi(
            baslik = dosyaAdi,
            confMetni = confMetni,
            ortakUyari = ortakKimlikUyarisi,
            onKapat = { qrDisaAktar = null },
            onPaylas = {
                paylasConfMetni(context, dosyaAdi, confMetni, viewModel::showMessage)
            },
        )
    }

    pcPaketHazir?.let { entries ->
        PcPaketPenceresi(
            entries = entries,
            onKapat = { pcPaketHazir = null },
            onPaylas = {
                PcBundleShareHelper.shareBundle(context, entries)
                    .onSuccess {
                        onbellekPcVar = PcBundleShareHelper.hasCachedExports(context)
                    }
                    .onFailure {
                        viewModel.showMessage("Paket paylaşılamadı: ${it.message ?: "Hata"}")
                    }
            },
        )
    }

    if (pcYenileOnay) {
        OnayPenceresi(
            baslik = "PC kimliğini yenile",
            metin = "Yalnız bilgisayar paketi için yeni kimlik alınır. Telefon bağlantın etkilenmez.",
            onayYazisi = "Yenile",
            onOnay = {
                pcYenileOnay = false
                viewModel.refreshPcWarpIdentity()
            },
            onKapat = { pcYenileOnay = false },
        )
    }

    silinecekProfil?.let { profil ->
        OnayPenceresi(
            baslik = "Profili sil",
            metin = "\"${profil.name}\" profili silinecek.",
            onayYazisi = "Sil",
            onOnay = {
                viewModel.deleteCustomProfile(profil.id)
                if (acikSatirId == profil.id) acikSatirId = null
                silinecekProfil = null
            },
            onKapat = { silinecekProfil = null },
        )
    }
}

@Composable
private fun ProfilSatiri(
    baslik: String,
    alt: String,
    deger: String,
    secili: Boolean,
    acik: Boolean,
    onClick: () -> Unit,
    islemler: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 64.dp)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (secili) {
                Dugum(engelli = false)
                Spacer(Modifier.width(14.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = baslik,
                    style = KadifeYazi.govde.copy(
                        fontWeight = if (secili) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = alt,
                    style = KadifeYazi.kucuk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = deger,
                style = KadifeYazi.kucuk.copy(color = Color(0xFFCDC4B8)),
                maxLines = 1,
            )
        }

        AnimatedVisibility(visible = acik) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 16.dp),
            ) {
                islemler()
            }
        }

        HorizontalDivider(thickness = 1.dp, color = KadifeRenk.line)
    }
}

@Composable
private fun EkleSecenekSatiri(
    baslik: String,
    alt: String,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(vertical = 10.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = baslik,
                style = KadifeYazi.govde,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = alt,
                style = KadifeYazi.kucuk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        HorizontalDivider(thickness = 1.dp, color = KadifeRenk.line)
    }
}

@Composable
private fun YapistirPenceresi(
    onKapat: () -> Unit,
    onEkle: (String?, String) -> Unit,
) {
    var ad by remember { mutableStateOf("") }
    var ham by remember { mutableStateOf("") }

    KadifePencere(
        baslik = "Metin yapıştır",
        onKapat = onKapat,
        eylemler = {
            SatinDugme(
                yazi = "İptal",
                onClick = onKapat,
                koyu = true,
                modifier = Modifier.weight(1f),
            )
            SatinDugme(
                yazi = "Ekle",
                onClick = { onEkle(ad.takeIf { it.isNotBlank() }, ham) },
                acik = ham.isNotBlank(),
                modifier = Modifier.weight(1f),
            )
        },
    ) {
        MetinAlani(
            deger = ad,
            onDegis = { ad = it },
            ipucu = "Profil adı (isteğe bağlı)",
            modifier = Modifier.fillMaxWidth(),
            tekSatir = true,
        )
        Spacer(Modifier.height(14.dp))
        MetinAlani(
            deger = ham,
            onDegis = { ham = it },
            ipucu = "[Interface] ... [Peer] ...",
            modifier = Modifier.fillMaxWidth(),
            tekSatir = false,
        )
    }
}

@Composable
private fun QrPenceresi(
    baslik: String,
    confMetni: String,
    ortakUyari: Boolean,
    onKapat: () -> Unit,
    onPaylas: () -> Unit,
) {
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var yuklendi by remember { mutableStateOf(false) }

    LaunchedEffect(confMetni) {
        yuklendi = false
        qrBitmap = withContext(Dispatchers.Default) {
            runCatching { QrCodeHelper.generateQrBitmap(confMetni, 512) }.getOrNull()
        }
        yuklendi = true
    }

    KadifePencere(
        baslik = baslik,
        onKapat = onKapat,
        eylemler = {
            SatinDugme(
                yazi = "Kapat",
                onClick = onKapat,
                koyu = true,
                modifier = Modifier.weight(1f),
            )
            SatinDugme(
                yazi = ".conf paylaş",
                onClick = onPaylas,
                modifier = Modifier.weight(1f),
            )
        },
    ) {
        val bmp = qrBitmap
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when {
                bmp != null -> {
                    Box(
                        modifier = Modifier
                            .background(Color.White)
                            .padding(12.dp),
                    ) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "QR kodu",
                            modifier = Modifier.size(216.dp),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = if (ortakUyari) {
                            "Bu kimlik telefonla ortaktır; aynı anda iki cihazda kullanma."
                        } else {
                            "Başka bir cihazda AmneziaWG veya WireGuard ile okut."
                        },
                        style = KadifeYazi.kucuk.copy(
                            color = if (ortakUyari) KadifeRenk.hit else KadifeRenk.altYazi,
                        ),
                    )
                }
                yuklendi -> {
                    Text(
                        text = "Profil QR için büyük; .conf olarak paylaş.",
                        style = KadifeYazi.govde.copy(color = KadifeRenk.hit),
                    )
                }
                else -> {
                    Text(
                        text = "QR hazırlanıyor",
                        style = KadifeYazi.kucuk,
                    )
                }
            }
        }
    }
}

@Composable
private fun PcPaketPenceresi(
    entries: List<PcWarpBundleEntry>,
    onKapat: () -> Unit,
    onPaylas: () -> Unit,
) {
    KadifePencere(
        baslik = "PC paketi hazır",
        onKapat = onKapat,
        eylemler = {
            SatinDugme(
                yazi = "Kapat",
                onClick = onKapat,
                koyu = true,
                modifier = Modifier.weight(1f),
            )
            SatinDugme(
                yazi = "Paylaş",
                onClick = onPaylas,
                modifier = Modifier.weight(1f),
            )
        },
    ) {
        Text(
            text = "Ayrı PC kimliğiyle 3 profil hazırlandı.",
            style = KadifeYazi.kucuk.copy(color = KadifeRenk.altYazi),
        )
        Spacer(Modifier.height(10.dp))
        entries.forEach { entry ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = entry.fileName,
                    style = KadifeYazi.govde,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = entry.endpoint,
                    style = KadifeYazi.kucuk,
                    maxLines = 1,
                )
            }
            HorizontalDivider(thickness = 1.dp, color = KadifeRenk.line)
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Bu dosyalar gizli anahtar içerir. Quick Share veya USB kullan; aktarım bitince geçici dosyaları sil.",
            style = KadifeYazi.kucuk.copy(color = KadifeRenk.hit),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "1. Resmi AmneziaWG for Windows kur.\n2. Üç dosyayı içe aktar, aynı anda birini aç.\n3. İndirilenler içindeki kopyaları sil.",
            style = KadifeYazi.kucuk.copy(color = KadifeRenk.altYazi),
        )
    }
}

private fun paylasConfMetni(
    context: Context,
    fileName: String,
    content: String,
    onHata: (String) -> Unit,
) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, fileName)
        putExtra(Intent.EXTRA_TEXT, content)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, "Profili paylaş"))
    }.onFailure {
        onHata("Paylaşılamadı: ${it.message ?: "Hata"}")
    }
}
