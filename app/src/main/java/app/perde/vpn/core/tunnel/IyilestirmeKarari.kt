package app.perde.vpn.core.tunnel

import app.perde.vpn.core.network.AgOlcumu

enum class Oneri { MODEME_YAKLAS, BES_GHZ, MODEM_YOGUN, INTERNET_YAVAS }

enum class SorunYeri { YOK, WIFI, INTERNET, BILINMIYOR }

/** "Wi-Fi'yi iyileştir" düğmesinin karar kuralları; Android'e bağlı değildir. */
object IyilestirmeKarari {
    private const val ZAYIF_DBM = -70
    private const val YAVAS_MODEM_MS = 25
    private const val OYNAK_MODEM_MS = 15
    private const val YAVAS_INTERNET_MS = 80L

    /** Ölçüm gürültüsü iyileşme sayılmasın: gecikme ve oynama toplamı en az 3 ms ve yüzde 10 düşmeli. */
    fun belirginIyi(once: RttMeasurement, sonra: RttMeasurement): Boolean {
        val a = once.medianMs + once.jitterMs
        val b = sonra.medianMs + sonra.jitterMs
        return a - b >= maxOf(3L, (a + 9) / 10)
    }

    private fun zayif(ag: AgOlcumu) = ag.wifi && ag.rssi != null && ag.rssi <= ZAYIF_DBM

    private fun modemYavas(ag: AgOlcumu) =
        ag.wifi && ((ag.modemMs ?: 0) >= YAVAS_MODEM_MS || (ag.modemOynamaMs ?: 0) >= OYNAK_MODEM_MS)

    fun oneriler(ag: AgOlcumu, rtt: RttMeasurement?): List<Oneri> = buildList {
        val zayif = zayif(ag)
        if (zayif) add(Oneri.MODEME_YAKLAS)
        // 5 GHz'in menzili daha kısa; sinyal zaten zayıfsa önermek işi kötüleştirir.
        if (ag.wifi && !zayif && ag.frekans != null && ag.frekans in 2400..2500) add(Oneri.BES_GHZ)
        if (!zayif && modemYavas(ag)) add(Oneri.MODEM_YOGUN)
        if (isEmpty() && rtt != null && rtt.medianMs >= YAVAS_INTERNET_MS) add(Oneri.INTERNET_YAVAS)
    }.take(2)

    fun sorunYeri(ag: AgOlcumu, rtt: RttMeasurement?): SorunYeri = when {
        zayif(ag) || modemYavas(ag) -> SorunYeri.WIFI
        rtt == null -> SorunYeri.BILINMIYOR
        rtt.medianMs >= YAVAS_INTERNET_MS -> SorunYeri.INTERNET
        else -> SorunYeri.YOK
    }

    /** "Hızlı" ayarı DNS'i 1.1.1.1'e çevirir; kullanıcının seçtiği başka bir DNS varsa dokunulmaz. */
    fun hizliyaGecilsinMi(a: AppSettings): Boolean =
        a.speedBoostPreset == SpeedBoostPreset.OFF &&
            a.dataSaverPreset == DataSaverPreset.OFF &&
            (a.dnsPreset == DnsPreset.CLOUDFLARE_FAST || a.dnsPreset == DnsPreset.CUSTOM)
}
