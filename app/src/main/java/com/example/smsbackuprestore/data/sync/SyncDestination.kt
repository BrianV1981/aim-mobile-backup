package com.example.smsbackuprestore.data.sync

import com.example.smsbackuprestore.data.model.SyncDestinationType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.ResponseBody
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import javax.xml.parsers.SAXParserFactory

@Serializable
data class RemoteBundleDescriptor(
    @SerialName("bundle_id") val bundleId: String,
    @SerialName("file_name") val fileName: String,
    @SerialName("size_bytes") val sizeBytes: Long = 0L,
    val sha256: String = "",
    @SerialName("modified_at_ms") val modifiedAtMs: Long = 0L,
    @SerialName("remote_ref") val remoteRef: String = ""
) {
    val isEncrypted: Boolean
        get() = fileName.endsWith(".aimenc", ignoreCase = true)
}

@Serializable
data class RemoteBundleListResponse(
    val status: String = "",
    @SerialName("device_id") val deviceId: String = "",
    val bundles: List<RemoteBundleDescriptor> = emptyList()
)

sealed class RemoteBundleListResult {
    data class Success(
        val deviceId: String,
        val bundles: List<RemoteBundleDescriptor>,
        val endpointLabel: String = ""
    ) : RemoteBundleListResult()

    data class Failure(
        val httpCode: Int? = null,
        val reason: String,
        val retryable: Boolean = false
    ) : RemoteBundleListResult()
}

sealed class RemoteBundleDownloadResult {
    data class Downloaded(
        val file: File,
        val bytesWritten: Long,
        val sha256Hex: String
    ) : RemoteBundleDownloadResult()

    data class Failure(
        val httpCode: Int? = null,
        val reason: String,
        val retryable: Boolean = false
    ) : RemoteBundleDownloadResult()
}

object RemoteBundleIo {
    private const val IO_BUFFER_SIZE = 32 * 1024

    fun isRecognizedBundleFileName(rawName: String): Boolean {
        val name = rawName.trim()
        if (name.isEmpty() || name.startsWith(".")) return false
        if (name.contains('/') || name.contains('\\') || name.contains("..")) return false
        val lower = name.lowercase()
        return lower.endsWith(".zip") || lower.endsWith(".zip.aimenc") || lower.endsWith(".aimenc")
    }

    fun bundleIdFromFileName(fileName: String): String {
        var stem = fileName.trim()
        when {
            stem.endsWith(".zip.aimenc", ignoreCase = true) -> stem = stem.dropLast(".zip.aimenc".length)
            stem.endsWith(".aimenc", ignoreCase = true) -> stem = stem.dropLast(".aimenc".length)
            stem.endsWith(".zip", ignoreCase = true) -> stem = stem.dropLast(".zip".length)
        }
        return stem
    }

    fun streamResponseBodyToFileWithSha256(
        body: ResponseBody?,
        destFile: File,
        expectedSha256Hex: String = ""
    ): RemoteBundleDownloadResult {
        if (body == null) {
            return RemoteBundleDownloadResult.Failure(reason = "Empty HTTP response body", retryable = true)
        }
        val cleanExpected = expectedSha256Hex.trim().lowercase()
        destFile.parentFile?.mkdirs()
        val tempFile = File(destFile.parentFile, ".${destFile.name}.part")
        val digest = MessageDigest.getInstance("SHA-256")
        var totalBytes = 0L

        return try {
            body.byteStream().use { input ->
                FileOutputStream(tempFile).use { rawOut ->
                    DigestOutputStream(rawOut, digest).use { out ->
                        val buf = ByteArray(IO_BUFFER_SIZE)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            out.write(buf, 0, read)
                            totalBytes += read
                        }
                    }
                }
            }

            if (totalBytes <= 0L) {
                tempFile.delete()
                return RemoteBundleDownloadResult.Failure(reason = "Downloaded bundle is 0 bytes", retryable = true)
            }

            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            if (cleanExpected.length == 64 && actualSha != cleanExpected) {
                tempFile.delete()
                return RemoteBundleDownloadResult.Failure(
                    reason = "SHA-256 integrity mismatch (expected ${cleanExpected.take(12)}..., got ${actualSha.take(12)}...)",
                    retryable = true
                )
            }

            if (destFile.exists()) destFile.delete()
            if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }

            RemoteBundleDownloadResult.Downloaded(
                file = destFile,
                bytesWritten = totalBytes,
                sha256Hex = actualSha
            )
        } catch (e: Exception) {
            if (tempFile.exists()) tempFile.delete()
            RemoteBundleDownloadResult.Failure(
                reason = "Bundle stream interrupted: ${e.message ?: e::class.java.simpleName}",
                retryable = true
            )
        }
    }

    fun parseXmlSafely(stream: InputStream, handler: DefaultHandler) {
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = true
            try {
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            } catch (_: Exception) {
            }
            try {
                setFeature("http://xml.org/sax/features/external-general-entities", false)
                setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            } catch (_: Exception) {
            }
        }
        factory.newSAXParser().parse(stream, handler)
    }
}

/**
 * Pluggable transport abstraction supporting both SHA-256 verified delta uploads and
 * read-only chronological remote bundle listing & streaming downloads for Sovereign Restore.
 */
interface SyncDestination {
    val id: String
    val name: String
    val type: SyncDestinationType

    fun testHealth(): HealthCheckResult

    fun uploadBundle(
        deviceId: String,
        bundleId: String,
        sha256Hex: String,
        zipFile: File
    ): DeltaUploadResult

    fun listRemoteBundles(sourceDeviceId: String): RemoteBundleListResult

    fun downloadRemoteBundle(
        sourceDeviceId: String,
        bundle: RemoteBundleDescriptor,
        destFile: File
    ): RemoteBundleDownloadResult
}
