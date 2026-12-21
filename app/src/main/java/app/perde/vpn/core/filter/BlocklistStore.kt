package app.perde.vpn.core.filter

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** Engelleme listelerini indirir ve diskte tutar. Bozuk indirme eski listeyi asla ezmez. */
class BlocklistStore(
    private val klasor: File,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
        .connectionPool(bostaTutma()).build(),
    private val listeler: (Int) -> List<Blocklist> = Blocklists::of,
) {
    private fun dosya(l: Blocklist) = File(klasor, "${l.ad}.txt")
    private fun etiket(l: Blocklist) = File(klasor, "${l.ad}.etag")

    fun hazir(seviye: Int): Boolean = listeler(seviye).all { dosya(it).length() > 0 }

    /** Çekirdeğin beklediği "tür:yol" satırları. */
    fun tanim(seviye: Int): String =
        listeler(seviye).filter { dosya(it).length() > 0 }.joinToString("\n") { "${it.tur}:${dosya(it).absolutePath}" }

    fun sonGuncelleme(seviye: Int): Long = listeler(seviye).minOfOrNull { dosya(it).lastModified() } ?: 0L

    /** Her liste dosyasının zaman ve boyunu içeren değişiklik imzası. */
    fun imza(seviye: Int): String = listeler(seviye).joinToString("|") { l ->
        dosya(l).let { "${l.tur}:${it.name}:${it.lastModified()}:${it.length()}" }
    }

    /** Değişen liste sayısını döner. Biri bile inemezse hata verir, inenler kalır. */
    suspend fun guncelle(seviye: Int): Int = withContext(Dispatchers.IO) {
        klasor.mkdirs()
        val sonuc = coroutineScope {
            listeler(seviye).map { l ->
                async {
                    try {
                        // Ağ ya da tünel tam o sırada değiştiyse yeni bağlantıyla bir kez daha dene.
                        Result.success(
                            try {
                                indir(l)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: IOException) {
                                indir(l)
                            },
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                }
            }.awaitAll()
        }
        sonuc.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
        sonuc.count { it.getOrThrow() }
    }

    private suspend fun indir(l: Blocklist): Boolean {
        val hedef = dosya(l)
        val istek = Request.Builder().url(l.adres)
        if (hedef.length() > 0 && etiket(l).exists()) {
            runCatching { etiket(l).readText().trim() }.getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?.let { istek.header("If-None-Match", it) }
        }
        client.newCall(istek.build()).execute().use { cevap ->
            if (cevap.code == 304) {
                hedef.setLastModified(System.currentTimeMillis())
                return false
            }
            if (!cevap.isSuccessful) throw IOException("${l.ad}: HTTP ${cevap.code}")
            val gecici = File(klasor, "${l.ad}.yeni")
            try {
                cevap.body.byteStream().use { g ->
                    gecici.outputStream().use { y ->
                        val buf = ByteArray(64 * 1024)
                        var top = 0L
                        while (true) {
                            val n = g.read(buf)
                            if (n < 0) break
                            coroutineContext.ensureActive()
                            top += n
                            if (top > MAX_LISTE_BAYT) throw IOException("${l.ad}: dosya çok büyük")
                            y.write(buf, 0, n)
                        }
                    }
                }
                val satir = gecici.useLines { s ->
                    s.count {
                        val t = it.trim()
                        t.isNotEmpty() && t[0] != '#' && t[0] != '<' && t[0] != '!'
                    }
                }
                if (satir < l.enAz) throw IOException("${l.ad}: liste eksik geldi ($satir satır)")
                if (!gecici.renameTo(hedef)) {
                    gecici.copyTo(hedef, overwrite = true)
                    gecici.delete()
                }
            } catch (t: Throwable) {
                gecici.delete()
                throw t
            }
            cevap.header("ETag")?.trim()?.takeIf { it.isNotEmpty() }
                ?.let { etiket(l).writeText(it) } ?: etiket(l).delete()
            return true
        }
    }

    companion object {
        private const val MAX_LISTE_BAYT = 64L * 1024 * 1024
    }
}

/** VPN açılıp kapanınca eski soketler ölü kalır; boşta bağlantı saklanırsa sonraki istek onda takılır. */
internal fun bostaTutma() = ConnectionPool(0, 1, TimeUnit.SECONDS)
