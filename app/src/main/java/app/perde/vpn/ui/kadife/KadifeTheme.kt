package app.perde.vpn.ui.kadife

import android.provider.Settings
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.perde.vpn.R
import kotlin.math.min

/** Sistem veya uygulama düzeyinde azaltılmış hareket tercihi. */
val LocalAzHareket = staticCompositionLocalOf { false }

/** Kadife tasarımının tek kaynak renk paleti (`docs/design/kadife.html`). */
object KadifeRenk {
    val ink = Color(0xFFF3EDE4)
    val dim = Color(0xFFA79F95)
    val altYazi = Color(0xFFD8D0C5)
    val ikincil = Color(0xFFBDB4A9)
    val ornek = Color(0xFFC9C0B5)
    val line = Color(0x17FFFFFF)
    val hit = Color(0xFFE0573A)
    val hitKoyu = Color(0xFFA93C25)
    val zemin = Color(0xFF000000)

    val koyuYazi = Color(0xFF17130F)
    val kurdeleIpucuAcik = Color(0xFF4C443A)
    val kurdeleIpucuKoyu = Color(0xFFC8BFB3)
    val dikisAcik = Color(0xAA857965)
    val dikisKoyu = Color(0x66A99D8D)
    val dugmeDikisAcik = Color(0x99857965)
    val dugmeDikisKoyu = Color(0x55A99D8D)

    val etiket = Color(0xFFFFE9E2)
    val cizgiPasif = Color(0xFF574F47)
    val dokumaZemin = Color(0xFF080706)

    val anahtarUst = Color(0xFF0A0908)
    val anahtarAlt = Color(0xFF1F1B19)
    val anahtarDisIsik = Color(0x1CFFFFFF)
    val anahtarDikisPasif = Color(0xFF6D645A)
    val anahtarDikisAktif = Color(0xFFE9DFD0)

    val dugumAcikUst = Color(0xFFFFFDF6)
    val dugumAcikAlt = Color(0xFFA99D8B)
    val dugumEngelliUst = Color(0xFFFF9D80)
    val dugumEngelliAlt = Color(0xFFA83219)

    val yarisZemin = Color(0xFF3A332D)
    val yarisIp = Color(0xFFC9BEAE)
    val yarisKazan = Color(0xFFFFFAF0)

    /** Açık saten gradyan durakları (`101deg`). */
    val satinAcikDuraklari: List<Pair<Float, Color>> = listOf(
        0.00f to Color(0xFFCFC5B6),
        0.13f to Color(0xFFF7F2E9),
        0.21f to Color(0xFFFFFDF8),
        0.34f to Color(0xFFE4DBCD),
        0.46f to Color(0xFFC9BEAE),
        0.58f to Color(0xFFEFE8DC),
        0.69f to Color(0xFFFFFCF5),
        0.82f to Color(0xFFDDD3C4),
        1.00f to Color(0xFFC4B9A9),
    )

    /** Koyu kurdele saten gradyan durakları (`101deg`). */
    val satinKoyuDuraklari: List<Pair<Float, Color>> = listOf(
        0.00f to Color(0xFF1B1817),
        0.14f to Color(0xFF37312E),
        0.21f to Color(0xFF4A423D),
        0.36f to Color(0xFF26211F),
        0.48f to Color(0xFF1A1716),
        0.63f to Color(0xFF39322F),
        0.70f to Color(0xFF48403B),
        0.85f to Color(0xFF231F1D),
        1.00f to Color(0xFF171413),
    )

    /** Koyu saten düğme (`.chip.k`) gradyan durakları (`101deg`). */
    val dugmeKoyuDuraklari: List<Pair<Float, Color>> = listOf(
        0.00f to Color(0xFF211D1B),
        0.20f to Color(0xFF3F3834),
        0.45f to Color(0xFF26211F),
        0.68f to Color(0xFF3C3531),
        1.00f to Color(0xFF1D1917),
    )

    /** Metalik düğme/boncuk konik parlaklık durakları (`40deg`). */
    val boncukAcikRenkleri: List<Color> = listOf(
        Color(0xFFCFC5B6),
        Color(0xFFFFFDF8),
        Color(0xFFC4B9A9),
        Color(0xFFFFFAF0),
        Color(0xFFCFC5B6),
    )

