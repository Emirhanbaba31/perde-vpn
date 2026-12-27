package app.perde.vpn.ui.kadife

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** [oran] null ise o gün için kayıt yok; yalnız dikiş izi çizilir. */
data class HaftaSeridi(val etiket: String, val anlatim: String, val oran: Float?)

/** Yedi dikey dokuma şerit. Seçili gün renkli iplikle dokunur, üst kenarlar kumaş örneği gibi zikzaktır. */
@Composable
fun HaftaDokumasi(gunler: List<HaftaSeridi>, secili: Int, onSec: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        gunler.forEachIndexed { i, g ->
            Serit(g, i, i == secili, { onSec(i) }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Serit(g: HaftaSeridi, sira: Int, secili: Boolean, onSec: () -> Unit, modifier: Modifier) {
    val az = LocalAzHareket.current
    val hedef = g.oran?.coerceIn(0f, 1f) ?: 0f
    val boy = remember { Animatable(if (az) hedef else 0f) }
    LaunchedEffect(hedef, az) {
        if (az) {
            boy.snapTo(hedef)
        } else {
            // İlk çizimde soldan sağa dokunur; sonraki değişimler hemen uzar.
            if (boy.value == 0f) delay(350L + sira * 70L)
            boy.animateTo(hedef, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessLow))
        }
    }
    val sure = if (az) 1 else 260
    val koyu by animateColorAsState(if (secili) KadifeRenk.hitKoyu else Color(0xFF4A423A), tween(sure), label = "atki")
    val acik by animateColorAsState(if (secili) KadifeRenk.hit else KadifeRenk.yarisIp, tween(sure), label = "cozgu")
    val yazi by animateColorAsState(if (secili) KadifeRenk.ink else KadifeRenk.dim, tween(sure), label = "gun")
    val yol = remember { Path() }

    Column(
        modifier
            .selectable(
                selected = secili,
                enabled = g.oran != null,
                role = Role.Tab,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onSec,
            )
            .semantics(mergeDescendants = true) { contentDescription = g.anlatim },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.fillMaxWidth().height(128.dp).padding(horizontal = 5.dp)) {
            val taban = size.height - 1.dp.toPx()
            if (g.oran == null) {
                dikisIzi(taban)
            } else {
                // Sıfır olmayan en küçük gün de görünsün.
                val h = if (hedef == 0f) 2.dp.toPx() else 8.dp.toPx() + (taban - 8.dp.toPx()) * boy.value.coerceAtLeast(0f)
                dokuma(yol, taban, h.coerceAtMost(taban), koyu, acik)
            }
        }
        Text(
            g.etiket,
            style = KadifeYazi.kucuk,
            color = yazi,
            maxLines = 1,
            modifier = Modifier.padding(top = 8.dp, bottom = 10.dp).clearAndSetSemantics { },
        )
    }
}

private fun DrawScope.dikisIzi(taban: Float) {
    drawLine(
        KadifeRenk.anahtarDikisPasif,
        Offset(0f, taban),
        Offset(size.width, taban),
        1.4.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
    )
}

private fun DrawScope.dokuma(yol: Path, taban: Float, h: Float, koyu: Color, acik: Color) {
    val w = size.width
    val tepe = taban - h
    val dis = minOf(3.dp.toPx(), h * 0.5f)
    yol.reset()
    yol.moveTo(0f, taban)
    yol.lineTo(0f, tepe + dis)
    val n = 5
    for (k in 0 until n) {
        yol.lineTo(w * (k + 0.5f) / n, tepe)
        yol.lineTo(w * (k + 1f) / n, tepe + dis)
    }
    yol.lineTo(w, taban)
    yol.close()
    clipPath(yol) {
        drawRect(koyu, Offset(0f, tepe), Size(w, h))
        // Bez ayağı: her sırada çözgü bir sütun kayar.
        val sutun = w / 6f
        val satir = 4.dp.toPx()
        var y = taban - satir
        var r = 0
        while (y > tepe - satir) {
            var x = if (r % 2 == 0) 0f else sutun
            while (x < w) {
                drawRect(acik, Offset(x + sutun * 0.08f, y + satir * 0.12f), Size(sutun * 0.84f, satir * 0.72f))
                x += sutun * 2f
            }
            y -= satir
            r++
        }
        // Şerit yuvarlak dursun: kenarlar gölgede, ortası ışıkta.
        drawRect(
            Brush.horizontalGradient(
                0f to Color(0x99000000), 0.35f to Color(0x14FFFFFF), 0.6f to Color.Transparent, 1f to Color(0xB3000000),
            ),
            Offset(0f, tepe),
            Size(w, h),
        )
    }
    if (h > 14.dp.toPx()) {
        drawLine(
            Color(0x66000000), Offset(w * 0.5f, tepe + dis * 2), Offset(w * 0.5f, taban),
            Stroke.HairlineWidth, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())),
        )
    }
}
