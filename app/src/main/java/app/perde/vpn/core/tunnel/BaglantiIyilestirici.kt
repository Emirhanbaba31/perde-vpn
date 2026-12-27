package app.perde.vpn.core.tunnel

import app.perde.vpn.core.network.AgOlcumu
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Tünelin rotasını değiştirebilen taraf ([TunnelManager]). Dönen iş, sıraya giren işlemin kendisidir. */
interface RotaKontrol {
    val state: StateFlow<TunnelUiState>
    fun findLowestPingRoute(): Job?
    fun cancelPingOptimization()
    fun restoreRoute(endpoint: String, preset: DpiPreset): Job?
}

enum class IyilestirmeAdimi { OLCUM, ROTA, DENETIM }

enum class IyilestirmeSonucu { IYILESTI, ZATEN_IYI, YALNIZ_OLCUM, DURDU, OLCULEMEDI }

data class Iyilestirme(
    val adim: IyilestirmeAdimi? = null,
    val sonuc: IyilestirmeSonucu? = null,
    val ag: AgOlcumu? = null,
    val once: RttMeasurement? = null,
    val sonra: RttMeasurement? = null,
    val oneriler: List<Oneri> = emptyList(),
    val yer: SorunYeri = SorunYeri.BILINMIYOR,
    val hizlandi: Boolean = false,
) {
    val suruyor: Boolean get() = adim != null && sonuc == null
}

/** Ölçer, rotayı iyileştirir, yeniden ölçer; belirgin kazanç yoksa her şeyi eski hâline getirir. */
class BaglantiIyilestirici(
    private val rota: RotaKontrol,
    private val ayarOku: suspend () -> AppSettings,
    private val ayarYaz: suspend ((AppSettings) -> AppSettings) -> Unit,
    private val agOlc: suspend () -> AgOlcumu,
    private val gecikmeOlc: suspend () -> RttMeasurement,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit = {},
) {
    private data class Yol(val endpoint: String, val preset: DpiPreset, val agAnahtari: String)

    private val _durum = MutableStateFlow(Iyilestirme())
    val durum: StateFlow<Iyilestirme> = _durum.asStateFlow()

    private var isi: Job? = null
    private var rotaIsi: Job? = null
    private var eski: Yol? = null

    fun basla() {
        if (isi?.isActive == true || rota.state.value.status is TunnelStatus.Connecting) return
        eski = null
        rotaIsi = null
        _durum.value = Iyilestirme(adim = IyilestirmeAdimi.OLCUM)
        isi = scope.launch { yurut() }
    }

    fun durdur() {
        val d = _durum.value
        if (!d.suruyor) return
        if (d.adim == IyilestirmeAdimi.ROTA) {
            // Rota araması iptalde eski yolu kendisi geri yükler; henüz başlamadıysa hiç başlamasın.
            rota.cancelPingOptimization()
            rotaIsi?.cancel()
        }
        isi?.cancel()
        if (d.adim == IyilestirmeAdimi.DENETIM) eski?.let { rota.restoreRoute(it.endpoint, it.preset) }
        eski = null
        bitir(IyilestirmeSonucu.DURDU)
    }

    /** İyileşmeyi geri alır: rota ve gerekirse hız ayarı. */
    fun geriAl() {
        val d = _durum.value
        if (d.sonuc != IyilestirmeSonucu.IYILESTI) return
        eski?.let { rota.restoreRoute(it.endpoint, it.preset) }
        eski = null
        _durum.value = Iyilestirme()
        if (d.hizlandi) {
            scope.launch {
                ayarYaz { if (it.speedBoostPreset == SpeedBoostPreset.FAST) it.copy(speedBoostPreset = SpeedBoostPreset.OFF) else it }
            }
        }
        log("İyileştirme geri alındı.")
    }

    private fun bitir(s: IyilestirmeSonucu) {
        _durum.update {
            val rtt = it.sonra ?: it.once
            val ag = it.ag
            it.copy(
                sonuc = s,
                oneriler = if (ag == null) emptyList() else IyilestirmeKarari.oneriler(ag, rtt),
                yer = if (ag == null) SorunYeri.BILINMIYOR else IyilestirmeKarari.sorunYeri(ag, rtt),
            )
        }
        log("İyileştirme bitti: $s")
    }

    private fun yol(): Yol? = (rota.state.value.status as? TunnelStatus.Connected)?.let { c ->
        c.activePreset?.let { Yol(c.activeEndpoint, it, c.networkKey) }
    }

    private suspend fun gecikme(): RttMeasurement? = try {
        gecikmeOlc()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun yurut() {
        val ag = try {
            agOlc()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            AgOlcumu()
        }
        _durum.update { it.copy(ag = ag) }
        if (rota.state.value.status !is TunnelStatus.Connected) return bitir(IyilestirmeSonucu.YALNIZ_OLCUM)
        val once = gecikme()
        _durum.update { it.copy(once = once) }
        val ilk = yol()
        if (!rota.state.value.isBuiltinWarp || ilk == null) {
            return bitir(if (once == null) IyilestirmeSonucu.OLCULEMEDI else IyilestirmeSonucu.YALNIZ_OLCUM)
        }

        eski = ilk
        _durum.update { it.copy(adim = IyilestirmeAdimi.ROTA) }
        val arama = rota.findLowestPingRoute() ?: return bitir(IyilestirmeSonucu.DURDU)
        rotaIsi = arama
        arama.join()
        // Bağlantı kesildi ya da ağ değişti: yeni işlemi bozmadan çekil.
        if (arama.isCancelled || yol()?.agAnahtari != ilk.agAnahtari) return bitir(IyilestirmeSonucu.DURDU)

        _durum.update { it.copy(adim = IyilestirmeAdimi.DENETIM) }
        val sonra = gecikme()
        if (yol()?.agAnahtari != ilk.agAnahtari) return bitir(IyilestirmeSonucu.DURDU)

        if (sonra != null && (once == null || IyilestirmeKarari.belirginIyi(once, sonra))) {
            val hizli = IyilestirmeKarari.hizliyaGecilsinMi(ayarOku())
            if (hizli) ayarYaz { it.copy(speedBoostPreset = SpeedBoostPreset.FAST) }
            _durum.update { it.copy(sonra = sonra, hizlandi = hizli) }
            bitir(IyilestirmeSonucu.IYILESTI)
        } else {
            rota.restoreRoute(ilk.endpoint, ilk.preset)?.join()
            eski = null
            bitir(if (once == null) IyilestirmeSonucu.OLCULEMEDI else IyilestirmeSonucu.ZATEN_IYI)
        }
    }
}