    val boncukKoyuRenkleri: List<Color> = listOf(
        Color(0xFF6B635A),
        Color(0xFF8D8479),
        Color(0xFF59524A),
        Color(0xFF8D8479),
        Color(0xFF6B635A),
    )

    val darbeTintR = 0.88f
    val darbeTintG = 0.34f
    val darbeTintB = 0.20f
}

/** Dev başlık/sayı için sistem yazı ölçeği üst sınırı. */
internal const val DEV_YAZI_UST_OLCEK = 1.18f

@OptIn(ExperimentalTextApi::class)
private fun bodoniAile(
    agirlik: FontWeight,
    opsz: Float,
    italik: Boolean = false,
): FontFamily {
    val resId = if (italik) R.font.bodoni_moda_italic else R.font.bodoni_moda
    return FontFamily(
        Font(
            resId = resId,
            weight = agirlik,
            style = if (italik) FontStyle.Italic else FontStyle.Normal,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(agirlik.weight),
                FontVariation.opticalSizing(opsz.coerceIn(6f, 96f).sp),
            ),
        ),
    )
}

@OptIn(ExperimentalTextApi::class)
private fun albertAile(agirlik: FontWeight): FontFamily = FontFamily(
    Font(
        resId = R.font.albert_sans,
        weight = agirlik,
        style = FontStyle.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(agirlik.weight),
        ),
    ),
)

private val SikisikPlatformStil = PlatformTextStyle(includeFontPadding = false)

/** Kadife tipografi ölçeği (Bodoni Moda değişken `opsz`/`wght` + Albert Sans değişken `wght`). */
object KadifeYazi {
    val albertNormal: FontFamily = albertAile(FontWeight.Normal)
    val albertOrta: FontFamily = albertAile(FontWeight.Medium)
    val albertKalin: FontFamily = albertAile(FontWeight.SemiBold)

