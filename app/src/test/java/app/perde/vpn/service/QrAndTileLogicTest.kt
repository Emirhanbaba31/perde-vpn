package app.perde.vpn.service

import android.service.quicksettings.Tile
import app.perde.vpn.core.tunnel.DpiPreset
import app.perde.vpn.core.tunnel.DnsPreset
import app.perde.vpn.core.tunnel.PerdeConfigCodec
import app.perde.vpn.core.tunnel.TraceResult
import app.perde.vpn.core.tunnel.TunnelStatus
import app.perde.vpn.core.tunnel.TunnelUiState
import app.perde.vpn.core.tunnel.WarpIdentity
import app.perde.vpn.core.tunnel.WarpTraceState
import org.amnezia.awg.crypto.KeyPair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrAndTileLogicTest {

    @Test
    fun tileStateMapperMapsConnectedConnectingAndDisconnectedCleanly() {
        val disconnected = TileStateMapper.toTileRenderModel(
            TunnelUiState(status = TunnelStatus.Disconnected, activeProfileName = "Otomatik WARP"),
        )
        assertEquals(Tile.STATE_INACTIVE, disconnected.tileState)
        assertEquals("Kapalı", disconnected.subtitle)

        val connecting = TileStateMapper.toTileRenderModel(
            TunnelUiState(
                status = TunnelStatus.Connecting("En hızlı yol aranıyor (2/6)...", 2, 6),
                activeProfileName = "Otomatik WARP",
            ),
        )
        assertEquals(Tile.STATE_ACTIVE, connecting.tileState)
        assertTrue(connecting.subtitle.contains("Bağlanıyor"))

        val connected = TileStateMapper.toTileRenderModel(
            TunnelUiState(
                status = TunnelStatus.Connected(1000L, "162.159.192.1:2408", DpiPreset.BALANCED, "cell:28601"),
                activeProfileName = "Otomatik WARP",
                trace = TraceResult("104.28.1.2", WarpTraceState.ON, "IST", "TR"),
            ),
        )
        assertEquals(Tile.STATE_ACTIVE, connected.tileState)
        assertTrue(connected.subtitle.contains("IST"))
    }

    @Test
    fun qrGeneratorEncodesStandardWarpExportConfWithinSafeByteLimit() {
        val kp = KeyPair()
        val peerKp = KeyPair()
        val identity = WarpIdentity(
            deviceId = "d1",
            token = "t1",
            privateKey = kp.privateKey.toBase64(),
            publicKey = kp.publicKey.toBase64(),
            peerPublicKey = peerKp.publicKey.toBase64(),
            ipv4Address = "172.16.0.2",
            ipv6Address = "2606:4700:110:8bd5::2",
        )
        val conf = PerdeConfigCodec.buildWarpExportConf(
            identity = identity,
            endpoint = "162.159.192.1:2408",
            dpiPreset = DpiPreset.BALANCED,
            dnsServers = DnsPreset.CLOUDFLARE_FAST.servers,
        )
        val matrix = QrCodeHelper.generateQrMatrix(conf, sizePx = 256)
        assertEquals(256, matrix.width)
        assertEquals(256, matrix.height)
    }
}
