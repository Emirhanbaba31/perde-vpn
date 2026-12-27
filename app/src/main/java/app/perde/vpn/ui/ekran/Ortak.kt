package app.perde.vpn.ui.ekran

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.perde.vpn.ui.kadife.KadifeAnahtar
import app.perde.vpn.ui.kadife.KadifeRenk
import app.perde.vpn.ui.kadife.KadifeYazi
import app.perde.vpn.ui.kadife.LocalAzHareket
import kotlinx.coroutines.delay

/** Ekranlar ve kumaşın o ekrandaki kamera duruşu. */
enum class Ekran(
    val baslik: String,
    val x: Float = 0f,
    val y: Float = 0f,
    val zoom: Float = 1f,
    val egim: Float = 0f,
) {
    ANA("Kadife"),
    REKLAM("Reklamlar", -0.25f, 0.1f, 1.25f, 0.12f),
    BAGLANTI("Bağlantı", 0.3f, 0f, 0.9f, -0.1f),
    AYARLAR("Ayarlar", 0f, 0.3f, 1.5f),
    UYGULAMALAR("Uygulamalar", -0.4f, 0.2f, 1.35f, 0.05f),
    GUNLUK("Günlük", 0.35f, 0.2f, 1.4f, -0.06f),
    ;

    val ust: Ekran
        get() = if (this == UYGULAMALAR || this == GUNLUK) AYARLAR else ANA
}

val Yumusak = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
val KenarBosluk = 24.dp

/** Kumaşın üstünde okunurluk için hafif gölge. */
fun TextStyle.golgeli() = copy(shadow = Shadow(Color(0xB3000000), Offset(0f, 3f), 14f))

@Composable
fun BolumBasligi(yazi: String, modifier: Modifier = Modifier) = Text(
    yazi,
    style = KadifeYazi.bolum,
    color = KadifeRenk.ink,
    modifier = modifier.padding(top = 34.dp, bottom = 10.dp).semantics { heading() },
)

@Composable
fun Aciklama(yazi: String, modifier: Modifier = Modifier, renk: Color = KadifeRenk.dim) =
    Text(yazi, style = KadifeYazi.kucuk.copy(fontSize = 14.sp, lineHeight = 20.sp), color = renk, modifier = modifier)

fun Modifier.altCizgi() = drawBehind {
    drawLine(KadifeRenk.line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
}

@Composable
private fun SatirGovde(modifier: Modifier, baslik: String, alt: String?, sag: @Composable () -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).altCizgi().padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(baslik, style = KadifeYazi.govde, color = KadifeRenk.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (alt != null) Text(alt, style = KadifeYazi.kucuk, color = KadifeRenk.dim)
        }
        sag()
    }
}

@Composable
fun Satir(baslik: String, alt: String? = null, deger: String? = null, onClick: (() -> Unit)? = null) =
    SatirGovde(
        if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier,
        baslik,
        alt,
    ) {
        if (deger != null) Text(deger, style = KadifeYazi.govde, color = Color(0xFFCDC4B8))
    }

@Composable
fun AnahtarSatiri(baslik: String, alt: String?, acik: Boolean, onDegis: (Boolean) -> Unit) =
    SatirGovde(Modifier.toggleable(acik, role = Role.Switch, onValueChange = onDegis), baslik, alt) {
        KadifeAnahtar(acik)
    }

/** Bölümler ekrana sırayla yükselerek girer. */
@Composable
fun Giris(sira: Int, atla: Boolean = false, icerik: @Composable ColumnScope.() -> Unit) {
    val az = LocalAzHareket.current
    val a = remember { Animatable(if (az || atla) 1f else 0f) }
    LaunchedEffect(atla) {
        if (atla) {
            a.snapTo(1f)
        } else if (a.value < 1f) {
            delay(140L + sira.coerceAtMost(6) * 65L)
            a.animateTo(1f, tween(850, easing = Yumusak))
        }
    }
    Column(
        Modifier.fillMaxWidth().graphicsLayer {
            alpha = a.value.coerceIn(0f, 1f)
            translationY = (1f - a.value) * 34.dp.toPx()
        },
        content = icerik,
    )
}

/** Kumaş başlığın altında kalan kaydırmalı gövde; üst kenarda etek altına kaybolur. */
@Composable
fun SayfaGovdesi(
    ust: Dp,
    kaydirma: ScrollState = rememberScrollState(),
    icerik: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier.fillMaxSize().padding(top = ust).ustSolma().verticalScroll(kaydirma).padding(horizontal = KenarBosluk),
    ) {
        icerik()
        Spacer(Modifier.height(40.dp))
        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
    }
}

/** İçerik üstte eteğin, altta gezinme çubuğunun altına solarak girer. */
@Composable
fun Modifier.ustSolma(): Modifier {
    val cubuk = WindowInsets.navigationBars.getBottom(LocalDensity.current)
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val h = 22.dp.toPx()
        drawRect(
            Brush.verticalGradient(listOf(Color.Transparent, Color.Black), endY = h),
            size = size.copy(height = h),
            blendMode = BlendMode.DstIn,
        )
        if (cubuk > 0) {
            val bas = size.height - cubuk - h
            drawRect(
                Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = bas, endY = size.height - cubuk * 0.8f),
                topLeft = Offset(0f, bas),
                size = size.copy(height = cubuk + h),
                blendMode = BlendMode.DstIn,
            )
        }
    }
}

@Composable
fun SayfaBasligi(ust: Dp, altYazi: String, baslik: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(ust - 26.dp).padding(horizontal = KenarBosluk),
        contentAlignment = Alignment.BottomStart,
    ) {
        Column {
            Box(Modifier.semantics { heading() }) { baslik() }
            Text(
                altYazi,
                style = KadifeYazi.govde.golgeli(),
                color = Color(0xFFDDD4C9),
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

fun sureYaz(saniye: Long): String {
    val s = saniye.coerceAtLeast(0)
    return when {
        s < 60 -> "$s sn"
        s < 3600 -> "${s / 60} dk"
        else -> "${s / 3600} sa ${s % 3600 / 60} dk"
    }
}
