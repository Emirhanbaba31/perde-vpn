package app.perde.vpn.ui.kadife

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

private class KurdeleAnim {
    var side: Int = 0
    var fromSide: Int = 0
    var flipStartSec: Double = -9.0
    val dinlenme = Dinlenme()
    var nowSec: Double = 0.0
    var pullPx: Float = 0f
    var velPx: Float = 0f
    var amp: Float = 0.35f
    var hold: Boolean = false
    val uyanSinyal = Channel<Unit>(Channel.CONFLATED)
    val tick = mutableLongStateOf(0L)
}

/**
 * `drawRib` birebir Compose taşıması: dalgalanan, ters yüz olan, çentikli uçlu ve
 * dikişli saten kurdele. Dokunma (onDokun) ile sürükleme (onCek/onBirak) çakışmaz.
 */
@Composable
fun Kurdele(
    koyu: Boolean,
    yazi: String,
    ipucu: String,
    onDokun: () -> Unit,
    onCek: (Float) -> Unit,
    onBirak: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val azHareket = LocalAzHareket.current
    val yogunluk = LocalDensity.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val esikPx = remember(yogunluk) { with(yogunluk) { 45.dp.toPx() } }
    val dokunmaPayPx = remember(yogunluk) { with(yogunluk) { 6.dp.toPx() } }
    val maxCekPx = remember(yogunluk) { with(yogunluk) { 90.dp.toPx() } }

    val anim = remember {
        KurdeleAnim().apply {
            side = if (koyu) 1 else 0
            fromSide = side
            amp = if (azHareket) 0f else 0.35f
        }
    }

    val koyuGuncel by rememberUpdatedState(koyu)
    val onDokunGuncel by rememberUpdatedState(onDokun)
    val onCekGuncel by rememberUpdatedState(onCek)
    val onBirakGuncel by rememberUpdatedState(onBirak)

    LaunchedEffect(koyu, azHareket) {
        val hedef = if (koyu) 1 else 0
        if (anim.side != hedef) {
            anim.fromSide = anim.side
            anim.side = hedef
            anim.flipStartSec = anim.nowSec
            anim.amp = if (azHareket) 0f else 1.5f
            anim.tick.longValue++
            anim.uyanSinyal.trySend(Unit)
        }
    }

    LaunchedEffect(lifecycleOwner, azHareket) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var sonCizimNs = 0L
            while (true) {
                val hareketli = anim.hold ||
                    anim.amp > 0.4f ||
                    abs(anim.pullPx) > 0.25f ||
                    abs(anim.velPx) > 0.1f ||
                    (!azHareket && (anim.nowSec - anim.flipStartSec) < 1.3)
                if (sonCizimNs != 0L && !hareketli) {
                    if (azHareket || (anim.dinlenme.durdu && anim.amp < 0.01f)) {
                        anim.uyanSinyal.receive()
                        sonCizimNs = 0L
                    } else {
                        withTimeoutOrNull(30L) { anim.uyanSinyal.receive() }
                    }
                }
                withFrameNanos { simdiNs ->
                    // Dinlenirken saat de durur; uyanınca dönüş animasyonu atlanmasın.
                    val dt = if (sonCizimNs == 0L) 0.016 else ((simdiNs - sonCizimNs) * 1e-9).coerceIn(0.0, 0.1)
                    anim.nowSec += dt
                    anim.dinlenme.adim(dt.toFloat(), hareketli || sonCizimNs == 0L)
                    val targetAmp = if (azHareket) 0f else 0.35f * anim.dinlenme.hiz
                    anim.amp += (targetAmp - anim.amp) * 0.03f
                    val springForce = if (anim.hold) 0f else (0f - anim.pullPx) * 0.13f
                    anim.velPx += springForce
                    anim.velPx *= 0.84f
                    if (!anim.hold) anim.pullPx += anim.velPx
                    sonCizimNs = simdiNs
                    anim.tick.longValue++
                }
            }
        }
    }

    val baslikRenk by animateColorAsState(
        targetValue = if (koyu) KadifeRenk.ink else KadifeRenk.koyuYazi,
        animationSpec = tween(
            durationMillis = if (azHareket) 10 else 500,
            delayMillis = if (azHareket) 0 else 250,
        ),
        label = "kurdeleYazi",
    )
    val ipucuRenk by animateColorAsState(
        targetValue = if (koyu) KadifeRenk.kurdeleIpucuKoyu else KadifeRenk.kurdeleIpucuAcik,
        animationSpec = tween(
            durationMillis = if (azHareket) 10 else 500,
            delayMillis = if (azHareket) 0 else 250,
        ),
        label = "kurdeleIpucu",
    )

    val dilimSayisi = if (azHareket) 60 else 114
    val ptsX = remember(dilimSayisi) { FloatArray(dilimSayisi + 1) }
    val ptsY = remember(dilimSayisi) { FloatArray(dilimSayisi + 1) }
    val ptsH = remember(dilimSayisi) { FloatArray(dilimSayisi + 1) }
    val ptsK = remember(dilimSayisi) { FloatArray(dilimSayisi + 1) }
    val ptsSide = remember(dilimSayisi) { IntArray(dilimSayisi + 1) }
    val golgeYolu = remember { Path() }
    val centikYolu = remember { Path() }
    val satenPaint = remember { android.graphics.Paint() }
    val dikisPaint = remember { android.graphics.Paint() }
    val satenPos = remember { floatArrayOf(0.00f, 0.12f, 0.60f, 1.00f) }
    val satenRenkler = remember { IntArray(4) }

    val erisimMetni = if (ipucu.isNotBlank()) "$yazi, $ipucu" else yazi

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(68.dp)
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = erisimMetni
                onClick {
                    onDokunGuncel()
                    true
                }
            }
            .pointerInput(esikPx, dokunmaPayPx, maxCekPx) {
                awaitEachGesture {
                    val ilk = awaitFirstDown(requireUnconsumed = false)
                    val baslangicKoyu = koyuGuncel
                    var toplamDy = 0f
                    var cekmeBasladi = false
                    var tamamlandi = false

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == ilk.id } ?: break
                        if (!change.pressed) {
                            tamamlandi = true
                            break
                        }
                        val deltaY = change.positionChange().y
                        if (deltaY != 0f) {
                            toplamDy = (toplamDy + deltaY).coerceIn(-maxCekPx, maxCekPx)
                            if (abs(toplamDy) >= dokunmaPayPx) {
                                cekmeBasladi = true
                                change.consume()
                                anim.hold = true
                                anim.pullPx = toplamDy * 0.62f
                                anim.amp = 0.8f
                                anim.uyanSinyal.trySend(Unit)
                                if (koyuGuncel == baslangicKoyu) {
                                    val ilerleme = if (baslangicKoyu) {
                                        (-toplamDy / esikPx).coerceIn(0f, 1f)
                                    } else {
                                        (toplamDy / esikPx).coerceIn(0f, 1f)
                                    }
                                    onCekGuncel(ilerleme)
                                }
                            }
                        }
                    }

                    anim.hold = false
                    anim.uyanSinyal.trySend(Unit)
                    if (!cekmeBasladi && tamamlandi) {
                        onDokunGuncel()
                    } else if (cekmeBasladi) {
                        val asildi = tamamlandi && koyuGuncel == baslangicKoyu && if (baslangicKoyu) {
                            toplamDy < -esikPx
                        } else {
                            toplamDy > esikPx
                        }
                        onBirakGuncel(asildi)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val dar = maxWidth < 332.dp
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .requiredHeight(120.dp)
                .graphicsLayer {
                    // Çentik DstOut maskesi yalnızca kurdeleyi keser, arka kumaşa dokunmaz.
                    compositingStrategy = CompositingStrategy.Offscreen
                },
        ) {
            anim.tick.longValue
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@Canvas

            val t = anim.nowSec.toFloat()
            val cy = h * 0.5f
            val yariH = 34.dp.toPx()
            val dilimGen = w / dilimSayisi
            val pFlip = ((anim.nowSec - anim.flipStartSec) / 1.15).toFloat()
            val pullDp = anim.pullPx / density
            val amp = if (azHareket) 0f else anim.amp
            val piF = PI.toFloat()

            for (i in 0..dilimSayisi) {
                val u = i.toFloat() / dilimSayisi
                val ed = min(1f, min(u, 1f - u) * 7f)
                val dalga = (
                    sin(u * 7.2f - t * 1.5f) * 2.6f.dp.toPx() +
                        sin(u * 13f - t * 2.3f + 1f) * 1.1f.dp.toPx()
                    ) * amp * ed
                val y = cy + dalga + anim.pullPx * sin(piF * u) * 0.5f

                val f = if (azHareket) 1f else smoothstepKurdele((pFlip * 1.55f - u) * 1.9f)
                val k = cos(f * piF)
                val absK = abs(k)
                ptsX[i] = u * w
                ptsY[i] = y
                ptsH[i] = yariH * max(0.05f, absK)
                ptsK[i] = absK
                ptsSide[i] = if (k >= 0f) anim.fromSide else anim.side
            }

            // Kurdele altı yumuşak gölge
            val gUst = 9.dp.toPx()
            val gAlt = 11.dp.toPx()
            golgeYolu.reset()
            for (i in 0..dilimSayisi) {
                val x = ptsX[i]
                val y = ptsY[i] - ptsH[i] + gUst
                if (i == 0) golgeYolu.moveTo(x, y) else golgeYolu.lineTo(x, y)
            }
            for (i in dilimSayisi downTo 0) {
                golgeYolu.lineTo(ptsX[i], ptsY[i] + ptsH[i] + gAlt)
            }
            golgeYolu.close()
            drawPath(path = golgeYolu, color = Color(0x88000000))

            // Dikey saten dilimleri + dikişler
            val dikisUstOffset = 6.dp.toPx()
            val dikisAltOffset = 7.dp.toPx()
            val dikisKalinlik = 1.3.dp.toPx()
            val ortme = 0.7f

            drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas
                for (i in 0 until dilimSayisi) {
                    val u = i.toFloat() / dilimSayisi
                    val x = ptsX[i]
                    val y = ptsY[i]
                    val hh = ptsH[i]
                    val absK = ptsK[i]
                    val side = ptsSide[i]
                    val sl = (ptsY[i + 1] - y) / max(dilimGen, 0.001f)

                    var l = 0.5f + 0.5f * sin(u * 9.5f + sl * 5f + t * 0.35f + pullDp * 0.02f)
                    val glint = (0.5f + 0.5f * sin(u * 23f - t * 0.6f + sl * 9f)).pow(6f)
                    l = l.pow(2.2f) * 0.62f + 0.30f + 0.22f * glint
                    l += (1f - absK) * 0.35f - sl * 0.55f
                    l = l.coerceIn(0f, 1f)

                    satenRenkler[0] = satenRenkInt(side, (l * 0.82f).coerceIn(0f, 1f))
                    satenRenkler[1] = satenRenkInt(side, (l * 1.06f).coerceIn(0f, 1f))
                    satenRenkler[2] = satenRenkInt(side, l)
                    satenRenkler[3] = satenRenkInt(side, (l * 0.60f).coerceIn(0f, 1f))
                    val ww = dilimGen + ortme

                    satenPaint.shader = android.graphics.LinearGradient(
                        x, y - hh, x, y + hh,
                        satenRenkler, satenPos,
                        android.graphics.Shader.TileMode.CLAMP,
                    )
                    nc.drawRect(x, y - hh, x + ww, y + hh, satenPaint)

                    if (i % 3 != 2 && i > 5 && i < dilimSayisi - 6 && absK > 0.35f) {
                        dikisPaint.color = if (side == 1) 0x88B8AB9A.toInt() else 0xAA7D705D.toInt()
                        val ustY = y - hh + dikisUstOffset * absK
                        val altY = y + hh - dikisAltOffset * absK
                        nc.drawRect(x, ustY, x + ww, ustY + dikisKalinlik, dikisPaint)
                        nc.drawRect(x, altY, x + ww, altY + dikisKalinlik, dikisPaint)
                    }
                }
                satenPaint.shader = null
            }

            // İki uçtaki V çentik kesimleri
            val disPay = 2.dp.toPx()
            val centikDerin = 16.dp.toPx()
            val ustPay = 1.dp.toPx()
            val altPay = 13.dp.toPx()

            centikYolu.reset()
            centikYolu.moveTo(ptsX[0] - disPay, ptsY[0] - ptsH[0] - ustPay)
            centikYolu.lineTo(ptsX[0] + centikDerin, ptsY[0])
            centikYolu.lineTo(ptsX[0] - disPay, ptsY[0] + ptsH[0] + altPay)
            centikYolu.close()
            drawPath(path = centikYolu, color = Color.Black, blendMode = BlendMode.DstOut)

            val son = dilimSayisi
            centikYolu.reset()
            centikYolu.moveTo(ptsX[son] + disPay, ptsY[son] - ptsH[son] - ustPay)
            centikYolu.lineTo(ptsX[son] - centikDerin, ptsY[son])
            centikYolu.lineTo(ptsX[son] + disPay, ptsY[son] + ptsH[son] + altPay)
            centikYolu.close()
            drawPath(path = centikYolu, color = Color.Black, blendMode = BlendMode.DstOut)
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (dar) 32.dp else 40.dp)
                .graphicsLayer {
                    anim.tick.longValue
                    translationY = anim.pullPx * 0.5f
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = yazi,
                style = KadifeYazi.kurdele.copy(
                    color = baslikRenk,
                    fontSize = if (dar) 23.sp else KadifeYazi.kurdele.fontSize,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (ipucu.isNotEmpty()) {
                Text(
                    text = ipucu,
                    style = TextStyle(
                        fontFamily = KadifeYazi.albertOrta,
                        fontWeight = FontWeight.Medium,
                        fontSize = if (dar) 13.sp else 14.sp,
                        color = ipucuRenk,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun smoothstepKurdele(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun satenRenkInt(side: Int, v: Float): Int {
    val r: Int
    val g: Int
    val b: Int
    if (side == 1) {
        r = (26f + (92f - 26f) * v).toInt().coerceIn(0, 255)
        g = (22f + (81f - 22f) * v).toInt().coerceIn(0, 255)
        b = (21f + (75f - 21f) * v).toInt().coerceIn(0, 255)
    } else {
        r = (176f + (255f - 176f) * v).toInt().coerceIn(0, 255)
        g = (163f + (252f - 163f) * v).toInt().coerceIn(0, 255)
        b = (145f + (245f - 145f) * v).toInt().coerceIn(0, 255)
    }
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}
