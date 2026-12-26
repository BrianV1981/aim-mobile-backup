package com.example.smsbackuprestore.data.sync

import com.example.smsbackuprestore.data.model.DeltaAckReceipt
import com.example.smsbackuprestore.data.model.DeviceIdValidator
import com.example.smsbackuprestore.data.model.ReceiverHealthResponse
import com.example.smsbackuprestore.data.state.DiagnosticLog
import com.example.smsbackuprestore.data.state.WatermarkStore
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed class HealthCheckResult {
    data class Online(
        val response: ReceiverHealthResponse,
        val latencyMs: Long,
        val endpointLabel: String = ""
    ) : HealthCheckResult()

    data class Offline(
        val httpCode: Int? = null,
        val reason: String
    ) : HealthCheckResult()
}

sealed class DeltaUploadResult {
    data class Accepted(
        val receipt: DeltaAckReceipt
    ) : DeltaUploadResult()

    data class Rejected(
        val httpCode: Int?,
        val reason: String,
        val retryable: Boolean
    ) : DeltaUploadResult()
}

/**
 * Pure-JVM OkHttp transport implementing A.I.M. Calendar Wire Contract v1:
 * - GET /api/v1/health
 * - POST /api/v1/delta (streaming raw application/zip)
 * - Dual auth headers: Authorization: Bearer <token> + Aim-Connect-Webhook-Secret: <token>
 * - Mandatory X-AIM-Device-ID isolation guard, X-AIM-Bundle-ID, X-AIM-SHA256
 * - Two-phase HTTP 200 SHA-256 + bundle_id receipt verification
 */
