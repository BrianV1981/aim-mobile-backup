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
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Serializable
private data class DriveAboutResponse(val user: DriveUser? = null)

@Serializable
private data class DriveUser(val emailAddress: String = "", val displayName: String = "")

@Serializable
private data class DriveFileListResponse(
    val nextPageToken: String = "",
    val files: List<DriveFileRef> = emptyList()
)

@Serializable
private data class DriveFileRef(
    val id: String = "",
    val name: String = "",
    val size: String = "0",
    val appProperties: Map<String, String> = emptyMap()
)

/**
 * Pure-OkHttp Google Drive REST API v3 destination (zero Google Play Services SDK).
 * Uses least-privilege drive.file OAuth PKCE tokens and Drive API v3 resumable uploads.
 */
class GoogleDriveDestination(
    private val clientId: String,
    private val folderName: String = "AIM-Mobile-Backup",
    private val tokenStore: OAuthTokenStore,
    private val client: OkHttpClient = AimCalendarSyncEngine.defaultOkHttpClient(),
    private val apiBaseUrl: String = DEFAULT_API_BASE_URL,
    private val tokenEndpointOverride: String? = null
) : SyncDestination {

    private val json = Json { ignoreUnknownKeys = true }

    override val id: String = "google_drive_primary"
    override val name: String = "Google Drive"
    override val type: SyncDestinationType = SyncDestinationType.GOOGLE_DRIVE

    override fun testHealth(): HealthCheckResult {
        val tokenRes = tokenStore.resolveValidAccessToken(
            provider = OAuthProvider.GOOGLE_DRIVE,
            clientId = clientId,
            tokenEndpointOverride = tokenEndpointOverride
        )
        val accessToken = when (tokenRes) {
            is OAuthExchangeResult.Success -> tokenRes.token.accessToken
            is OAuthExchangeResult.Failure -> return HealthCheckResult.Offline(reason = tokenRes.reason)
        }

        return try {
            val url = "${apiBaseUrl.trimEnd('/')}/drive/v3/about".toHttpUrl().newBuilder()
                .addQueryParameter("fields", "user")
                .build()
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            val startMs = System.currentTimeMillis()
            client.newCall(req).execute().use { resp ->
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return HealthCheckResult.Offline(resp.code, "Google Drive HTTP ${resp.code}: ${body.take(140)}")
                }
                val about = try { json.decodeFromString<DriveAboutResponse>(body) } catch (_: Exception) { null }
                val userLabel = about?.user?.emailAddress?.ifBlank { about.user.displayName } ?: "v3"
                HealthCheckResult.Online(
                    response = ReceiverHealthResponse("ok", "google-drive", userLabel),
                    latencyMs = elapsed,
                    endpointLabel = "GDrive"
                )
            }
        } catch (e: IOException) {
            HealthCheckResult.Offline(reason = e.message ?: "Google Drive unreachable")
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
            provider = OAuthProvider.GOOGLE_DRIVE,
            clientId = clientId,
            tokenEndpointOverride = tokenEndpointOverride
        )
        val accessToken = when (tokenRes) {
            is OAuthExchangeResult.Success -> tokenRes.token.accessToken
            is OAuthExchangeResult.Failure -> return DeltaUploadResult.Rejected(null, tokenRes.reason, retryable = tokenRes.retryable)
        }

        return try {
            val rootName = folderName.trim().ifBlank { "AIM-Mobile-Backup" }
            val rootFolderId = findOrCreateFolder(accessToken, rootName, parentId = null)
                ?: return DeltaUploadResult.Rejected(null, "Unable to create/locate Google Drive root folder", retryable = true)
            val deviceFolderId = findOrCreateFolder(accessToken, safeDeviceId, parentId = rootFolderId)
                ?: return DeltaUploadResult.Rejected(null, "Unable to create/locate Google Drive device folder", retryable = true)

            val fileName = if (zipFile.name.endsWith(BundleEncryptor.ENCRYPTED_EXTENSION)) {
                "$bundleId.zip${BundleEncryptor.ENCRYPTED_EXTENSION}"
            } else {
                "$bundleId.zip"
            }
            val contentType = if (fileName.endsWith(BundleEncryptor.ENCRYPTED_EXTENSION)) {
                "application/octet-stream"
            } else {
                "application/zip"
            }

            // 1. Initiate Drive API v3 Resumable Upload session
            val metaJson = """{"name":"${escapeJson(fileName)}","parents":["${escapeJson(deviceFolderId)}"],"appProperties":{"aim_device_id":"${escapeJson(safeDeviceId)}","aim_bundle_id":"${escapeJson(bundleId)}","aim_sha256":"$normalizedSha"}}"""
            val initUrl = "${apiBaseUrl.trimEnd('/')}/upload/drive/v3/files?uploadType=resumable"
            val initReq = Request.Builder()
                .url(initUrl)
                .header("Authorization", "Bearer $accessToken")
                .header("X-Upload-Content-Type", contentType)
                .header("X-Upload-Content-Length", zipFile.length().toString())
                .post(metaJson.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            val sessionUri = client.newCall(initReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val err = resp.body?.string().orEmpty()
                    val retryable = resp.code >= 500 || resp.code == 429
                    return DeltaUploadResult.Rejected(resp.code, "Drive resumable init HTTP ${resp.code}: ${err.take(160)}", retryable)
                }
                resp.header("Location")
            } ?: return DeltaUploadResult.Rejected(null, "Google Drive resumable session missing Location header", retryable = true)

            // 2. Stream bundle bytes to resumable upload URI
            val uploadReq = Request.Builder()
                .url(sessionUri)
                .header("Authorization", "Bearer $accessToken")
                .put(zipFile.asRequestBody(contentType.toMediaType()))
                .build()

            DiagnosticLog.record("GDrive", "PUT resumable $fileName bytes=${zipFile.length()}")
            client.newCall(uploadReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code in listOf(200, 201)) {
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
                    val retryable = resp.code >= 500 || resp.code == 408 || resp.code == 429
                    DeltaUploadResult.Rejected(resp.code, "Google Drive upload HTTP ${resp.code}: ${body.take(160)}", retryable)
                }
            }
        } catch (e: IOException) {
            DeltaUploadResult.Rejected(null, "Google Drive network error: ${e.message}", retryable = true)
        } catch (t: Throwable) {
            DeltaUploadResult.Rejected(null, "${t::class.java.simpleName}: ${t.message}", retryable = false)
        }
    }

    override fun listRemoteBundles(sourceDeviceId: String): RemoteBundleListResult {
        val safeDeviceId = DeviceIdValidator.sanitizeOrNull(sourceDeviceId)
            ?: return RemoteBundleListResult.Failure(reason = "Invalid Source Device ID")
        val tokenRes = tokenStore.resolveValidAccessToken(
            provider = OAuthProvider.GOOGLE_DRIVE,
            clientId = clientId,
            tokenEndpointOverride = tokenEndpointOverride
        )
        val accessToken = when (tokenRes) {
            is OAuthExchangeResult.Success -> tokenRes.token.accessToken
            is OAuthExchangeResult.Failure -> return RemoteBundleListResult.Failure(
                reason = tokenRes.reason,
                retryable = tokenRes.retryable
            )
        }

        return try {
            val rootName = folderName.trim().ifBlank { "AIM-Mobile-Backup" }
            val rootFolderId = findFolderOnly(accessToken, rootName, parentId = null)
                ?: return RemoteBundleListResult.Success(safeDeviceId, emptyList(), "GDrive")
            val deviceFolderId = findFolderOnly(accessToken, safeDeviceId, parentId = rootFolderId)
                ?: return RemoteBundleListResult.Success(safeDeviceId, emptyList(), "GDrive")

            val allBundles = mutableListOf<RemoteBundleDescriptor>()
            var pageToken: String? = null
            do {
                val urlBuilder = "${apiBaseUrl.trimEnd('/')}/drive/v3/files".toHttpUrl().newBuilder()
                    .addQueryParameter("q", "'$deviceFolderId' in parents and trashed=false")
                    .addQueryParameter("fields", "nextPageToken,files(id,name,size,appProperties)")
                    .addQueryParameter("orderBy", "name")
                    .addQueryParameter("pageSize", "200")
                if (!pageToken.isNullOrBlank()) {
                    urlBuilder.addQueryParameter("pageToken", pageToken)
                }
                val req = Request.Builder()
                    .url(urlBuilder.build())
                    .header("Authorization", "Bearer $accessToken")
                    .get()
                    .build()

                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return RemoteBundleListResult.Failure(
                            httpCode = resp.code,
                            reason = "Google Drive list HTTP ${resp.code}: ${body.take(140)}"
                        )
                    }
                    val parsed = json.decodeFromString<DriveFileListResponse>(body)
                    for (file in parsed.files) {
                        if (file.id.isNotBlank() && RemoteBundleIo.isRecognizedBundleFileName(file.name)) {
                            allBundles.add(
                                RemoteBundleDescriptor(
                                    bundleId = file.appProperties["aim_bundle_id"]
                                        ?.takeIf { it.isNotBlank() }
                                        ?: RemoteBundleIo.bundleIdFromFileName(file.name),
                                    fileName = file.name,
                                    sizeBytes = file.size.toLongOrNull() ?: 0L,
                                    sha256 = file.appProperties["aim_sha256"].orEmpty(),
                                    remoteRef = file.id
                                )
                            )
                        }
                    }
                    pageToken = parsed.nextPageToken.takeIf { it.isNotBlank() }
                }
            } while (!pageToken.isNullOrBlank())

            RemoteBundleListResult.Success(
                deviceId = safeDeviceId,
                bundles = allBundles.distinctBy { it.fileName }.sortedBy { it.fileName },
                endpointLabel = "GDrive"
            )
        } catch (e: IOException) {
            RemoteBundleListResult.Failure(reason = "Google Drive network error: ${e.message}", retryable = true)
        } catch (t: Throwable) {
            RemoteBundleListResult.Failure(reason = "${t::class.java.simpleName}: ${t.message}")
        }
    }

    override fun downloadRemoteBundle(
        sourceDeviceId: String,
        bundle: RemoteBundleDescriptor,
        destFile: File
    ): RemoteBundleDownloadResult {
        if (bundle.remoteRef.isBlank()) {
            return RemoteBundleDownloadResult.Failure(reason = "Missing Google Drive fileId")
        }
        val tokenRes = tokenStore.resolveValidAccessToken(
            provider = OAuthProvider.GOOGLE_DRIVE,
            clientId = clientId,
            tokenEndpointOverride = tokenEndpointOverride
        )
        val accessToken = when (tokenRes) {
            is OAuthExchangeResult.Success -> tokenRes.token.accessToken
            is OAuthExchangeResult.Failure -> return RemoteBundleDownloadResult.Failure(
                reason = tokenRes.reason,
                retryable = tokenRes.retryable
            )
        }

        return try {
            val url = "${apiBaseUrl.trimEnd('/')}/drive/v3/files".toHttpUrl().newBuilder()
                .addPathSegment(bundle.remoteRef)
                .addQueryParameter("alt", "media")
                .build()
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val err = resp.body?.string().orEmpty()
                    return RemoteBundleDownloadResult.Failure(
                        httpCode = resp.code,
                        reason = "Google Drive download HTTP ${resp.code}: ${err.take(140)}"
                    )
                }
                RemoteBundleIo.streamResponseBodyToFileWithSha256(resp.body, destFile, bundle.sha256)
            }
        } catch (e: IOException) {
            RemoteBundleDownloadResult.Failure(reason = "Google Drive network error: ${e.message}", retryable = true)
        } catch (t: Throwable) {
            RemoteBundleDownloadResult.Failure(reason = "${t::class.java.simpleName}: ${t.message}")
        }
    }

    private fun findFolderOnly(accessToken: String, name: String, parentId: String?): String? {
        val escapedName = name.replace("'", "\\'")
        val parentClause = if (parentId != null) " and '$parentId' in parents" else ""
        val query = "mimeType='application/vnd.google-apps.folder' and name='$escapedName' and trashed=false$parentClause"
        val listUrl = "${apiBaseUrl.trimEnd('/')}/drive/v3/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("fields", "files(id,name)")
            .addQueryParameter("pageSize", "1")
            .build()
        val req = Request.Builder()
            .url(listUrl)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val parsed = try {
                json.decodeFromString<DriveFileListResponse>(resp.body?.string().orEmpty())
            } catch (_: Exception) {
                null
            }
            parsed?.files?.firstOrNull()?.id?.takeIf { it.isNotBlank() }
        }
    }

    private fun findOrCreateFolder(accessToken: String, name: String, parentId: String?): String? {
        val escapedName = name.replace("'", "\\'")
        val parentClause = if (parentId != null) " and '$parentId' in parents" else ""
        val query = "mimeType='application/vnd.google-apps.folder' and name='$escapedName' and trashed=false$parentClause"

        val listUrl = "${apiBaseUrl.trimEnd('/')}/drive/v3/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("fields", "files(id,name)")
            .addQueryParameter("pageSize", "1")
            .build()

        val listReq = Request.Builder()
            .url(listUrl)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        client.newCall(listReq).execute().use { resp ->
            if (resp.isSuccessful) {
                val parsed = try {
                    json.decodeFromString<DriveFileListResponse>(resp.body?.string().orEmpty())
                } catch (_: Exception) {
                    null
                }
                val foundId = parsed?.files?.firstOrNull()?.id
                if (!foundId.isNullOrBlank()) return foundId
            }
        }

        val parentsJson = if (parentId != null) ""","parents":["${escapeJson(parentId)}"]""" else ""
        val createBody = """{"name":"${escapeJson(name)}","mimeType":"application/vnd.google-apps.folder"$parentsJson}"""
        val createReq = Request.Builder()
            .url("${apiBaseUrl.trimEnd('/')}/drive/v3/files?fields=id")
            .header("Authorization", "Bearer $accessToken")
            .post(createBody.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return client.newCall(createReq).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val created = try {
                json.decodeFromString<DriveFileRef>(resp.body?.string().orEmpty())
            } catch (_: Exception) {
                null
            }
            created?.id?.takeIf { it.isNotBlank() }
        }
    }

    private fun escapeJson(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun nowUtcIso(): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date())

    companion object {
        const val DEFAULT_API_BASE_URL = "https://www.googleapis.com"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
