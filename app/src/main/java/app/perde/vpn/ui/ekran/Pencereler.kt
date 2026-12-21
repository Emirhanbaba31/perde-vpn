package app.perde.vpn.ui.ekran

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.perde.vpn.core.tunnel.AppSettings
import app.perde.vpn.core.tunnel.DnsPreset
import app.perde.vpn.ui.kadife.Dugum
import app.perde.vpn.ui.kadife.KadifeRenk
import app.perde.vpn.ui.kadife.KadifeYazi
import app.perde.vpn.ui.kadife.SatinDugme

private val PencereZemin = Color(0xFF141110)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KadifePencere(
    baslik: String,
    onKapat: () -> Unit,
    eylemler: @Composable RowScope.() -> Unit = {},
    icerik: @Composable ColumnScope.() -> Unit,
) {
    val durum = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onKapat,
        sheetState = durum,
        shape = RectangleShape,
        containerColor = PencereZemin,
        contentColor = KadifeRenk.ink,
        scrimColor = Color(0xBB000000),
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(PencereZemin)
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
            ) {
                drawLine(
                    color = KadifeRenk.dikisKoyu,
                    start = Offset(0f, size.height * 0.5f),
                    end = Offset(size.width, size.height * 0.5f),
                    strokeWidth = 1.4.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 12.dp, top = 14.dp, bottom = 6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = baslik,
                        style = KadifeYazi.bolum,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "Kapat",
                                onClick = onKapat,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Kapat",
                            tint = KadifeRenk.dim,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 6.dp),
                content = icerik,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = eylemler,
            )
        }
    }
}

