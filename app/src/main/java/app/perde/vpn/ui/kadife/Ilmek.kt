package app.perde.vpn.ui.kadife

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/**
 * Bir ipin üstünde sırayla sıkışan ilmekler. Bekleyen ilmek gevşek durur, süren ilmek kıpırdar,
 * biten ilmek düğüme döner; hepsi bitince ip gerilir ve üstünden tek bir ışık geçer.
 */
@Composable
fun IlmekSirasi(adlar: List<String>, suren: Int, bitti: Boolean, modifier: Modifier = Modifier) {
    val az = LocalAzHareket.current
    val sikilik = remember(adlar.size) { List(adlar.size) { Animatable(if (bitti || it < suren) 1f else 0f) } }
    val gerginlik = remember { Animatable(if (bitti) 1f else 0f) }
    val isik = remember { Animatable(if (bitti) 1f else 0f) }

    sikilik.forEachIndexed { i, a ->
        LaunchedEffect(suren, bitti, az) {
            val hedef = if (bitti || i < suren) 1f else 0f
            if (az) a.snapTo(hedef) else a.animateTo(hedef, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow))
        }
    }
    LaunchedEffect(bitti, az) {
        val hedef = if (bitti) 1f else 0f
        if (az) {
            gerginlik.snapTo(hedef)
            isik.snapTo(hedef)
        } else {
            gerginlik.animateTo(hedef, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessLow))
            if (bitti && isik.value < 1f) isik.animateTo(1f, tween(1100, easing = LinearEasing)) else isik.snapTo(hedef)
        }
    }
    // Sonsuz hareket yalnız iş sürerken kurulur.
    val nabiz = if (bitti || az) {
        0f
    } else {
        val t by rememberInfiniteTransition(label = "ilmek").animateFloat(
            0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart), label = "nabiz",
        )
        t
    }
    val ip = remember { Path() }
    val anlatim = if (bitti) "Bitti" else "${adlar.getOrElse(suren) { "" }}, ${suren + 1}/${adlar.size}"

    Column(modifier.clearAndSetSemantics { contentDescription = anlatim; liveRegion = LiveRegionMode.Polite }) {
        Canvas(Modifier.fillMaxWidth().height(58.dp)) {
            val n = adlar.size
            val dilim = size.width / n
            val y0 = size.height * 0.68f
            val kalin = 2.4.dp.toPx()
            val bolluk = (1f - gerginlik.value) * 5.dp.toPx()

            fun yaricap(i: Int): Float {
                val kipir = if (i == suren && !bitti) 1f + 0.12f * sin(nabiz * 2f * PI.toFloat()) else 1f
                return (13f - 9.5f * sikilik[i].value).coerceAtLeast(2.5f).dp.toPx() * kipir
            }

            ip.reset()
            ip.moveTo(0f, y0)
            var x = 0f
            for (i in 0 until n) {
                val cx = dilim * (i + 0.5f)
                val r = yaricap(i)
                val bas = cx - r * 1.5f
                ip.quadraticTo((x + bas) / 2f, y0 + bolluk * (if (i % 2 == 0) 1f else -1f), bas, y0)
                ip.cubicTo(cx + r * 1.9f, y0, cx + r * 1.3f, y0 - r * 2.4f, cx, y0 - r * 2.4f)
                ip.cubicTo(cx - r * 1.3f, y0 - r * 2.4f, cx - r * 1.9f, y0, cx + r * 1.5f, y0)
                x = cx + r * 1.5f
            }
            ip.quadraticTo((x + size.width) / 2f, y0 + bolluk, size.width, y0)

            drawPath(ip, Color(0x66000000), style = Stroke(kalin * 2.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(
                ip,
                lerp(KadifeRenk.yarisIp, KadifeRenk.yarisKazan, gerginlik.value.coerceIn(0f, 1f)),
                style = Stroke(kalin, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            for (i in 0 until n) {
                val s = sikilik[i].value.coerceIn(0f, 1f)
                val suruyor = i == suren && !bitti
                if (s < 0.5f && !suruyor) continue
                val cx = dilim * (i + 0.5f)
                val r = (if (suruyor) 3.2f else 5.4f * s).dp.toPx()
                val m = Offset(cx, if (suruyor) y0 - yaricap(i) * 2.4f else y0 - 2.dp.toPx())
                val renkler = if (suruyor) {
                    listOf(KadifeRenk.dugumEngelliUst, KadifeRenk.dugumEngelliAlt)
                } else {
                    listOf(KadifeRenk.dugumAcikUst, KadifeRenk.dugumAcikAlt)
                }
                drawCircle(Brush.radialGradient(renkler, m - Offset(r * 0.3f, r * 0.3f), r * 1.4f), r, m)
            }
            if (bitti && isik.value < 1f) {
                val ix = size.width * isik.value
                val g = 46.dp.toPx()
                drawPath(
                    ip,
                    Brush.horizontalGradient(listOf(Color.Transparent, Color.White, Color.Transparent), ix - g, ix + g),
                    style = Stroke(kalin * 1.8f, cap = StrokeCap.Round),
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            adlar.forEachIndexed { i, ad ->
                Text(
                    ad,
                    style = KadifeYazi.kucuk,
                    color = if (bitti || i <= suren) KadifeRenk.ink else KadifeRenk.dim,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
