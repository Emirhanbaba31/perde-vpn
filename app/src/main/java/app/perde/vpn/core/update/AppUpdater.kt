package app.perde.vpn.core.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import app.perde.vpn.BuildConfig
import app.perde.vpn.core.filter.bostaTutma
import app.perde.vpn.core.filter.NativeFilter
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.coroutineContext

@Serializable
data class ReleaseAsset(
    val name: String,
    @SerialName("browser_download_url") val url: String,
    val size: Long = 0,
    val digest: String? = null,
)

@Serializable
data class Release(@SerialName("tag_name") val tag: String, val assets: List<ReleaseAsset> = emptyList())

sealed interface UpdateState {
    data object Bosta : UpdateState
    data class Suruyor(val yazi: String, val oran: Float? = null) : UpdateState
    data object OnayBekliyor : UpdateState
    data class Tamam(val yazi: String) : UpdateState
    data class Hata(val yazi: String) : UpdateState
}

object UpdateLogic {
    fun surum(tag: String): List<Int> = tag.trimStart('v', 'V').substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }

    fun yeniMi(tag: String, kurulu: String): Boolean {
        val a = surum(tag)
        val b = surum(kurulu)
        for (i in 0 until maxOf(a.size, b.size)) {
            val f = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
            if (f != 0) return f > 0
        }
        return false
    }

    /** "…/releases/tag/v2.1.0" yönlendirmesinden sürüm adı. */
    fun etiket(adres: String?): String? =
        adres?.substringAfter("/releases/tag/", "")?.substringBefore('?')?.takeIf { it.isNotEmpty() && '/' !in it }

    /** Ağ hataları sistemden İngilizce gelir ("Connection reset"); bizim iletilerimiz zaten Türkçedir. */
    fun hataYazisi(e: Throwable): String =
        if (agHatasiMi(e)) "Bağlantı koptu. İnternetini denetleyip yeniden dene." else e.message ?: "Güncellenemedi"

    fun agHatasiMi(e: Throwable): Boolean =
        e is SocketException || e is UnknownHostException || e is InterruptedIOException || e is SSLException || e is EOFException

    /** Telefonun işlemcisine uyan APK, yoksa hepsini içeren. */
    fun sec(r: Release, abis: List<String>): ReleaseAsset? =
        abis.firstNotNullOfOrNull { a -> r.assets.firstOrNull { it.name.endsWith("-$a.apk") } }
            ?: r.assets.firstOrNull { it.name.endsWith("-universal.apk") }
}

