package com.example.smsbackuprestore.data.archiver

import com.example.smsbackuprestore.data.extraction.WatermarkQueryBuilder
import com.example.smsbackuprestore.data.model.CallLogEntry
import com.example.smsbackuprestore.data.model.DeltaCounts
import com.example.smsbackuprestore.data.model.DeltaManifest
import com.example.smsbackuprestore.data.model.DeltaQueryWindow
import com.example.smsbackuprestore.data.model.DeltaSyncConfig
import com.example.smsbackuprestore.data.model.DeltaWatermarksPayload
import com.example.smsbackuprestore.data.model.DeviceIdValidator
import com.example.smsbackuprestore.data.model.MmsMessage
import com.example.smsbackuprestore.data.model.SmsMessage
import com.example.smsbackuprestore.data.model.SyncWatermarks
import com.example.smsbackuprestore.data.model.SyncedAudioEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.takeWhile
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class AudioAttachmentStream(
    val relativePath: String,
    val openStream: () -> InputStream?
)

data class AudioPayloadItem(
    val relativePath: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val openAudioStream: () -> InputStream?,
    val sidecarRelativePath: String? = null,
    val openSidecarStream: (() -> InputStream?)? = null,
    val attachmentStreams: List<AudioAttachmentStream> = emptyList()
)

sealed class DeltaBundleResult {
    object Empty : DeltaBundleResult()

    data class Ready(
        val bundleId: String,
        val zipFile: File,
        val sha256Hex: String,
        val sizeBytes: Long,
        val createdAtIso: String,
        val manifest: DeltaManifest,
        val candidateWatermarks: DeltaWatermarksPayload,
        val shippedAudioEntries: List<SyncedAudioEntry>,
        val hasMoreMms: Boolean = false
    ) : DeltaBundleResult()
}

/**
 * Pure-JVM streaming builder for A.I.M. Delta Sync v1 ZIP bundles:
 * delta_<device>_<YYYYMMDDTHHMMSSZ>.zip
 *
 * Streams binary MMS media and TalkerACR audio directly into the ZIP while computing
 * exact SHA-256 in a single pass with O(1) memory overhead.
 */
