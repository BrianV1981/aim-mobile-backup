package com.example.smsbackuprestore.data.restore

import com.example.smsbackuprestore.data.crypto.BundleEncryptor
import com.example.smsbackuprestore.data.model.CallLogEntry
import com.example.smsbackuprestore.data.model.DeltaManifest
import com.example.smsbackuprestore.data.model.SmsMessage
import kotlinx.serialization.json.Json
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.zip.ZipFile
import javax.xml.parsers.SAXParserFactory

data class PreparedBundleZip(
    val zipFile: File,
    val isDecryptedTemp: Boolean,
    val sourceSha256Hex: String,
    val sourceSizeBytes: Long
) : Closeable {
    override fun close() {
        if (isDecryptedTemp && zipFile.exists()) {
            zipFile.delete()
        }
    }
}

/**
 * Pure-JVM streaming reader for A.I.M. Delta Sync v1 ZIP and AIMENC1 encrypted bundles.
 *
 * Supports:
 * - Magic-byte detection of AIMENC1 AES-256-GCM encrypted envelopes
 * - Streaming SAX parsing of sms_delta.xml and calls_delta.xml with O(1) memory overhead
 * - Zip-slip-proof binary MMS media and audio extraction
 * - Graceful fallback for manifest-less ZIP bundles
 */
class DeltaBundleReader {

    private val json = Json { ignoreUnknownKeys = true }

