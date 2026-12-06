package app.perde.vpn.core.warp

import app.perde.vpn.core.tunnel.RttMeasurement
import app.perde.vpn.core.tunnel.TraceResult
import app.perde.vpn.core.tunnel.WarpIdentity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.net.UnknownHostException
import java.security.SecureRandom
import java.time.Instant
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

interface WarpApi {
    suspend fun register(publicKey: String, privateKey: String): WarpIdentity
    suspend fun applyLicense(identity: WarpIdentity, licenseKey: String): WarpIdentity
    suspend fun deleteRegistration(identity: WarpIdentity) = Unit
    suspend fun fetchTrace(): TraceResult
    suspend fun measureRtt(samples: Int = 5): RttMeasurement
}

private class ProtectedSocketFactory(
    private val protector: (Socket) -> Boolean,
) : SocketFactory() {
    private val delegate = getDefault()

    override fun createSocket(): Socket = delegate.createSocket().also { protector(it) }

    override fun createSocket(host: String?, port: Int): Socket =
        delegate.createSocket(host, port).also { protector(it) }

    override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket =
        delegate.createSocket(host, port, localHost, localPort).also { protector(it) }

    override fun createSocket(host: InetAddress?, port: Int): Socket =
        delegate.createSocket(host, port).also { protector(it) }

    override fun createSocket(
        address: InetAddress?,
        port: Int,
        localAddress: InetAddress?,
        localPort: Int,
    ): Socket = delegate.createSocket(address, port, localAddress, localPort).also { protector(it) }
}

internal class FallbackWarpDns(
    private val systemDns: Dns = Dns.SYSTEM,
    private val fallbackIps: Map<String, List<String>> = DEFAULT_FALLBACK_IPS,
    private val skipSystemDns: Boolean = false,
) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        if (!skipSystemDns) {
            val primary = runCatching { systemDns.lookup(hostname) }.getOrNull()
            if (!primary.isNullOrEmpty()) return primary
        }
        val literals = fallbackIps[hostname.lowercase()]
            ?: throw UnknownHostException("Unable to resolve host $hostname")
        return literals.map { InetAddress.getByName(it) }
    }

    companion object {
        val DEFAULT_FALLBACK_IPS: Map<String, List<String>> = mapOf(
            "api.cloudflareclient.com" to listOf("162.159.143.174", "172.66.3.170"),
        )
    }
}

