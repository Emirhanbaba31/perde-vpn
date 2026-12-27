package app.perde.vpn.core.filter

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Process
import app.perde.vpn.core.data.ConnectionLogStore
import app.perde.vpn.core.data.PerdeStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.TimeZone

/** Ayarları çekirdekteki süzgece taşır, listeleri güncel tutar, ekrana canlı durum verir. */
class FilterController(
    private val context: Context,
    private val store: PerdeStore,
    private val log: ConnectionLogStore,
    private val scope: CoroutineScope,
    private val bagliMi: () -> Boolean,
    private val yenidenBaglan: () -> Unit,
) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val depo = BlocklistStore(File(context.filesDir, "listeler"))
    private val json = Json { ignoreUnknownKeys = true }
    private val kilit = Mutex()
    private val indirKilidi = Mutex()
    private val indirmeDurumKilidi = Any()
    private var yuklenen: String? = null
    private var sonIndirSeviye: Int = -1
    private var indirmeIsi: Job? = null
    @Volatile private var sonHataMs: Long = 0L
    @Volatile private var sonHataSeviye: Int = -1

    private val _durum = MutableStateFlow(FilterUiState())
    val durum: StateFlow<FilterUiState> = _durum.asStateFlow()

    fun basla() {
        scope.launch(Dispatchers.IO) {
            val destek = NativeFilter.yukle(cm)
            if (!destek) {
                _durum.update { it.copy(destek = false) }
                log.log("SUZGEC", "Bu derlemede süzgeç yok; AdGuard DNS kullanılacak.")
                store.updateSettings { it.copy(filter = it.filter.copy(yedekDns = true)) }
                return@launch
            }
            NativeFilter.dosya(File(context.filesDir, "suzgec-sayac.json").absolutePath)
            _durum.update { it.copy(destek = true) }
            launch {
                store.settingsFlow.map { it.filter }.distinctUntilChanged().collect { uygula(it) }
            }
            while (true) {
                if (gerekliMi()) runCatching { guncelle() }
                delay(DENETIM_MS)
            }
        }
    }

    private suspend fun uygula(f: FilterSettings) = kilit.withLock {
        val tanim = if (f.acik) depo.tanim(f.seviye) else ""
        val hazir = f.acik && depo.hazir(f.seviye)
        ayarla(f)
        val uids = f.muaf.mapNotNull { p ->
            runCatching { context.packageManager.getApplicationInfo(p, 0).uid }.getOrNull()
        }
        NativeFilter.kural(buildRules(f, System.currentTimeMillis() / 1000, uids))
        val anahtar = if (f.acik) depo.imza(f.seviye) else ""
        if (f.acik && tanim.isNotEmpty() && anahtar != yuklenen) {
            val n = NativeFilter.liste(tanim)
            if (n >= 0) {
                yuklenen = anahtar
                log.log("SUZGEC", "$n adres yüklendi.")
            }
        }
        _durum.update { it.copy(sonGuncelleme = if (hazir) depo.sonGuncelleme(f.seviye) else 0) }
        yenileIc()
        val yedek = f.acik && !hazir
        val seviyeDegisti = f.seviye != sonIndirSeviye
        sonIndirSeviye = f.seviye
        if (yedek != f.yedekDns) {
            store.updateSettings { it.copy(filter = it.filter.copy(yedekDns = yedek)) }
            if (bagliMi()) yenidenBaglan()
        }
        if (yedek && (yedek != f.yedekDns || seviyeDegisti)) eksikseIndir(f.seviye)
    }

    private fun eksikseIndir(seviye: Int) {
        synchronized(indirmeDurumKilidi) {
            if (indirmeIsi?.isActive == true) return
            val gecen = System.currentTimeMillis() - sonHataMs
            if (seviye == sonHataSeviye && gecen in 0 until YENIDEN_DENEME_MS) return
            indirmeIsi = scope.launch(Dispatchers.IO) {
                try {
                    guncelle()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun ayarla(f: FilterSettings) {
        val ozel = ozelDnsAdi()
        _durum.update { it.copy(ozelDns = ozel) }
        // Elle seçilmiş Özel DNS varken 853'ü kesmek interneti tümden durdururdu.
        NativeFilter.ayar(f.acik, ozel == null, Process.myUid(), TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000L)
    }

    @Suppress("DEPRECATION")
    private fun ozelDnsAdi(): String? =
        if (android.os.Build.VERSION.SDK_INT < 28) null
        else runCatching {
            cm.getLinkProperties(cm.activeNetwork)?.privateDnsServerName
                ?: cm.allNetworks.firstNotNullOfOrNull { cm.getLinkProperties(it)?.privateDnsServerName }
        }.getOrNull()

    /** Bağlantı kurulunca ve ekran açılınca çağrılır: Özel DNS ayarı değişmiş olabilir. */
    fun tazele() {
        if (!_durum.value.destek) return
        scope.launch(Dispatchers.IO) {
            val f = store.getSettings().filter
            kilit.withLock { ayarla(f) }
            yenileIc()
            if (f.acik && !depo.hazir(f.seviye)) eksikseIndir(f.seviye)
        }
    }

    /** Sayaçları çekirdekten okuyup döner; widget ve bildirim için. */
    suspend fun oku(): FilterUiState = withContext(Dispatchers.IO) {
        yenileIc()
        _durum.value
    }

    /** Yalnız ekran açıkken çağrılır; arka planda yoklama yok. */
    fun yenile() {
        if (!_durum.value.destek) return
        scope.launch(Dispatchers.IO) { yenileIc() }
    }

    private fun yenileIc() {
        if (!_durum.value.destek) return
        val s = runCatching { json.decodeFromString<FilterSnapshot>(NativeFilter.durum(_durum.value.ozet.sira) ?: return) }
            .getOrNull() ?: return
        _durum.update { d ->
            if (s.sira < d.ozet.sira) d
            else d.copy(ozet = s.copy(olay = emptyList()), olaylar = birlestir(d.olaylar, s.olay))
        }
    }

    fun kaydet() {
        if (_durum.value.destek) scope.launch(Dispatchers.IO) { NativeFilter.kaydet(false) }
    }

    fun gecmisiSil() {
        if (!_durum.value.destek) return
        scope.launch(Dispatchers.IO) {
            NativeFilter.kaydet(true)
            _durum.update { it.copy(olaylar = emptyList()) }
            yenileIc()
        }
    }

    private suspend fun gerekliMi(): Boolean {
        val f = store.getSettings().filter
        if (!f.acik) return false
        val ag = cm.activeNetwork ?: return false
        if (!depo.hazir(f.seviye)) return true
        if (System.currentTimeMillis() - depo.sonGuncelleme(f.seviye) < GUN_MS) return false
        val c = cm.getNetworkCapabilities(ag) ?: return false
        return !f.yalnizWifi || c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    /** Listeleri şimdi günceller; değişen liste sayısını döner. */
    suspend fun guncelle(): Int = withContext(Dispatchers.IO) {
        indirKilidi.withLock {
            _durum.update { it.copy(listeIniyor = true) }
            val f = store.getSettings().filter
            try {
                val n = depo.guncelle(f.seviye)
                sonHataMs = 0L
                sonHataSeviye = -1
                log.log("SUZGEC", "Listeler denetlendi, $n liste yenilendi.")
                if (_durum.value.destek) uygula(store.getSettings().filter)
                n
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                sonHataMs = System.currentTimeMillis()
                sonHataSeviye = f.seviye
                log.log("SUZGEC", "Liste güncellenemedi: ${e.message}")
                if (_durum.value.destek) uygula(store.getSettings().filter)
                throw e
            } finally {
                _durum.update { it.copy(listeIniyor = false) }
            }
        }
    }

    companion object {
        private const val GUN_MS = 24 * 3_600_000L
        private const val DENETIM_MS = 3 * 3_600_000L
        private const val YENIDEN_DENEME_MS = 60_000L

        internal fun birlestir(eski: List<FilterEvent>, yeni: List<FilterEvent>): List<FilterEvent> {
            if (yeni.isEmpty()) return eski
            // CNAME yakalanınca "izinli" kayıt yerini engelli kayda bırakır.
            val adlar = yeni.filter { it.tur != 0 }.associateBy { it.ad }
            return (yeni.asReversed() + eski.filterNot { e ->
                e.tur == 0 && adlar[e.ad]?.let { it.zaman >= e.zaman && it.zaman - e.zaman < 15_000 } == true
            }).distinctBy { it.sira }.take(200)
        }
    }
}
