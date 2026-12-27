package app.perde.vpn.ui.kadife

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private const val MAX_HITS = 10
private const val MAX_ADIM_SN = 0.12f
private const val HIT_LIFETIME = 1.75f
private const val IDLE_INTERVAL_NS = 50_000_000L // 20 fps when settled
private const val MAX_SHADER_PX_PER_DP = 1.5f

internal class Yay(var v: Float) {
    var t: Float = v
    var vel: Float = 0f

    fun kritikAdim(omega: Float, dt: Float): Boolean {
        val x = v - t
        val e = exp(-omega * dt)
        val c1 = x
        val c2 = vel + omega * x
        v = t + (c1 + c2 * dt) * e
        vel = (c2 - omega * (c1 + c2 * dt)) * e
        if (abs(v - t) < 0.00025f && abs(vel) < 0.00025f) {
            v = t
            vel = 0f
            return false
        }
        return true
    }

    fun ataletAdim(omega: Float, zeta: Float, dt: Float): Boolean {
        val sub = max(1, ceil(dt / 0.016f).toInt())
        val h = dt / sub
        for (i in 0 until sub) {
            val disp = t - v
            val acc = omega * omega * disp - 2f * zeta * omega * vel
            vel += acc * h
            v += vel * h
        }
        if (abs(v - t) < 0.00025f && abs(vel) < 0.00025f) {
            v = t
            vel = 0f
            return false
        }
        return true
    }

    fun mesgulMu(esik: Float = 0.001f): Boolean = abs(v - t) > esik || abs(vel) > 0.0005f
}

internal class Darbe(
    var x: Float = 0.5f,
    var y: Float = 0.5f,
    var age: Float = 99f,
    var power: Float = 0f,
    var type: Float = 0f,
    var seed: Float = 0f,
)

/**
 * `kumas.js` içindeki analitik yay fiziği ve darbe halka tamponunun Compose karşılığı.
 * Her karede yalnızca `kareTick` güncellenir; recomposition yerine draw fazı tetiklenir.
 */
class KumasState {
    internal val cover = Yay(0f)
    internal val coverLag = Yay(0f)
    internal val calm = Yay(0f)
    internal val lightX = Yay(0.18f)
    internal val lightY = Yay(0.10f)
    internal val camX = Yay(0f)
    internal val camY = Yay(0f)
    internal val camZoom = Yay(1f)
    internal val camTilt = Yay(0f)
    internal val pressX = Yay(0.5f)
    internal val pressY = Yay(0.5f)
    internal val pressStr = Yay(0f)
    internal val tintR = Yay(KadifeRenk.darbeTintR)
    internal val tintG = Yay(KadifeRenk.darbeTintG)
    internal val tintB = Yay(KadifeRenk.darbeTintB)

    internal val hits = Array(MAX_HITS) { Darbe() }
    private var hitCursor = 0
    internal val hitAData = FloatArray(MAX_HITS * 4)
    internal val hitBData = FloatArray(MAX_HITS * 4)

    internal var time: Float = 0f
    internal var activeHits: Int = 0
    internal var reduced: Float = 0f
    internal var uyan: Boolean = true
    private var akisUyan: Boolean = true
    private val dinlenme = Dinlenme()
    internal val uyanSinyal = Channel<Unit>(Channel.CONFLATED)
    internal val kareTick = mutableLongStateOf(0L)

    fun hedef(cover: Float, calm: Float, x: Float, y: Float, zoom: Float, tilt: Float) {
        if (cover.isFinite()) this.cover.t = cover.coerceIn(0f, 1f)
        if (calm.isFinite()) this.calm.t = calm.coerceIn(0f, 1f)
        if (x.isFinite()) this.camX.t = x.coerceIn(-1.5f, 1.5f)
        if (y.isFinite()) this.camY.t = y.coerceIn(-1.5f, 1.5f)
        if (zoom.isFinite()) this.camZoom.t = zoom.coerceIn(0.65f, 1.85f)
        if (tilt.isFinite()) this.camTilt.t = tilt.coerceIn(-1.5f, 1.5f)
        akisUyan = true
        uyan = true
        uyanSinyal.trySend(Unit)
    }

