package com.example.smsbackuprestore.data.sync

import com.example.smsbackuprestore.data.model.DeltaAckReceipt
import com.example.smsbackuprestore.data.model.DeviceIdValidator
import com.example.smsbackuprestore.data.model.ReceiverHealthResponse
import com.example.smsbackuprestore.data.model.SyncDestinationType
import com.example.smsbackuprestore.data.state.DiagnosticLog
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure-OkHttp S3-Compatible SyncDestination (Cloudflare R2, Backblaze B2, MinIO, Wasabi, AWS S3).
 * Signs every HEAD/PUT request with AWS SigV4 using the exact precomputed SHA-256 of the delta
 * ZIP as x-amz-content-sha256 for end-to-end cryptographic integrity enforcement.
 */
class S3CompatibleDestination(
    private val endpointUrl: String,
    private val bucket: String,
    private val region: String = "auto",
    private val accessKeyId: String,
    private val secretAccessKey: String,
    private val keyPrefix: String = "",
    private val client: OkHttpClient = AimCalendarSyncEngine.defaultOkHttpClient()
) : SyncDestination {

    override val id: String = "s3_primary"
    override val name: String = "S3-Compatible Storage"
    override val type: SyncDestinationType = SyncDestinationType.S3

    private fun buildObjectUrl(objectKey: String? = null): HttpUrl? {
        val cleanEndpoint = endpointUrl.trim().trimEnd('/')
        val cleanBucket = bucket.trim().trim('/')
        if (cleanEndpoint.isBlank() || cleanBucket.isBlank()) return null
        val base = cleanEndpoint.toHttpUrlOrNull() ?: return null
        val builder = base.newBuilder().addPathSegment(cleanBucket)
        if (!objectKey.isNullOrBlank()) {
            objectKey.split('/').filter { it.isNotBlank() }.forEach { seg ->
                builder.addPathSegment(seg)
            }
        }
        return builder.build()
    }

    internal fun buildObjectKey(deviceId: String, bundleId: String, encrypted: Boolean = false): String {
        val cleanPrefix = keyPrefix.trim().trim('/')
        val suffix = if (encrypted) ".zip${com.example.smsbackuprestore.data.crypto.BundleEncryptor.ENCRYPTED_EXTENSION}" else ".zip"
        return if (cleanPrefix.isBlank()) {
            "$deviceId/$bundleId$suffix"
        } else {
            "$cleanPrefix/$deviceId/$bundleId$suffix"
        }
    }

    override fun testHealth(): HealthCheckResult {
        return try {
            if (accessKeyId.isBlank() || secretAccessKey.isBlank()) {
                return HealthCheckResult.Offline(reason = "S3 Access Key ID and Secret Access Key are required")
            }
            val url = buildObjectUrl()
                ?: return HealthCheckResult.Offline(reason = "Invalid S3 Endpoint URL or Bucket name")

            val signed = AwsSigV4Signer.signRequest(
                method = "HEAD",
                url = url,
                region = region,
                accessKeyId = accessKeyId,
                secretAccessKey = secretAccessKey,
                payloadSha256Hex = AwsSigV4Signer.EMPTY_PAYLOAD_SHA256
            )

            val request = Request.Builder()
                .url(url)
                .head()
                .header("Host", signed.host)
                .header("x-amz-date", signed.amzDate)
                .header("x-amz-content-sha256", signed.contentSha256)
                .header("Authorization", signed.authorization)
                .build()

            val startMs = System.currentTimeMillis()
            client.newCall(request).execute().use { response ->
                val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                if (response.isSuccessful) {
                    DiagnosticLog.record("S3", "HEAD $bucket OK (${elapsedMs}ms)")
                    HealthCheckResult.Online(
                        response = ReceiverHealthResponse("ok", "s3-compatible", region.trim().ifBlank { "auto" }),
                        latencyMs = elapsedMs,
                        endpointLabel = "S3:${bucket.trim()}"
                    )
                } else {
                    DiagnosticLog.record("S3", "HEAD $bucket failed HTTP ${response.code}")
                    HealthCheckResult.Offline(
                        httpCode = response.code,
                        reason = "S3 HEAD bucket returned HTTP ${response.code}"
                    )
                }
            }
        } catch (e: IOException) {
            DiagnosticLog.recordError("S3", "Health check I/O error", e)
            HealthCheckResult.Offline(reason = e.message ?: "S3 endpoint unreachable")
        } catch (t: Throwable) {
            DiagnosticLog.recordError("S3", "Health check error", t)
            HealthCheckResult.Offline(reason = "${t::class.java.simpleName}: ${t.message ?: "S3 error"}")
        }
    }

    override fun uploadBundle(
        deviceId: String,
        bundleId: String,
        sha256Hex: String,
        zipFile: File
    ): DeltaUploadResult {
        return try {
            if (accessKeyId.isBlank() || secretAccessKey.isBlank()) {
                return DeltaUploadResult.Rejected(null, "S3 credentials are blank", retryable = false)
            }
            val safeDeviceId = DeviceIdValidator.sanitizeOrNull(deviceId)
                ?: return DeltaUploadResult.Rejected(null, "Invalid or missing Device ID", retryable = false)

            val normalizedSha = sha256Hex.trim().lowercase()
            if (normalizedSha.length != 64) {
                return DeltaUploadResult.Rejected(null, "Invalid SHA-256 digest length", retryable = false)
            }
            if (!zipFile.exists() || !zipFile.isFile) {
                return DeltaUploadResult.Rejected(null, "Delta ZIP file not found", retryable = false)
            }

            val isEncrypted = zipFile.name.endsWith(com.example.smsbackuprestore.data.crypto.BundleEncryptor.ENCRYPTED_EXTENSION)
            val objectKey = buildObjectKey(safeDeviceId, bundleId, encrypted = isEncrypted)
            val url = buildObjectUrl(objectKey)
                ?: return DeltaUploadResult.Rejected(null, "Invalid S3 Endpoint URL or Bucket", retryable = false)

            val signed = AwsSigV4Signer.signRequest(
                method = "PUT",
                url = url,
                region = region,
                accessKeyId = accessKeyId,
                secretAccessKey = secretAccessKey,
                payloadSha256Hex = normalizedSha
            )

            val request = Request.Builder()
                .url(url)
                .header("Host", signed.host)
                .header("x-amz-date", signed.amzDate)
                .header("x-amz-content-sha256", signed.contentSha256)
                .header("Authorization", signed.authorization)
                .header("x-amz-meta-aim-device-id", safeDeviceId)
                .header("x-amz-meta-aim-bundle-id", bundleId)
                .header("x-amz-meta-aim-sha256", normalizedSha)
                .put(zipFile.asRequestBody(ZIP_MEDIA_TYPE))
                .build()

            DiagnosticLog.record("S3", "PUT s3://${bucket.trim()}/$objectKey bytes=${zipFile.length()}")
            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (response.code in listOf(200, 201, 204)) {
                    DiagnosticLog.record("S3", "PUT OK HTTP ${response.code} key=$objectKey")
                    DeltaUploadResult.Accepted(
                        DeltaAckReceipt(
                            status = "accepted",
                            bundleId = bundleId,
                            deviceId = safeDeviceId,
                            sha256 = normalizedSha,
                            bytesReceived = zipFile.length(),
                            duplicate = false,
                            receivedAt = nowUtcIso()
                        )
                    )
                } else {
                    val retryable = response.code >= 500 || response.code == 408 || response.code == 429
                    DiagnosticLog.record("S3", "PUT rejected HTTP ${response.code}: ${bodyStr.take(160)}")
                    DeltaUploadResult.Rejected(
                        httpCode = response.code,
                        reason = "S3 returned HTTP ${response.code}: ${bodyStr.take(180)}",
                        retryable = retryable
                    )
                }
            }
        } catch (e: IOException) {
            DiagnosticLog.recordError("S3", "Upload I/O error", e)
            DeltaUploadResult.Rejected(null, "S3 network error: ${e.message}", retryable = true)
        } catch (t: Throwable) {
            DiagnosticLog.recordError("S3", "Unexpected upload error", t)
            DeltaUploadResult.Rejected(null, "${t::class.java.simpleName}: ${t.message}", retryable = false)
        }
    }

    private fun nowUtcIso(): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date())

    companion object {
        private val ZIP_MEDIA_TYPE = "application/zip".toMediaType()
    }
}
