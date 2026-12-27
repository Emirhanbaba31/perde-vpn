package app.perde.vpn.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.ConnectException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.math.abs

/** Telefonla modem arasındaki bağlantının ölçümü. Okunamayan değer null kalır. */
data class AgOlcumu(
    val wifi: Boolean = false,
    /** Sinyal, dBm */
    val rssi: Int? = null,
    /** MHz */
    val frekans: Int? = null,
    val hizMbps: Int? = null,
    val modemMs: Int? = null,
    val modemOynamaMs: Int? = null,
)

/** Konum izni istemez; ağ adını okumaz. */
class WifiOlcer(
    context: Context,
    private val altAg: () -> Network?,
    private val protect: (Socket) -> Boolean,
    private val vpnAcik: () -> Boolean,
) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)

    suspend fun olc(): AgOlcumu = withContext(Dispatchers.IO) {
        val ag = altAg() ?: return@withContext AgOlcumu()
        val yetenek = cm.getNetworkCapabilities(ag)
        if (yetenek?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true) return@withContext AgOlcumu()
        val bilgi = wifiBilgisi(yetenek)
        val gecikme = mutableListOf<Int>()
        val gecit = modemAdresi(ag)
        val kapi = gecit?.let { g -> KAPILAR.firstOrNull { ensureActive(); kapiGecikmesi(g, it) != null } }
        if (gecit != null && kapi != null) {
            repeat(ORNEK) {
                ensureActive()
                kapiGecikmesi(gecit, kapi)?.let(gecikme::add)
            }
        }
        val orta = gecikme.sorted().getOrNull(gecikme.size / 2)
        AgOlcumu(
            wifi = true,
            rssi = bilgi?.rssi?.takeIf { it in -120..-1 },
            frekans = bilgi?.frequency?.takeIf { it > 0 },
            hizMbps = bilgi?.linkSpeed?.takeIf { it > 0 },
            modemMs = orta,
            modemOynamaMs = orta?.let { o -> gecikme.map { abs(it - o) }.sorted()[gecikme.size / 2] },
        )
    }

    @Suppress("DEPRECATION")
    private fun wifiBilgisi(yetenek: NetworkCapabilities): WifiInfo? {
        val yeni = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) yetenek.transportInfo as? WifiInfo else null
        return yeni ?: runCatching { wifi?.connectionInfo }.getOrNull()
    }

    private fun modemAdresi(ag: Network): InetAddress? =
        cm.getLinkProperties(ag)?.routes
            ?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address && it.gateway?.isAnyLocalAddress == false }
            ?.gateway

    /** Bağlantı kurulması da reddedilmesi de modemin yanıtıdır; süresi gidiş dönüş gecikmesini verir. */
    private fun kapiGecikmesi(adres: InetAddress, kapi: Int): Int? = try {
        Socket().use { s ->
            s.bind(null) // protect() için soket önce açılmış olmalı
            // Tünelden geçen bir ölçüm modemi değil Cloudflare'i ölçerdi.
            if (vpnAcik() && !protect(s)) return null
            val t = System.nanoTime()
            try {
                s.connect(InetSocketAddress(adres, kapi), ZAMAN_ASIMI_MS)
            } catch (e: ConnectException) {
                if (generateSequence<Throwable>(e) { it.cause }.none { "ECONNREFUSED" in it.message.orEmpty() }) return null
            }
            ((System.nanoTime() - t) / 1_000_000L).toInt().coerceAtLeast(1)
        }
    } catch (_: IOException) {
        null
    }

    private companion object {
        val KAPILAR = listOf(53, 80, 443)
        const val ORNEK = 7
        const val ZAMAN_ASIMI_MS = 700
    }
}