class DeltaBundleBuilder {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    suspend fun buildBundle(
        deviceId: String,
        outputDir: File,
        currentWatermarks: SyncWatermarks,
        smsFlow: Flow<SmsMessage> = emptyFlow(),
        mmsFlow: Flow<MmsMessage> = emptyFlow(),
        callFlow: Flow<CallLogEntry> = emptyFlow(),
        includeMmsMedia: Boolean = true,
        openMmsPartStream: (String) -> InputStream? = { null },
        maxMmsMediaBytes: Long = DeltaSyncConfig.DEFAULT_MAX_MMS_MEDIA_BATCH_BYTES,
        audioItems: List<AudioPayloadItem> = emptyList(),
        nowEpochMs: Long = System.currentTimeMillis()
    ): DeltaBundleResult {
        val safeDeviceId = DeviceIdValidator.sanitizeOrNull(deviceId)
            ?: throw IllegalArgumentException("Invalid device_id slug: '$deviceId'")

        if (!outputDir.exists()) {
            outputDir.mkdirs()
        }

        val nowDate = Date(nowEpochMs)
        val bundleTimestamp = formatUtc(nowDate, "yyyyMMdd'T'HHmmss'Z'")
        val createdAtIso = formatUtc(nowDate, "yyyy-MM-dd'T'HH:mm:ss'Z'")
        val bundleId = "delta_${safeDeviceId}_$bundleTimestamp"
        val zipFile = File(outputDir, "$bundleId.zip")

        val smsSinceMs = WatermarkQueryBuilder.computeSmsSinceMs(currentWatermarks.lastSmsTsMs)
        val mmsSinceSec = WatermarkQueryBuilder.computeMmsSinceSec(currentWatermarks.lastMmsTsSec)
        val callSinceMs = WatermarkQueryBuilder.computeCallSinceMs(currentWatermarks.lastCallTsMs)

        var smsCount = 0
        var mmsCount = 0
        var mediaCount = 0
        var mediaBytesWritten = 0L
        var hasMoreMms = false
        var callCount = 0
        val effectiveMaxMmsMediaBytes = maxMmsMediaBytes.coerceAtLeast(1L)

        var smsMaxTsMs = currentWatermarks.lastSmsTsMs
        var mmsMaxTsSec = currentWatermarks.lastMmsTsSec
        var callMaxTsMs = currentWatermarks.lastCallTsMs

        val shippedAudioPaths = mutableListOf<String>()
        val shippedAudioEntries = mutableListOf<SyncedAudioEntry>()

        val smsBodyTemp = File.createTempFile("sms_delta_", ".xml.part", outputDir)
        val callsBodyTemp = File.createTempFile("calls_delta_", ".xml.part", outputDir)

        val messageDigest = MessageDigest.getInstance("SHA-256")

        try {
            val usedZipPaths = hashSetOf<String>()

            FileOutputStream(zipFile).use { fos ->
                DigestOutputStream(BufferedOutputStream(fos, IO_BUFFER_SIZE), messageDigest).use { dos ->
                    ZipOutputStream(dos).use { zos ->
                        // 1. Stream SMS & MMS (writing binary MMS parts straight into the ZIP)
                        smsBodyTemp.outputStream().buffered(IO_BUFFER_SIZE).use { smsOut ->
                            smsFlow.collect { sms ->
                                smsOut.write(DeltaXmlSerializer.serializeSms(sms).toByteArray(StandardCharsets.UTF_8))
                                smsCount++
                                if (sms.date > smsMaxTsMs) {
                                    smsMaxTsMs = sms.date
                                }
                            }

                            mmsFlow
                                .takeWhile {
                                    if (includeMmsMedia && mmsCount > 0 && mediaBytesWritten >= effectiveMaxMmsMediaBytes) {
                                        hasMoreMms = true
                                        false
                                    } else {
                                        true
                                    }
                                }
                                .collect { mms ->
                                    val mediaMap = linkedMapOf<String, String>()
                                    if (includeMmsMedia) {
                                        for (part in mms.parts) {
                                            if (DeltaXmlSerializer.isBinaryMediaPart(part)) {
                                                val dataUri = part.dataUri ?: continue
                                                val candidatePath = DeltaXmlSerializer.buildMediaZipPath(mms.mmsId, part)
                                                val uniquePath = ensureUniqueZipPath(candidatePath, usedZipPaths)
                                                val bytesCopied = writeStreamEntryIfReadable(zos, uniquePath) {
                                                    openMmsPartStream(dataUri)
                                                }
                                                if (bytesCopied >= 0L) {
                                                    usedZipPaths.add(uniquePath)
                                                    mediaMap[part.partId] = uniquePath
                                                    mediaCount++
                                                    mediaBytesWritten += bytesCopied
                                                }
                                            }
                                        }
                                    }

                                    smsOut.write(
                                        DeltaXmlSerializer.serializeMms(mms, mediaMap)
                                            .toByteArray(StandardCharsets.UTF_8)
                                    )
                                    mmsCount++
                                    val mmsDateSec = WatermarkQueryBuilder.normalizeMmsDateToSec(mms.date)
                                    if (mmsDateSec > mmsMaxTsSec) {
                                        mmsMaxTsSec = mmsDateSec
                                    }
                                }
                        }

                        if (smsCount + mmsCount > 0) {
                            zos.putNextEntry(ZipEntry("sms/sms_delta.xml"))
                            zos.write(DeltaXmlSerializer.smsHeader(smsCount + mmsCount).toByteArray(StandardCharsets.UTF_8))
                            smsBodyTemp.inputStream().buffered(IO_BUFFER_SIZE).use { it.copyTo(zos, IO_BUFFER_SIZE) }
                            zos.write(DeltaXmlSerializer.smsFooter().toByteArray(StandardCharsets.UTF_8))
                            zos.closeEntry()
                            usedZipPaths.add("sms/sms_delta.xml")
                        }

                        // 2. Stream Call Logs
                        callsBodyTemp.outputStream().buffered(IO_BUFFER_SIZE).use { callsOut ->
                            callFlow.collect { call ->
                                callsOut.write(DeltaXmlSerializer.serializeCall(call).toByteArray(StandardCharsets.UTF_8))
                                callCount++
                                if (call.date > callMaxTsMs) {
                                    callMaxTsMs = call.date
                                }
                            }
                        }

                        if (callCount > 0) {
                            zos.putNextEntry(ZipEntry("calls/calls_delta.xml"))
                            zos.write(DeltaXmlSerializer.callsHeader(callCount).toByteArray(StandardCharsets.UTF_8))
                            callsBodyTemp.inputStream().buffered(IO_BUFFER_SIZE).use { it.copyTo(zos, IO_BUFFER_SIZE) }
                            zos.write(DeltaXmlSerializer.callsFooter().toByteArray(StandardCharsets.UTF_8))
                            zos.closeEntry()
                            usedZipPaths.add("calls/calls_delta.xml")
                        }

                        // 3. Stream TalkerACR Audio + paired .props/*.json sidecars
                        for (audio in audioItems) {
                            val safeAudioPath = normalizeAndValidateRelativeZipPath(audio.relativePath)
                            if (safeAudioPath in usedZipPaths) continue

                            val audioBytesCopied = writeStreamEntryIfReadable(zos, safeAudioPath, audio.openAudioStream)
                            if (audioBytesCopied >= 0L) {
                                usedZipPaths.add(safeAudioPath)
                                shippedAudioPaths.add(safeAudioPath)
                                shippedAudioEntries.add(
                                    SyncedAudioEntry(
                                        relativePath = safeAudioPath,
                                        sizeBytes = audio.sizeBytes,
                                        lastModifiedMs = audio.lastModifiedMs,
                                        syncedAtIso = createdAtIso,
                                        bundleId = bundleId
                                    )
                                )

                                val sidecarPath = audio.sidecarRelativePath?.let { normalizeAndValidateRelativeZipPath(it) }
                                val sidecarOpener = audio.openSidecarStream
                                if (sidecarPath != null && sidecarOpener != null && sidecarPath !in usedZipPaths) {
                                    if (writeStreamEntryIfReadable(zos, sidecarPath, sidecarOpener) >= 0L) {
                                        usedZipPaths.add(sidecarPath)
                                    }
                                }

                                for (attachment in audio.attachmentStreams) {
                                    val attPath = normalizeAndValidateRelativeZipPath(attachment.relativePath)
                                    if (attPath !in usedZipPaths) {
                                        if (writeStreamEntryIfReadable(zos, attPath, attachment.openStream) >= 0L) {
                                            usedZipPaths.add(attPath)
                                        }
                                    }
                                }
                            }
                        }

                        val counts = DeltaCounts(
                            sms = smsCount,
                            mms = mmsCount,
                            media = mediaCount,
                            calls = callCount,
                            audio = shippedAudioPaths.size
                        )

                        if (counts.totalItems == 0) {
                            // Still write a valid minimal manifest before closing stream, then delete file below
                            zos.putNextEntry(ZipEntry("manifest.json"))
                            zos.write("{}".toByteArray(StandardCharsets.UTF_8))
                            zos.closeEntry()
                            return@use
                        }

                        val candidateWatermarks = DeltaWatermarksPayload(
                            smsMaxTsMs = smsMaxTsMs,
                            mmsMaxTsSec = mmsMaxTsSec,
                            callMaxTsMs = callMaxTsMs
                        )

                        val manifest = DeltaManifest(
                            schemaVersion = "1.0",
                            deviceId = safeDeviceId,
                            bundleId = bundleId,
                            createdAt = createdAtIso,
                            queryWindow = DeltaQueryWindow(
                                overlapBufferMs = WatermarkQueryBuilder.OVERLAP_BUFFER_MS,
                                smsSinceTsMs = smsSinceMs,
                                mmsSinceTsSec = mmsSinceSec,
                                callSinceTsMs = callSinceMs
                            ),
                            watermarks = candidateWatermarks,
                            counts = counts,
                            audioFiles = shippedAudioPaths
                        )

                        zos.putNextEntry(ZipEntry("manifest.json"))
                        zos.write(json.encodeToString(manifest).toByteArray(StandardCharsets.UTF_8))
                        zos.closeEntry()
                    }
                }
            }

            val totalItems = smsCount + mmsCount + callCount + shippedAudioPaths.size
            val hasNewSms = smsMaxTsMs > currentWatermarks.lastSmsTsMs
            val hasNewMms = mmsMaxTsSec > currentWatermarks.lastMmsTsSec
            val hasNewCall = callMaxTsMs > currentWatermarks.lastCallTsMs
            val hasNewAudio = shippedAudioPaths.isNotEmpty()
            val isInitialSyncWithData =
                currentWatermarks.lastSmsTsMs == 0L &&
                currentWatermarks.lastMmsTsSec == 0L &&
                currentWatermarks.lastCallTsMs == 0L &&
                totalItems > 0

            val hasAnyNewWork = hasNewSms || hasNewMms || hasNewCall || hasNewAudio || hasMoreMms || isInitialSyncWithData
            if (totalItems == 0 || !hasAnyNewWork) {
                zipFile.delete()
                return DeltaBundleResult.Empty
            }

            val sha256Hex = messageDigest.digest().joinToString("") { "%02x".format(it) }
            val candidateWatermarks = DeltaWatermarksPayload(
                smsMaxTsMs = smsMaxTsMs,
                mmsMaxTsSec = mmsMaxTsSec,
                callMaxTsMs = callMaxTsMs
            )
            val counts = DeltaCounts(
                sms = smsCount,
                mms = mmsCount,
                media = mediaCount,
                calls = callCount,
                audio = shippedAudioPaths.size
            )
            val manifest = DeltaManifest(
                schemaVersion = "1.0",
                deviceId = safeDeviceId,
                bundleId = bundleId,
                createdAt = createdAtIso,
                queryWindow = DeltaQueryWindow(
                    overlapBufferMs = WatermarkQueryBuilder.OVERLAP_BUFFER_MS,
                    smsSinceTsMs = smsSinceMs,
                    mmsSinceTsSec = mmsSinceSec,
                    callSinceTsMs = callSinceMs
                ),
                watermarks = candidateWatermarks,
                counts = counts,
                audioFiles = shippedAudioPaths
            )

            return DeltaBundleResult.Ready(
                bundleId = bundleId,
                zipFile = zipFile,
                sha256Hex = sha256Hex,
                sizeBytes = zipFile.length(),
                createdAtIso = createdAtIso,
                manifest = manifest,
                candidateWatermarks = candidateWatermarks,
                shippedAudioEntries = shippedAudioEntries,
                hasMoreMms = hasMoreMms
            )
        } catch (t: Throwable) {
            if (zipFile.exists()) zipFile.delete()
            throw t
        } finally {
            if (smsBodyTemp.exists()) smsBodyTemp.delete()
            if (callsBodyTemp.exists()) callsBodyTemp.delete()
        }
    }