    /** Işık kayması kumaşı yeniden aydınlatır ama dalgalanmayı uyandırmaz; elde tutulan telefon pili yemesin. */
    fun isik(x: Float, y: Float) {
        if (x.isFinite()) lightX.t = x.coerceIn(-0.5f, 1.5f)
        if (y.isFinite()) lightY.t = y.coerceIn(-0.5f, 1.5f)
        uyan = true
        uyanSinyal.trySend(Unit)
    }

    fun darbe(x: Float, y: Float, guc: Float = 1f) {
        val slot = hits[hitCursor]
        hitCursor = (hitCursor + 1) % MAX_HITS
        slot.x = if (x.isFinite()) x.coerceIn(0f, 1f) else 0.5f
        slot.y = if (y.isFinite()) y.coerceIn(0f, 1f) else 0.5f
        slot.age = 0f
        slot.power = if (guc.isFinite()) guc.coerceIn(0f, 2.5f) else 1f
        slot.type = 0f
        slot.seed = Random.nextFloat()
        activeHits = sayAktifDarbe()
        akisUyan = true
        uyan = true
        uyanSinyal.trySend(Unit)
    }

    fun bas(x: Float, y: Float, acik: Boolean) {
        if (acik) {
            val tx = if (x.isFinite()) x.coerceIn(0f, 1f) else 0.5f
            val ty = if (y.isFinite()) y.coerceIn(0f, 1f) else 0.5f
            pressX.t = tx
            pressY.t = ty
            if (pressStr.v < 0.02f) {
                pressX.v = tx
                pressY.v = ty
                pressX.vel = 0f
                pressY.vel = 0f
            }
            pressStr.t = 1f
        } else {
            pressStr.t = 0f
        }
        akisUyan = true
        uyan = true
        uyanSinyal.trySend(Unit)
    }

    private fun sayAktifDarbe(): Int {
        var c = 0
        for (i in 0 until MAX_HITS) {
            val h = hits[i]
            if (h.power > 0.001f && h.age < HIT_LIFETIME) c++
        }
        return c
    }

    /** Işık yayları dışında hareket var mı? */
    private fun akisMesgul(): Boolean =
        akisUyan ||
            activeHits > 0 ||
            pressStr.v > 0.002f || pressStr.t > 0.002f ||
            cover.mesgulMu(0.0005f) ||
            coverLag.mesgulMu(0.0005f) ||
            tintR.mesgulMu() || tintG.mesgulMu() || tintB.mesgulMu() ||
            camX.mesgulMu() || camY.mesgulMu() ||
            camZoom.mesgulMu() || camTilt.mesgulMu() ||
            calm.mesgulMu()

    internal fun mesgulMu(): Boolean = uyan || akisMesgul() || lightX.mesgulMu() || lightY.mesgulMu()

    /** Kumaş durdu: yeni bir hareket gelene kadar kare çizilmez. */
    internal val dinleniyor: Boolean
        get() = !mesgulMu() && (reduced > 0.5f || dinlenme.durdu)

    internal fun adim(dtHam: Float, azHareket: Boolean) {
        // Yavaş cihazda da saat gerçek süreyle yürüsün; yoksa sahne geç oturur ve geç dinlenir.
        val dt = dtHam.coerceIn(0f, MAX_ADIM_SN)
        val r = if (azHareket) 1f else 0f
        reduced = r
        dinlenme.adim(dtHam.coerceIn(0f, 0.5f), akisMesgul())
        uyan = false
        akisUyan = false

        if (r > 0.5f) {
            cover.kritikAdim(12.0f, dt)
            coverLag.t = cover.v
            coverLag.kritikAdim(14.0f, dt)
        } else {
            cover.kritikAdim(4.6f, dt)
            coverLag.t = cover.v
            coverLag.ataletAdim(6.2f, 0.72f, dt)
        }

        tintR.kritikAdim(7.0f, dt)
        tintG.kritikAdim(7.0f, dt)
        tintB.kritikAdim(7.0f, dt)
        lightX.kritikAdim(6.0f, dt)
        lightY.kritikAdim(6.0f, dt)
        camX.kritikAdim(6.5f, dt)
        camY.kritikAdim(6.5f, dt)
        camZoom.kritikAdim(6.5f, dt)
        camTilt.kritikAdim(6.5f, dt)
        calm.kritikAdim(4.0f, dt)

        pressX.kritikAdim(18.0f, dt)
        pressY.kritikAdim(18.0f, dt)
        pressStr.kritikAdim(15.0f, dt)

        var aktif = 0
        for (i in 0 until MAX_HITS) {
            val h = hits[i]
            if (h.power > 0.001f && h.age < HIT_LIFETIME) {
                h.age += dt
                if (h.age < HIT_LIFETIME) {
                    aktif++
                } else {
                    h.power = 0f
                }
            }
            val o = i * 4
            hitAData[o] = h.x
            hitAData[o + 1] = h.y
            hitAData[o + 2] = h.age
            hitAData[o + 3] = h.power
            hitBData[o] = h.type
            hitBData[o + 1] = h.seed
            hitBData[o + 2] = 0f
            hitBData[o + 3] = 0f
        }
        activeHits = aktif

        if (r < 0.5f) {
            time += dt * dinlenme.hiz
        }
        kareTick.longValue++
    }
}

