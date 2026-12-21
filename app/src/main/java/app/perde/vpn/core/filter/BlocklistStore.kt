package app.perde.vpn.core.filter

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Engelleme listelerini indirir ve diskte tutar. Bozuk indirme eski listeyi asla ezmez. */
class BlocklistStore(
    private val klasor: File,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build(),
    private val listeler: (Int) -> List<Blocklist> = Blocklists::of,
) {
    private fun dosya(l: Blocklist) = File(klasor, "${l.ad}.txt")
    private fun etiket(l: Blocklist) = File(klasor, "${l.ad}.etag")

    fun hazir(seviye: Int): Boolean = listeler(seviye).all { dosya(it).length() > 0 }

    /** Çekirdeğin beklediği "tür:yol" satırları. */
    fun tanim(seviye: Int): String =
        listeler(seviye).filter { dosya(it).length() > 0 }.joinToString("\n") { "${it.tur}:${dosya(it).absolutePath}" }

    fun sonGuncelleme(seviye: Int): Long = listeler(seviye).minOf { dosya(it).lastModified() }

    /** Değişen liste sayısını döner. Biri bile inemezse hata verir, inenler kalır. */
    suspend fun guncelle(seviye: Int): Int = withContext(Dispatchers.IO) {
        klasor.mkdirs()
        val sonuc = coroutineScope { listeler(seviye).map { async { runCatching { indir(it) } } }.awaitAll() }
        sonuc.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
        sonuc.count { it.getOrThrow() }
    }

    private fun indir(l: Blocklist): Boolean {
        val hedef = dosya(l)
        val istek = Request.Builder().url(l.adres)
        if (hedef.length() > 0 && etiket(l).exists()) istek.header("If-None-Match", etiket(l).readText())
        client.newCall(istek.build()).execute().use { cevap ->
            if (cevap.code == 304) {
                hedef.setLastModified(System.currentTimeMillis())
                return false
            }
            if (!cevap.isSuccessful) throw IOException("${l.ad}: HTTP ${cevap.code}")
            val gecici = File(klasor, "${l.ad}.yeni")
            cevap.body.byteStream().use { g -> gecici.outputStream().use { g.copyTo(it) } }
            val satir = gecici.useLines { s -> s.count { it.isNotBlank() && it[0] != '#' && it[0] != '<' } }
            if (satir < l.enAz) {
                gecici.delete()
                throw IOException("${l.ad}: liste eksik geldi ($satir satır)")
            }
            if (!gecici.renameTo(hedef)) {
                gecici.copyTo(hedef, overwrite = true)
                gecici.delete()
            }
            cevap.header("ETag")?.let { etiket(l).writeText(it) } ?: etiket(l).delete()
            return true
        }
    }
}
