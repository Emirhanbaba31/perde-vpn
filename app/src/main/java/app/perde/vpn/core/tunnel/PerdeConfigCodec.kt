package app.perde.vpn.core.tunnel

import org.amnezia.awg.config.Config
import java.io.BufferedReader
import java.io.StringReader

object PerdeConfigCodec {

    private const val WARP_MTU = 1280
    private const val WARP_KEEPALIVE = 25

    fun buildWarpRuntimeConf(
        identity: WarpIdentity,
        endpoint: String,
        dpiPreset: DpiPreset,
        settings: AppSettings,
    ): String {
        val tuning = settings.effectiveTuning()
        val dns = tuning.dnsServers.joinToString(", ")
        val allowedIps = if (settings.lanBypassEnabled) {
            CidrSubtractor.fullTunnelWithLanBypass().joinToString(", ")
        } else {
            "0.0.0.0/0, ::/0"
        }
        return buildWarpIni(
            identity = identity,
            endpoint = endpoint,
            dpiPreset = dpiPreset,
            dnsLine = dns,
            allowedIpsLine = allowedIps,
            keepaliveSec = tuning.keepaliveSec,
        )
    }

    fun buildWarpExportConf(
        identity: WarpIdentity,
        endpoint: String,
        dpiPreset: DpiPreset,
        dnsServers: List<String>,
    ): String {
        val dns = dnsServers.ifEmpty { DnsPreset.CLOUDFLARE_FAST.servers }.joinToString(", ")
        return buildWarpIni(
            identity = identity,
            endpoint = endpoint,
            dpiPreset = dpiPreset,
            dnsLine = dns,
            allowedIpsLine = "0.0.0.0/0, ::/0",
            keepaliveSec = WARP_KEEPALIVE,
        )
    }

    private fun buildWarpIni(
        identity: WarpIdentity,
        endpoint: String,
        dpiPreset: DpiPreset,
        dnsLine: String,
        allowedIpsLine: String,
        keepaliveSec: Int = WARP_KEEPALIVE,
    ): String {
        val v4 = normalizeAddress(identity.ipv4Address, "/32")
        val v6 = normalizeAddress(identity.ipv6Address, "/128")
        val addresses = listOfNotNull(v4.takeIf { it.isNotBlank() }, v6.takeIf { it.isNotBlank() })
            .joinToString(", ")

        return buildString {
            appendLine("[Interface]")
            appendLine("PrivateKey = ${identity.privateKey}")
            appendLine("Address = $addresses")
            appendLine("DNS = $dnsLine")
            appendLine("MTU = $WARP_MTU")
            if (dpiPreset != DpiPreset.OFF) {
                appendLine("Jc = ${dpiPreset.jc}")
                appendLine("Jmin = ${dpiPreset.jmin}")
                appendLine("Jmax = ${dpiPreset.jmax}")
            }
            // Locked Cloudflare compatibility headers: NEVER modify for WARP.
            appendLine("S1 = 0")
            appendLine("S2 = 0")
            appendLine("H1 = 1")
            appendLine("H2 = 2")
            appendLine("H3 = 3")
            appendLine("H4 = 4")
            appendLine()
            appendLine("[Peer]")
            appendLine("PublicKey = ${identity.peerPublicKey}")
            appendLine("Endpoint = $endpoint")
            appendLine("AllowedIPs = $allowedIpsLine")
            if (keepaliveSec > 0) {
                appendLine("PersistentKeepalive = $keepaliveSec")
            }
        }.trimEnd()
    }

    fun buildCustomRuntimeConf(
        profile: CustomProfile,
        settings: AppSettings,
    ): String {
        val lines = profile.rawConf.lines()
        val hasInterfaceDns = hasKeyInSection(lines, "interface", "dns")
        val effectiveDnsIps = extractInterfaceDnsIps(lines).ifEmpty { settings.effectiveDnsServers() }
        val output = mutableListOf<String>()
        var currentSection = ""
        var injectedDns = false

        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                if (currentSection == "interface" && !hasInterfaceDns && !injectedDns) {
                    output += "DNS = ${settings.effectiveDnsServers().joinToString(", ")}"
                    injectedDns = true
                }
                currentSection = trimmed.substring(1, trimmed.length - 1).trim().lowercase()
                output += rawLine
                continue
            }

