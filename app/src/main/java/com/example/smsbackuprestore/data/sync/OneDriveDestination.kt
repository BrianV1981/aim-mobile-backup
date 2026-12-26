package com.example.smsbackuprestore.data.sync

import com.example.smsbackuprestore.data.auth.OAuthExchangeResult
import com.example.smsbackuprestore.data.auth.OAuthProvider
import com.example.smsbackuprestore.data.auth.OAuthTokenStore
import com.example.smsbackuprestore.data.crypto.BundleEncryptor
import com.example.smsbackuprestore.data.model.DeltaAckReceipt
import com.example.smsbackuprestore.data.model.DeviceIdValidator
import com.example.smsbackuprestore.data.model.ReceiverHealthResponse
import com.example.smsbackuprestore.data.model.SyncDestinationType
import com.example.smsbackuprestore.data.state.DiagnosticLog
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Serializable
private data class OneDriveInfoResponse(val driveType: String = "")

@Serializable
private data class OneDriveUploadSessionResponse(val uploadUrl: String = "")

/**
 * Pure-OkHttp Microsoft Graph OneDrive destination using OAuth 2.0 PKCE tokens.
 * Uses least-privilege AppFolder (special/approot) + chunked createUploadSession (320 KiB multiples).
 */
class OneDriveDestination(
    private val clientId: String,
    private val folderName: String = "AIM-Mobile-Backup",
    private val tokenStore: OAuthTokenStore,
    private val client: OkHttpClient = AimCalendarSyncEngine.defaultOkHttpClient(),
    private val graphBaseUrl: String = DEFAULT_GRAPH_BASE_URL,
    private val chunkSizeBytes: Int = DEFAULT_CHUNK_SIZE_BYTES,
    private val tokenEndpointOverride: String? = null
) : SyncDestination {

    private val json = Json { ignoreUnknownKeys = true }

    override val id: String = "onedrive_primary"
    override val name: String = "OneDrive"
    override val type: SyncDestinationType = SyncDestinationType.ONEDRIVE

    override fun testHealth(): HealthCheckResult {
        val tokenRes = tokenStore.resolveValidAccessToken(
            provider = OAuthProvider.ONEDRIVE,
            clientId = clientId,
            tokenEndpointOverride = tokenEndpointOverride
        )
        val accessToken = when (tokenRes) {
            is OAuthExchangeResult.Success -> tokenRes.token.accessToken
            is OAuthExchangeResult.Failure -> return HealthCheckResult.Offline(reason = tokenRes.reason)
        }

        return try {
            val req = Request.Builder()
                .url("${graphBaseUrl.trimEnd('/')}/v1.0/me/drive")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            val startMs = System.currentTimeMillis()
            client.newCall(req).execute().use { resp ->
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return HealthCheckResult.Offline(resp.code, "OneDrive HTTP ${resp.code}: ${body.take(140)}")
                }
                val info = try { json.decodeFromString<OneDriveInfoResponse>(body) } catch (_: Exception) { null }
                HealthCheckResult.Online(
                    response = ReceiverHealthResponse("ok", "onedrive", info?.driveType?.ifBlank { "graph" } ?: "graph"),
                    latencyMs = elapsed,
                    endpointLabel = "OneDrive"
                )
            }
        } catch (e: IOException) {
            HealthCheckResult.Offline(reason = e.message ?: "OneDrive unreachable")
        }
    }

    override fun uploadBundle(
        deviceId: String,
        bundleId: String,
        sha256Hex: String,
        zipFile: File
    ): DeltaUploadResult {
        val safeDeviceId = DeviceIdValidator.sanitizeOrNull(deviceId)
            ?: return DeltaUploadResult.Rejected(null, "Invalid or missing Device ID", retryable = false)
        val normalizedSha = sha256Hex.trim().lowercase()
        if (normalizedSha.length != 64) {
            return DeltaUploadResult.Rejected(null, "Invalid SHA-256 digest length", retryable = false)
        }
        if (!zipFile.exists() || !zipFile.isFile) {
            return DeltaUploadResult.Rejected(null, "Delta file not found", retryable = false)
        }

        val tokenRes = tokenStore.resolveValidAccessToken(
            provider = OAuthProvider.ONEDRIVE,
            clientId = clientId,
            tokenEndpointOverride = tokenEndpointOverride
        )
        val accessToken = when (tokenRes) {
            is OAuthExchangeResult.Success -> tokenRes.token.accessToken
            is OAuthExchangeResult.Failure -> return DeltaUploadResult.Rejected(null, tokenRes.reason, retryable = tokenRes.retryable)
        }

        return try {
            val cleanFolder = folderName.trim().trim('/').ifBlank { "AIM-Mobile-Backup" }
            val fileName = if (zipFile.name.endsWith(BundleEncryptor.ENCRYPTED_EXTENSION)) {
                "$bundleId.zip${BundleEncryptor.ENCRYPTED_EXTENSION}"
            } else {
                "$bundleId.zip"
            }

            // 1. Create Microsoft Graph upload session inside AppFolder
            val sessionEndpoint = "${graphBaseUrl.trimEnd('/')}/v1.0/me/drive/special/approot:/$cleanFolder/$safeDeviceId/$fileName:/createUploadSession"
            val initBody = """{"item":{"@microsoft.graph.conflictBehavior":"replace"}}"""
            val initReq = Request.Builder()
                .url(sessionEndpoint)
                .header("Authorization", "Bearer $accessToken")
                .post(initBody.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            val uploadUrl = client.newCall(initReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return DeltaUploadResult.Rejected(
                        resp.code,
                        "OneDrive createUploadSession HTTP ${resp.code}: ${body.take(160)}",
                        retryable = resp.code >= 500 || resp.code == 429
                    )
                }
                json.decodeFromString<OneDriveUploadSessionResponse>(body).uploadUrl
            }

            if (uploadUrl.isBlank()) {
                return DeltaUploadResult.Rejected(null, "OneDrive session missing uploadUrl", retryable = true)
            }

            // 2. Stream byte ranges via PUT to uploadUrl
            val totalLength = zipFile.length()
            val buf = ByteArray(chunkSizeBytes.coerceAtLeast(1024))
            var offset = 0L

            DiagnosticLog.record("OneDrive", "PUT session $fileName bytes=$totalLength")
            FileInputStream(zipFile).use { input ->
                while (offset < totalLength) {
                    val read = readFullChunk(input, buf)
                    if (read <= 0) break
                    val rangeEnd = offset + read - 1L
                    val putReq = Request.Builder()
                        .url(uploadUrl)
                        .header("Content-Range", "bytes $offset-$rangeEnd/$totalLength")
                        .put(buf.toRequestBody(OCTET_STREAM, 0, read))
                        .build()

                    client.newCall(putReq).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (resp.code in listOf(200, 201)) {
                            return DeltaUploadResult.Accepted(
                                DeltaAckReceipt(
                                    status = "accepted",
                                    bundleId = bundleId,
                                    deviceId = safeDeviceId,
                                    sha256 = normalizedSha,
                                    bytesReceived = totalLength,
                                    duplicate = false,
                                    receivedAt = nowUtcIso()
                                )
                            )
                        } else if (resp.code != 202) {
                            val retryable = resp.code >= 500 || resp.code == 408 || resp.code == 429
                            return DeltaUploadResult.Rejected(
                                resp.code,
                                "OneDrive chunk PUT HTTP ${resp.code}: ${body.take(160)}",
                                retryable
                            )
                        }
                    }
                    offset += read
                }
            }
            DeltaUploadResult.Rejected(null, "OneDrive upload ended without 200/201 commit", retryable = true)
        } catch (e: IOException) {
            DeltaUploadResult.Rejected(null, "OneDrive network error: ${e.message}", retryable = true)
        } catch (t: Throwable) {
            DeltaUploadResult.Rejected(null, "${t::class.java.simpleName}: ${t.message}", retryable = false)
        }
    }

    private fun readFullChunk(input: FileInputStream, buf: ByteArray): Int {
        var total = 0
        while (total < buf.size) {
            val n = input.read(buf, total, buf.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun nowUtcIso(): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date())

    companion object {
        const val DEFAULT_GRAPH_BASE_URL = "https://graph.microsoft.com"
        const val DEFAULT_CHUNK_SIZE_BYTES = 16 * 320 * 1024 // 5 MiB (Microsoft Graph 320 KiB multiple)
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val OCTET_STREAM = "application/octet-stream".toMediaType()
    }
}
