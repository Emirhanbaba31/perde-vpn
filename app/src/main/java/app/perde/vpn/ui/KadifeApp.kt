package app.perde.vpn.ui

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.perde.vpn.core.tunnel.DpiPreset
import app.perde.vpn.core.tunnel.TunnelStatus
import app.perde.vpn.ui.ekran.AnaEkran
import app.perde.vpn.ui.ekran.AyarlarEkrani
import app.perde.vpn.ui.ekran.BaglantiEkrani
import app.perde.vpn.ui.ekran.Ekran
import app.perde.vpn.ui.ekran.GunlukEkrani
import app.perde.vpn.ui.ekran.ReklamEkrani
import app.perde.vpn.ui.ekran.SayfaBasligi
import app.perde.vpn.ui.ekran.UygulamalarEkrani
import app.perde.vpn.ui.ekran.Yumusak
import app.perde.vpn.ui.ekran.golgeli
import app.perde.vpn.ui.ekran.ustSolma
import app.perde.vpn.ui.kadife.AcilanYazi
import app.perde.vpn.ui.kadife.DonenSayi
import app.perde.vpn.ui.kadife.KadifeRenk
import app.perde.vpn.ui.kadife.KadifeYazi
import app.perde.vpn.ui.kadife.Kumas
import app.perde.vpn.ui.kadife.KumasState
import app.perde.vpn.ui.kadife.LocalAzHareket
import app.perde.vpn.ui.kadife.rememberKumasState
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlin.math.abs