            if (currentSection == "peer" && trimmed.contains("=")) {
                val key = trimmed.substringBefore("=").trim()
                val value = trimmed.substringAfter("=").trim()
                if (key.equals("AllowedIPs", ignoreCase = true) && settings.lanBypassEnabled) {
                    val rewritten = rewriteFullTunnelAllowedIpsForLanBypass(value, effectiveDnsIps)
                    if (rewritten != null) {
                        output += "AllowedIPs = $rewritten"
                        continue
                    }
                }
            }
            output += rawLine
        }

        if (currentSection == "interface" && !hasInterfaceDns && !injectedDns) {
            output += "DNS = ${settings.effectiveDnsServers().joinToString(", ")}"
        }
        return output.joinToString("\n")
    }

    fun validateAndNormalizeImport(rawInput: String): ImportResult {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return ImportResult.Invalid("Yapılandırma metni boş.")
        }
        if (trimmed.startsWith("vpn://", ignoreCase = true)) {
            return ImportResult.AmneziaUriUnsupported
        }
        return try {
            val config = Config.parse(BufferedReader(StringReader(trimmed)))
            val host = config.peers.firstOrNull()?.endpoint?.orElse(null)?.host
            val suggestedName = if (!host.isNullOrBlank()) {
                "Profil ($host)"
            } else {
                "Özel Profil"
            }
            ImportResult.Valid(suggestedName = suggestedName, normalizedConf = trimmed)
        } catch (e: Exception) {
            ImportResult.Invalid(e.message ?: "Geçersiz WireGuard / AmneziaWG yapılandırması.")
        }
    }

    fun isCustomConfFullTunnel(rawConf: String): Boolean {
        var currentSection = ""
        for (line in rawConf.lines()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                currentSection = trimmed.substring(1, trimmed.length - 1).trim().lowercase()
            } else if (currentSection == "peer" && trimmed.contains("=")) {
                val key = trimmed.substringBefore("=").trim()
                if (key.equals("AllowedIPs", ignoreCase = true)) {
                    val tokens = trimmed.substringAfter("=")
                        .split(",")
                        .map { it.trim() }
                    if (tokens.any { it == "0.0.0.0/0" || it == "::/0" }) {
                        return true
                    }
                }
            }
        }
        return false
    }

    fun parseToAwgConfig(
        confText: String,
        excludedPackages: Set<String>,
        selfPackageName: String = "app.perde.vpn",
        appSplitMode: AppSplitMode = AppSplitMode.EXCLUDE,
        includedPackages: Set<String> = emptySet(),
        onOverrideNote: ((String) -> Unit)? = null,
    ): Config {
        val safeExcluded = excludedPackages
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != selfPackageName }
            .toSortedSet()
        val safeIncluded = includedPackages
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != selfPackageName }
            .toSortedSet()

        val lines = confText.lines()
        val hasIncludedApps = hasKeyInSection(lines, "interface", "includedapplications")
        val hasExistingExcluded = hasKeyInSection(lines, "interface", "excludedapplications")

        val finalConf = when {
            hasIncludedApps -> confText
            appSplitMode == AppSplitMode.INCLUDE && safeIncluded.isNotEmpty() -> {
                val baseLines = if (hasExistingExcluded) {
                    onOverrideNote?.invoke(
                        "Yalnızca Seçililer modu aktif olduğu için profildeki ExcludedApplications satırı yerine kullanıcı dahil listesi uygulandı.",
                    )
                    stripKeyInSection(lines, "interface", "excludedapplications")
                } else {
                    lines
                }
                // Keep selfPackageName inside IncludedApplications so in-tunnel trace verification
                // continues to traverse the VPN while protected /reg sockets still bypass Lockdown.
                injectIncludedApplications(baseLines, (safeIncluded + selfPackageName).toSortedSet())
            }
            appSplitMode == AppSplitMode.INCLUDE -> {
                // Empty include list falls back to full-device tunnel while still stripping selfPackageName.
                if (hasExistingExcluded) {
                    injectExcludedApplications(lines, emptySet(), selfPackageName)
                } else {
                    confText
                }
            }
            safeExcluded.isEmpty() && !hasExistingExcluded -> confText
            else -> injectExcludedApplications(lines, safeExcluded, selfPackageName)
        }
        return Config.parse(BufferedReader(StringReader(finalConf)))
    }

    private fun injectIncludedApplications(
        lines: List<String>,
        included: Set<String>,
    ): String {
        val out = mutableListOf<String>()
        var currentSection = ""
        var injected = false

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                if (currentSection == "interface" && !injected && included.isNotEmpty()) {
                    out += "IncludedApplications = ${included.joinToString(", ")}"
                    injected = true
                }
                currentSection = trimmed.substring(1, trimmed.length - 1).trim().lowercase()
                out += line
                continue
            }
            out += line
        }
        if (currentSection == "interface" && !injected && included.isNotEmpty()) {
            out += "IncludedApplications = ${included.joinToString(", ")}"
        }
        return out.joinToString("\n")
    }

    private fun injectExcludedApplications(
        lines: List<String>,
        excluded: Set<String>,
        selfPackageName: String,
    ): String {
        val out = mutableListOf<String>()
        var currentSection = ""
        var replaced = false

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                if (currentSection == "interface" && !replaced && excluded.isNotEmpty()) {
                    out += "ExcludedApplications = ${excluded.joinToString(", ")}"
                    replaced = true
                }
                currentSection = trimmed.substring(1, trimmed.length - 1).trim().lowercase()
                out += line
                continue
            }

            if (currentSection == "interface" && trimmed.contains("=")) {
                val key = trimmed.substringBefore("=").trim()
                if (key.equals("ExcludedApplications", ignoreCase = true)) {
                    val existing = trimmed.substringAfter("=")
                        .split(",")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() && it != selfPackageName }
                    val merged = (existing + excluded).toSortedSet()
                    if (merged.isNotEmpty()) {
                        out += "ExcludedApplications = ${merged.joinToString(", ")}"
                    }
                    replaced = true
                    continue
                }
            }
            out += line
        }
        if (currentSection == "interface" && !replaced && excluded.isNotEmpty()) {
            out += "ExcludedApplications = ${excluded.joinToString(", ")}"
        }
        return out.joinToString("\n")
    }

    private fun rewriteFullTunnelAllowedIpsForLanBypass(
        rawAllowedIps: String,
        dnsIps: List<String>,
    ): String? {
        val tokens = rawAllowedIps.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val hasFullV4 = tokens.any { it == "0.0.0.0/0" }
        val hasFullV6 = tokens.any { it == "::/0" }
        if (!hasFullV4 && !hasFullV6) return null

        val rebuilt = LinkedHashSet<String>()
        for (token in tokens) {
            when (token) {
                "0.0.0.0/0" -> rebuilt += CidrSubtractor.subtractIpv4(
                    listOf("0.0.0.0/0"),
                    CidrSubtractor.IPV4_LAN_AND_MULTICAST_EXCLUDES,
                )

                "::/0" -> rebuilt += CidrSubtractor.subtractIpv6(
                    listOf("::/0"),
                    CidrSubtractor.IPV6_LAN_AND_MULTICAST_EXCLUDES,
                )

                else -> rebuilt += token
            }
        }
        // Keep host routes (/32 or /128) for configured DNS servers so tunnel-side private DNS never leaks.
        for (dns in dnsIps) {
            if (dns.contains(":") && hasFullV6) {
                rebuilt += "$dns/128"
            } else if (dns.contains(".") && hasFullV4) {
                rebuilt += "$dns/32"
            }
        }
        return rebuilt.joinToString(", ")
    }

    private fun extractInterfaceDnsIps(lines: List<String>): List<String> {
        var current = ""
        val ips = mutableListOf<String>()
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                current = trimmed.substring(1, trimmed.length - 1).trim().lowercase()
            } else if (current == "interface" && trimmed.contains("=")) {
                val key = trimmed.substringBefore("=").trim()
                if (key.equals("DNS", ignoreCase = true)) {
                    trimmed.substringAfter("=")
                        .split(",")
                        .map { it.trim() }
                        .filter { AppSettings.isLikelyIpLiteral(it) }
                        .let(ips::addAll)
                }
            }
        }
        return ips
    }

    private fun stripKeyInSection(lines: List<String>, section: String, key: String): List<String> {
        var current = ""
        val out = mutableListOf<String>()
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                current = trimmed.substring(1, trimmed.length - 1).trim().lowercase()
                out += line
                continue
            }
            if (current == section && trimmed.contains("=")) {
                val k = trimmed.substringBefore("=").trim()
                if (k.equals(key, ignoreCase = true)) continue
            }
            out += line
        }
        return out
    }

    private fun hasKeyInSection(lines: List<String>, section: String, key: String): Boolean {
        var current = ""
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                current = trimmed.substring(1, trimmed.length - 1).trim().lowercase()
            } else if (current == section && trimmed.contains("=")) {
                val k = trimmed.substringBefore("=").trim()
                if (k.equals(key, ignoreCase = true)) return true
            }
        }
        return false
    }

    private fun normalizeAddress(addr: String, defaultSuffix: String): String {
        val trimmed = addr.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.contains("/")) trimmed else "$trimmed$defaultSuffix"
    }
}
