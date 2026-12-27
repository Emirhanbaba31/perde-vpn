package app.perde.vpn.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.content.ContextCompat
import app.perde.vpn.AppContainer
import app.perde.vpn.core.tunnel.TunnelStatus
import app.perde.vpn.core.tunnel.TunnelUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Bildirimi ve widget'ı günceller: durum değişince, ekran açılınca ve bağlıyken ekran açık kaldıkça dakikada bir.
 * Ekran kapalıyken hiçbir şey çalışmaz.
 */
class CanliYuzeyler(
    private val context: Context,
    private val container: AppContainer,
    private val bildirim: NotificationHelper,
) {
    private val ekranAcik = MutableStateFlow(
        context.getSystemService(PowerManager::class.java)?.isInteractive ?: true,
    )
    private val kilit = Mutex()
    private var sonWidget: WidgetModeli? = null

    fun basla() {
        val dinle = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                ekranAcik.value = i?.action != Intent.ACTION_SCREEN_OFF
            }
        }
        val suz = IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }
        ContextCompat.registerReceiver(context, dinle, suz, ContextCompat.RECEIVER_NOT_EXPORTED)

        val durum = container.tunnelManager.state.map { Anahtar(it) }.distinctUntilChanged()
        val suzme = container.repository.settingsFlow.map { it.filter.acik }.distinctUntilChanged()
        container.applicationScope.launch {
            combine(durum, suzme, ekranAcik) { d, _, acik -> d.bagli to acik }.collectLatest { (bagli, acik) ->
                simdi()
                while (bagli && acik) {
                    delay(ARALIK_MS)
                    simdi()
                }
            }
        }
    }

    /** [zorla]: yeni eklenen ya da boyu değişen widget aynı içerikle de yeniden çizilir. */
    suspend fun simdi(zorla: Boolean = false) = kilit.withLock {
        val tunel = container.tunnelManager.state.value
        val suzgec = if (tunel.status is TunnelStatus.Connected) container.filter.oku() else container.filter.durum.value
        val ayar = container.repository.getSettings().filter
        bildirim.updateForState(tunel, ayar, suzgec)
        val idler = KadifeWidget.kimlikler(context)
        if (idler.isEmpty()) {
            sonWidget = null
            return@withLock
        }
        val model = widgetModeli(tunel, ayar, suzgec, KadifeWidget.izinVar(context))
        if (zorla || model != sonWidget) {
            KadifeWidget.ciz(context, model, idler)
            sonWidget = model
        }
    }

    /** Yalnız görünen yazıyı değiştiren alanlar; hız ve ping örnekleri yenileme başlatmaz. */
    private data class Anahtar(val sinif: String, val mesaj: String?, val profil: String, val colo: String?, val bagli: Boolean) {
        constructor(s: TunnelUiState) : this(
            s.status::class.java.name,
            (s.status as? TunnelStatus.Connecting)?.message,
            s.activeProfileName,
            s.trace?.colo,
            s.status is TunnelStatus.Connected,
        )
    }

    private companion object {
        const val ARALIK_MS = 60_000L
    }
}