/** GitHub sürümünden kendini günceller. Android, imzası farklı paketi zaten kurmaz. */
class AppUpdater(private val context: Context, private val bagliMi: () -> Boolean) {
    private val client = OkHttpClient.Builder().connectionPool(bostaTutma())
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }
    private val _durum = MutableStateFlow<UpdateState>(UpdateState.Bosta)
    val durum: StateFlow<UpdateState> = _durum.asStateFlow()

    fun yaz(d: UpdateState) { _durum.value = d }

    /** Tünel o sırada yenilendiyse ilk istek kopabilir; bir kez yeniden denenir. */
    suspend fun yeniSurum(): Release? = try {
        surumSor()
    } catch (e: IOException) {
        if (!UpdateLogic.agHatasiMi(e)) throw e
        delay(1_500)
        surumSor()
    }

    private suspend fun surumSor(): Release? = withContext(Dispatchers.IO) {
        val istek = Request.Builder().url("https://api.github.com/repos/$DEPO/releases/latest")
            .header("Accept", "application/vnd.github+json").build()
        client.newCall(istek).execute().use { c ->
            if (c.code == 403 || c.code == 429) return@withContext sinirdaDenetle()
            if (!c.isSuccessful) throw IOException("Sürüm bilgisi alınamadı (HTTP ${c.code})")
            json.decodeFromString<Release>(c.body.string()).takeIf { UpdateLogic.yeniMi(it.tag, BuildConfig.VERSION_NAME) }
        }
    }

    /**
     * GitHub API, adres başına saatte 60 sorguya izin verir ve WARP çıkışını çok kişi paylaşır.
     * Sınır dolduysa sürüm sayfasının yönlendirmesi en azından güncel olup olmadığını söyler.
     */
    private fun sinirdaDenetle(): Release? {
        val istek = Request.Builder().url("https://github.com/$DEPO/releases/latest").head().build()
        val etiket = client.newBuilder().followRedirects(false).build().newCall(istek).execute().use {
            UpdateLogic.etiket(it.header("Location"))
        } ?: throw IOException("GitHub şu an yanıt vermiyor. Biraz sonra yeniden dene.")
        if (UpdateLogic.yeniMi(etiket, BuildConfig.VERSION_NAME)) {
            throw IOException("$etiket çıktı ama GitHub şu an çok yoğun. Biraz sonra yeniden dene.")
        }
        return null
    }

    suspend fun indirVeKur(r: Release) = withContext(Dispatchers.IO) {
        val a = UpdateLogic.sec(r, Build.SUPPORTED_ABIS.toList()) ?: throw IOException("Bu telefona uygun dosya yok")
        if (!a.url.startsWith("https://")) throw IOException("Güvensiz indirme adresi")
        val ozet = a.digest?.removePrefix("sha256:")?.trim()?.lowercase()
            ?.takeIf { SHA256_REGEX.matches(it) }
            ?: throw IOException("Dosya özeti yok, güvenli değil")
        val apk = File(File(context.cacheDir, "guncelleme").apply { mkdirs() }, "yeni.apk")
        try {
            val md = MessageDigest.getInstance("SHA-256")
            var top = 0L
            client.newCall(Request.Builder().url(a.url).build()).execute().use { c ->
                if (!c.isSuccessful) throw IOException("İndirilemedi (HTTP ${c.code})")
                val boy = c.body.contentLength().takeIf { it > 0 } ?: a.size
                c.body.byteStream().use { g ->
                    apk.outputStream().use { y ->
                        val b = ByteArray(64 * 1024)
                        while (true) {
                            val n = g.read(b)
                            if (n < 0) break
                            coroutineContext.ensureActive()
                            top += n
                            if (top > MAX_APK_BAYT) throw IOException("Dosya beklenenden büyük")
                            y.write(b, 0, n)
                            md.update(b, 0, n)
                            yaz(UpdateState.Suruyor("${r.tag} indiriliyor", if (boy > 0) (top.toFloat() / boy).coerceAtMost(1f) else null))
                        }
                    }
                }
            }
            if (a.size > 0 && top != a.size) throw IOException("Dosya eksik indi")
            if (md.digest().joinToString("") { "%02x".format(it) } != ozet) {
                throw IOException("Dosya bozuk indi")
            }
            val bilgi = context.packageManager.getPackageArchiveInfo(apk.path, 0)
                ?: throw IOException("Dosya okunamadı")
            if (bilgi.packageName != context.packageName) throw IOException("Dosya bu uygulamaya ait değil")
            val kurulu = context.packageManager.getPackageInfo(context.packageName, 0)
            if (PackageInfoCompat.getLongVersionCode(bilgi) < PackageInfoCompat.getLongVersionCode(kurulu)) {
                throw IOException("Eski sürüm kurulamaz")
            }
            kur(apk)
        } finally {
            apk.delete()
        }
    }

    private fun kur(apk: File) {
        if (apk.length() <= 0L) throw IOException("Kurulum dosyası boş")
        yaz(UpdateState.Suruyor("Kuruluyor"))
        if (NativeFilter.hazir) runCatching { NativeFilter.kaydet(false) }
        // Güncelleme uygulamayı kapatır; açılınca VPN'i geri bağla.
        tercih(context).edit().putBoolean(GERI_BAGLAN, bagliMi()).commit()
        val pi = context.packageManager.packageInstaller
        val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        var id = -1
        var committed = false
        try {
            id = pi.createSession(p)
            pi.openSession(id).use { s ->
                s.openWrite("apk", 0, apk.length()).use { y ->
                    apk.inputStream().use { it.copyTo(y) }
                    s.fsync(y)
                }
                val niyet = Intent(context, UpdateReceiver::class.java).setAction(UpdateReceiver.SONUC)
                val bayrak = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                s.commit(PendingIntent.getBroadcast(context, id, niyet, bayrak).intentSender)
                committed = true
            }
        } finally {
            if (!committed) {
                if (id >= 0) runCatching { pi.abandonSession(id) }
                tercih(context).edit().remove(GERI_BAGLAN).apply()
            }
        }
    }

    companion object {
        const val DEPO = "Emirhanbaba31/perde-vpn"
        const val GERI_BAGLAN = "geri_baglan"
        private const val MAX_APK_BAYT = 200L * 1024 * 1024
        private val SHA256_REGEX = Regex("^[0-9a-f]{64}$")
        fun tercih(c: Context) = c.getSharedPreferences("guncelleme", Context.MODE_PRIVATE)!!
    }
}
