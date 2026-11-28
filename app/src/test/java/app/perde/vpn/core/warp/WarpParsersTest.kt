package app.perde.vpn.core.warp

import app.perde.vpn.core.tunnel.WarpTraceState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WarpParsersTest {

    @Test
    fun parseRegistrationResponseExtractsAddressesPeerKeyAndClientId() {
        val json = """
            {
              "id": "f50d73af-39e3-4aca-820f-c750a52a82ca",
              "token": "706115c2-87ac-466c-8309-02444c3de45e",
              "account": {
                "account_type": "free",
                "warp_plus": false,
                "license": "35y80YQc-172UxqH8-928WOLS6"
              },
              "config": {
                "client_id": "VYX7",
                "peers": [
                  {
                    "public_key": "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=",
                    "endpoint": {
                      "v4": "162.159.192.6:0",
                      "host": "engage.cloudflareclient.com:2408"
                    }
                  }
                ],
                "interface": {
                  "addresses": {
                    "v4": "172.16.0.2",
                    "v6": "2606:4700:110:8bd5::2"
                  }
                }
              }
            }
        """.trimIndent()

        val identity = WarpParsers.parseRegistrationResponse(
            json = json,
            privateKey = "priv-key-base64",
            publicKey = "pub-key-base64",
        )

        assertEquals("f50d73af-39e3-4aca-820f-c750a52a82ca", identity.deviceId)
        assertEquals("706115c2-87ac-466c-8309-02444c3de45e", identity.token)
        assertEquals("bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=", identity.peerPublicKey)
        assertEquals("172.16.0.2", identity.ipv4Address)
        assertEquals("2606:4700:110:8bd5::2", identity.ipv6Address)
        assertEquals("35y80YQc-172UxqH8-928WOLS6", identity.licenseKey)
        assertEquals("VYX7", identity.clientId)
        assertFalse(identity.warpPlus)
    }

    @Test
    fun parseTraceResponseExtractsWarpStatusIpAndColo() {
        val body = """
            fl=42f101
            h=1.1.1.1
            ip=104.28.201.4
            ts=1732750000.123
            loc=TR
            colo=IST
            warp=on
        """.trimIndent()

        val trace = WarpParsers.parseTraceResponse(body)
        assertEquals("104.28.201.4", trace.ip)
        assertEquals(WarpTraceState.ON, trace.warpState)
        assertEquals("IST", trace.colo)
        assertEquals("TR", trace.loc)
    }

    @Test
    fun parseTraceResponseDetectsWarpPlus() {
        val body = "ip=104.28.201.9\nloc=DE\ncolo=FRA\nwarp=plus\n"
        val trace = WarpParsers.parseTraceResponse(body)
        assertEquals(WarpTraceState.PLUS, trace.warpState)
        assertEquals("FRA", trace.colo)
    }

    @Test
    fun maskIpHidesLastTwoOctetsForIpv4AndTailForIpv6() {
        assertEquals("104.28.•••.•••", WarpParsers.maskIp("104.28.201.4"))
        val maskedV6 = WarpParsers.maskIp("2606:4700:110:8bd5::2")
        assertTrue(maskedV6.startsWith("2606:4700:"))
        assertTrue(maskedV6.contains("••••"))
    }
}
