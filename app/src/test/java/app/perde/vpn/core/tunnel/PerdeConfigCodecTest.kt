package app.perde.vpn.core.tunnel

import app.perde.vpn.core.filter.FilterSettings
import org.amnezia.awg.crypto.KeyPair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerdeConfigCodecTest {

    private fun sampleWarpIdentity(): WarpIdentity {
        val kp = KeyPair()
        val peerKp = KeyPair()
        return WarpIdentity(
            deviceId = "dev-1",
            token = "tok-1",
            privateKey = kp.privateKey.toBase64(),
            publicKey = kp.publicKey.toBase64(),
            peerPublicKey = peerKp.publicKey.toBase64(),
            ipv4Address = "172.16.0.2/32",
            ipv6Address = "2606:4700:110:8bd5::2/128",
            licenseKey = "lic-1",
            clientId = "VYX7",
            warpPlus = false,
        )
    }

    @Test
    fun warpRuntimeConfLocksCloudflareHeadersAndMtu() {
        val identity = sampleWarpIdentity()
        val settings = AppSettings(
            dpiPreset = DpiPreset.BALANCED,
            dnsPreset = DnsPreset.CLOUDFLARE_FAST,
            lanBypassEnabled = true,
        )
        val conf = PerdeConfigCodec.buildWarpRuntimeConf(
            identity = identity,
            endpoint = "162.159.192.1:2408",
            dpiPreset = DpiPreset.BALANCED,
            settings = settings,
        )

        assertTrue(conf.contains("MTU = 1280"))
        assertTrue(conf.contains("Jc = 40"))
        assertTrue(conf.contains("Jmin = 25"))
        assertTrue(conf.contains("Jmax = 450"))
        assertTrue(conf.contains("S1 = 0"))
        assertTrue(conf.contains("S2 = 0"))
        assertTrue(conf.contains("H1 = 1"))
        assertTrue(conf.contains("H2 = 2"))
        assertTrue(conf.contains("H3 = 3"))
        assertTrue(conf.contains("H4 = 4"))
        assertTrue(conf.contains("Endpoint = 162.159.192.1:2408"))
        assertFalse("LAN bypass runtime config must not use raw 0.0.0.0/0", conf.contains("AllowedIPs = 0.0.0.0/0"))

        val parsed = PerdeConfigCodec.parseToAwgConfig(conf, excludedPackages = setOf("com.bank.app"))
        assertEquals(1280, parsed.`interface`.mtu.orElse(-1))
        assertEquals(setOf("com.bank.app"), parsed.`interface`.excludedApplications)
    }

    @Test
    fun warpExportConfUsesCompactFullTunnelAllowedIps() {
        val identity = sampleWarpIdentity()
        val exportConf = PerdeConfigCodec.buildWarpExportConf(
            identity = identity,
            endpoint = "162.159.192.1:2408",
            dpiPreset = DpiPreset.BALANCED,
            dnsServers = DnsPreset.CLOUDFLARE_FAST.servers,
        )

        assertTrue(exportConf.contains("AllowedIPs = 0.0.0.0/0, ::/0"))
        assertTrue("Export config must stay compact for QR scannability, was ${exportConf.length}", exportConf.length < 550)
    }

    @Test
    fun customSplitRouteConfPreservesPrivateAllowedIpsAndDnsEvenWhenLanBypassOn() {
        val kp = KeyPair()
        val peerKp = KeyPair()
        val raw = """
            [Interface]
            PrivateKey = ${kp.privateKey.toBase64()}
            Address = 10.8.0.2/24
            DNS = 10.8.0.1
            Jc = 5
            S1 = 15
            S2 = 25
            H1 = 101
            H2 = 202
            H3 = 303
            H4 = 404

            [Peer]
            PublicKey = ${peerKp.publicKey.toBase64()}
            Endpoint = 203.0.113.10:51820
            AllowedIPs = 10.8.0.0/24
        """.trimIndent()

        val profile = CustomProfile(id = "c1", name = "Office", rawConf = raw, createdAtMs = 1L)
        val settings = AppSettings(
            dnsPreset = DnsPreset.ADGUARD,
            lanBypassEnabled = true,
        )

        val runtime = PerdeConfigCodec.buildCustomRuntimeConf(profile, settings)
        assertTrue(runtime.contains("AllowedIPs = 10.8.0.0/24"))
        assertTrue(runtime.contains("DNS = 10.8.0.1"))
        assertTrue(runtime.contains("S1 = 15"))
        assertTrue(runtime.contains("H1 = 101"))
    }

    @Test
    fun customFullTunnelConfAppliesLanBypassAndFallbackDnsWhenDnsMissing() {
        val kp = KeyPair()
        val peerKp = KeyPair()
        val raw = """
            [Interface]
            PrivateKey = ${kp.privateKey.toBase64()}
            Address = 10.66.66.2/32

            [Peer]
            PublicKey = ${peerKp.publicKey.toBase64()}
            Endpoint = 198.51.100.5:51820
            AllowedIPs = 0.0.0.0/0, ::/0
        """.trimIndent()

        val profile = CustomProfile(id = "c2", name = "Full", rawConf = raw, createdAtMs = 1L)
        val settings = AppSettings(
            dnsPreset = DnsPreset.ADGUARD,
            lanBypassEnabled = true,
        )

        val runtime = PerdeConfigCodec.buildCustomRuntimeConf(profile, settings)
        assertTrue(runtime.contains("DNS = 94.140.14.14, 94.140.15.15"))
        assertFalse(runtime.contains("AllowedIPs = 0.0.0.0/0"))
    }

    @Test
    fun validateImportRejectsAmneziaVpnUriWithSpecificError() {
        val result = PerdeConfigCodec.validateAndNormalizeImport("vpn://AAAAeJxLzs8...")
        assertEquals(ImportResult.AmneziaUriUnsupported, result)
    }

    @Test
    fun parseToAwgConfigNeverExcludesSelfPackage() {
        val identity = sampleWarpIdentity()
        val conf = PerdeConfigCodec.buildWarpRuntimeConf(
            identity = identity,
            endpoint = "162.159.192.1:2408",
            dpiPreset = DpiPreset.LIGHT,
            settings = AppSettings(lanBypassEnabled = false),
        )
        val parsed = PerdeConfigCodec.parseToAwgConfig(
            confText = conf,
            excludedPackages = setOf("app.perde.vpn", "com.bank.tr"),
            selfPackageName = "app.perde.vpn",
        )
        assertEquals(setOf("com.bank.tr"), parsed.`interface`.excludedApplications)
        assertFalse(parsed.`interface`.excludedApplications.contains("app.perde.vpn"))
    }

    @Test
    fun parseToAwgConfigStripsSelfPackageEvenWhenGlobalExcludedIsEmpty() {
        val kp = KeyPair()
        val peerKp = KeyPair()
        val raw = """
            [Interface]
            PrivateKey = ${kp.privateKey.toBase64()}
            Address = 10.66.66.2/32
            ExcludedApplications = app.perde.vpn, com.bank.tr

            [Peer]
            PublicKey = ${peerKp.publicKey.toBase64()}
            Endpoint = 198.51.100.5:51820
            AllowedIPs = 0.0.0.0/0
        """.trimIndent()

        val parsed = PerdeConfigCodec.parseToAwgConfig(
            confText = raw,
            excludedPackages = emptySet(),
            selfPackageName = "app.perde.vpn",
        )
        assertFalse(parsed.`interface`.excludedApplications.contains("app.perde.vpn"))
        assertTrue(parsed.`interface`.excludedApplications.contains("com.bank.tr"))
    }

    @Test
    fun customFullTunnelWithPrivateDnsRetainsDnsHostRouteUnderLanBypass() {
        val kp = KeyPair()
        val peerKp = KeyPair()
        val raw = """
            [Interface]
            PrivateKey = ${kp.privateKey.toBase64()}
            Address = 10.66.66.2/32
            DNS = 10.66.66.1

            [Peer]
            PublicKey = ${peerKp.publicKey.toBase64()}
            Endpoint = 198.51.100.5:51820
            AllowedIPs = 0.0.0.0/0
        """.trimIndent()

        val runtime = PerdeConfigCodec.buildCustomRuntimeConf(
            profile = CustomProfile("c3", "Corp", raw, 1L),
            settings = AppSettings(lanBypassEnabled = true),
        )
        assertTrue(
            "Private DNS inside tunnel should keep /32 host route when LAN bypass is ON",
            runtime.contains("10.66.66.1/32"),
        )
    }

    @Test
    fun dataSaverUltraOmitsPersistentKeepaliveAndUsesAdGuardWhileKeepingCloudflareLock() {
        val identity = sampleWarpIdentity()
        val filterActiveSettings = AppSettings(
            dpiPreset = DpiPreset.BALANCED,
            dataSaverPreset = DataSaverPreset.ULTRA,
            dnsPreset = DnsPreset.CLOUDFLARE_FAST,
            lanBypassEnabled = false,
            filter = FilterSettings(acik = true, yedekDns = false),
        )
        assertFalse(filterActiveSettings.isDnsOverriddenByDataSaver())
        assertEquals(DnsPreset.CLOUDFLARE_FAST.servers, filterActiveSettings.effectiveDnsServers())
        assertEquals(DpiPreset.LIGHT, filterActiveSettings.effectiveDpiPreset())

        val filterActiveConf = PerdeConfigCodec.buildWarpRuntimeConf(
            identity = identity,
            endpoint = "162.159.192.1:2408",
            dpiPreset = filterActiveSettings.effectiveDpiPreset(),
            settings = filterActiveSettings,
        )
        assertFalse("ULTRA data saver must omit PersistentKeepalive", filterActiveConf.contains("PersistentKeepalive"))
        assertTrue(filterActiveConf.contains("DNS = 1.1.1.1, 1.0.0.1"))

        val adGuardFallbackSettings = filterActiveSettings.copy(
            filter = FilterSettings(acik = true, yedekDns = true),
        )
        assertTrue(adGuardFallbackSettings.isDnsOverriddenByDataSaver())
        assertEquals(DnsPreset.ADGUARD.servers, adGuardFallbackSettings.effectiveDnsServers())

        val filterOffSettings = filterActiveSettings.copy(
            filter = FilterSettings(acik = false),
        )
        assertTrue(filterOffSettings.isDnsOverriddenByDataSaver())
        assertEquals(DnsPreset.ADGUARD.servers, filterOffSettings.effectiveDnsServers())

        val conf = PerdeConfigCodec.buildWarpRuntimeConf(
            identity = identity,
            endpoint = "162.159.192.1:2408",
            dpiPreset = filterOffSettings.effectiveDpiPreset(),
            settings = filterOffSettings,
        )

        assertFalse("ULTRA data saver must omit PersistentKeepalive", conf.contains("PersistentKeepalive"))
        assertTrue(conf.contains("DNS = 94.140.14.14, 94.140.15.15"))
        assertTrue(conf.contains("MTU = 1280"))
        assertTrue(conf.contains("S1 = 0"))
        assertTrue(conf.contains("S2 = 0"))
        assertTrue(conf.contains("H1 = 1"))
        assertTrue(conf.contains("H2 = 2"))
        assertTrue(conf.contains("H3 = 3"))
        assertTrue(conf.contains("H4 = 4"))

        val parsed = PerdeConfigCodec.parseToAwgConfig(conf, excludedPackages = emptySet())
        assertFalse(parsed.peers.first().persistentKeepalive.isPresent)
    }

    @Test
    fun dataSaverRespectsCustomDnsAndDoesNotAffectWarpExport() {
        val identity = sampleWarpIdentity()
        val customDnsSettings = AppSettings(
            dataSaverPreset = DataSaverPreset.AGGRESSIVE,
            dnsPreset = DnsPreset.CUSTOM,
            customDns = "9.9.9.9, 149.112.112.112",
        )
        assertFalse(customDnsSettings.isDnsOverriddenByDataSaver())
        assertEquals(listOf("9.9.9.9", "149.112.112.112"), customDnsSettings.effectiveDnsServers())

        val cfSettings = AppSettings(
            dataSaverPreset = DataSaverPreset.ULTRA,
            dnsPreset = DnsPreset.CLOUDFLARE_FAST,
        )
        val exportConf = PerdeConfigCodec.buildWarpExportConf(
            identity = identity,
            endpoint = "162.159.192.1:2408",
            dpiPreset = DpiPreset.BALANCED,
            dnsServers = cfSettings.resolveDnsServers(),
        )
        assertTrue("Export must keep standard keepalive", exportConf.contains("PersistentKeepalive = 25"))
        assertTrue("Export must keep user's own DNS", exportConf.contains("DNS = 1.1.1.1, 1.0.0.1"))
    }

    @Test
    fun dataSaverPreservesCustomProfileOwnDnsKeepaliveAndJunkWhileInjectingAdGuardWhenDnsMissing() {
        val kp = KeyPair()
        val peerKp = KeyPair()
        val withOwnDns = """
            [Interface]
            PrivateKey = ${kp.privateKey.toBase64()}
            Address = 10.8.0.2/24
            DNS = 10.8.0.1
            Jc = 90

            [Peer]
            PublicKey = ${peerKp.publicKey.toBase64()}
            Endpoint = 198.51.100.5:51820
            AllowedIPs = 10.8.0.0/24
            PersistentKeepalive = 15
        """.trimIndent()

        val ultraSettings = AppSettings(
            dataSaverPreset = DataSaverPreset.ULTRA,
            dnsPreset = DnsPreset.CLOUDFLARE_FAST,
            lanBypassEnabled = true,
        )
        val runtimeWithOwn = PerdeConfigCodec.buildCustomRuntimeConf(
            CustomProfile("c4", "Private", withOwnDns, 1L),
            ultraSettings,
        )
        assertTrue(runtimeWithOwn.contains("DNS = 10.8.0.1"))
        assertTrue(runtimeWithOwn.contains("Jc = 90"))
        assertTrue(runtimeWithOwn.contains("PersistentKeepalive = 15"))

        val withoutDns = """
            [Interface]
            PrivateKey = ${kp.privateKey.toBase64()}
            Address = 10.8.0.2/24

            [Peer]
            PublicKey = ${peerKp.publicKey.toBase64()}
            Endpoint = 198.51.100.5:51820
            AllowedIPs = 0.0.0.0/0
        """.trimIndent()
        val runtimeWithFilterOn = PerdeConfigCodec.buildCustomRuntimeConf(
            CustomProfile("c5", "NoDns", withoutDns, 1L),
            AppSettings(
                dataSaverPreset = DataSaverPreset.LIGHT,
                dnsPreset = DnsPreset.CLOUDFLARE_FAST,
                filter = FilterSettings(acik = true, yedekDns = false),
            ),
        )
        assertTrue(runtimeWithFilterOn.contains("DNS = 1.1.1.1, 1.0.0.1"))

        val runtimeWithBackupDns = PerdeConfigCodec.buildCustomRuntimeConf(
            CustomProfile("c5", "NoDns", withoutDns, 1L),
            AppSettings(
                dataSaverPreset = DataSaverPreset.LIGHT,
                dnsPreset = DnsPreset.CLOUDFLARE_FAST,
                filter = FilterSettings(acik = true, yedekDns = true),
            ),
        )
        assertTrue(runtimeWithBackupDns.contains("DNS = 94.140.14.14, 94.140.15.15"))

        val runtimeWithoutDns = PerdeConfigCodec.buildCustomRuntimeConf(
            CustomProfile("c5", "NoDns", withoutDns, 1L),
            AppSettings(
                dataSaverPreset = DataSaverPreset.LIGHT,
                dnsPreset = DnsPreset.CLOUDFLARE_FAST,
                filter = FilterSettings(acik = false),
            ),
        )
        assertTrue(runtimeWithoutDns.contains("DNS = 94.140.14.14, 94.140.15.15"))
    }

    @Test
    fun includeModeInjectsIncludedApplicationsWithSelfPackageForTraceVerification() {
        val identity = sampleWarpIdentity()
        val conf = PerdeConfigCodec.buildWarpRuntimeConf(
            identity = identity,
            endpoint = "162.159.192.1:2408",
            dpiPreset = DpiPreset.BALANCED,
            settings = AppSettings(lanBypassEnabled = false),
        )
        val parsed = PerdeConfigCodec.parseToAwgConfig(
            confText = conf,
            excludedPackages = setOf("com.bank.tr"),
            selfPackageName = "app.perde.vpn",
            appSplitMode = AppSplitMode.INCLUDE,
            includedPackages = setOf("com.android.chrome"),
        )

        assertEquals(setOf("app.perde.vpn", "com.android.chrome"), parsed.`interface`.includedApplications)
        assertTrue(parsed.`interface`.excludedApplications.isEmpty())
    }

    @Test
    fun includeModeWithEmptySelectionFallsBackToFullDeviceTunnel() {
        val identity = sampleWarpIdentity()
        val conf = PerdeConfigCodec.buildWarpRuntimeConf(
            identity = identity,
            endpoint = "162.159.192.1:2408",
            dpiPreset = DpiPreset.BALANCED,
            settings = AppSettings(lanBypassEnabled = false),
        )
        val parsed = PerdeConfigCodec.parseToAwgConfig(
            confText = conf,
            excludedPackages = setOf("com.bank.tr"),
            selfPackageName = "app.perde.vpn",
            appSplitMode = AppSplitMode.INCLUDE,
            includedPackages = emptySet(),
        )

        assertTrue(parsed.`interface`.includedApplications.isEmpty())
        assertTrue(parsed.`interface`.excludedApplications.isEmpty())
    }

    @Test
    fun isCustomConfFullTunnelDetectsFullVsSplitRoute() {
        val kp = KeyPair()
        val peerKp = KeyPair()
        val fullConf = """
            [Interface]
            PrivateKey = ${kp.privateKey.toBase64()}
            Address = 10.8.0.2/24

            [Peer]
            PublicKey = ${peerKp.publicKey.toBase64()}
            Endpoint = 198.51.100.10:51820
            AllowedIPs = 0.0.0.0/0, ::/0
        """.trimIndent()
        val splitConf = fullConf.replace("0.0.0.0/0, ::/0", "10.8.0.0/24")

        assertTrue(PerdeConfigCodec.isCustomConfFullTunnel(fullConf))
        assertFalse(PerdeConfigCodec.isCustomConfFullTunnel(splitConf))
    }

    @Test
    fun includeModeOverridesExistingExcludedApplicationsInCustomConf() {
        val kp = KeyPair()
        val peerKp = KeyPair()
        val raw = """
            [Interface]
            PrivateKey = ${kp.privateKey.toBase64()}
            Address = 10.66.66.2/32
            ExcludedApplications = com.bank.tr, app.perde.vpn

            [Peer]
            PublicKey = ${peerKp.publicKey.toBase64()}
            Endpoint = 198.51.100.5:51820
            AllowedIPs = 0.0.0.0/0
        """.trimIndent()

        var loggedNote: String? = null
        val parsed = PerdeConfigCodec.parseToAwgConfig(
            confText = raw,
            excludedPackages = emptySet(),
            selfPackageName = "app.perde.vpn",
            appSplitMode = AppSplitMode.INCLUDE,
            includedPackages = setOf("com.android.chrome"),
            onOverrideNote = { loggedNote = it },
        )

        assertEquals(setOf("app.perde.vpn", "com.android.chrome"), parsed.`interface`.includedApplications)
        assertTrue(parsed.`interface`.excludedApplications.isEmpty())
        assertTrue(loggedNote != null)
    }

    @Test
    fun speedBoostTurboSets15sKeepaliveWhilePreservingCloudflareLock() {
        val identity = sampleWarpIdentity()
        val settings = AppSettings(
            dpiPreset = DpiPreset.BALANCED,
            speedBoostPreset = SpeedBoostPreset.TURBO,
            dnsPreset = DnsPreset.ADGUARD,
            lanBypassEnabled = false,
        )
        val conf = PerdeConfigCodec.buildWarpRuntimeConf(
            identity = identity,
            endpoint = "162.159.192.1:2408",
            dpiPreset = settings.effectiveTuning().effectivePreferredDpi,
            settings = settings,
        )

        assertTrue(conf.contains("PersistentKeepalive = 15"))
        assertTrue(conf.contains("DNS = 1.1.1.1, 1.0.0.1"))
        assertTrue(conf.contains("MTU = 1280"))
        assertTrue(conf.contains("S1 = 0"))
        assertTrue(conf.contains("S2 = 0"))
        assertTrue(conf.contains("H1 = 1"))
        assertTrue(conf.contains("H2 = 2"))
        assertTrue(conf.contains("H3 = 3"))
        assertTrue(conf.contains("H4 = 4"))
    }
}