class WarpApiClient(
    socketProtector: ((Socket) -> Boolean)? = null,
    baseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build(),
) : WarpApi {

    // Registration/account client protects sockets under Always-On + Lockdown and falls back
    // to known Cloudflare API IPv4 literals when pre-tunnel system DNS is blocked.
    private val regClient: OkHttpClient = baseClient.newBuilder()
        .apply {
            if (socketProtector != null) {
                socketFactory(ProtectedSocketFactory(socketProtector))
            }
            dns(FallbackWarpDns())
        }
        .build()

    // Secondary registration client bypasses system DNS completely in case ISP DNS poisoning
    // returns a spoofed IP that fails TLS verification (HTTPS SNI + cert check stays enforced).
    private val directIpRegClient: OkHttpClient = baseClient.newBuilder()
        .apply {
            if (socketProtector != null) {
                socketFactory(ProtectedSocketFactory(socketProtector))
            }
            dns(FallbackWarpDns(skipSystemDns = true))
        }
        .build()

    // Trace client intentionally uses unprotected default sockets so verification MUST traverse the VPN tunnel.
    private val traceClient: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    private val jsonParser = Json { ignoreUnknownKeys = true }
    private val secureRandom = SecureRandom()

    override suspend fun register(publicKey: String, privateKey: String): WarpIdentity =
        withContext(Dispatchers.IO) {
            val installId = randomAlphanumeric(22)
            val payload = buildJsonObject {
                put("key", publicKey)
                put("install_id", installId)
                put("fcm_token", "")
                put("tos", Instant.now().toString())
                put("model", "Android")
                put("serial_number", installId)
                put("locale", "tr_TR")
            }.toString()

            var lastError: Exception? = null
            for (version in REG_API_VERSIONS) {
                val request = Request.Builder()
                    .url("https://api.cloudflareclient.com/$version/reg")
                    .header("CF-Client-Version", "a-6.10-2158")
                    .header("User-Agent", "okhttp/3.12.1")
                    .header("Accept", "application/json")
                    .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                try {
                    executeRegRequestWithDnsFallback(request).use { response ->
                        val body = response.body.string()
                        if (response.isSuccessful) {
                            return@withContext WarpParsers.parseRegistrationResponse(
                                json = body,
                                privateKey = privateKey,
                                publicKey = publicKey,
                            )
                        }
                        if (response.code == 404 || response.code == 410) {
                            lastError = IOException("WARP API HTTP ${response.code}")
                        } else {
                            lastError = IOException("Cloudflare WARP kaydı başarısız (HTTP ${response.code})")
                            break
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                }
            }
            throw lastError ?: IOException("Cloudflare WARP kaydı tamamlanamadı")
        }

    override suspend fun applyLicense(identity: WarpIdentity, licenseKey: String): WarpIdentity =
        withContext(Dispatchers.IO) {
            val trimmedLicense = licenseKey.trim()
            require(trimmedLicense.isNotEmpty()) { "Lisans anahtarı boş olamaz." }
            val payload = buildJsonObject {
                put("license", trimmedLicense)
            }.toString()

            val request = Request.Builder()
                .url("https://api.cloudflareclient.com/${REG_API_VERSIONS.first()}/reg/${identity.deviceId}/account")
                .header("Authorization", "Bearer ${identity.token}")
                .header("CF-Client-Version", "a-6.10-2158")
                .header("User-Agent", "okhttp/3.12.1")
                .put(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            executeRegRequestWithDnsFallback(request).use { response ->
                val body = response.body.string()
                if (!response.isSuccessful) {
                    throw IOException("WARP+ lisans doğrulaması başarısız (HTTP ${response.code})")
                }
                val parsed = runCatching { jsonParser.parseToJsonElement(body).jsonObject }.getOrNull()
                val warpPlus = parsed?.get("warp_plus")?.jsonPrimitive?.booleanOrNull ?: false
                val accountType = parsed?.get("account_type")?.jsonPrimitive?.content.orEmpty()
                identity.copy(
                    licenseKey = trimmedLicense,
                    warpPlus = warpPlus || accountType.equals("unlimited", ignoreCase = true),
                )
            }
        }

    override suspend fun deleteRegistration(identity: WarpIdentity) = withContext(Dispatchers.IO) {
        if (identity.deviceId.isBlank() || identity.token.isBlank()) return@withContext
        val request = Request.Builder()
            .url("https://api.cloudflareclient.com/${REG_API_VERSIONS.first()}/reg/${identity.deviceId}")
            .header("Authorization", "Bearer ${identity.token}")
            .header("CF-Client-Version", "a-6.10-2158")
            .header("User-Agent", "okhttp/3.12.1")
            .delete()
            .build()
        runCatching {
            executeRegRequestWithDnsFallback(request).use { /* best-effort cleanup */ }
        }
        Unit
    }

    private suspend fun executeRegRequestWithDnsFallback(request: Request): Response {
        return try {
            regClient.newCall(request).awaitResponse()
        } catch (e: CancellationException) {
            throw e
        } catch (primaryError: IOException) {
            try {
                directIpRegClient.newCall(request).awaitResponse()
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                throw primaryError
            }
        }
    }

    override suspend fun fetchTrace(): TraceResult = withContext(Dispatchers.IO) {
        var lastError: Exception? = null
        for (url in TRACE_URLS) {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Perde/1.0")
                .get()
                .build()
            try {
                traceClient.newCall(request).awaitResponse().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body.string()
                        val parsed = WarpParsers.parseTraceResponse(body)
                        if (parsed.ip.isNotBlank()) {
                            return@withContext parsed
                        }
                    }
                    lastError = IOException("Trace HTTP ${response.code}")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IOException("Gizlilik doğrulaması alınamadı")
    }

    override suspend fun measureRtt(samples: Int): RttMeasurement = withContext(Dispatchers.IO) {
        val count = samples.coerceIn(3, 7)
        val url = TRACE_URLS.first()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Perde/1.0")
            .get()
            .build()

        // 1 warm-up request establishes TLS/HTTP2 connection inside the tunnel so timed samples
        // measure steady-state round-trip latency rather than initial TLS handshake cost.
        var colo = ""
        traceClient.newCall(request).awaitResponse().use { warm ->
            if (!warm.isSuccessful) {
                throw IOException("Gecikme ölçümü başarısız (HTTP ${warm.code})")
            }
            val parsed = WarpParsers.parseTraceResponse(warm.body.string())
            colo = parsed.colo
        }

        val timings = ArrayList<Long>(count)
        repeat(count) {
            val startNs = System.nanoTime()
            traceClient.newCall(request).awaitResponse().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("Gecikme ölçümü başarısız (HTTP ${resp.code})")
                }
                val body = resp.body.string()
                if (colo.isBlank()) {
                    colo = WarpParsers.parseTraceResponse(body).colo
                }
            }
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            timings += elapsedMs
        }

        computeRttStats(timings = timings, colo = colo)
    }

    private suspend fun Call.awaitResponse(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) {
                    cont.resume(response)
                } else {
                    response.close()
                }
            }
        })
    }

    private fun randomAlphanumeric(length: Int): String {
        val chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        return buildString(length) {
            repeat(length) {
                append(chars[secureRandom.nextInt(chars.length)])
            }
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=UTF-8".toMediaType()
        private val REG_API_VERSIONS = listOf("v0a2158", "v0a2483")
        private val TRACE_URLS = listOf(
            "https://1.1.1.1/cdn-cgi/trace",
            "https://www.cloudflare.com/cdn-cgi/trace",
        )

        internal fun computeRttStats(timings: List<Long>, colo: String, endpoint: String = ""): RttMeasurement {
            require(timings.isNotEmpty()) { "RTT timings must not be empty" }
            val sorted = timings.sorted()
            val median = sorted[sorted.size / 2]
            val absDeviations = sorted.map { kotlin.math.abs(it - median) }.sorted()
            val madJitter = absDeviations[absDeviations.size / 2]
            return RttMeasurement(
                medianMs = median,
                jitterMs = madJitter,
                minMs = sorted.first(),
                maxMs = sorted.last(),
                sampleCount = sorted.size,
                colo = colo,
                endpoint = endpoint,
            )
        }
    }
}