    val marka: TextStyle = TextStyle(
        fontFamily = bodoniAile(FontWeight.Medium, opsz = 25f, italik = true),
        fontWeight = FontWeight.Medium,
        fontStyle = FontStyle.Italic,
        fontSize = 25.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.01).em,
        color = KadifeRenk.ink,
        platformStyle = SikisikPlatformStil,
    )

    val dev: TextStyle = TextStyle(
        fontFamily = bodoniAile(FontWeight.Normal, opsz = 96f),
        fontWeight = FontWeight.Normal,
        fontSize = 118.sp,
        lineHeight = (118f * 0.86f).sp,
        letterSpacing = (-0.055).em,
        fontFeatureSettings = "lnum",
        color = KadifeRenk.ink,
        shadow = Shadow(color = Color(0x99000000), offset = Offset(0f, 2f), blurRadius = 24f),
        platformStyle = SikisikPlatformStil,
    )

    val devKelime: TextStyle = TextStyle(
        fontFamily = bodoniAile(FontWeight.Normal, opsz = 86f),
        fontWeight = FontWeight.Normal,
        fontSize = 86.sp,
        lineHeight = (86f * 0.86f).sp,
        letterSpacing = (-0.045).em,
        fontFeatureSettings = "lnum",
        color = KadifeRenk.ink,
        shadow = Shadow(color = Color(0x99000000), offset = Offset(0f, 2f), blurRadius = 24f),
        platformStyle = SikisikPlatformStil,
    )

    val baslik: TextStyle = TextStyle(
        fontFamily = bodoniAile(FontWeight.Normal, opsz = 58f),
        fontWeight = FontWeight.Normal,
        fontSize = 58.sp,
        lineHeight = (58f * 0.95f).sp,
        letterSpacing = (-0.045).em,
        color = KadifeRenk.ink,
        shadow = Shadow(color = Color(0xAA000000), offset = Offset(0f, 2f), blurRadius = 20f),
        platformStyle = SikisikPlatformStil,
    )

    val bolum: TextStyle = TextStyle(
        fontFamily = bodoniAile(FontWeight.Normal, opsz = 24f, italik = true),
        fontWeight = FontWeight.Normal,
        fontStyle = FontStyle.Italic,
        fontSize = 24.sp,
        lineHeight = (24f * 1.2f).sp,
        color = KadifeRenk.ink,
        platformStyle = SikisikPlatformStil,
    )

    val dizin: TextStyle = TextStyle(
        fontFamily = bodoniAile(FontWeight.Normal, opsz = 22f, italik = true),
        fontWeight = FontWeight.Normal,
        fontStyle = FontStyle.Italic,
        fontSize = 22.sp,
        lineHeight = (22f * 1.15f).sp,
        color = KadifeRenk.ink,
        platformStyle = SikisikPlatformStil,
    )

    val sayi: TextStyle = TextStyle(
        fontFamily = bodoniAile(FontWeight.Normal, opsz = 25f),
        fontWeight = FontWeight.Normal,
        fontSize = 25.sp,
        lineHeight = 25.sp,
        fontFeatureSettings = "lnum",
        color = KadifeRenk.ink,
        platformStyle = SikisikPlatformStil,
    )

    val govde: TextStyle = TextStyle(
        fontFamily = albertOrta,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = (16f * 1.4f).sp,
        color = KadifeRenk.ink,
        platformStyle = SikisikPlatformStil,
    )

    val kucuk: TextStyle = TextStyle(
        fontFamily = albertOrta,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = (13f * 1.35f).sp,
        fontFeatureSettings = "tnum",
        color = KadifeRenk.dim,
        platformStyle = SikisikPlatformStil,
    )

    val kurdele: TextStyle = TextStyle(
        fontFamily = bodoniAile(FontWeight.Medium, opsz = 27f),
        fontWeight = FontWeight.Medium,
        fontSize = 27.sp,
        lineHeight = 27.sp,
        letterSpacing = (-0.02).em,
        color = KadifeRenk.koyuYazi,
        platformStyle = SikisikPlatformStil,
    )

    /** Büyük yazılarda (`>= 60sp`) sistem ölçeğini üst sınırla kısar; küçük yazıları serbest bırakır. */
    fun devSinirli(stil: TextStyle, density: Density, ustOlcek: Float = DEV_YAZI_UST_OLCEK): TextStyle {
        val fs = stil.fontSize.value
        val gercek = density.fontScale
        if (fs < 60f || gercek <= ustOlcek || gercek <= 0f) return stil
        val oran = min(gercek, ustOlcek) / gercek
        val yeniSatir = if (stil.lineHeight.isSp) (stil.lineHeight.value * oran).sp else stil.lineHeight
        return stil.copy(fontSize = (fs * oran).sp, lineHeight = yeniSatir)
    }
}

private val KadifeRenkSemasi = darkColorScheme(
    primary = KadifeRenk.ink,
    onPrimary = KadifeRenk.koyuYazi,
    secondary = KadifeRenk.hit,
    onSecondary = KadifeRenk.ink,
    background = KadifeRenk.zemin,
    onBackground = KadifeRenk.ink,
    surface = KadifeRenk.zemin,
    onSurface = KadifeRenk.ink,
    surfaceVariant = Color(0xFF171413),
    onSurfaceVariant = KadifeRenk.dim,
    outline = KadifeRenk.line,
)

private val KadifeTipografi = Typography(
    displayLarge = KadifeYazi.dev,
    displayMedium = KadifeYazi.devKelime,
    headlineLarge = KadifeYazi.baslik,
    headlineSmall = KadifeYazi.bolum,
    titleLarge = KadifeYazi.marka,
    titleMedium = KadifeYazi.dizin,
    bodyLarge = KadifeYazi.govde,
    bodySmall = KadifeYazi.kucuk,
    labelLarge = KadifeYazi.kurdele,
)

@Composable
fun KadifeTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val sistemAzHareket = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
    val etkinAzHareket = LocalAzHareket.current || sistemAzHareket

    MaterialTheme(
        colorScheme = KadifeRenkSemasi,
        typography = KadifeTipografi,
    ) {
        CompositionLocalProvider(
            LocalAzHareket provides etkinAzHareket,
            LocalContentColor provides KadifeRenk.ink,
            LocalTextStyle provides KadifeYazi.govde,
            content = content,
        )
    }
}
