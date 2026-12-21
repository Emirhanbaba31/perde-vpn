package app.perde.vpn.ui.kadife

import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val EasingDonen = CubicBezierEasing(0.2f, 0.9f, 0.2f, 1f)
private val EasingAcilan = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
private val EasingIplik = CubicBezierEasing(0.3f, 0.8f, 0.2f, 1f)

private val TrLocale: Locale = Locale.forLanguageTag("tr-TR")
private val TrSayiFormat = object : ThreadLocal<NumberFormat>() {
    override fun initialValue(): NumberFormat = NumberFormat.getIntegerInstance(TrLocale)
}

private fun formatTr(deger: Int): String = TrSayiFormat.get()!!.format(deger)

/**
 * `tr-TR` binlik ayraçlı, haneleri dikey dönerek değişen sayı göstergesi.
 * Ekran okuyucuya sayının tamamını tek metin olarak okur.
 */
@Composable
fun DonenSayi(
    deger: Int,
    stil: TextStyle,
    modifier: Modifier = Modifier,
) {
    val azHareket = LocalAzHareket.current
    val density = LocalDensity.current
    val etkinStil = remember(stil, density.fontScale) { KadifeYazi.devSinirli(stil, density) }
    val metin = remember(deger) { formatTr(deger) }
    val textMeasurer = rememberTextMeasurer()

    var oncekiUzunluk by remember { mutableIntStateOf(0) }
    val uzunlukDegisti = oncekiUzunluk != metin.length
    LaunchedEffect(metin.length) { oncekiUzunluk = metin.length }

    val hucreBoyPx = remember(etkinStil, density.density, density.fontScale) {
        val m = textMeasurer.measure("8", style = etkinStil)
        max(m.size.height, 1)
    }
    val hucreYukDp = with(density) { hucreBoyPx.toDp() }
    val yatayPay = with(density) { max(2f, etkinStil.fontSize.value * 0.04f).dp }

    Row(
        modifier = modifier.clearAndSetSemantics { contentDescription = metin },
        verticalAlignment = Alignment.Top,
    ) {
        var rakamSira = 0
        for (idx in metin.indices) {
            val ch = metin[idx]
            if (ch.isDigit()) {
                val hedefHane = ch - '0'
                val sira = rakamSira++
                key(metin.length, idx) {
                    val anim = remember { Animatable(if (azHareket) hedefHane.toFloat() else 0f) }
                    LaunchedEffect(hedefHane, azHareket) {
                        if (azHareket) {
                            anim.snapTo(hedefHane.toFloat())
                        } else {
                            val gecikme = if (uzunlukDegisti) sira * 70 else 0
                            anim.animateTo(
                                targetValue = hedefHane.toFloat(),
                                animationSpec = tween(
                                    durationMillis = 900,
                                    delayMillis = gecikme,
                                    easing = EasingDonen,
                                ),
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .height(hucreYukDp)
                            .clipToBounds()
                            .padding(horizontal = yatayPay),
                    ) {
                        Column(
                            // On rakam tek hane yüksekliğine sıkışmasın; yoksa 0 dışındakiler görünmez.
                            modifier = Modifier.wrapContentHeight(Alignment.Top, unbounded = true).graphicsLayer {
                                translationY = -anim.value * hucreBoyPx
                            },
                        ) {
                            for (d in 0..9) {
                                Box(
                                    modifier = Modifier.height(hucreYukDp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(text = d.toString(), style = etkinStil, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            } else {
                key(metin.length, idx) {
                    Box(
                        modifier = Modifier
                            .height(hucreYukDp)
                            .padding(end = 1.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = ch.toString(), style = etkinStil, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Harf harf yükselip açılarak beliren tipografi bileşeni (`word()`). */
@Composable
fun AcilanYazi(
    yazi: String,
    stil: TextStyle,
    modifier: Modifier = Modifier,
) {
    val azHareket = LocalAzHareket.current
    val density = LocalDensity.current
    val etkinStil = remember(stil, density.fontScale) { KadifeYazi.devSinirli(stil, density) }

    Row(
        modifier = modifier.clearAndSetSemantics { contentDescription = yazi },
        verticalAlignment = Alignment.Bottom,
    ) {
        for (i in yazi.indices) {
            val ch = yazi[i]
            val anim = remember(yazi, i) { Animatable(if (azHareket) 1f else 0f) }
            LaunchedEffect(yazi, i, azHareket) {
                if (azHareket) {
                    anim.snapTo(1f)
                } else {
                    anim.snapTo(0f)
                    anim.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = 900,
                            delayMillis = i * 38,
                            easing = EasingAcilan,
                        ),
                    )
                }
            }

            Text(
                text = if (ch == ' ') "\u00A0" else ch.toString(),
                style = etkinStil,
                maxLines = 1,
                modifier = Modifier
                    .graphicsLayer {
                        val p = anim.value
                        alpha = p.coerceIn(0f, 1f)
                        translationY = (1f - p) * size.height * 0.75f
                        rotationZ = (1f - p) * 7f
                    }
                    .drawWithContent {
                        val p = anim.value
                        if (p >= 0.999f) {
                            drawContent()
                        } else {
                            clipRect(
                                left = -size.width * 0.2f,
                                top = 0f,
                                right = size.width * 1.2f,
                                bottom = size.height * p.coerceIn(0f, 1f),
                            ) {
                                this@drawWithContent.drawContent()
                            }
                        }
                    },
            )
        }
    }
}

/**
 * Zikzak kenarlı 3'lü dokuma seçici (`weave`/`knit`). Statik halleri `ImageBitmap`
 * olarak önbelleğe alınır; seçimde yalnız ilgili örnek dokuma animasyonuyla yeniden çizilir.
 */
@Composable
fun DokumaSecici(
    secili: Int,
    basliklar: List<String>,
    altlar: List<String>,
    onSec: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val azHareket = LocalAzHareket.current
    val adet = basliklar.size
    val zikzakYolu = remember { Path() }
    var ormeHedef by remember { mutableIntStateOf(-1) }
    var ormeBaslangic by remember { mutableIntStateOf(0) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (i in 0 until adet) {
            val seciliMi = i == secili
            val etkilesim = remember { MutableInteractionSource() }
            val basili by etkilesim.collectIsPressedAsState()
            val kalkma by animateDpAsState(
                targetValue = if (seciliMi) (-6).dp else 0.dp,
                animationSpec = if (azHareket) tween(10) else spring(
                    dampingRatio = 0.65f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                label = "dokumaKalkma",
            )
            val saydamlik by animateFloatAsState(
                targetValue = if (seciliMi) 1f else 0.5f,
                animationSpec = tween(if (azHareket) 10 else 400),
                label = "dokumaOpak",
            )
            val basiliOlcek by animateFloatAsState(
                targetValue = if (basili && !azHareket) 0.975f else 1f,
                animationSpec = tween(180),
                label = "dokumaOlcek",
            )

            val ormeAnim = remember(i) { Animatable(2f) }
            LaunchedEffect(ormeBaslangic, i, azHareket) {
                if (ormeHedef == i && !azHareket) {
                    ormeAnim.snapTo(0f)
                    ormeAnim.animateTo(
                        targetValue = 1.15f,
                        animationSpec = tween(durationMillis = 1100, easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)),
                    )
                    ormeAnim.snapTo(2f)
                } else {
                    ormeAnim.snapTo(2f)
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .graphicsLayer {
                        translationY = kalkma.toPx()
                        scaleX = basiliOlcek
                        scaleY = basiliOlcek
                    }
                    .selectable(
                        selected = seciliMi,
                        interactionSource = etkilesim,
                        indication = null,
                        role = Role.RadioButton,
                        onClick = {
                            if (i != secili) {
                                if (!azHareket) {
                                    ormeHedef = i
                                    ormeBaslangic++
                                }
                                onSec(i)
                            }
                        },
                    ),
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(112.dp),
                ) {
                    val density = LocalDensity.current
                    val bw = with(density) { maxWidth.roundToPx() }.coerceIn(64, 420)
                    val bh = with(density) { maxHeight.roundToPx() }.coerceIn(64, 420)
                    val statikBitmap = remember(i, bw, bh) { uretDokumaBitmap(bw, bh, i) }

                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = saydamlik },
                    ) {
                        val w = size.width
                        val h = size.height
                        kurZikzakYolu(zikzakYolu, w, h)
                        clipPath(zikzakYolu) {
                            val ilerleme = ormeAnim.value
                            if (ilerleme >= 1.9f) {
                                drawImage(
                                    image = statikBitmap,
                                    dstSize = IntSize(w.roundToInt(), h.roundToInt()),
                                )
                            } else {
                                drawIntoCanvas { canvas ->
                                    cizDokumaNative(
                                        canvas = canvas.nativeCanvas,
                                        width = w,
                                        height = h,
                                        seviye = i,
                                        p01 = ilerleme,
                                    )
                                }
                            }
                        }
                    }
                }

                Text(
                    text = basliklar[i],
                    style = KadifeYazi.govde.copy(
                        fontWeight = FontWeight.SemiBold,
                        color = if (seciliMi) KadifeRenk.ink else KadifeRenk.dim,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 10.dp),
                )
                val alt = altlar.getOrNull(i).orEmpty()
                if (alt.isNotEmpty()) {
                    Text(
                        text = alt,
                        style = KadifeYazi.kucuk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun kurZikzakYolu(path: Path, w: Float, h: Float) {
    path.reset()
    val adimSayisi = 25
    val ustAlt = h * 0.04f
    path.moveTo(0f, ustAlt)
    for (k in 1..adimSayisi) {
        val x = w * k / adimSayisi
        val y = if (k % 2 == 1) 0f else ustAlt
        path.lineTo(x, y)
    }
    path.lineTo(w, h - ustAlt)
    for (k in (adimSayisi - 1) downTo 0) {
        val x = w * k / adimSayisi
        val y = if (k % 2 == 1) h else h - ustAlt
        path.lineTo(x, y)
    }
    path.close()
}

private fun uretDokumaBitmap(width: Int, height: Int, seviye: Int): ImageBitmap {
    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    cizDokumaNative(c, width.toFloat(), height.toFloat(), seviye, 2f)
    return bmp.asImageBitmap()
}

private fun cizDokumaNative(
    canvas: android.graphics.Canvas,
    width: Float,
    height: Float,
    seviye: Int,
    p01: Float,
) {
    val olcek = width / 330f
    val s = seviye.coerceIn(0, 2)
    val p = when (s) {
        0 -> 30f
        1 -> 16.5f
        else -> 9f
    } * olcek
    val w = p * when (s) {
        0 -> 0.42f
        1 -> 0.68f
        else -> 0.94f
    }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = android.graphics.Color.rgb(8, 7, 6)
    canvas.drawRect(0f, 0f, width, height, paint)

    val lim = p01 * height

    fun iplik(x: Float, y: Float, len: Float, dikey: Boolean, k: Float) {
        val hVal = sin(x * 12.9f + y * 78.2f) * 43758.5f
        val kesir = hVal - floor(hVal)
        val a = 0.75f + 0.35f * sin(x * 0.021f + y * 0.013f + s) + (kesir - 0.5f) * 0.12f

        fun renk(r: Float): Int {
            val cr = (r * a * k).toInt().coerceIn(0, 255)
            val cg = (r * 0.94f * a * k).toInt().coerceIn(0, 255)
            val cb = (r * 0.86f * a * k).toInt().coerceIn(0, 255)
            return android.graphics.Color.rgb(cr, cg, cb)
        }

        val c0 = renk(55f)
        val c1 = renk(232f)
        val c2 = renk(70f)
        val positions = floatArrayOf(0f, 0.4f, 1f)
        val colors = intArrayOf(c0, c1, c2)
        if (dikey) {
            paint.shader = LinearGradient(x, 0f, x + w, 0f, colors, positions, Shader.TileMode.CLAMP)
            canvas.drawRect(x, y, x + w, y + len, paint)
        } else {
            paint.shader = LinearGradient(0f, y, 0f, y + w, colors, positions, Shader.TileMode.CLAMP)
            canvas.drawRect(x, y, x + len, y + w, paint)
        }
    }

    val mod = if (s == 2) 4 else 2
    var r = 0
    var y = 0f
    while (y < height) {
        val row = lim - y
        val ltr = r % 2 == 0
        val reach = (row / max(p, 0.1f) / 3f).coerceIn(0f, 1f) * width
        var x = 0f
        var q = 0
        while (x < width) {
            val varMi = if (ltr) x < reach else width - x < reach
            val ust = (q + r) % mod == 0
            if (!varMi) {
                iplik(x + (p - w) * 0.5f, y, p, true, 0.45f)
            } else if (ust) {
                iplik(x, y + (p - w) * 0.5f, p, false, 0.7f)
                iplik(x + (p - w) * 0.5f, y - p * 0.1f, p * 1.2f, true, 1f)
            } else {
                iplik(x + (p - w) * 0.5f, y, p, true, 0.7f)
                iplik(x - p * 0.1f, y + (p - w) * 0.5f, p * 1.2f, false, 0.92f)
            }
            x += p
            q++
        }
        y += p
        r++
    }
    paint.shader = null
}

/** 36 dikiş parçalı ve kayan metalik boncuklu kademe seçici (`.steps`). */
@Composable
fun DikisKademe(
    secenekler: List<String>,
    secili: Int,
    onSec: (Int) -> Unit,
    modifier: Modifier = Modifier,
    acik: Boolean = true,
) {
    if (secenekler.isEmpty()) return
    val azHareket = LocalAzHareket.current
    val n = secenekler.size
    val guvenliSecili = secili.coerceIn(0, n - 1)
    val hedefOran = if (n > 1) guvenliSecili.toFloat() / (n - 1) else 0f

    var oncekiOran by remember { mutableStateOf(hedefOran) }
    val dalgaAnim = remember { Animatable(1f) }
    LaunchedEffect(hedefOran, azHareket) {
        if (azHareket) {
            dalgaAnim.snapTo(1f)
            oncekiOran = hedefOran
        } else if (oncekiOran != hedefOran) {
            dalgaAnim.snapTo(0f)
            dalgaAnim.animateTo(1f, tween(durationMillis = 740))
            oncekiOran = hedefOran
        }
    }

    val boncukOran by animateFloatAsState(
        targetValue = (guvenliSecili + 0.5f) / n,
        animationSpec = if (azHareket) tween(10) else spring(
            dampingRatio = 0.62f,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "dikisBoncuk",
    )

    val metalFirca = remember { Brush.sweepGradient(KadifeRenk.boncukAcikRenkleri) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(66.dp)
            .graphicsLayer { alpha = if (acik) 1f else 0.4f },
    ) {
        val genislikPx = with(LocalDensity.current) { maxWidth.toPx() }
        val boncukBoy = 28.dp
        val etiketBoy = if (n >= 5 && maxWidth < 330.dp) 12.sp else 14.sp

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp),
        ) {
            val m = 36
            val a = 0.5f / n
            val cizgiY = 18.dp.toPx()
            val yariParca = size.width * 0.0075f
            val kalinlik = 2.4.dp.toPx()
            val d0 = oncekiOran
            val dalgaT = dalgaAnim.value
            val toplamSure = 0.74f

            for (j in 0 until m) {
                val u = j.toFloat() / (m - 1)
                val x = size.width * (a + (1f - 2f * a) * u)
                val aktif = u <= hedefOran + 0.001f
                val gecikme = abs(u - d0) * 0.42f
                val yerelT = if (dalgaT >= 1f) {
                    1f
                } else {
                    ((dalgaT * toplamSure - gecikme) / 0.32f).coerceIn(0f, 1f)
                }
                val aralikta = (u - d0) * (u - hedefOran) <= 0.0001f && !azHareket
                val ziplama = if (aralikta && yerelT > 0f && yerelT < 1f) {
                    -sin(yerelT * PI.toFloat()) * 5.dp.toPx()
                } else {
                    0f
                }
                val renk = if (aktif && (yerelT > 0.35f || azHareket || d0 == hedefOran)) {
                    KadifeRenk.ink
                } else if (!aktif && yerelT > 0.35f) {
                    KadifeRenk.cizgiPasif
                } else if (u <= d0 + 0.001f) {
                    KadifeRenk.ink
                } else {
                    KadifeRenk.cizgiPasif
                }

                drawLine(
                    color = renk,
                    start = Offset(x - yariParca, cizgiY + ziplama),
                    end = Offset(x + yariParca, cizgiY + ziplama),
                    strokeWidth = kalinlik,
                    cap = StrokeCap.Round,
                )
            }
        }

        // Kayan metalik boncuk
        Box(
            modifier = Modifier
                .offset {
                    val boncukPx = boncukBoy.roundToPx()
                    IntOffset(
                        x = (genislikPx * boncukOran - boncukPx / 2f).roundToInt(),
                        y = 4.dp.roundToPx(),
                    )
                }
                .size(boncukBoy)
                .graphicsLayer {
                    shadowElevation = 6.dp.toPx()
                    shape = RoundedCornerShape(50)
                    clip = true
                }
                .background(metalFirca),
        )

        // Etiketli dokunma alanları
        Row(
            modifier = Modifier
                .fillMaxSize()
                .selectableGroup(),
        ) {
            for (i in 0 until n) {
                val seciliMi = i == guvenliSecili
                val secEtkilesim = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .selectable(
                            selected = seciliMi,
                            interactionSource = secEtkilesim,
                            indication = null,
                            enabled = acik,
                            role = Role.RadioButton,
                            onClick = { onSec(i) },
                        )
                        .padding(top = 40.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Text(
                        text = secenekler[i],
                        style = KadifeYazi.kucuk.copy(
                            fontSize = etiketBoy,
                            fontWeight = if (seciliMi) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (seciliMi) KadifeRenk.ink else KadifeRenk.dim,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** Dikiş çerçeveli saten düğme (`.chip` / `.chip.k`). */
@Composable
fun SatinDugme(
    yazi: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    koyu: Boolean = false,
    acik: Boolean = true,
) {
    val azHareket = LocalAzHareket.current
    val etkilesim = remember { MutableInteractionSource() }
    val basili by etkilesim.collectIsPressedAsState()

    val olcek by animateFloatAsState(
        targetValue = if (basili && acik && !azHareket) 0.975f else 1f,
        animationSpec = tween(160),
        label = "satinOlcek",
    )
    val parlamaKayma by animateFloatAsState(
        targetValue = if (basili && acik) 0.55f else 0f,
        animationSpec = tween(if (azHareket) 10 else 650, easing = EasingDonen),
        label = "satinParlama",
    )

    val duraklar = if (koyu) KadifeRenk.dugmeKoyuDuraklari else KadifeRenk.satinAcikDuraklari
    val dikisRenk = if (koyu) KadifeRenk.dugmeDikisKoyu else KadifeRenk.dugmeDikisAcik
    val yaziRenk = if (koyu) KadifeRenk.ink else KadifeRenk.koyuYazi

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 50.dp)
            .graphicsLayer {
                scaleX = olcek
                scaleY = olcek
                alpha = if (acik) 1f else 0.45f
                shadowElevation = if (acik) 8.dp.toPx() else 0f
                shape = RoundedCornerShape(4.dp)
                clip = true
            }
            .clickable(
                enabled = acik,
                interactionSource = etkilesim,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val kaymaPx = parlamaKayma * w * 0.45f
            val firca = Brush.linearGradient(
                *duraklar.toTypedArray(),
                start = Offset(-kaymaPx, 0f),
                end = Offset(w * 2.2f - kaymaPx, h * 0.42f),
            )
            drawRoundRect(
                brush = firca,
                cornerRadius = CornerRadius(4.dp.toPx()),
            )
            val ic = 4.dp.toPx()
            drawRoundRect(
                color = dikisRenk,
                topLeft = Offset(ic, ic),
                size = Size(max(0f, w - ic * 2f), max(0f, h - ic * 2f)),
                cornerRadius = CornerRadius(2.dp.toPx()),
                style = Stroke(
                    width = 1.2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())),
                ),
            )
        }

        Text(
            text = yazi,
            style = KadifeYazi.govde.copy(
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = yaziRenk,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
        )
    }
}

/** Dikiş raylı metalik anahtar (`.sw`). Yalnızca görseldir; tıklama ve semantics satırdadır. */
@Composable
fun KadifeAnahtar(
    acik: Boolean,
    modifier: Modifier = Modifier,
) {
    val azHareket = LocalAzHareket.current
    val konum by animateFloatAsState(
        targetValue = if (acik) 1f else 0f,
        animationSpec = if (azHareket) tween(10) else spring(
            dampingRatio = 0.58f,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "anahtarKonum",
    )
    val dikisRenk by animateColorAsState(
        targetValue = if (acik) KadifeRenk.anahtarDikisAktif else KadifeRenk.anahtarDikisPasif,
        animationSpec = tween(if (azHareket) 10 else 300),
        label = "anahtarDikis",
    )
    val acikMetal = remember { Brush.sweepGradient(KadifeRenk.boncukAcikRenkleri) }
    val kapaliMetal = remember { Brush.sweepGradient(KadifeRenk.boncukKoyuRenkleri) }

    Box(
        modifier = modifier
            .size(width = 62.dp, height = 34.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val r = h * 0.5f
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(KadifeRenk.anahtarUst, KadifeRenk.anahtarAlt)),
                cornerRadius = CornerRadius(r),
            )
            // Alt hafif ışık çizgisi
            drawLine(
                color = KadifeRenk.anahtarDisIsik,
                start = Offset(r, h - 0.5.dp.toPx()),
                end = Offset(w - r, h - 0.5.dp.toPx()),
                strokeWidth = 1.dp.toPx(),
            )
            // Ortadaki dikiş izi
            drawLine(
                color = dikisRenk,
                start = Offset(10.dp.toPx(), h * 0.5f),
                end = Offset(w - 10.dp.toPx(), h * 0.5f),
                strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())),
            )
        }

        // Kayan düğme başı
        val kaymaMesafe = 28.dp
        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        x = (4.dp.toPx() + kaymaMesafe.toPx() * konum).roundToInt(),
                        y = 4.dp.roundToPx(),
                    )
                }
                .size(26.dp)
                .graphicsLayer {
                    shadowElevation = 4.dp.toPx()
                    shape = RoundedCornerShape(50)
                    clip = true
                }
                .background(if (acik) acikMetal else kapaliMetal),
        )
    }
}

/**
 * Gerçek ölçüm verisiyle rota yarışı çizimi (`drawRace`).
 * `null` henüz ölçülmedi demektir; `enIyi` belli olunca o ip gerilir, ötekiler düşer.
 */
@Composable
fun RotaYarisi(
    ilerleme: Int,
    toplam: Int,
    sonuclar: List<Int?>,
    enIyi: Int?,
    modifier: Modifier = Modifier,
) {
    val azHareket = LocalAzHareket.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val textMeasurer = rememberTextMeasurer()
    val ipYolu = remember { Path() }

    val animAktif = enIyi == null && ilerleme < toplam
    var zamanSec by remember { mutableDoubleStateOf(0.0) }
    var bitisSec by remember { mutableDoubleStateOf(-1.0) }

    LaunchedEffect(enIyi) {
        if (enIyi != null && bitisSec < 0.0) {
            bitisSec = zamanSec
        } else if (enIyi == null) {
            bitisSec = -1.0
        }
    }

    LaunchedEffect(lifecycleOwner, animAktif, enIyi, azHareket) {
        if (azHareket) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var oncekiNs = 0L
            while (true) {
                val devam = animAktif || (enIyi != null && (bitisSec < 0.0 || (zamanSec - bitisSec) < 1.6))
                if (!devam) break
                withFrameNanos { ns ->
                    if (oncekiNs != 0L) {
                        zamanSec += ((ns - oncekiNs) * 1e-9).coerceIn(0.0, 0.05)
                    }
                    oncekiNs = ns
                }
            }
        }
    }

    val satirYukDp: Dp = 14.dp
    val yukseklik = max(120f, sonuclar.size * satirYukDp.value + 16f).dp
    val erisimMetni = when {
        enIyi != null && sonuclar.getOrNull(enIyi) != null ->
            "En iyi rota ${sonuclar[enIyi]} ms"
        else -> "$ilerleme / $toplam rota deneniyor"
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(yukseklik)
            .semantics { contentDescription = erisimMetni },
    ) {
        val w = size.width
        val maxIp = w * 0.84f
        val t = zamanSec.toFloat()
        val bittiMi = enIyi != null
        val bitisGecen = if (bittiMi && bitisSec >= 0.0) (zamanSec - bitisSec).toFloat().coerceAtLeast(0f) else 0f

        for (i in sonuclar.indices) {
            val ms = sonuclar[i]
            val y = 10.dp.toPx() + i * satirYukDp.toPx()
            val kazandi = bittiMi && i == enIyi
            val dusme = if (bittiMi && !kazandi) (bitisGecen * 1.4f).coerceIn(0f, 1f) else 0f
            val u = when {
                ms != null -> 1f
                i < ilerleme -> 0.85f
                i == ilerleme && toplam > 0 -> (0.28f + 0.5f * (0.5f + 0.5f * sin(t * 3.5f + i))).coerceIn(0.15f, 0.82f)
                else -> 0.08f
            }
            val am = if (azHareket) {
                0f
            } else {
                val sakin = if (kazandi) 1f - smoothstepParca(bitisGecen * 1.6f) else 1f
                (if (kazandi) 1f else 3.2f) * sakin * (if (ms == null && i > ilerleme) 0.3f else 1f)
            }
            val ipAlpha = when {
                kazandi -> 1f
                bittiMi -> 0.55f * (1f - dusme * 0.75f)
                ms != null -> 0.65f
                i == ilerleme -> 0.8f
                else -> 0.28f
            }

            ipYolu.reset()
            val hedefX = maxIp * u
            val adim = 5.dp.toPx()
            var x = 0f
            var ilk = true
            while (x <= hedefX) {
                val v = if (maxIp > 0f) x / maxIp else 0f
                val yy = y +
                    sin(x * 0.045f + t * 5f + i * 1.7f) * am * sin(PI.toFloat() * v) +
                    dusme * dusme * 16.dp.toPx() * sin(PI.toFloat() * v)
                if (ilk) {
                    ipYolu.moveTo(x, yy)
                    ilk = false
                } else {
                    ipYolu.lineTo(x, yy)
                }
                x += adim
            }
            if (hedefX > 0f) {
                ipYolu.lineTo(hedefX, y + dusme * dusme * 16.dp.toPx() * sin(PI.toFloat() * u))
            }

            val disKalinlik = (if (kazandi) 4.5f else 3.4f).dp.toPx()
            val icKalinlik = (if (kazandi) 2.6f else 1.5f).dp.toPx()
            drawPath(
                path = ipYolu,
                color = KadifeRenk.yarisZemin.copy(alpha = ipAlpha),
                style = Stroke(width = disKalinlik, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            drawPath(
                path = ipYolu,
                color = (if (kazandi) KadifeRenk.yarisKazan else KadifeRenk.yarisIp).copy(alpha = ipAlpha),
                style = Stroke(width = icKalinlik, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )

            if (ms != null) {
                val etiket = "$ms ms"
                val etiketStil = TextStyle(
                    fontFamily = if (kazandi) KadifeYazi.albertKalin else KadifeYazi.albertOrta,
                    fontWeight = if (kazandi) FontWeight.SemiBold else FontWeight.Medium,
                    fontSize = 12.5.sp,
                    color = (if (kazandi) KadifeRenk.ink else KadifeRenk.dim).copy(alpha = ipAlpha.coerceAtLeast(0.3f)),
                )
                val layout = textMeasurer.measure(etiket, style = etiketStil, maxLines = 1)
                drawText(
                    textLayoutResult = layout,
                    topLeft = Offset(
                        x = w - layout.size.width,
                        y = y - layout.size.height * 0.5f,
                    ),
                )
            }
        }
    }
}

private fun smoothstepParca(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Çapraz desenli terakota iplik çubuğu (`.thread`). */
@Composable
fun IplikCubugu(
    oran: Float,
    sira: Int,
    modifier: Modifier = Modifier,
) {
    val azHareket = LocalAzHareket.current
    val hedef = oran.coerceIn(0f, 1f)
    val anim = remember { Animatable(if (azHareket) hedef else 0f) }

    LaunchedEffect(hedef, sira, azHareket) {
        if (azHareket) {
            anim.snapTo(hedef)
        } else {
            val gecikme = sira.coerceIn(0, 8) * 110 + 500
            anim.animateTo(
                targetValue = hedef,
                animationSpec = tween(
                    durationMillis = 1300,
                    delayMillis = gecikme,
                    easing = EasingIplik,
                ),
            )
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(RoundedCornerShape(2.dp)),
    ) {
        val w = size.width * anim.value.coerceIn(0f, 1f)
        if (w <= 0.5f) return@Canvas
        val desen = 5.dp.toPx()
        val cizgi = 3.dp.toPx()
        drawRect(color = KadifeRenk.hitKoyu, size = Size(w, size.height))
        clipRect(right = w) {
            var x = -size.height
            while (x < w + desen) {
                drawLine(
                    color = KadifeRenk.hit,
                    start = Offset(x, size.height),
                    end = Offset(x + size.height * 0.6f, 0f),
                    strokeWidth = cizgi,
                )
                x += desen
            }
        }
    }
}

/** Engelli/izinli durumu gösteren ve değişimde çözülme hareketi yapan düğüm (`.knot`). */
@Composable
fun Dugum(
    engelli: Boolean,
    modifier: Modifier = Modifier,
) {
    val azHareket = LocalAzHareket.current
    var ilkCizim by remember { mutableStateOf(true) }
    val sx = remember { Animatable(1f) }
    val sy = remember { Animatable(1f) }
    val rot = remember { Animatable(0f) }

    LaunchedEffect(engelli, azHareket) {
        if (ilkCizim) {
            ilkCizim = false
            return@LaunchedEffect
        }
        if (azHareket) {
            sx.snapTo(1f)
            sy.snapTo(1f)
            rot.snapTo(0f)
            return@LaunchedEffect
        }
        sx.snapTo(1f)
        sy.snapTo(1f)
        rot.snapTo(0f)
        coroutineScope {
            launch {
                sx.animateTo(
                    targetValue = 1f,
                    animationSpec = keyframes {
                        durationMillis = 800
                        1f at 0
                        1.9f at 280 using EasingDonen
                        0.7f at 520 using EasingDonen
                        1f at 800
                    },
                )
            }
            launch {
                sy.animateTo(
                    targetValue = 1f,
                    animationSpec = keyframes {
                        durationMillis = 800
                        1f at 0
                        0.5f at 280 using EasingDonen
                        1.4f at 520 using EasingDonen
                        1f at 800
                    },
                )
            }
            launch {
                rot.animateTo(
                    targetValue = 0f,
                    animationSpec = keyframes {
                        durationMillis = 800
                        0f at 0
                        20f at 280 using EasingDonen
                        0f at 520
                        0f at 800
                    },
                )
            }
        }
    }

    val ustRenk by animateColorAsState(
        targetValue = if (engelli) KadifeRenk.dugumEngelliUst else KadifeRenk.dugumAcikUst,
        animationSpec = tween(if (azHareket) 10 else 500),
        label = "dugumUst",
    )
    val altRenk by animateColorAsState(
        targetValue = if (engelli) KadifeRenk.dugumEngelliAlt else KadifeRenk.dugumAcikAlt,
        animationSpec = tween(if (azHareket) 10 else 500),
        label = "dugumAlt",
    )

    Canvas(
        modifier = modifier
            .size(11.dp)
            .graphicsLayer {
                scaleX = sx.value
                scaleY = sy.value
                rotationZ = rot.value
            },
    ) {
        val r = size.minDimension * 0.5f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(ustRenk, altRenk),
                center = Offset(size.width * 0.35f, size.height * 0.30f),
                radius = r * 1.35f,
            ),
            radius = r,
        )
    }
}

/** Yumuşak kuadratik Bezier eğrisiyle gecikme geçmişi grafiği (`#pg`). */
@Composable
fun GecikmeCizgisi(
    degerler: List<Float>,
    modifier: Modifier = Modifier,
) {
    val yol = remember { Path() }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp),
    ) {
        if (degerler.size < 2) return@Canvas
        val minD = degerler.minOrNull() ?: return@Canvas
        val maxD = degerler.maxOrNull() ?: return@Canvas
        val alt = minD - 2f
        val ust = maxD + 2f
        val aralik = max(ust - alt, 1f)
        val w = size.width
        val h = size.height
        val pad = 4.dp.toPx()
        val cizimH = max(h - pad * 2f, 1f)

        yol.reset()
        var px = 0f
        var py = 0f
        for (i in degerler.indices) {
            val x = w * i / (degerler.size - 1)
            val y = (h - pad) - ((degerler[i] - alt) / aralik) * cizimH
            if (i == 0) {
                yol.moveTo(x, y)
            } else {
                yol.quadraticTo(px, py, (px + x) * 0.5f, (py + y) * 0.5f)
            }
            px = x
            py = y
        }
        yol.lineTo(px, py)

        drawPath(
            path = yol,
            color = KadifeRenk.ink,
            style = Stroke(
                width = 2.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}