@Composable
fun rememberKumasState(): KumasState = remember { KumasState() }

@Composable
fun Kumas(
    state: KumasState,
    modifier: Modifier = Modifier,
    azHareket: Boolean = false,
) {
    val etkinAzHareket = azHareket || LocalAzHareket.current
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(lifecycleOwner, state, etkinAzHareket) {
        state.adim(0.016f, etkinAzHareket)
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var sonCizimNs = 0L
            while (true) {
                if (sonCizimNs != 0L) {
                    if (state.dinleniyor) {
                        state.uyanSinyal.receive()
                        sonCizimNs = 0L
                    } else if (!state.mesgulMu()) {
                        withTimeoutOrNull(IDLE_INTERVAL_NS / 1_000_000L) {
                            state.uyanSinyal.receive()
                        }
                    }
                }
                withFrameNanos { simdiNs ->
                    val gecenNs = if (sonCizimNs == 0L) 16_000_000L else (simdiNs - sonCizimNs)
                    val dt = (gecenNs * 1e-9f).coerceAtLeast(0.001f)
                    state.adim(dt, etkinAzHareket)
                    sonCizimNs = simdiNs
                }
            }
        }
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        KumasAgsl(state = state, modifier = modifier)
    } else {
        KumasYedek(state = state, modifier = modifier)
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun KumasAgsl(
    state: KumasState,
    modifier: Modifier = Modifier,
) {
    val shader = remember { RuntimeShader(KUMAS_AGSL) }
    val paint = remember { Paint().apply { this.shader = shader } }
    val density = LocalDensity.current.density
    // Yüksek yoğunluklu ekranlarda gölgelendiriciyi 1.5 px/dp offscreen katmanında çalıştırır.
    val olcek = if (density > MAX_SHADER_PX_PER_DP) MAX_SHADER_PX_PER_DP / density else 1f

    BoxWithConstraints(
        modifier = modifier.clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        val icModifier = if (olcek < 0.999f) {
            Modifier
                .size(maxWidth * olcek, maxHeight * olcek)
                .graphicsLayer {
                    scaleX = 1f / olcek
                    scaleY = 1f / olcek
                    transformOrigin = TransformOrigin.Center
                    compositingStrategy = CompositingStrategy.Offscreen
                }
        } else {
            Modifier.fillMaxSize()
        }

        Canvas(modifier = icModifier) {
            // Recomposition olmadan sadece draw fazını tetikler.
            state.kareTick.longValue

            val w = max(size.width, 1f)
            val h = max(size.height, 1f)
            val coverVel = (state.cover.v - state.coverLag.v).coerceIn(-0.45f, 0.45f)

            shader.setFloatUniform("uState0", state.time, state.cover.v, state.coverLag.v, coverVel)
            shader.setFloatUniform("uState1", state.calm.v, state.reduced, 0f, 0f)
            shader.setFloatUniform("uState2", w, h, state.lightX.v, state.lightY.v)
            shader.setFloatUniform("uTint", state.tintR.v, state.tintG.v, state.tintB.v)
            shader.setFloatUniform("uCamera", state.camX.v, state.camY.v, state.camZoom.v, state.camTilt.v)
            shader.setFloatUniform("uPress", state.pressX.v, state.pressY.v, state.pressStr.v)
            shader.setFloatUniform("uHitA", state.hitAData)
            shader.setFloatUniform("uHitB", state.hitBData)

            drawIntoCanvas { canvas ->
                paint.shader = shader
                canvas.nativeCanvas.drawRect(0f, 0f, w, h, paint)
            }
        }
    }
}

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun foldRidge(phase: Float, sharp: Float): Float {
    val s = sin(phase)
    return 1f - sqrt(s * s + sharp)
}

private fun hemOrani(
    sx: Float,
    aspect: Float,
    state: KumasState,
): Float {
    val coverLag = state.coverLag.v
    val coverVel = (state.cover.v - coverLag).coerceIn(-0.45f, 0.45f)
    val motionAmt = (1f - state.calm.v * 0.72f) * (1f - state.reduced)
    val hemBase = 0.14f + (1.09f - 0.14f) * coverLag.coerceIn(0f, 1.05f)
    val gather = 1f - coverLag.coerceIn(0f, 1f)
    val splay = 1.24f + (0.84f - 1.24f) * hemBase.coerceIn(0f, 1f)
    val freqM = 0.95f + (1.32f - 0.95f) * gather
    val sway = sin(state.time * 0.52f) * 0.011f * motionAmt
    val zoom = state.camZoom.v.coerceIn(0.65f, 1.85f)
    val tiltScale = 1f + state.camTilt.v * (hemBase - 0.5f) * 0.16f
    val mx = (sx - 0.5f) * aspect
    val fx = ((mx - state.camX.v * 0.22f) / zoom) * tiltScale

    val p1 = fx * splay * freqM * 11.4f + 0.52f + sway * (0.45f + 0.55f * hemBase)
    val p2 = fx * splay * freqM * 18.7f - 1.15f - sway * 0.65f
    val w1 = foldRidge(p1, 0.068f) - 0.34f
    val w2 = foldRidge(p2, 0.088f) - 0.32f
    val amp = 0.022f * (1f + 0.45f * gather)
    val bow = -coverVel * 0.042f * cos((fx * 0.9f).coerceIn(-1.5f, 1.5f)) * (1f - state.reduced)
    return hemBase + (w1 * 0.72f + w2 * 0.28f) * amp + bow
}

/** API 26-32 yedeği: aynı etek dalgası ve koyu kadife paletiyle dikey kıvrım şeritleri. */
@Composable
private fun KumasYedek(
    state: KumasState,
    modifier: Modifier = Modifier,
) {
    val etekYolu = remember { Path() }
    val dikisYolu = remember { Path() }

    Box(modifier = modifier.clipToBounds()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            state.kareTick.longValue
            val w = max(size.width, 1f)
            val h = max(size.height, 1f)
            val minSide = max(min(w, h), 1f)
            val aspect = w / minSide
            val serit = 48
            val sw = w / serit

            // OLED zemin boşluğu
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF0A0908), Color(0xFF020202)),
                ),
            )

            val motionAmt = (1f - state.calm.v * 0.72f) * (1f - state.reduced)
            val sway = sin(state.time * 0.52f) * 0.011f * motionAmt
            val gather = 1f - state.coverLag.v.coerceIn(0f, 1f)
            val freqM = 0.95f + (1.32f - 0.95f) * gather
            val zoom = state.camZoom.v.coerceIn(0.65f, 1.85f)
            val isikX = state.lightX.v.coerceIn(0f, 1f)

            etekYolu.reset()
            dikisYolu.reset()

            for (i in 0 until serit) {
                val sx = (i + 0.5f) / serit
                val hemPx = (hemOrani(sx, aspect, state) * h).coerceIn(0f, h * 1.15f)
                val mx = (sx - 0.5f) * aspect
                val fx = (mx - state.camX.v * 0.22f) / zoom
                val p1 = fx * freqM * 11.4f + 0.52f + sway * 0.8f
                val p2 = fx * freqM * 18.7f - 1.15f - sway * 0.65f
                val f1 = foldRidge(p1, 0.06f)
                val f2 = foldRidge(p2, 0.08f)
                val ridge = (f1 * 0.72f + f2 * 0.28f).coerceIn(0f, 1f)
                val isikMesafe = abs(sx - isikX)
                val key = (1f - isikMesafe * 0.85f).coerceIn(0.25f, 1f)
                val parlak = (0.14f + ridge * 0.86f) * key

                val ustRenk = yedekKumasRengi(parlak * 0.85f)
                val ortaRenk = yedekKumasRengi(parlak * 1.05f)
                val etekRenk = yedekKumasRengi(parlak * 0.65f)

                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to ustRenk,
                        0.45f to ortaRenk,
                        1.0f to etekRenk,
                        startY = 0f,
                        endY = max(hemPx, 1f),
                    ),
                    topLeft = Offset(i * sw, 0f),
                    size = Size(sw + 1f, hemPx),
                )

                val xSol = i * sw
                val yEtek = (hemOrani(i.toFloat() / serit, aspect, state) * h).coerceIn(0f, h * 1.15f)
                if (i == 0) {
                    etekYolu.moveTo(xSol, yEtek)
                    dikisYolu.moveTo(xSol, yEtek - 10.dp.toPx())
                } else {
                    etekYolu.lineTo(xSol, yEtek)
                    dikisYolu.lineTo(xSol, yEtek - 10.dp.toPx())
                }
            }

            val sonY = (hemOrani(1f, aspect, state) * h).coerceIn(0f, h * 1.15f)
            etekYolu.lineTo(w, sonY)
            dikisYolu.lineTo(w, sonY - 10.dp.toPx())

            // Etek altı yumuşak gölge + ince dikiş çizgisi
            drawPath(
                path = etekYolu,
                color = Color(0x99000000),
                style = Stroke(width = 18.dp.toPx()),
            )
            drawPath(
                path = dikisYolu,
                color = Color(0x55A99D8D),
                style = Stroke(
                    width = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
                ),
            )

            // Aktif darbelerden yumuşak sıcak halkalar
            for (i in 0 until MAX_HITS) {
                val hit = state.hits[i]
                if (hit.power <= 0.001f || hit.age < 0f || hit.age >= HIT_LIFETIME) continue
                val cx = hit.x * w
                val cy = hit.y * h
                val env = exp(-hit.age * 2.2f) * smoothstep(0f, 0.04f, hit.age) * hit.power
                val r = minSide * (0.06f + hit.age * 0.42f)
                val renk = KadifeRenk.hit.copy(alpha = (env * 0.32f).coerceIn(0f, 0.45f))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(renk, Color.Transparent),
                        center = Offset(cx, cy),
                        radius = max(r, 1f),
                    ),
                    radius = max(r, 1f),
                    center = Offset(cx, cy),
                )
            }

            // Parmak basışı gölgesi
            if (state.pressStr.v > 0.01f) {
                val px = state.pressX.v * w
                val py = state.pressY.v * h
                val pr = minSide * 0.18f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = (state.pressStr.v * 0.42f).coerceIn(0f, 0.5f)),
                            Color.Transparent,
                        ),
                        center = Offset(px, py),
                        radius = pr,
                    ),
                    radius = pr,
                    center = Offset(px, py),
                )
            }

            // Kenar vinyet derinliği
            drawVignette(w, h)
        }
    }
}

private fun DrawScope.drawVignette(w: Float, h: Float) {
    drawRect(
        brush = Brush.verticalGradient(
            0f to Color(0x66000000),
            0.14f to Color.Transparent,
            0.9f to Color.Transparent,
            1f to Color(0x33000000),
            startY = 0f,
            endY = h,
        ),
        size = Size(w, h),
    )
}

private fun yedekKumasRengi(parlaklik: Float): Color {
    val p = parlaklik.coerceIn(0f, 1.2f)
    val r = (0.03f + p * 0.16f).coerceIn(0f, 1f)
    val g = (0.028f + p * 0.15f).coerceIn(0f, 1f)
    val b = (0.032f + p * 0.152f).coerceIn(0f, 1f)
    return Color(r, g, b, 1f)
}
