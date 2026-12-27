package app.perde.vpn.core.tunnel

import org.amnezia.awg.config.Config
import org.amnezia.awg.config.Interface

/**
 * Yalnız sunucu adresi ve gizleme ayarı değişiyorsa çalışan tünele gönderilecek UAPI isteği; yoksa null.
 *
 * VPN arayüzüne dokunulmadığı için geçişte hiçbir bağlantı tünel dışına çıkamaz ve açık bağlantılar kopmaz.
 * Eş silinip yeniden eklenir: sayaçları ve oturumu sıfırlanır, yeni sunucuyla el sıkışma hemen başlar.
 */
internal object YerindeYol {
    private val SAYISAL_ADRES = Regex("^(\\d{1,3}(\\.\\d{1,3}){3}|[0-9a-fA-F:]*:[0-9a-fA-F:.]*)$")
    private val GIZLEME = Regex("^J(c|min|max)\\s*=.*", RegexOption.IGNORE_CASE)

    private fun kalan(i: Interface): List<String> =
        i.toAwgQuickString(false).lines().map { it.trim() }.filterNot { it.isEmpty() || GIZLEME.matches(it) }.sorted()

    fun istek(eski: Config, yeni: Config): String? {
        val a = eski.peers.singleOrNull() ?: return null
        val b = yeni.peers.singleOrNull() ?: return null
        if (kalan(eski.`interface`) != kalan(yeni.`interface`)) return null
        if (a.publicKey != b.publicKey || a.preSharedKey != b.preSharedKey || a.allowedIps != b.allowedIps) return null
        val uc = b.endpoint.orElse(null) ?: return null
        val adres = uc.host.trim('[', ']')
        if (!SAYISAL_ADRES.matches(adres)) return null
        // Çekirdek çalışırken gizlemeyi sıfırlamayı kabul etmez.
        val i = yeni.`interface`
        val gizleme = listOf(i.junkPacketCount, i.junkPacketMinSize, i.junkPacketMaxSize).map { it.orElse(0) }
        if (gizleme.any { it <= 0 }) return null
        return buildString {
            append("jc=${gizleme[0]}\njmin=${gizleme[1]}\njmax=${gizleme[2]}\nreplace_peers=true\n")
            append("public_key=${b.publicKey.toHex()}\n")
            b.preSharedKey.ifPresent { append("preshared_key=${it.toHex()}\n") }
            append("endpoint=${if (':' in adres) "[$adres]" else adres}:${uc.port}\n")
            b.allowedIps.forEach { append("allowed_ip=${it.address.hostAddress}/${it.mask}\n") }
            append("persistent_keepalive_interval=${b.persistentKeepalive.orElse(0)}\n")
        }
    }
}
