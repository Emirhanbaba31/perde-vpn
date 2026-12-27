package app.perde.vpn.ui.kadife

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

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
    val renk by animateFloatAsState(if (secili) 1f else 0f, tween(sure), label = "renk")
    val yazi by animateColorAsState(if (secili) KadifeRenk.ink else KadifeRenk.dim, tween(sure), label = "gun")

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
        Spacer(
            Modifier.fillMaxWidth().height(128.dp).padding(horizontal = 5.dp).drawWithCache {
                val w = size.width.toInt().coerceAtLeast(1)
                val tabanPx = size.height - 1.dp.toPx()
                val sade = seritDoku(w, tabanPx.toInt().coerceAtLeast(1), density, Color(0xFF4A423A), KadifeRenk.yarisIp)
                val renkli = seritDoku(w, tabanPx.toInt().coerceAtLeast(1), density, KadifeRenk.hitKoyu, KadifeRenk.hit)
                onDrawBehind {
                    if (g.oran == null) {
                        dikisIzi(tabanPx)
                    } else {
                        // Sıfır olmayan en küçük gün de görünsün.
                        val enAz = 8.dp.toPx()
                        val h = if (hedef == 0f) 2.dp.toPx() else enAz + (tabanPx - enAz) * boy.value.coerceAtLeast(0f)
                        if (renk < 1f) dokuma(sade, tabanPx, h, 1f)
                        if (renk > 0f) dokuma(renkli, tabanPx, h, renk)
                    }
                }
            },
        )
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

/**
 * Tam boy bir şerit, üst kenarı zikzak. Bir kez yazılımla dokunur, sonra yalnız resim olarak basılır: her karede
 * yüzlerce ilmek ve kesme yolu çizmek Android 14 emülatörünün ekran kartı sürücüsünü çökertiyordu.
 */
private fun seritDoku(w: Int, h: Int, yogunluk: Float, koyu: Color, acik: Color): ImageBitmap {
    val bmp = createBitmap(w, h)
    val c = Canvas(bmp)
    val boya = Paint(Paint.ANTI_ALIAS_FLAG)
    val dis = 3f * yogunluk
    val n = 5
    c.clipPath(
        Path().apply {
            moveTo(0f, h.toFloat())
            lineTo(0f, dis)
            for (k in 0 until n) {
                lineTo(w * (k + 0.5f) / n, 0f)
                lineTo(w * (k + 1f) / n, dis)
            }
            lineTo(w.toFloat(), h.toFloat())
            close()
        },
    )
    c.drawColor(koyu.toArgb())
    // Bez ayağı: her sırada çözgü bir sütun kayar.
    boya.color = acik.toArgb()
    val sutun = w / 6f
    val satir = 4f * yogunluk
    var y = 0f
    var sira = 0
    while (y < h) {
        var x = if (sira % 2 == 0) 0f else sutun
        while (x < w) {
            c.drawRect(x + sutun * 0.08f, y + satir * 0.12f, x + sutun * 0.92f, y + satir * 0.84f, boya)
            x += sutun * 2f
        }
        y += satir
        sira++
    }
    // Şerit yuvarlak dursun: kenarlar gölgede, ortası ışıkta.
    boya.shader = LinearGradient(
        0f, 0f, w.toFloat(), 0f,
        intArrayOf(0x99000000.toInt(), 0x14FFFFFF, 0x00000000, 0xB3000000.toInt()),
        floatArrayOf(0f, 0.35f, 0.6f, 1f),
        Shader.TileMode.CLAMP,
    )
    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), boya)
    return bmp.asImageBitmap()
}

/** Şeridin üst [h] pikselini tabana oturtur; uzayan şerit aşağıdan yukarı çekilmiş gibi görünür. */
private fun DrawScope.dokuma(doku: ImageBitmap, taban: Float, h: Float, alfa: Float) {
    val boy = h.roundToInt().coerceIn(1, doku.height)
    drawImage(
        doku,
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(doku.width, boy),
        dstOffset = IntOffset(0, taban.roundToInt() - boy),
        dstSize = IntSize(doku.width, boy),
        alpha = alfa,
    )
}