@Composable
fun KadifeApp(viewModel: PerdeViewModel, onRequestConnect: () -> Unit) {
    var ekran by rememberSaveable { mutableStateOf(Ekran.ANA) }
    var uygulamalarUst by rememberSaveable { mutableStateOf(Ekran.AYARLAR) }
    val kumas = rememberKumasState()
    val mesajlar = remember { SnackbarHostState() }
    val view = LocalView.current
    val density = LocalDensity.current
    val az = LocalAzHareket.current

    val tunel by viewModel.tunnelState.collectAsStateWithLifecycle()
    val ayar by viewModel.settings.collectAsStateWithLifecycle()
    val suzgec by viewModel.filterState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { viewModel.snackbarMessages.collect { mesajlar.showSnackbar(it) } }
    LifecycleResumeEffect(Unit) {
        viewModel.onScreenOpened()
        onPauseOrDispose { }
    }

    val bagli = tunel.status is TunnelStatus.Connected
    val kapali = tunel.status is TunnelStatus.Disconnected || tunel.status is TunnelStatus.Error
    LaunchedEffect(bagli, kapali) {
        if (bagli) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        else if (!kapali) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    // Canlı sayılar yalnız ekran açıkken ve ilgili sayfadayken okunur.
    val yasam = LocalLifecycleOwner.current
    LaunchedEffect(bagli, ekran) {
        if (bagli && (ekran == Ekran.ANA || ekran == Ekran.REKLAM || ekran == Ekran.BAGLANTI)) {
            yasam.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    if (ekran == Ekran.ANA || ekran == Ekran.REKLAM) viewModel.refreshFilter()
                    if (ekran == Ekran.BAGLANTI) viewModel.sampleLiveStats()
                    delay(1000)
                }
            }
        }
    }
    if (!az) EgimIsigi(kumas)

    val ustEkran = if (ekran == Ekran.UYGULAMALAR) uygulamalarUst else ekran.ust
    val git: (Ekran) -> Unit = { e ->
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        if (e == Ekran.UYGULAMALAR) {
            uygulamalarUst = if (ekran == Ekran.REKLAM) Ekran.REKLAM else Ekran.AYARLAR
        }
        ekran = e
    }
    BackHandler(ekran != Ekran.ANA) { git(ustEkran) }

    val durumCubuguInsetPx = WindowInsets.statusBars.getTop(density)
    val kaynakDurumCubuguPx = remember(view) {
        val id = view.resources.getIdentifier("status_bar_height", "dimen", "android")
        if (id > 0) view.resources.getDimensionPixelSize(id) else 0
    }
    val rootInsets = ViewCompat.getRootWindowInsets(view)
    val durumCubuguPx = when {
        durumCubuguInsetPx > 0 -> durumCubuguInsetPx
        rootInsets != null -> rootInsets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars()).top
        else -> kaynakDurumCubuguPx
    }
    val durumCubugu = with(density) { durumCubuguPx.toDp() }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val ust = 226.dp + durumCubugu
        // Motor eteği 0.14 + 0.95 * cover oranında çizer; sayfa başlığının tam altına getir.
        val etek = if (maxHeight > 0.dp) (((ust + 16.dp) / maxHeight) - 0.14f) / 0.95f else 0f
        LaunchedEffect(ekran, kapali, etek) {
            if (ekran == Ekran.ANA) kumas.hedef(if (kapali) 0f else 1f, 0f, 0f, 0f, 1f, 0f)
            else kumas.hedef(etek, 1f, ekran.x, ekran.y, ekran.zoom, ekran.egim)
        }
        Kumas(kumas, Modifier.fillMaxSize())

        AnimatedContent(
            targetState = ekran,
            transitionSpec = {
                if (az) {
                    fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                } else {
                    val eve = targetState == Ekran.ANA ||
                        ((initialState == Ekran.UYGULAMALAR || initialState == Ekran.GUNLUK) &&
                            targetState == Ekran.AYARLAR) ||
                        (initialState == Ekran.UYGULAMALAR && targetState == Ekran.REKLAM)
                    (fadeIn(tween(500, 160)) + slideInVertically(tween(800, easing = Yumusak)) { if (eve) -it / 18 else it / 14 }) togetherWith
                        (fadeOut(tween(240)) + slideOutVertically(tween(400)) { if (eve) it / 18 else -it / 24 })
                }
            },
            label = "ekran",
        ) { e ->
            Box(Modifier.fillMaxSize()) {
                when (e) {
                    Ekran.ANA -> AnaEkran(
                        tunel = tunel,
                        ayar = ayar,
                        suzgec = suzgec,
                        kumas = kumas,
                        onBaglan = onRequestConnect,
                        onKes = viewModel::disconnect,
                        onVazgec = viewModel::cancelConnecting,
                        onGucluDene = { viewModel.updateDpiPreset(DpiPreset.AGGRESSIVE, reconnectAlways = true) },
                        onGit = git,
                    )
                    Ekran.REKLAM -> ReklamEkrani(viewModel, ayar.filter, suzgec, bagli, ust) { git(Ekran.UYGULAMALAR) }
                    Ekran.BAGLANTI -> BaglantiEkrani(viewModel, tunel, ayar, ust)
                    Ekran.AYARLAR -> {
                        val guncelleme by viewModel.updateState.collectAsStateWithLifecycle()
                        val kimlik by viewModel.warpIdentity.collectAsStateWithLifecycle()
                        val aglar by viewModel.networkMemory.collectAsStateWithLifecycle()
                        AyarlarEkrani(viewModel, tunel, ayar, suzgec, guncelleme, kimlik, aglar.size, ust, git)
                    }
                    Ekran.UYGULAMALAR -> UygulamalarEkrani(viewModel, Modifier.fillMaxSize().padding(top = ust).ustSolma().imePadding())
                    Ekran.GUNLUK -> GunlukEkrani(viewModel, Modifier.fillMaxSize().padding(top = ust).ustSolma())
                }
                if (e != Ekran.ANA) {
                    val altYazi = when (e) {
                        Ekran.REKLAM -> "reklam ve izleyici bugün durduruldu"
                        Ekran.BAGLANTI -> if (bagli) tunel.activeProfileName else "Şu an kapalı"
                        Ekran.AYARLAR -> "Değişiklikler hemen uygulanır"
                        Ekran.UYGULAMALAR -> "Hangisi tünelde, hangisi süzülüyor"
                        else -> "Yalnız bu telefonda tutulur"
                    }
                    SayfaBasligi(ust, altYazi) {
                        val stil = KadifeYazi.baslik.golgeli().copy(color = KadifeRenk.ink)
                        if (e == Ekran.REKLAM) DonenSayi(suzgec.ozet.engel, stil) else AcilanYazi(e.baslik, stil)
                    }
                }
            }
        }

        if (ekran == Ekran.ANA) {
            Text(
                "Kadife",
                style = KadifeYazi.marka.golgeli(),
                color = KadifeRenk.ink,
                modifier = Modifier.padding(start = 24.dp, top = durumCubugu + 10.dp),
            )
        } else {
            Row(
                Modifier.padding(start = 10.dp, top = durumCubugu + 2.dp).heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClickLabel = "Geri dön") { git(ustEkran) }.padding(end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Canvas(Modifier.padding(start = 6.dp).size(22.dp)) {
                    val p = Path().apply {
                        moveTo(size.width * .6f, size.height * .21f)
                        lineTo(size.width * .31f, size.height * .5f)
                        lineTo(size.width * .6f, size.height * .79f)
                    }
                    drawPath(p, KadifeRenk.ink, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round))
                }
                Text(
                    ustEkran.baslik,
                    style = KadifeYazi.marka.golgeli(),
                    color = KadifeRenk.ink,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
        SnackbarHost(mesajlar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 104.dp)) {
            Snackbar(it, containerColor = Color(0xFF26211F), contentColor = KadifeRenk.ink, shape = RectangleShape)
        }
    }
}

/** Telefonu eğince ışık kumaşın üstünde kayar. */
@Composable
private fun EgimIsigi(kumas: KumasState) {
    val context = LocalContext.current
    val yasam = LocalLifecycleOwner.current
    LaunchedEffect(Unit) {
        val sm = context.getSystemService(SensorManager::class.java) ?: return@LaunchedEffect
        val algilayici = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: return@LaunchedEffect
        yasam.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var sx = -9f
            var sy = -9f
            val dinle = object : SensorEventListener {
                override fun onSensorChanged(e: SensorEvent) {
                    val x = (0.28f - e.values[0] / 22f).coerceIn(0f, 1f)
                    val y = (0.45f - e.values[1] / 28f).coerceIn(0f, 0.7f)
                    // Küçük titremeler kumaşı boşuna uyandırmasın.
                    if (abs(x - sx) + abs(y - sy) > 0.02f) {
                        sx = x
                        sy = y
                        kumas.isik(x, y)
                    }
                }

                override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
            }
            sm.registerListener(dinle, algilayici, SensorManager.SENSOR_DELAY_UI)
            try {
                awaitCancellation()
            } finally {
                sm.unregisterListener(dinle)
            }
        }
    }
}
