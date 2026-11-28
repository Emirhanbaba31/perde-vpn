package app.perde.vpn.core.warp

import app.perde.vpn.core.tunnel.TraceResult
import app.perde.vpn.core.tunnel.WarpIdentity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.security.SecureRandom
import java.time.Instant
import java.util.concurrent.TimeUnit

interface WarpApi {
    suspend fun register(publicKey: String, privateKey: String): WarpIdentity
    suspend fun applyLicense(identity: WarpIdentity, licenseKey: String): WarpIdentity
    suspend fun fetchTrace(): TraceResult
}

class WarpApiClient(
    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build(),
) : WarpApi {

    private val traceClient: OkHttpClient by lazy {
        baseClient.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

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
                    baseClient.newCall(request).execute().use { response ->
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
                            throw IOException("Cloudflare WARP kaydı başarısız (HTTP ${response.code})")
                        }
                    }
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

            baseClient.newCall(request).execute().use { response ->
                val body = response.body.string()
                if (!response.isSuccessful) {
                    throw IOException("WARP+ lisans doğrulaması başarısız (HTTP ${response.code})")
                }
                val parsed = runCatching { jsonParser.parseToJsonElement(body).jsonObject }.getOrNull()
                val warpPlus = parsed?.get("warp_plus")?.jsonPrimitive?.booleanOrNull ?: true
                val accountType = parsed?.get("account_type")?.jsonPrimitive?.content.orEmpty()
                identity.copy(
                    licenseKey = trimmedLicense,
                    warpPlus = warpPlus || accountType.equals("unlimited", ignoreCase = true),
                )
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
                traceClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body.string()
                        val parsed = WarpParsers.parseTraceResponse(body)
                        if (parsed.ip.isNotBlank()) {
                            return@withContext parsed
                        }
                    }
                    lastError = IOException("Trace HTTP ${response.code}")
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IOException("Gizlilik doğrulaması alınamadı")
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
    }
}
