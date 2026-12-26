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
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Serializable
private data class DropboxAccountResponse(val email: String = "")

@Serializable
private data class DropboxSessionStartResponse(@SerialName("session_id") val sessionId: String = "")

/**
 * Pure-OkHttp Dropbox API v2 destination using OAuth 2.0 PKCE tokens.
 * Uses single-shot /2/files/upload for small deltas and chunked /2/files/upload_session
 * streaming for larger bundles so memory usage stays bounded.
 */
class DropboxDestination(
    private val clientId: String,
    private val folderName: String = "AIM-Mobile-Backup",
    private val tokenStore: OAuthTokenStore,
    private val client: OkHttpClient = AimCalendarSyncEngine.defaultOkHttpClient(),
    private val apiBaseUrl: String = DEFAULT_API_BASE_URL,
    private val contentBaseUrl: String = DEFAULT_CONTENT_BASE_URL,
    private val chunkSizeBytes: Int = DEFAULT_CHUNK_SIZE_BYTES,
    private val tokenEndpointOverride: String? = null
) : SyncDestination {

    private val json = Json { ignoreUnknownKeys = true }

    override val id: String = "dropbox_primary"
    override val name: String = "Dropbox"
    override val type: SyncDestinationType = SyncDestinationType.DROPBOX

    override fun testHealth(): HealthCheckResult {
        val tokenRes = tokenStore.resolveValidAccessToken(
            provider = OAuthProvider.DROPBOX,
            clientId = clientId,
            tokenEndpointOverride = tokenEndpointOverride
        )
        val accessToken = when (tokenRes) {
            is OAuthExchangeResult.Success -> tokenRes.token.accessToken
            is OAuthExchangeResult.Failure -> return HealthCheckResult.Offline(reason = tokenRes.reason)
        }

        return try {
            val req = Request.Builder()
                .url("${apiBaseUrl.trimEnd('/')}/2/users/get_current_account")
                .header("Authorization", "Bearer $accessToken")
                .post(ByteArray(0).toRequestBody(null))
                .build()

            val startMs = System.currentTimeMillis()
            client.newCall(req).execute().use { resp ->
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return HealthCheckResult.Offline(resp.code, "Dropbox HTTP ${resp.code}: ${body.take(140)}")
                }
                val acct = try { json.decodeFromString<DropboxAccountResponse>(body) } catch (_: Exception) { null }
                HealthCheckResult.Online(
                    response = ReceiverHealthResponse("ok", "dropbox", acct?.email?.ifBlank { "v2" } ?: "v2"),
                    latencyMs = elapsed,
                    endpointLabel = "Dropbox"
                )
            }
        } catch (e: IOException) {
            HealthCheckResult.Offline(reason = e.message ?: "Dropbox unreachable")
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
            provider = OAuthProvider.DROPBOX,
            clientId = clientId,
            tokenEndpointOverride = tokenEndpointOverride
        )
        val accessToken = when (tokenRes) {
            is OAuthExchangeResult.Success -> tokenRes.token.accessToken
            is OAuthExchangeResult.Failure -> return DeltaUploadResult.Rejected(null, tokenRes.reason, retryable = tokenRes.retryable)
        }

        val cleanFolder = folderName.trim().trim('/').ifBlank { "AIM-Mobile-Backup" }
        val fileName = if (zipFile.name.endsWith(BundleEncryptor.ENCRYPTED_EXTENSION)) {
            "$bundleId.zip${BundleEncryptor.ENCRYPTED_EXTENSION}"
        } else {
            "$bundleId.zip"
        }
        val remotePath = "/$cleanFolder/$safeDeviceId/$fileName"

        return try {
            val totalSize = zipFile.length()
            if (totalSize <= chunkSizeBytes.toLong()) {
                uploadSingleShot(accessToken, remotePath, safeDeviceId, bundleId, normalizedSha, zipFile)
            } else {
                uploadChunkedSession(accessToken, remotePath, safeDeviceId, bundleId, normalizedSha, zipFile)
            }
        } catch (e: IOException) {
            DeltaUploadResult.Rejected(null, "Dropbox network error: ${e.message}", retryable = true)
        } catch (t: Throwable) {
            DeltaUploadResult.Rejected(null, "${t::class.java.simpleName}: ${t.message}", retryable = false)
        }
    }

    private fun uploadSingleShot(
        accessToken: String,
        remotePath: String,
        deviceId: String,
        bundleId: String,
        sha256Hex: String,
        file: File
    ): DeltaUploadResult {
        val apiArg = """{"path":"${escapeJson(remotePath)}","mode":"overwrite","autorename":false,"mute":true}"""
        val req = Request.Builder()
            .url("${contentBaseUrl.trimEnd('/')}/2/files/upload")
            .header("Authorization", "Bearer $accessToken")
            .header("Dropbox-API-Arg", apiArg)
            .post(file.asRequestBody(OCTET_STREAM))
            .build()

        DiagnosticLog.record("Dropbox", "POST /2/files/upload $remotePath bytes=${file.length()}")
        return client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.isSuccessful) {
                DeltaUploadResult.Accepted(
                    DeltaAckReceipt("accepted", bundleId, deviceId, sha256Hex, file.length(), false, nowUtcIso())
                )
            } else {
                val retryable = resp.code >= 500 || resp.code == 429
                DeltaUploadResult.Rejected(resp.code, "Dropbox upload HTTP ${resp.code}: ${body.take(160)}", retryable)
            }
        }
    }

    private fun uploadChunkedSession(
        accessToken: String,
        remotePath: String,
        deviceId: String,
        bundleId: String,
        sha256Hex: String,
        file: File
    ): DeltaUploadResult {
        val chunkBuf = ByteArray(chunkSizeBytes.coerceAtLeast(1024))
        var offset = 0L
        var sessionId: String? = null

        DiagnosticLog.record("Dropbox", "Chunked session upload $remotePath bytes=${file.length()}")
        FileInputStream(file).use { input ->
            while (true) {
                val read = readFullChunk(input, chunkBuf)
                if (read <= 0) break
                val isLast = (offset + read >= file.length())

                if (sessionId == null) {
                    val startReq = Request.Builder()
                        .url("${contentBaseUrl.trimEnd('/')}/2/files/upload_session/start")
                        .header("Authorization", "Bearer $accessToken")
                        .header("Dropbox-API-Arg", """{"close":false}""")
                        .post(chunkBuf.toRequestBody(OCTET_STREAM, 0, read))
                        .build()

                    sessionId = client.newCall(startReq).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            return DeltaUploadResult.Rejected(
                                resp.code,
                                "Dropbox session start HTTP ${resp.code}: ${body.take(160)}",
                                retryable = resp.code >= 500 || resp.code == 429
                            )
                        }
                        json.decodeFromString<DropboxSessionStartResponse>(body).sessionId
                    }
                    offset += read
                } else if (!isLast) {
                    val appendArg = """{"cursor":{"session_id":"${escapeJson(sessionId)}","offset":$offset},"close":false}"""
                    val appendReq = Request.Builder()
                        .url("${contentBaseUrl.trimEnd('/')}/2/files/upload_session/append_v2")
                        .header("Authorization", "Bearer $accessToken")
                        .header("Dropbox-API-Arg", appendArg)
                        .post(chunkBuf.toRequestBody(OCTET_STREAM, 0, read))
                        .build()
                    client.newCall(appendReq).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            val body = resp.body?.string().orEmpty()
                            return DeltaUploadResult.Rejected(
                                resp.code,
                                "Dropbox session append HTTP ${resp.code}: ${body.take(160)}",
                                retryable = resp.code >= 500 || resp.code == 429
                            )
                        }
                    }
                    offset += read
                } else {
                    val finishArg = """{"cursor":{"session_id":"${escapeJson(sessionId)}","offset":$offset},"commit":{"path":"${escapeJson(remotePath)}","mode":"overwrite","autorename":false,"mute":true}}"""
                    val finishReq = Request.Builder()
                        .url("${contentBaseUrl.trimEnd('/')}/2/files/upload_session/finish")
                        .header("Authorization", "Bearer $accessToken")
                        .header("Dropbox-API-Arg", finishArg)
                        .post(chunkBuf.toRequestBody(OCTET_STREAM, 0, read))
                        .build()
                    return client.newCall(finishReq).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (resp.isSuccessful) {
                            DeltaUploadResult.Accepted(
                                DeltaAckReceipt("accepted", bundleId, deviceId, sha256Hex, file.length(), false, nowUtcIso())
                            )
                        } else {
                            DeltaUploadResult.Rejected(
                                resp.code,
                                "Dropbox session finish HTTP ${resp.code}: ${body.take(160)}",
                                retryable = resp.code >= 500 || resp.code == 429
                            )
                        }
                    }
                }
            }
        }
        return DeltaUploadResult.Rejected(null, "Dropbox chunked session terminated unexpectedly", retryable = true)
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

    private fun escapeJson(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun nowUtcIso(): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date())

    companion object {
        const val DEFAULT_API_BASE_URL = "https://api.dropboxapi.com"
        const val DEFAULT_CONTENT_BASE_URL = "https://content.dropboxapi.com"
        const val DEFAULT_CHUNK_SIZE_BYTES = 8 * 1024 * 1024
        private val OCTET_STREAM = "application/octet-stream".toMediaType()
    }
}