@Composable
fun DnsPenceresi(
    settings: AppSettings,
    onSec: (DnsPreset, String) -> Unit,
    onKapat: () -> Unit,
) {
    var secili by remember(settings.dnsPreset) { mutableStateOf(settings.dnsPreset) }
    var ozelGiris by remember(settings.customDns) { mutableStateOf(settings.customDns) }
    val veriTasarrufuBaskin = settings.isDnsOverriddenByDataSaver()
    val hizBaskin = settings.isDnsOverriddenBySpeedBoost()

    val adresler = remember(ozelGiris) {
        ozelGiris
            .split(",", ";", " ", "\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
    val ozelGecerli = secili != DnsPreset.CUSTOM ||
        (adresler.isNotEmpty() && adresler.all(AppSettings::isLikelyIpLiteral))

    val secenekler = remember {
        listOf(
            Triple(DnsPreset.CLOUDFLARE_FAST, "Cloudflare", "1.1.1.1, en hızlı"),
            Triple(DnsPreset.CLOUDFLARE_SECURITY, "Cloudflare Güvenlik", "1.1.1.2, zararlı siteleri keser"),
            Triple(DnsPreset.ADGUARD, "AdGuard", "94.140.14.14, reklam engeller"),
            Triple(DnsPreset.CUSTOM, "Özel", "IPv4 veya IPv6 adresi"),
        )
    }

    KadifePencere(
        baslik = "DNS",
        onKapat = onKapat,
        eylemler = {
            SatinDugme(
                yazi = "İptal",
                onClick = onKapat,
                koyu = true,
                modifier = Modifier.weight(1f),
            )
            SatinDugme(
                yazi = "Kaydet",
                onClick = { onSec(secili, ozelGiris.trim()) },
                acik = ozelGecerli,
                modifier = Modifier.weight(1f),
            )
        },
    ) {
        if (veriTasarrufuBaskin) {
            Text(
                text = "Veri tasarrufu açıkken AdGuard uygulanır. Özel adres korunur.",
                style = KadifeYazi.kucuk.copy(color = KadifeRenk.altYazi),
                modifier = Modifier.padding(bottom = 10.dp),
            )
        } else if (hizBaskin) {
            Text(
                text = "Hızlandırma açıkken 1.1.1.1 uygulanır. Özel adres korunur.",
                style = KadifeYazi.kucuk.copy(color = KadifeRenk.altYazi),
                modifier = Modifier.padding(bottom = 10.dp),
            )
        }

        secenekler.forEach { (preset, ad, aciklama) ->
            val aktif = secili == preset
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 64.dp)
                    .clickable(role = Role.RadioButton) { secili = preset }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.width(24.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (aktif) {
                        Dugum(engelli = false)
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = ad,
                        style = KadifeYazi.govde.copy(
                            fontWeight = if (aktif) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (aktif) KadifeRenk.ink else KadifeRenk.altYazi,
                        ),
                    )
                    Text(
                        text = aciklama,
                        style = KadifeYazi.kucuk,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
            }
            HorizontalDivider(thickness = 1.dp, color = KadifeRenk.line)
        }

        if (secili == DnsPreset.CUSTOM) {
            Spacer(Modifier.height(14.dp))
            MetinAlani(
                deger = ozelGiris,
                onDegis = { ozelGiris = it },
                ipucu = "9.9.9.9, 149.112.112.112",
                modifier = Modifier.fillMaxWidth(),
                tekSatir = true,
            )
            if (ozelGiris.isNotBlank() && !ozelGecerli) {
                Text(
                    text = "Geçerli bir IP adresi gir.",
                    style = KadifeYazi.kucuk.copy(color = KadifeRenk.hit),
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
fun WarpPlusPenceresi(
    onUygula: (String) -> Unit,
    onKapat: () -> Unit,
) {
    var anahtar by remember { mutableStateOf("") }

    KadifePencere(
        baslik = "WARP+ anahtarı",
        onKapat = onKapat,
        eylemler = {
            SatinDugme(
                yazi = "İptal",
                onClick = onKapat,
                koyu = true,
                modifier = Modifier.weight(1f),
            )
            SatinDugme(
                yazi = "Uygula",
                onClick = { onUygula(anahtar.trim()) },
                acik = anahtar.isNotBlank(),
                modifier = Modifier.weight(1f),
            )
        },
    ) {
        Text(
            text = "Mevcut bir WARP+ anahtarın varsa aşağıya gir.",
            style = KadifeYazi.kucuk.copy(color = KadifeRenk.altYazi),
            modifier = Modifier.padding(bottom = 12.dp),
        )
        MetinAlani(
            deger = anahtar,
            onDegis = { anahtar = it },
            ipucu = "xxxxxxxx-xxxxxxxx-xxxxxxxx",
            modifier = Modifier.fillMaxWidth(),
            tekSatir = true,
        )
    }
}

@Composable
fun OnayPenceresi(
    baslik: String,
    metin: String,
    onayYazisi: String,
    onOnay: () -> Unit,
    onKapat: () -> Unit,
) {
    KadifePencere(
        baslik = baslik,
        onKapat = onKapat,
        eylemler = {
            SatinDugme(
                yazi = "Vazgeç",
                onClick = onKapat,
                koyu = true,
                modifier = Modifier.weight(1f),
            )
            SatinDugme(
                yazi = onayYazisi,
                onClick = onOnay,
                modifier = Modifier.weight(1f),
            )
        },
    ) {
        Text(
            text = metin,
            style = KadifeYazi.govde.copy(color = KadifeRenk.altYazi),
        )
    }
}

@Composable
fun MetinAlani(
    deger: String,
    onDegis: (String) -> Unit,
    ipucu: String,
    modifier: Modifier = Modifier,
    tekSatir: Boolean = true,
) {
    val etkilesim = remember { MutableInteractionSource() }
    val odakli by etkilesim.collectIsFocusedAsState()
    val cizgiRenk = if (odakli) KadifeRenk.ink else KadifeRenk.anahtarDikisPasif

    BasicTextField(
        value = deger,
        onValueChange = onDegis,
        singleLine = tekSatir,
        minLines = if (tekSatir) 1 else 4,
        maxLines = if (tekSatir) 1 else 8,
        textStyle = KadifeYazi.govde.copy(color = KadifeRenk.ink),
        cursorBrush = SolidColor(KadifeRenk.ink),
        interactionSource = etkilesim,
        modifier = modifier.defaultMinSize(minHeight = 48.dp),
        decorationBox = { icerik ->
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = if (tekSatir) 46.dp else 96.dp)
                        .padding(vertical = 10.dp),
                    contentAlignment = if (tekSatir) Alignment.CenterStart else Alignment.TopStart,
                ) {
                    if (deger.isEmpty()) {
                        Text(
                            text = ipucu,
                            style = KadifeYazi.govde.copy(color = KadifeRenk.dim),
                        )
                    }
                    icerik()
                }
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                ) {
                    drawLine(
                        color = cizgiRenk,
                        start = Offset(0f, size.height * 0.5f),
                        end = Offset(size.width, size.height * 0.5f),
                        strokeWidth = 1.4.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())),
                    )
                }
            }
        },
    )
}
