package com.example.smsbackuprestore.data.sync

import com.example.smsbackuprestore.data.model.DeltaAckReceipt
import com.example.smsbackuprestore.data.model.DeviceIdValidator
import com.example.smsbackuprestore.data.model.ReceiverHealthResponse
import com.example.smsbackuprestore.data.state.WatermarkStore
import kotlinx.serialization.json.Json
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
        val latencyMs: Long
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

    fun checkHealth(serverUrl: String, authToken: String = ""): HealthCheckResult {
        val baseUrl = normalizeBaseUrl(serverUrl)
            ?: return HealthCheckResult.Offline(reason = "Invalid server URL")

        val requestBuilder = Request.Builder()
            .url("$baseUrl/api/v1/health")
            .get()

        val trimmedToken = authToken.trim()
        if (trimmedToken.isNotBlank()) {
            requestBuilder
                .header(HEADER_AUTHORIZATION, "Bearer $trimmedToken")
                .header(HEADER_LEGACY_SECRET, trimmedToken)
        }

        val startMs = System.currentTimeMillis()
        return try {
            client.newCall(requestBuilder.build()).execute().use { response ->
                val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return HealthCheckResult.Offline(
                        httpCode = response.code,
                        reason = "HTTP ${response.code}: ${bodyStr.take(160)}"
                    )
                }
                val parsed = try {
                    json.decodeFromString<ReceiverHealthResponse>(bodyStr)
                } catch (e: Exception) {
                    return HealthCheckResult.Offline(
                        httpCode = response.code,
                        reason = "Malformed health JSON: ${e.message}"
                    )
                }
                if (parsed.status.lowercase() != "ok") {
                    HealthCheckResult.Offline(
                        httpCode = response.code,
                        reason = "Receiver reported status='${parsed.status}'"
                    )
                } else {
                    HealthCheckResult.Online(response = parsed, latencyMs = elapsedMs)
                }
            }
        } catch (e: IOException) {
            HealthCheckResult.Offline(reason = e.message ?: "Network unreachable")
        } catch (e: Exception) {
            HealthCheckResult.Offline(reason = e.message ?: "Unexpected health check failure")
        }
    }

    fun uploadDeltaBundle(
        serverUrl: String,
        authToken: String,
        deviceId: String,
        bundleId: String,
        sha256Hex: String,
        zipFile: File
    ): DeltaUploadResult {
        val baseUrl = normalizeBaseUrl(serverUrl)
            ?: return DeltaUploadResult.Rejected(null, "Invalid server URL", retryable = false)

        val safeDeviceId = DeviceIdValidator.sanitizeOrNull(deviceId)
            ?: return DeltaUploadResult.Rejected(null, "Invalid or missing X-AIM-Device-ID", retryable = false)

        val trimmedToken = authToken.trim()
        if (trimmedToken.isBlank()) {
            return DeltaUploadResult.Rejected(null, "Auth token is blank", retryable = false)
        }

        val normalizedSha = sha256Hex.trim().lowercase()
        if (normalizedSha.length != 64) {
            return DeltaUploadResult.Rejected(null, "Invalid SHA-256 digest length", retryable = false)
        }

        if (!zipFile.exists() || !zipFile.isFile) {
            return DeltaUploadResult.Rejected(null, "Delta ZIP file not found", retryable = false)
        }

        val request = Request.Builder()
            .url("$baseUrl/api/v1/delta")
            .header(HEADER_AUTHORIZATION, "Bearer $trimmedToken")
            .header(HEADER_LEGACY_SECRET, trimmedToken)
            .header(HEADER_DEVICE_ID, safeDeviceId)
            .header(HEADER_BUNDLE_ID, bundleId)
            .header(HEADER_SHA256, normalizedSha)
            .post(zipFile.asRequestBody(ZIP_MEDIA_TYPE))
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (response.code != 200) {
                    val retryable = response.code >= 500 || response.code == 408 || response.code == 429
                    return DeltaUploadResult.Rejected(
                        httpCode = response.code,
                        reason = "Server returned HTTP ${response.code}: ${bodyStr.take(200)}",
                        retryable = retryable
                    )
                }

                val receipt = try {
                    json.decodeFromString<DeltaAckReceipt>(bodyStr)
                } catch (e: Exception) {
                    return DeltaUploadResult.Rejected(
                        httpCode = 200,
                        reason = "Invalid JSON receipt from receiver: ${e.message}",
                        retryable = true
                    )
                }

                if (!WatermarkStore.isReceiptValid(bundleId, normalizedSha, receipt)) {
                    return DeltaUploadResult.Rejected(
                        httpCode = 200,
                        reason = "Two-phase ACK verification failed (status=${receipt.status}, bundle_id=${receipt.bundleId}, sha256=${receipt.sha256.take(12)}...)",
                        retryable = true
                    )
                }

                DeltaUploadResult.Accepted(receipt)
            }
        } catch (e: IOException) {
            DeltaUploadResult.Rejected(
                httpCode = null,
                reason = "Network error during delta upload: ${e.message}",
                retryable = true
            )
        } catch (e: Exception) {
            DeltaUploadResult.Rejected(
                httpCode = null,
                reason = "Unexpected upload error: ${e.message}",
                retryable = false
            )
        }
    }

    private fun normalizeBaseUrl(serverUrl: String): String? {
        val trimmed = serverUrl.trim().trimEnd('/')
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            return null
        }
        return trimmed
    }

    companion object {
        const val HEADER_AUTHORIZATION = "Authorization"
        const val HEADER_LEGACY_SECRET = "Aim-Connect-Webhook-Secret"
        const val HEADER_DEVICE_ID = "X-AIM-Device-ID"
        const val HEADER_BUNDLE_ID = "X-AIM-Bundle-ID"
        const val HEADER_SHA256 = "X-AIM-SHA256"

        private val ZIP_MEDIA_TYPE = "application/zip".toMediaType()

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.MINUTES)
            .readTimeout(2, TimeUnit.MINUTES)
            .build()
    }
}
