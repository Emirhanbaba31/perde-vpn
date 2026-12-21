package app.perde.vpn.core.tunnel

data class PcWarpBundleEntry(
    val fileName: String,
    val endpoint: String,
    val dpiPreset: DpiPreset,
    val confText: String,
)

/**
 * Builds a 3-profile Windows AmneziaWG bundle from a dedicated PC WARP identity.
 *
 * Each profile uses a distinct IP/port/DPI combination for Turkish ISP DPI resilience
 * and full-tunnel AllowedIPs (0.0.0.0/0, ::/0) so official AmneziaWG for Windows enables
 * its built-in WFP kill switch and DNS-leak protection automatically.
 */
object PcWarpBundleBuilder {

    private const val DEFAULT_PRIMARY = "162.159.192.1:2408"
    private const val SECONDARY_ENDPOINT = "162.159.193.1:500"
    private const val SECONDARY_ALT = "162.159.192.1:500"
    private const val TERTIARY_ENDPOINT = "188.114.97.1:4500"
    private const val TERTIARY_ALT = "188.114.98.1:4500"

    fun buildThreeProfileBundle(
        pcIdentity: WarpIdentity,
        preferredEndpoint: String?,
        dnsServers: List<String>,
    ): List<PcWarpBundleEntry> {
        val primary = preferredEndpoint?.trim()?.takeIf { it.contains(":") } ?: DEFAULT_PRIMARY
        val secondary = if (primary.equals(SECONDARY_ENDPOINT, ignoreCase = true)) {
            SECONDARY_ALT
        } else {
            SECONDARY_ENDPOINT
        }
        val tertiary = if (primary.equals(TERTIARY_ENDPOINT, ignoreCase = true)) {
            TERTIARY_ALT
        } else {
            TERTIARY_ENDPOINT
        }

        val specs = listOf(
            Triple("Kadife-1-Hizli.conf", primary, DpiPreset.BALANCED),
            Triple("Kadife-2-Yedek.conf", secondary, DpiPreset.BALANCED),
            Triple("Kadife-3-Agresif.conf", tertiary, DpiPreset.AGGRESSIVE),
        )

        return specs.map { (fileName, endpoint, preset) ->
            PcWarpBundleEntry(
                fileName = fileName,
                endpoint = endpoint,
                dpiPreset = preset,
                confText = PerdeConfigCodec.buildWarpExportConf(
                    identity = pcIdentity,
                    endpoint = endpoint,
                    dpiPreset = preset,
                    dnsServers = dnsServers,
                ),
            )
        }
    }
}