class AimCalendarSyncEngine(
    private val client: OkHttpClient = defaultOkHttpClient()
) {
    private val json = Json {
        ignoreUnknownKeys = true
    }

    fun checkHealth(
        serverUrl: String,
        authToken: String = "",
        extraHeaders: Map<String, String> = emptyMap()
    ): HealthCheckResult {
        return try {
            val baseUrl = normalizeBaseUrl(serverUrl)
                ?: return HealthCheckResult.Offline(reason = "Invalid server URL (expected http://<host>:8765)").also {
                    DiagnosticLog.record("Health", "Invalid URL: '${serverUrl.trim()}'")
                }

            val targetUrl = "$baseUrl/api/v1/health".toHttpUrlOrNull()
                ?: return HealthCheckResult.Offline(reason = "Malformed URL: $baseUrl/api/v1/health").also {
                    DiagnosticLog.record("Health", "Malformed HttpUrl: $baseUrl/api/v1/health")
                }

            val trimmedToken = authToken.trim()
            if (trimmedToken.isNotBlank() && !isValidHeaderValue(trimmedToken)) {
                DiagnosticLog.record("Health", "Auth token contains invalid characters (whitespace/newlines/non-ASCII)")
                return HealthCheckResult.Offline(
                    reason = "Auth token contains invalid characters (newline, space, or non-ASCII). Re-paste token cleanly."
                )
            }

            val requestBuilder = Request.Builder()
                .url(targetUrl)
                .get()

            if (trimmedToken.isNotBlank()) {
                requestBuilder
                    .header(HEADER_AUTHORIZATION, "Bearer $trimmedToken")
                    .header(HEADER_LEGACY_SECRET, trimmedToken)
            }
            for ((k, v) in extraHeaders) {
                val cleanV = v.trim()
                if (cleanV.isNotBlank()) {
                    if (!isValidHeaderValue(cleanV)) {
                        return HealthCheckResult.Offline(
                            reason = "Header $k contains invalid characters (newline, space, or non-ASCII)."
                        )
                    }
                    requestBuilder.header(k, cleanV)
                }
            }

            DiagnosticLog.record("Health", "GET $targetUrl")
            val startMs = System.currentTimeMillis()
            client.newCall(requestBuilder.build()).execute().use { response ->
                val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    DiagnosticLog.record("Health", "HTTP ${response.code} (${elapsedMs}ms): ${bodyStr.take(120)}")
                    return HealthCheckResult.Offline(
                        httpCode = response.code,
                        reason = "HTTP ${response.code}: ${bodyStr.take(160)}"
                    )
                }
                val parsed = try {
                    json.decodeFromString<ReceiverHealthResponse>(bodyStr)
                } catch (e: Exception) {
                    DiagnosticLog.recordError("Health", "Malformed JSON response", e)
                    return HealthCheckResult.Offline(
                        httpCode = response.code,
                        reason = "Malformed health JSON: ${e.message}"
                    )
                }
                if (parsed.status.lowercase() != "ok") {
                    DiagnosticLog.record("Health", "Non-ok status: ${parsed.status}")
                    HealthCheckResult.Offline(
                        httpCode = response.code,
                        reason = "Receiver reported status='${parsed.status}'"
                    )
                } else {
                    DiagnosticLog.record("Health", "OK ${parsed.service} v${parsed.version} (${elapsedMs}ms)")
                    HealthCheckResult.Online(response = parsed, latencyMs = elapsedMs)
                }
            }
        } catch (e: IOException) {
            DiagnosticLog.recordError("Health", "Network I/O error", e)
            HealthCheckResult.Offline(reason = e.message ?: "Network unreachable")
        } catch (t: Throwable) {
            DiagnosticLog.recordError("Health", "Unexpected error", t)
            HealthCheckResult.Offline(reason = "${t::class.java.simpleName}: ${t.message ?: "Unexpected health check failure"}")
        }
    }

    fun uploadDeltaBundle(
        serverUrl: String,
        authToken: String,
        deviceId: String,
        bundleId: String,
        sha256Hex: String,
        zipFile: File,
        extraHeaders: Map<String, String> = emptyMap()
    ): DeltaUploadResult {
        return try {
            val baseUrl = normalizeBaseUrl(serverUrl)
                ?: return DeltaUploadResult.Rejected(null, "Invalid server URL", retryable = false)

            val targetUrl = "$baseUrl/api/v1/delta".toHttpUrlOrNull()
                ?: return DeltaUploadResult.Rejected(null, "Malformed server URL: $baseUrl/api/v1/delta", retryable = false)

            val safeDeviceId = DeviceIdValidator.sanitizeOrNull(deviceId)
                ?: return DeltaUploadResult.Rejected(null, "Invalid or missing X-AIM-Device-ID", retryable = false)

            val trimmedToken = authToken.trim()
            if (trimmedToken.isBlank()) {
                return DeltaUploadResult.Rejected(null, "Auth token is blank", retryable = false)
            }
            if (!isValidHeaderValue(trimmedToken)) {
                return DeltaUploadResult.Rejected(
                    null,
                    "Auth token contains invalid characters (newline, space, or non-ASCII). Re-paste token cleanly.",
                    retryable = false
                )
            }

            val normalizedSha = sha256Hex.trim().lowercase()
            if (normalizedSha.length != 64) {
                return DeltaUploadResult.Rejected(null, "Invalid SHA-256 digest length", retryable = false)
            }

            if (!zipFile.exists() || !zipFile.isFile) {
                return DeltaUploadResult.Rejected(null, "Delta ZIP file not found", retryable = false)
            }

            val requestBuilder = Request.Builder()
                .url(targetUrl)
                .header(HEADER_AUTHORIZATION, "Bearer $trimmedToken")
                .header(HEADER_LEGACY_SECRET, trimmedToken)
                .header(HEADER_DEVICE_ID, safeDeviceId)
                .header(HEADER_BUNDLE_ID, bundleId)
                .header(HEADER_SHA256, normalizedSha)

            for ((k, v) in extraHeaders) {
                val cleanV = v.trim()
                if (cleanV.isNotBlank()) {
                    if (!isValidHeaderValue(cleanV)) {
                        return DeltaUploadResult.Rejected(
                            null,
                            "Header $k contains invalid characters (newline, space, or non-ASCII).",
                            retryable = false
                        )
                    }
                    requestBuilder.header(k, cleanV)
                }
            }

            val request = requestBuilder
                .post(zipFile.asRequestBody(ZIP_MEDIA_TYPE))
                .build()

            DiagnosticLog.record("Upload", "POST $targetUrl bundle=$bundleId bytes=${zipFile.length()}")
            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (response.code != 200) {
                    val retryable = response.code >= 500 || response.code == 408 || response.code == 429
                    DiagnosticLog.record("Upload", "Rejected HTTP ${response.code}: ${bodyStr.take(160)}")
                    return DeltaUploadResult.Rejected(
                        httpCode = response.code,
                        reason = "Server returned HTTP ${response.code}: ${bodyStr.take(200)}",
                        retryable = retryable
                    )
                }

                val receipt = try {
                    json.decodeFromString<DeltaAckReceipt>(bodyStr)
                } catch (e: Exception) {
                    DiagnosticLog.recordError("Upload", "Invalid JSON receipt", e)
                    return DeltaUploadResult.Rejected(
                        httpCode = 200,
                        reason = "Invalid JSON receipt from receiver: ${e.message}",
                        retryable = true
                    )
                }

                if (!WatermarkStore.isReceiptValid(bundleId, normalizedSha, receipt)) {
                    DiagnosticLog.record("Upload", "ACK mismatch: bundle=${receipt.bundleId}, sha=${receipt.sha256.take(12)}")
                    return DeltaUploadResult.Rejected(
                        httpCode = 200,
                        reason = "Two-phase ACK verification failed (status=${receipt.status}, bundle_id=${receipt.bundleId}, sha256=${receipt.sha256.take(12)}...)",
                        retryable = true
                    )
                }

                DiagnosticLog.record("Upload", "ACK verified: bundle=${receipt.bundleId}, duplicate=${receipt.duplicate}")
                DeltaUploadResult.Accepted(receipt)
            }
        } catch (e: IOException) {
            DiagnosticLog.recordError("Upload", "Network error", e)
            DeltaUploadResult.Rejected(
                httpCode = null,
                reason = "Network error during delta upload: ${e.message}",
                retryable = true
            )
        } catch (t: Throwable) {
            DiagnosticLog.recordError("Upload", "Unexpected upload error", t)
            DeltaUploadResult.Rejected(
                httpCode = null,
                reason = "${t::class.java.simpleName}: ${t.message ?: "Unexpected upload error"}",
                retryable = false
            )
        }
    }

    internal fun normalizeBaseUrl(serverUrl: String): String? {
        var trimmed = serverUrl.trim().trimEnd('/')
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            return null
        }
        // Gracefully strip accidental endpoint suffixes if user pasted full /api/v1/health or /api/v1/delta URL
        for (suffix in listOf("/api/v1/health", "/api/v1/delta")) {
            if (trimmed.endsWith(suffix, ignoreCase = true)) {
                trimmed = trimmed.dropLast(suffix.length).trimEnd('/')
            }
        }
        if (trimmed.toHttpUrlOrNull() == null) {
            return null
        }
        return trimmed
    }

    private fun isValidHeaderValue(value: String): Boolean {
        // RFC 7230 visible ASCII token characters only (rejects CR/LF, tabs, spaces, non-ASCII)
        return value.isNotEmpty() && value.all { ch -> ch.code in 0x21..0x7E }
    }

    companion object {
        const val HEADER_AUTHORIZATION = "Authorization"
        const val HEADER_LEGACY_SECRET = "Aim-Connect-Webhook-Secret"
        const val HEADER_DEVICE_ID = "X-AIM-Device-ID"
        const val HEADER_BUNDLE_ID = "X-AIM-Bundle-ID"
        const val HEADER_SHA256 = "X-AIM-SHA256"

        private val ZIP_MEDIA_TYPE = "application/zip".toMediaType()

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.MINUTES)
            .readTimeout(2, TimeUnit.MINUTES)
            .build()
    }
}