    fun isAimEncFile(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < AIMENC_MAGIC.size) return false
        val header = ByteArray(AIMENC_MAGIC.size)
        FileInputStream(file).use { input ->
            var offset = 0
            while (offset < header.size) {
                val read = input.read(header, offset, header.size - offset)
                if (read <= 0) return false
                offset += read
            }
        }
        return header.contentEquals(AIMENC_MAGIC)
    }

    fun computeSha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(IO_BUFFER_SIZE)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun prepareReadableZip(
        sourceFile: File,
        passphrase: String?,
        tempWorkDir: File
    ): PreparedBundleZip {
        require(sourceFile.exists() && sourceFile.isFile) {
            "Bundle file does not exist: ${sourceFile.name}"
        }
        val sha256 = computeSha256Hex(sourceFile)
        val sizeBytes = sourceFile.length()

        if (!isAimEncFile(sourceFile)) {
            return PreparedBundleZip(
                zipFile = sourceFile,
                isDecryptedTemp = false,
                sourceSha256Hex = sha256,
                sourceSizeBytes = sizeBytes
            )
        }

        val cleanPass = passphrase?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Passphrase required to decrypt AIMENC1 bundle")

        if (!tempWorkDir.exists()) tempWorkDir.mkdirs()
        val decryptedZip = File.createTempFile("aim_restore_dec_", ".zip", tempWorkDir)
        try {
            BundleEncryptor.decryptFile(sourceFile, decryptedZip, cleanPass)
            return PreparedBundleZip(
                zipFile = decryptedZip,
                isDecryptedTemp = true,
                sourceSha256Hex = sha256,
                sourceSizeBytes = sizeBytes
            )
        } catch (t: Throwable) {
            if (decryptedZip.exists()) decryptedZip.delete()
            throw t
        }
    }

    fun inspect(
        sourceFile: File,
        passphrase: String? = null,
        tempWorkDir: File
    ): BundleInspection {
        require(sourceFile.exists() && sourceFile.isFile) {
            "Bundle file does not exist: ${sourceFile.name}"
        }

        val encrypted = isAimEncFile(sourceFile)
        val sha256 = computeSha256Hex(sourceFile)
        val sizeBytes = sourceFile.length()

        if (encrypted && passphrase.isNullOrBlank()) {
            return BundleInspection(
                sourceFileName = sourceFile.name,
                isEncrypted = true,
                requiresPassphrase = true,
                bundleId = sourceFile.name.removeSuffix(".aimenc").removeSuffix(".zip"),
                sizeBytes = sizeBytes,
                sha256Hex = sha256
            )
        }

        prepareReadableZip(sourceFile, passphrase, tempWorkDir).use { prepared ->
            return inspectZipFile(
                zipFile = prepared.zipFile,
                sourceFileName = sourceFile.name,
                isEncrypted = encrypted,
                sourceSizeBytes = sizeBytes,
                sourceSha256Hex = sha256
            )
        }
    }

    fun inspectZipFile(
        zipFile: File,
        sourceFileName: String = zipFile.name,
        isEncrypted: Boolean = false,
        sourceSizeBytes: Long = zipFile.length(),
        sourceSha256Hex: String = computeSha256Hex(zipFile)
    ): BundleInspection {
        ZipFile(zipFile).use { zip ->
            val manifest = readManifestOrNull(zip)

            var mediaEntries = 0
            var audioEntries = 0
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val safePath = RestoreDeduplicationPolicy.sanitizeSafeZipPath(entry.name)
                    ?: throw SecurityException("Unsafe ZIP entry path rejected: ${entry.name}")
                when {
                    safePath.startsWith("media/") -> mediaEntries++
                    isAudioPayloadPath(safePath) -> audioEntries++
                }
            }

            if (manifest != null) {
                return BundleInspection(
                    sourceFileName = sourceFileName,
                    isEncrypted = isEncrypted,
                    requiresPassphrase = false,
                    manifest = manifest,
                    bundleId = manifest.bundleId,
                    deviceId = manifest.deviceId,
                    createdAtIso = manifest.createdAt,
                    smsCount = manifest.counts.sms,
                    mmsCount = manifest.counts.mms,
                    mediaEntryCount = maxOf(manifest.counts.media, mediaEntries),
                    callCount = manifest.counts.calls,
                    audioEntryCount = maxOf(manifest.counts.audio, audioEntries),
                    sizeBytes = sourceSizeBytes,
                    sha256Hex = sourceSha256Hex
                )
            }

            // Fallback scan for ZIPs without manifest.json
            var smsCount = 0
            var mmsCount = 0
            var callCount = 0
            streamSmsAndMms(
                zipFile = zipFile,
                onSms = { smsCount++ },
                onMms = { _, _ -> mmsCount++ }
            )
            streamCalls(zipFile = zipFile, onCall = { callCount++ })

            return BundleInspection(
                sourceFileName = sourceFileName,
                isEncrypted = isEncrypted,
                requiresPassphrase = false,
                manifest = null,
                bundleId = sourceFileName.removeSuffix(".aimenc").removeSuffix(".zip"),
                deviceId = "unknown",
                createdAtIso = "",
                smsCount = smsCount,
                mmsCount = mmsCount,
                mediaEntryCount = mediaEntries,
                callCount = callCount,
                audioEntryCount = audioEntries,
                sizeBytes = sourceSizeBytes,
                sha256Hex = sourceSha256Hex
            )
        }
    }

    fun streamSmsAndMms(
        zipFile: File,
        onSms: (SmsMessage) -> Unit,
        onMms: (RestoredMmsRecord, (String) -> InputStream?) -> Unit
    ) {
        ZipFile(zipFile).use { zip ->
            val smsEntry = zip.getEntry(SMS_XML_PATH)
                ?: findFallbackEntry(zip) { it.endsWith(".xml") && it.contains("sms", ignoreCase = true) }
                ?: return

            val openMedia: (String) -> InputStream? = { rawMediaPath ->
                val safe = RestoreDeduplicationPolicy.sanitizeSafeZipPath(rawMediaPath)
                if (safe == null) {
                    null
                } else {
                    zip.getEntry(safe)?.let { zip.getInputStream(it) }
                }
            }

            val parser = createHardenedSaxParser()
            zip.getInputStream(smsEntry).buffered(IO_BUFFER_SIZE).use { xmlStream ->
                parser.parse(xmlStream, object : DefaultHandler() {
                    private var currentMms: MutableMmsBuilder? = null

                    override fun startElement(
                        uri: String?,
                        localName: String?,
                        qName: String?,
                        attributes: Attributes
                    ) {
                        val tag = (localName?.takeIf { it.isNotBlank() } ?: qName ?: "").lowercase()
                        when (tag) {
                            "sms" -> {
                                val address = attributes.getValue("address") ?: ""
                                val date = attributes.getValue("date")?.toLongOrNull() ?: 0L
                                val type = attributes.getValue("type")?.toIntOrNull() ?: 1
                                val body = attributes.getValue("body") ?: ""
                                val read = attributes.getValue("read")?.toIntOrNull() ?: 1
                                val dateSent = attributes.getValue("date_sent")?.toLongOrNull() ?: 0L
                                val locked = attributes.getValue("locked")?.toIntOrNull() ?: 0
                                val subId = attributes.getValue("sub_id")?.toIntOrNull() ?: -1
                                val contactName = attributes.getValue("contact_name")?.takeIf { it.isNotBlank() }
                                onSms(
                                    SmsMessage(
                                        address = address,
                                        date = date,
                                        type = type,
                                        body = body,
                                        read = read,
                                        dateSent = dateSent,
                                        locked = locked,
                                        subscriptionId = subId,
                                        contactName = contactName
                                    )
                                )
                            }
                            "mms" -> {
                                currentMms = MutableMmsBuilder(
                                    address = attributes.getValue("address") ?: "",
                                    dateMs = attributes.getValue("date")?.toLongOrNull() ?: 0L,
                                    msgBox = attributes.getValue("msg_box")?.toIntOrNull() ?: 1,
                                    read = attributes.getValue("read")?.toIntOrNull() ?: 1,
                                    dateSentMs = attributes.getValue("date_sent")?.toLongOrNull() ?: 0L,
                                    locked = attributes.getValue("locked")?.toIntOrNull() ?: 0,
                                    subscriptionId = attributes.getValue("sub_id")?.toIntOrNull() ?: -1
                                )
                            }
                            "part" -> {
                                val builder = currentMms ?: return
                                val seq = attributes.getValue("seq")?.toIntOrNull() ?: builder.parts.size
                                val ct = attributes.getValue("ct") ?: "application/octet-stream"
                                val name = attributes.getValue("name")?.takeIf { it.isNotBlank() }
                                val text = attributes.getValue("text")
                                val rawFile = attributes.getValue("file")?.takeIf { it.isNotBlank() }
                                val safeFile = rawFile?.let {
                                    RestoreDeduplicationPolicy.sanitizeSafeZipPath(it)
                                        ?: throw SecurityException("Unsafe MMS media ZIP path rejected: $it")
                                }
                                builder.parts.add(
                                    RestoredMmsPart(
                                        seq = seq,
                                        contentType = ct,
                                        name = name,
                                        text = text,
                                        mediaZipPath = safeFile
                                    )
                                )
                            }
                        }
                    }

                    override fun endElement(uri: String?, localName: String?, qName: String?) {
                        val tag = (localName?.takeIf { it.isNotBlank() } ?: qName ?: "").lowercase()
                        if (tag == "mms") {
                            val finished = currentMms?.build()
                            currentMms = null
                            if (finished != null) {
                                onMms(finished, openMedia)
                            }
                        }
                    }
                })
            }
        }
    }

    fun streamCalls(
        zipFile: File,
        onCall: (CallLogEntry) -> Unit
    ) {
        ZipFile(zipFile).use { zip ->
            val callsEntry = zip.getEntry(CALLS_XML_PATH)
                ?: findFallbackEntry(zip) { it.endsWith(".xml") && it.contains("call", ignoreCase = true) }
                ?: return

            val parser = createHardenedSaxParser()
            zip.getInputStream(callsEntry).buffered(IO_BUFFER_SIZE).use { xmlStream ->
                parser.parse(xmlStream, object : DefaultHandler() {
                    override fun startElement(
                        uri: String?,
                        localName: String?,
                        qName: String?,
                        attributes: Attributes
                    ) {
                        val tag = (localName?.takeIf { it.isNotBlank() } ?: qName ?: "").lowercase()
                        if (tag == "call") {
                            val number = attributes.getValue("number") ?: ""
                            val date = attributes.getValue("date")?.toLongOrNull() ?: 0L
                            val duration = attributes.getValue("duration")?.toLongOrNull() ?: 0L
                            val type = attributes.getValue("type")?.toIntOrNull() ?: 1
                            val presentation = attributes.getValue("presentation")?.toIntOrNull() ?: 1
                            val subId = attributes.getValue("sub_id")?.toIntOrNull() ?: -1
                            val contactName = attributes.getValue("name")?.takeIf { it.isNotBlank() }
                            onCall(
                                CallLogEntry(
                                    number = number,
                                    date = date,
                                    duration = duration,
                                    type = type,
                                    presentation = presentation,
                                    subscriptionId = subId,
                                    contactName = contactName
                                )
                            )
                        }
                    }
                })
            }
        }
    }

    fun listAudioAndSidecarPaths(zipFile: File): List<String> {
        val result = mutableListOf<String>()
        ZipFile(zipFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val safe = RestoreDeduplicationPolicy.sanitizeSafeZipPath(entry.name)
                    ?: throw SecurityException("Unsafe ZIP entry path rejected: ${entry.name}")
                if (safe.startsWith("audio/")) {
                    result.add(safe)
                }
            }
        }
        return result.sorted()
    }

    private fun readManifestOrNull(zip: ZipFile): DeltaManifest? {
        val entry = zip.getEntry(MANIFEST_PATH) ?: return null
        val text = zip.getInputStream(entry).bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        if (text.isBlank() || text.trim() == "{}") return null
        return try {
            json.decodeFromString<DeltaManifest>(text)
        } catch (_: Exception) {
            null
        }
    }

    private fun findFallbackEntry(zip: ZipFile, predicate: (String) -> Boolean): java.util.zip.ZipEntry? {
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            if (entry.isDirectory) continue
            val safe = RestoreDeduplicationPolicy.sanitizeSafeZipPath(entry.name) ?: continue
            if (predicate(safe)) return entry
        }
        return null
    }

    private fun isAudioPayloadPath(safePath: String): Boolean {
        if (!safePath.startsWith("audio/")) return false
        if (safePath.contains("/.props/") || safePath.endsWith(".json", ignoreCase = true)) return false
        return true
    }

    private fun createHardenedSaxParser() = SAXParserFactory.newInstance().apply {
        isNamespaceAware = false
        try {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        } catch (_: Exception) {
            // Android Expat parser may not support all Xerces feature URIs
        }
        try {
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        } catch (_: Exception) {
            // Ignored on Expat
        }
    }.newSAXParser()

    private class MutableMmsBuilder(
        val address: String,
        val dateMs: Long,
        val msgBox: Int,
        val read: Int,
        val dateSentMs: Long,
        val locked: Int,
        val subscriptionId: Int
    ) {
        val parts = mutableListOf<RestoredMmsPart>()

        fun build() = RestoredMmsRecord(
            address = address,
            dateMs = dateMs,
            msgBox = msgBox,
            read = read,
            dateSentMs = dateSentMs,
            locked = locked,
            subscriptionId = subscriptionId,
            parts = parts.toList()
        )
    }

    companion object {
        private val AIMENC_MAGIC = byteArrayOf(
            'A'.code.toByte(), 'I'.code.toByte(), 'M'.code.toByte(), 'E'.code.toByte(),
            'N'.code.toByte(), 'C'.code.toByte(), '1'.code.toByte(), 0
        )
        const val MANIFEST_PATH = "manifest.json"
        const val SMS_XML_PATH = "sms/sms_delta.xml"
        const val CALLS_XML_PATH = "calls/calls_delta.xml"
        private const val IO_BUFFER_SIZE = 32 * 1024

        /**
         * Safely extracts a single ZIP entry into [targetRootDir] without ever overwriting existing files.
         */
        fun extractNonDestructiveToDirectory(
            relativeZipPath: String,
            openStream: () -> InputStream?,
            targetRootDir: File
        ): AudioExtractOutcome {
            val safeRel = RestoreDeduplicationPolicy.sanitizeSafeZipPath(relativeZipPath)
                ?: return AudioExtractOutcome(
                    extracted = false,
                    errorDetail = "Rejected unsafe path: $relativeZipPath"
                )

            val rootCanonical = targetRootDir.canonicalFile
            val outFile = File(rootCanonical, safeRel).canonicalFile
            val rootPrefix = rootCanonical.path + File.separator
            if (!outFile.path.startsWith(rootPrefix)) {
                return AudioExtractOutcome(
                    extracted = false,
                    errorDetail = "Zip-slip boundary violation: $relativeZipPath"
                )
            }

            if (outFile.exists()) {
                return AudioExtractOutcome(extracted = false, skippedExisting = true)
            }

            val input = openStream()
                ?: return AudioExtractOutcome(
                    extracted = false,
                    errorDetail = "Unable to open ZIP entry: $safeRel"
                )

            outFile.parentFile?.mkdirs()
            val tempFile = File(outFile.parentFile, ".${outFile.name}.tmp")
            return try {
                input.use { stream ->
                    FileOutputStream(tempFile).use { fos ->
                        stream.copyTo(fos, IO_BUFFER_SIZE)
                    }
                }
                if (outFile.exists()) {
                    tempFile.delete()
                    AudioExtractOutcome(extracted = false, skippedExisting = true)
                } else if (!tempFile.renameTo(outFile)) {
                    tempFile.copyTo(outFile, overwrite = false)
                    tempFile.delete()
                    AudioExtractOutcome(extracted = true)
                } else {
                    AudioExtractOutcome(extracted = true)
                }
            } catch (e: Exception) {
                if (tempFile.exists()) tempFile.delete()
                AudioExtractOutcome(
                    extracted = false,
                    errorDetail = "Audio extract failed ($safeRel): ${e.message ?: e::class.java.simpleName}"
                )
            }
        }
    }
}