    /**
     * Streams an entry into the ZIP and returns bytes copied, or -1L if the stream could not be opened/read.
     */
    private fun writeStreamEntryIfReadable(
        zos: ZipOutputStream,
        zipEntryPath: String,
        openStream: () -> InputStream?
    ): Long {
        val input = try {
            openStream()
        } catch (_: Exception) {
            null
        } ?: return -1L

        return try {
            var copied = 0L
            input.use { stream ->
                zos.putNextEntry(ZipEntry(zipEntryPath))
                try {
                    val buffer = ByteArray(IO_BUFFER_SIZE)
                    var read: Int
                    while (stream.read(buffer).also { read = it } != -1) {
                        zos.write(buffer, 0, read)
                        copied += read
                    }
                } finally {
                    zos.closeEntry()
                }
            }
            copied
        } catch (_: Exception) {
            -1L
        }
    }

    private fun ensureUniqueZipPath(path: String, used: Set<String>): String {
        if (path !in used) return path
        val dotIdx = path.lastIndexOf('.')
        val prefix = if (dotIdx > path.lastIndexOf('/')) path.substring(0, dotIdx) else path
        val suffix = if (dotIdx > path.lastIndexOf('/')) path.substring(dotIdx) else ""
        var counter = 1
        while (true) {
            val candidate = "${prefix}_$counter$suffix"
            if (candidate !in used) return candidate
            counter++
        }
    }

    private fun normalizeAndValidateRelativeZipPath(rawPath: String): String {
        val normalized = rawPath.replace('\\', '/').trimStart('/')
        require(normalized.isNotBlank()) { "ZIP entry path must not be blank" }
        require(!normalized.split('/').any { it == ".." || it.isBlank() }) {
            "Unsafe ZIP path detected: $rawPath"
        }
        return normalized
    }

    companion object {
        private const val IO_BUFFER_SIZE = 32 * 1024

        fun formatUtc(date: Date, pattern: String): String {
            return SimpleDateFormat(pattern, Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.format(date)
        }
    }
}
