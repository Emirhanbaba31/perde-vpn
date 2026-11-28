package app.perde.vpn.core.warp

import app.perde.vpn.core.tunnel.TraceResult
import app.perde.vpn.core.tunnel.WarpIdentity
import app.perde.vpn.core.tunnel.WarpTraceState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

object WarpParsers {

    private val jsonParser = Json { ignoreUnknownKeys = true }

    fun parseRegistrationResponse(
        json: String,
        privateKey: String,
        publicKey: String,
    ): WarpIdentity {
        val root = jsonParser.parseToJsonElement(json).jsonObject
        val id = root["id"]?.jsonPrimitive?.content
            ?: error("WARP registration response missing id")
        val token = root["token"]?.jsonPrimitive?.content
            ?: error("WARP registration response missing token")

        val account = root["account"]?.jsonObject
        val license = account?.get("license")?.jsonPrimitive?.content.orEmpty()
        val warpPlus = account?.get("warp_plus")?.jsonPrimitive?.booleanOrNull ?: false

        val config = root["config"]?.jsonObject
            ?: error("WARP registration response missing config")
        val clientId = config["client_id"]?.jsonPrimitive?.content.orEmpty()

        val peers = config["peers"]?.jsonArray
            ?: error("WARP registration response missing peers")
        val firstPeer = peers.firstOrNull()?.jsonObject
            ?: error("WARP registration response has empty peers")
        val peerPublicKey = firstPeer["public_key"]?.jsonPrimitive?.content
            ?: error("WARP peer missing public_key")

        val addresses = config["interface"]?.jsonObject?.get("addresses")?.jsonObject
            ?: error("WARP interface missing addresses")
        val v4 = addresses["v4"]?.jsonPrimitive?.content
            ?: error("WARP interface missing v4 address")
        val v6 = addresses["v6"]?.jsonPrimitive?.content.orEmpty()

        return WarpIdentity(
            deviceId = id,
            token = token,
            privateKey = privateKey,
            publicKey = publicKey,
            peerPublicKey = peerPublicKey,
            ipv4Address = v4,
            ipv6Address = v6,
            licenseKey = license,
            clientId = clientId,
            warpPlus = warpPlus,
        )
    }

    fun parseTraceResponse(body: String): TraceResult {
        val map = mutableMapOf<String, String>()
        for (line in body.lines()) {
            val idx = line.indexOf('=')
            if (idx > 0) {
                val key = line.substring(0, idx).trim().lowercase()
                val value = line.substring(idx + 1).trim()
                map[key] = value
            }
        }
        val ip = map["ip"].orEmpty()
        val colo = map["colo"].orEmpty()
        val loc = map["loc"].orEmpty()
        val warpState = when (map["warp"]?.lowercase()) {
            "on" -> WarpTraceState.ON
            "plus" -> WarpTraceState.PLUS
            "off" -> WarpTraceState.OFF
            else -> WarpTraceState.UNKNOWN
        }
        return TraceResult(ip = ip, warpState = warpState, colo = colo, loc = loc)
    }

    fun maskIp(ip: String): String {
        val trimmed = ip.trim()
        if (trimmed.isEmpty()) return "—"
        if (trimmed.contains(".")) {
            val parts = trimmed.split(".")
            if (parts.size == 4) {
                return "${parts[0]}.${parts[1]}.•••.•••"
            }
        }
        if (trimmed.contains(":")) {
            val parts = trimmed.split(":")
            if (parts.size >= 3) {
                return "${parts[0]}:${parts[1]}:••••:••••"
            }
        }
        return "•••.•••"
    }
}
