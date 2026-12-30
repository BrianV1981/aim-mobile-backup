package com.aim.mobilebackup.data.sync

import com.aim.mobilebackup.data.model.DeltaAckReceipt
import com.aim.mobilebackup.data.model.DeviceIdValidator
import com.aim.mobilebackup.data.model.ReceiverHealthResponse
import com.aim.mobilebackup.data.state.DiagnosticLog
import com.aim.mobilebackup.data.state.WatermarkStore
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
            val nonRetryable = SovereignTransportSecurityPolicy.isNonRetryableSecurityFailure(e)
            DeltaUploadResult.Rejected(
                httpCode = null,
                reason = if (nonRetryable) (e.message ?: "Transport security policy blocked upload") else "Network error during delta upload: ${e.message}",
                retryable = !nonRetryable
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

    fun listDeltaBundles(
        serverUrl: String,
        authToken: String,
        sourceDeviceId: String,
        extraHeaders: Map<String, String> = emptyMap()
    ): RemoteBundleListResult {
        return try {
            val baseUrl = normalizeBaseUrl(serverUrl)
                ?: return RemoteBundleListResult.Failure(reason = "Invalid server URL")
            val safeDeviceId = DeviceIdValidator.sanitizeOrNull(sourceDeviceId)
                ?: return RemoteBundleListResult.Failure(reason = "Invalid or missing Source Device ID")
            val trimmedToken = authToken.trim()
            if (trimmedToken.isBlank() || !isValidHeaderValue(trimmedToken)) {
                return RemoteBundleListResult.Failure(reason = "Valid auth token is required")
            }

            val targetUrl = "$baseUrl/api/v1/bundles".toHttpUrlOrNull()
                ?.newBuilder()
                ?.addQueryParameter("device_id", safeDeviceId)
                ?.build()
                ?: return RemoteBundleListResult.Failure(reason = "Malformed bundles endpoint URL")

            val reqBuilder = Request.Builder()
                .url(targetUrl)
                .get()
                .header(HEADER_AUTHORIZATION, "Bearer $trimmedToken")
                .header(HEADER_LEGACY_SECRET, trimmedToken)

            for ((k, v) in extraHeaders) {
                val cleanV = v.trim()
                if (cleanV.isNotBlank()) {
                    if (!isValidHeaderValue(cleanV)) {
                        return RemoteBundleListResult.Failure(reason = "Header $k contains invalid characters")
                    }
                    reqBuilder.header(k, cleanV)
                }
            }

            client.newCall(reqBuilder.build()).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val retryable = resp.code >= 500 || resp.code == 408 || resp.code == 429
                    return RemoteBundleListResult.Failure(
                        httpCode = resp.code,
                        reason = "Receiver HTTP ${resp.code}: ${bodyStr.take(160)}",
                        retryable = retryable
                    )
                }
                val parsed = json.decodeFromString<RemoteBundleListResponse>(bodyStr)
                val sorted = parsed.bundles
                    .filter { RemoteBundleIo.isRecognizedBundleFileName(it.fileName) }
                    .sortedBy { it.fileName }
                RemoteBundleListResult.Success(
                    deviceId = parsed.deviceId.ifBlank { safeDeviceId },
                    bundles = sorted
                )
            }
        } catch (e: IOException) {
            val nonRetryable = SovereignTransportSecurityPolicy.isNonRetryableSecurityFailure(e)
            RemoteBundleListResult.Failure(
                reason = if (nonRetryable) (e.message ?: "Transport security policy blocked request") else "Network error: ${e.message}",
                retryable = !nonRetryable
            )
        } catch (t: Throwable) {
            RemoteBundleListResult.Failure(reason = "${t::class.java.simpleName}: ${t.message}")
        }
    }

    fun downloadDeltaBundle(
        serverUrl: String,
        authToken: String,
        sourceDeviceId: String,
        bundle: RemoteBundleDescriptor,
        destFile: File,
        extraHeaders: Map<String, String> = emptyMap()
    ): RemoteBundleDownloadResult {
        return try {
            val baseUrl = normalizeBaseUrl(serverUrl)
                ?: return RemoteBundleDownloadResult.Failure(reason = "Invalid server URL")
            val safeDeviceId = DeviceIdValidator.sanitizeOrNull(sourceDeviceId)
                ?: return RemoteBundleDownloadResult.Failure(reason = "Invalid Source Device ID")
            if (!RemoteBundleIo.isRecognizedBundleFileName(bundle.fileName)) {
                return RemoteBundleDownloadResult.Failure(reason = "Rejected unsafe bundle filename: ${bundle.fileName}")
            }
            val trimmedToken = authToken.trim()
            if (trimmedToken.isBlank() || !isValidHeaderValue(trimmedToken)) {
                return RemoteBundleDownloadResult.Failure(reason = "Valid auth token is required")
            }

            val targetUrl = "$baseUrl/api/v1/bundles".toHttpUrlOrNull()
                ?.newBuilder()
                ?.addPathSegment(safeDeviceId)
                ?.addPathSegment(bundle.fileName)
                ?.build()
                ?: return RemoteBundleDownloadResult.Failure(reason = "Malformed bundle download URL")

            val reqBuilder = Request.Builder()
                .url(targetUrl)
                .get()
                .header(HEADER_AUTHORIZATION, "Bearer $trimmedToken")
                .header(HEADER_LEGACY_SECRET, trimmedToken)

            for ((k, v) in extraHeaders) {
                val cleanV = v.trim()
                if (cleanV.isNotBlank()) {
                    if (!isValidHeaderValue(cleanV)) {
                        return RemoteBundleDownloadResult.Failure(reason = "Header $k contains invalid characters")
                    }
                    reqBuilder.header(k, cleanV)
                }
            }

            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val err = resp.body?.string().orEmpty()
                    val retryable = resp.code >= 500 || resp.code == 408 || resp.code == 429
                    return RemoteBundleDownloadResult.Failure(
                        httpCode = resp.code,
                        reason = "Receiver HTTP ${resp.code}: ${err.take(160)}",
                        retryable = retryable
                    )
                }
                val expectedSha = resp.header(HEADER_SHA256).orEmpty().ifBlank { bundle.sha256 }
                RemoteBundleIo.streamResponseBodyToFileWithSha256(resp.body, destFile, expectedSha)
            }
        } catch (e: IOException) {
            val nonRetryable = SovereignTransportSecurityPolicy.isNonRetryableSecurityFailure(e)
            RemoteBundleDownloadResult.Failure(
                reason = if (nonRetryable) (e.message ?: "Transport security policy blocked download") else "Network error: ${e.message}",
                retryable = !nonRetryable
            )
        } catch (t: Throwable) {
            RemoteBundleDownloadResult.Failure(reason = "${t::class.java.simpleName}: ${t.message}")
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

        fun defaultOkHttpClient(pinnedSpkiSha256: String = ""): OkHttpClient =
            SovereignTransportSecurityPolicy.buildHttpClient(
                connectTimeoutMs = TimeUnit.SECONDS.toMillis(15),
                readTimeoutMs = TimeUnit.MINUTES.toMillis(2),
                writeTimeoutMs = TimeUnit.MINUTES.toMillis(5),
                profile = EndpointSecurityProfile.SOVEREIGN_SELF_HOSTED,
                pinnedSpkiSha256 = pinnedSpkiSha256
            )
    }
}
