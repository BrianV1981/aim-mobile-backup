package com.aim.mobilebackup.data.sync

import com.aim.mobilebackup.data.model.DeltaAckReceipt
import com.aim.mobilebackup.data.model.DeviceIdValidator
import com.aim.mobilebackup.data.model.ReceiverHealthResponse
import com.aim.mobilebackup.data.model.SyncDestinationType
import com.aim.mobilebackup.data.state.DiagnosticLog
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure-OkHttp RFC 4918 WebDAV SyncDestination (Nextcloud, OwnCloud, Synology NAS, Caddy/Nginx).
 * Uses MKCOL to ensure per-device isolation directory (<baseUrl>/<deviceId>/) and streams raw
 * binary delta ZIPs via PUT with Basic or Bearer auth plus optional Cloudflare Access headers.
 */
class WebDavDestination(
    private val baseUrl: String,
    private val username: String = "",
    private val passwordOrToken: String,
    private val cfAccessClientId: String = "",
    private val cfAccessClientSecret: String = "",
    private val pinnedSpkiSha256: String = "",
    private val client: OkHttpClient = AimCalendarSyncEngine.defaultOkHttpClient(pinnedSpkiSha256)
) : SyncDestination {

    override val id: String = "webdav_primary"
    override val name: String = "WebDAV Storage"
    override val type: SyncDestinationType = SyncDestinationType.WEBDAV

    private fun normalizeBaseUrl(): String? {
        val trimmed = baseUrl.trim().trimEnd('/')
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return null
        if (trimmed.toHttpUrlOrNull() == null) return null
        return trimmed
    }

    private fun applyAuthHeaders(builder: Request.Builder): String? {
        val secret = passwordOrToken.trim()
        if (secret.isBlank()) return "WebDAV password or token is blank"
        val user = username.trim()
        val authHeader = if (user.isNotBlank()) {
            Credentials.basic(user, secret)
        } else {
            if (!isValidHeaderToken(secret)) {
                return "WebDAV bearer token contains invalid characters"
            }
            "Bearer $secret"
        }
        builder.header("Authorization", authHeader)

        val cfId = cfAccessClientId.trim()
        val cfSecret = cfAccessClientSecret.trim()
        if (cfId.isNotBlank() && cfSecret.isNotBlank()) {
            if (!isValidHeaderToken(cfId) || !isValidHeaderToken(cfSecret)) {
                return "Cloudflare Access headers contain invalid characters"
            }
            builder
                .header(AimHttpDestination.HEADER_CF_ACCESS_CLIENT_ID, cfId)
                .header(AimHttpDestination.HEADER_CF_ACCESS_CLIENT_SECRET, cfSecret)
        }
        return null
    }

    override fun testHealth(): HealthCheckResult {
        return try {
            val cleanBase = normalizeBaseUrl()
                ?: return HealthCheckResult.Offline(reason = "Invalid WebDAV URL (expected http:// or https://)")

            val startMs = System.currentTimeMillis()
            val optionsBuilder = Request.Builder()
                .url("$cleanBase/")
                .method("OPTIONS", null)
            applyAuthHeaders(optionsBuilder)?.let { return HealthCheckResult.Offline(reason = it) }

            client.newCall(optionsBuilder.build()).execute().use { response ->
                val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                if (response.isSuccessful || response.code == 207) {
                    val davHeader = response.header("DAV").orEmpty().ifBlank { "RFC4918" }
                    DiagnosticLog.record("WebDAV", "OPTIONS OK (${elapsedMs}ms, DAV=$davHeader)")
                    return HealthCheckResult.Online(
                        response = ReceiverHealthResponse("ok", "webdav", davHeader),
                        latencyMs = elapsedMs,
                        endpointLabel = "WebDAV"
                    )
                }
                if (response.code != 405) {
                    val bodyStr = response.body?.string().orEmpty()
                    return HealthCheckResult.Offline(
                        httpCode = response.code,
                        reason = "WebDAV HTTP ${response.code}: ${bodyStr.take(140)}"
                    )
                }
            }

            // Fallback to PROPFIND Depth: 0 if server disallows OPTIONS
            val propBuilder = Request.Builder()
                .url("$cleanBase/")
                .header("Depth", "0")
                .method("PROPFIND", "".toRequestBody("application/xml".toMediaType()))
            applyAuthHeaders(propBuilder)?.let { return HealthCheckResult.Offline(reason = it) }

            client.newCall(propBuilder.build()).execute().use { response ->
                val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                if (response.isSuccessful || response.code == 207) {
                    HealthCheckResult.Online(
                        response = ReceiverHealthResponse("ok", "webdav", "PROPFIND"),
                        latencyMs = elapsedMs,
                        endpointLabel = "WebDAV"
                    )
                } else {
                    val bodyStr = response.body?.string().orEmpty()
                    HealthCheckResult.Offline(
                        httpCode = response.code,
                        reason = "WebDAV PROPFIND HTTP ${response.code}: ${bodyStr.take(140)}"
                    )
                }
            }
        } catch (e: IOException) {
            DiagnosticLog.recordError("WebDAV", "Health check I/O error", e)
            HealthCheckResult.Offline(reason = e.message ?: "WebDAV host unreachable")
        } catch (t: Throwable) {
            DiagnosticLog.recordError("WebDAV", "Health check error", t)
            HealthCheckResult.Offline(reason = "${t::class.java.simpleName}: ${t.message ?: "WebDAV error"}")
        }
    }

    override fun uploadBundle(
        deviceId: String,
        bundleId: String,
        sha256Hex: String,
        zipFile: File
    ): DeltaUploadResult {
        return try {
            val cleanBase = normalizeBaseUrl()
                ?: return DeltaUploadResult.Rejected(null, "Invalid WebDAV URL", retryable = false)

            val safeDeviceId = DeviceIdValidator.sanitizeOrNull(deviceId)
                ?: return DeltaUploadResult.Rejected(null, "Invalid or missing Device ID", retryable = false)

            val normalizedSha = sha256Hex.trim().lowercase()
            if (normalizedSha.length != 64) {
                return DeltaUploadResult.Rejected(null, "Invalid SHA-256 digest length", retryable = false)
            }
            if (!zipFile.exists() || !zipFile.isFile) {
                return DeltaUploadResult.Rejected(null, "Delta ZIP file not found", retryable = false)
            }

            // 1. Ensure per-device directory exists via MKCOL (405 / 200 / 201 / 204 / 301 are all acceptable)
            val dirUrl = "$cleanBase/$safeDeviceId/"
            val mkcolBuilder = Request.Builder()
                .url(dirUrl)
                .method("MKCOL", ByteArray(0).toRequestBody(null))
            applyAuthHeaders(mkcolBuilder)?.let {
                return DeltaUploadResult.Rejected(null, it, retryable = false)
            }
            client.newCall(mkcolBuilder.build()).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) {
                    return DeltaUploadResult.Rejected(
                        httpCode = resp.code,
                        reason = "WebDAV authentication failed (HTTP ${resp.code})",
                        retryable = false
                    )
                }
            }

            // 2. Stream delta bundle via PUT (preserve .aimenc suffix when client-side encrypted)
            val fileName = if (zipFile.name.endsWith(com.aim.mobilebackup.data.crypto.BundleEncryptor.ENCRYPTED_EXTENSION)) {
                "$bundleId.zip${com.aim.mobilebackup.data.crypto.BundleEncryptor.ENCRYPTED_EXTENSION}"
            } else {
                "$bundleId.zip"
            }
            val objectUrl = "$cleanBase/$safeDeviceId/$fileName"
            val putBuilder = Request.Builder()
                .url(objectUrl)
                .header(AimCalendarSyncEngine.HEADER_DEVICE_ID, safeDeviceId)
                .header(AimCalendarSyncEngine.HEADER_BUNDLE_ID, bundleId)
                .header(AimCalendarSyncEngine.HEADER_SHA256, normalizedSha)
                .put(zipFile.asRequestBody(ZIP_MEDIA_TYPE))
            applyAuthHeaders(putBuilder)?.let {
                return DeltaUploadResult.Rejected(null, it, retryable = false)
            }

            DiagnosticLog.record("WebDAV", "PUT $objectUrl bytes=${zipFile.length()}")
            client.newCall(putBuilder.build()).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (response.code in listOf(200, 201, 204)) {
                    DiagnosticLog.record("WebDAV", "PUT OK HTTP ${response.code} bundle=$bundleId")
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
                    DiagnosticLog.record("WebDAV", "PUT rejected HTTP ${response.code}: ${bodyStr.take(140)}")
                    DeltaUploadResult.Rejected(
                        httpCode = response.code,
                        reason = "WebDAV returned HTTP ${response.code}: ${bodyStr.take(180)}",
                        retryable = retryable
                    )
                }
            }
        } catch (e: IOException) {
            DiagnosticLog.recordError("WebDAV", "Upload I/O error", e)
            val nonRetryable = SovereignTransportSecurityPolicy.isNonRetryableSecurityFailure(e)
            DeltaUploadResult.Rejected(
                null,
                if (nonRetryable) (e.message ?: "Transport security policy blocked WebDAV upload") else "WebDAV network error: ${e.message}",
                retryable = !nonRetryable
            )
        } catch (t: Throwable) {
            DiagnosticLog.recordError("WebDAV", "Unexpected upload error", t)
            DeltaUploadResult.Rejected(null, "${t::class.java.simpleName}: ${t.message}", retryable = false)
        }
    }

    override fun listRemoteBundles(sourceDeviceId: String): RemoteBundleListResult {
        return try {
            val cleanBase = normalizeBaseUrl()
                ?: return RemoteBundleListResult.Failure(reason = "Invalid WebDAV URL")
            val safeDeviceId = DeviceIdValidator.sanitizeOrNull(sourceDeviceId)
                ?: return RemoteBundleListResult.Failure(reason = "Invalid Source Device ID")

            val dirUrl = "$cleanBase/$safeDeviceId/"
            val propBuilder = Request.Builder()
                .url(dirUrl)
                .header("Depth", "1")
                .method("PROPFIND", "".toRequestBody("application/xml".toMediaType()))
            applyAuthHeaders(propBuilder)?.let { return RemoteBundleListResult.Failure(reason = it) }

            client.newCall(propBuilder.build()).execute().use { resp ->
                if (resp.code == 404) {
                    return RemoteBundleListResult.Success(safeDeviceId, emptyList(), "WebDAV")
                }
                if (!resp.isSuccessful && resp.code != 207) {
                    val bodyStr = resp.body?.string().orEmpty()
                    return RemoteBundleListResult.Failure(
                        httpCode = resp.code,
                        reason = "WebDAV PROPFIND HTTP ${resp.code}: ${bodyStr.take(140)}"
                    )
                }

                val bundles = mutableListOf<RemoteBundleDescriptor>()
                val stream = resp.body?.byteStream()
                    ?: return RemoteBundleListResult.Success(safeDeviceId, emptyList(), "WebDAV")

                stream.use { xmlIn ->
                    RemoteBundleIo.parseXmlSafely(xmlIn, object : DefaultHandler() {
                        private var inResponse = false
                        private var currentTag = ""
                        private val textBuf = StringBuilder()
                        private var href = ""
                        private var contentLength = 0L

                        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                            val tag = (localName?.takeIf { it.isNotBlank() } ?: qName ?: "").substringAfterLast(':').lowercase()
                            currentTag = tag
                            textBuf.setLength(0)
                            if (tag == "response") {
                                inResponse = true
                                href = ""
                                contentLength = 0L
                            }
                        }

                        override fun characters(ch: CharArray, start: Int, length: Int) {
                            if (inResponse) textBuf.append(ch, start, length)
                        }

                        override fun endElement(uri: String?, localName: String?, qName: String?) {
                            val tag = (localName?.takeIf { it.isNotBlank() } ?: qName ?: "").substringAfterLast(':').lowercase()
                            val value = textBuf.toString().trim()
                            when (tag) {
                                "href" -> if (inResponse && href.isEmpty()) href = value
                                "getcontentlength" -> if (inResponse) contentLength = value.toLongOrNull() ?: 0L
                                "response" -> {
                                    inResponse = false
                                    val cleanHref = href.trimEnd('/')
                                    val rawBaseName = cleanHref.substringAfterLast('/')
                                    val decodedName = try {
                                        URLDecoder.decode(rawBaseName, "UTF-8")
                                    } catch (_: Exception) {
                                        rawBaseName
                                    }
                                    if (!href.endsWith("/") && RemoteBundleIo.isRecognizedBundleFileName(decodedName)) {
                                        bundles.add(
                                            RemoteBundleDescriptor(
                                                bundleId = RemoteBundleIo.bundleIdFromFileName(decodedName),
                                                fileName = decodedName,
                                                sizeBytes = contentLength,
                                                remoteRef = decodedName
                                            )
                                        )
                                    }
                                }
                            }
                            currentTag = ""
                            textBuf.setLength(0)
                        }
                    })
                }

                RemoteBundleListResult.Success(
                    deviceId = safeDeviceId,
                    bundles = bundles.distinctBy { it.fileName }.sortedBy { it.fileName },
                    endpointLabel = "WebDAV"
                )
            }
        } catch (e: IOException) {
            RemoteBundleListResult.Failure(reason = "WebDAV network error: ${e.message}", retryable = true)
        } catch (t: Throwable) {
            RemoteBundleListResult.Failure(reason = "${t::class.java.simpleName}: ${t.message}")
        }
    }

    override fun downloadRemoteBundle(
        sourceDeviceId: String,
        bundle: RemoteBundleDescriptor,
        destFile: File
    ): RemoteBundleDownloadResult {
        return try {
            val cleanBase = normalizeBaseUrl()
                ?: return RemoteBundleDownloadResult.Failure(reason = "Invalid WebDAV URL")
            val safeDeviceId = DeviceIdValidator.sanitizeOrNull(sourceDeviceId)
                ?: return RemoteBundleDownloadResult.Failure(reason = "Invalid Source Device ID")
            if (!RemoteBundleIo.isRecognizedBundleFileName(bundle.fileName)) {
                return RemoteBundleDownloadResult.Failure(reason = "Unsafe bundle filename: ${bundle.fileName}")
            }

            val objectUrl = "$cleanBase/$safeDeviceId/${bundle.fileName}"
            val getBuilder = Request.Builder().url(objectUrl).get()
            applyAuthHeaders(getBuilder)?.let { return RemoteBundleDownloadResult.Failure(reason = it) }

            client.newCall(getBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val err = resp.body?.string().orEmpty()
                    return RemoteBundleDownloadResult.Failure(
                        httpCode = resp.code,
                        reason = "WebDAV GET HTTP ${resp.code}: ${err.take(140)}"
                    )
                }
                RemoteBundleIo.streamResponseBodyToFileWithSha256(resp.body, destFile, bundle.sha256)
            }
        } catch (e: IOException) {
            RemoteBundleDownloadResult.Failure(reason = "WebDAV network error: ${e.message}", retryable = true)
        } catch (t: Throwable) {
            RemoteBundleDownloadResult.Failure(reason = "${t::class.java.simpleName}: ${t.message}")
        }
    }

    private fun isValidHeaderToken(value: String): Boolean {
        return value.isNotEmpty() && value.all { ch -> ch.code in 0x21..0x7E }
    }

    private fun nowUtcIso(): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date())

    companion object {
        private val ZIP_MEDIA_TYPE = "application/zip".toMediaType()
    }
}
