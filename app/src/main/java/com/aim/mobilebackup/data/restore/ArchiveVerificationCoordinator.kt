package com.aim.mobilebackup.data.restore

import com.aim.mobilebackup.data.model.DeltaManifest
import com.aim.mobilebackup.data.sync.RemoteBundleDescriptor
import com.aim.mobilebackup.data.sync.RemoteBundleDownloadResult
import com.aim.mobilebackup.data.sync.SyncDestination
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

enum class ArchiveVerifyMode {
    QUICK_CATALOG,
    DEEP_SCRUB
}

data class BundleScrubOutcome(
    val fileName: String,
    val bundleId: String,
    val passed: Boolean,
    val bytesScrubbed: Long = 0L,
    val sha256Hex: String = "",
    val isEncrypted: Boolean = false,
    val smsCount: Int = 0,
    val mmsCount: Int = 0,
    val mediaCount: Int = 0,
    val callCount: Int = 0,
    val audioCount: Int = 0,
    val failureReason: String? = null
)

data class ArchiveVerificationReport(
    val mode: ArchiveVerifyMode,
    val sourceDeviceId: String,
    val endpointLabel: String,
    val verifiedAtIso: String,
    val totalBundles: Int,
    val passedBundles: Int,
    val failedBundles: Int,
    val encryptedBundles: Int,
    val unencryptedBundles: Int,
    val totalArchiveBytes: Long,
    val bytesScrubbed: Long,
    val oldestBundleId: String = "",
    val newestBundleId: String = "",
    val totalRecoverableSms: Int = 0,
    val totalRecoverableMms: Int = 0,
    val totalRecoverableMedia: Int = 0,
    val totalRecoverableCalls: Int = 0,
    val totalRecoverableAudio: Int = 0,
    val warnings: List<String> = emptyList(),
    val failures: List<String> = emptyList(),
    val durationMs: Long = 0L
) {
    val isHealthy: Boolean
        get() = totalBundles > 0 && failedBundles == 0 && failures.isEmpty()

    fun formatReceiptText(): String {
        val statusWord = if (isHealthy) "VERIFIED HEALTHY (0 CORRUPT)" else "FAILED ($failedBundles CORRUPT / ANOMALIES)"
        val modeLabel = when (mode) {
            ArchiveVerifyMode.QUICK_CATALOG -> "QUICK CATALOG AUDIT (0 B DOWNLOADED)"
            ArchiveVerifyMode.DEEP_SCRUB -> "DEEP CRYPTOGRAPHIC & CRC-32 SCRUB (0 HANDSET WRITES)"
        }
        return buildString {
            appendLine("=== A.I.M. Archive Verification Receipt ===")
            appendLine("Status:   $statusWord")
            appendLine("Mode:     $modeLabel")
            appendLine("Device:   $sourceDeviceId")
            appendLine("Endpoint: $endpointLabel")
            appendLine("Time:     $verifiedAtIso (${durationMs}ms)")
            appendLine("Bundles:  $passedBundles/$totalBundles healthy (encrypted=$encryptedBundles, raw=$unencryptedBundles)")
            if (oldestBundleId.isNotBlank()) {
                appendLine("Range:    $oldestBundleId .. $newestBundleId")
            }
            appendLine("Catalog:  ${formatBytesHuman(totalArchiveBytes)} total · ${formatBytesHuman(bytesScrubbed)} scrubbed")
            if (mode == ArchiveVerifyMode.DEEP_SCRUB) {
                appendLine(
                    "Records:  sms=$totalRecoverableSms  mms=$totalRecoverableMms ($totalRecoverableMedia media)  " +
                        "calls=$totalRecoverableCalls  audio=$totalRecoverableAudio"
                )
            }
            if (warnings.isNotEmpty()) {
                appendLine("Notes (${warnings.size}):")
                warnings.forEach { appendLine("  - $it") }
            }
            if (failures.isNotEmpty()) {
                appendLine("Failures (${failures.size}):")
                failures.forEach { appendLine("  ! $it") }
            }
        }.trimEnd()
    }

    companion object {
        fun formatBytesHuman(bytes: Long): String = when {
            bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
            bytes >= 1024L * 1024L -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
            bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
            else -> "$bytes B"
        }
    }
}

/**
 * Pure-JVM `restic check`-equivalent non-destructive archive integrity verifier.
 *
 * Guarantees:
 * - Strictly ZERO writes to Android `ContentResolver` (SMS/MMS/CallLog) or `Documents/AIMRestoredAudio`.
 * - Bounded `O(1)` single-bundle temporary disk footprint during remote Deep Scrub, wiping every
 *   downloaded and decrypted temp file in `finally` blocks.
 * - Full 5-layer Deep Scrub per bundle:
 *   1. Outer file SHA-256 verification against remote catalog digest (when supplied)
 *   2. Full streaming `AIMENC1` PBKDF2 + AES-256-GCM AEAD authentication tag verification
 *   3. Full `ZipInputStream` byte-stream read verifying every entry's IEEE 802.3 CRC-32 + zip-slip safety
 *   4. Hardened SAX XML parse of `sms/sms_delta.xml` and `calls/calls_delta.xml` + existence check
 *      for every `<part file="media/...">` attachment referenced in MMS XML
 *   5. `manifest.json` count reconciliation (`sms`, `mms`, `media`, `calls`, `audio`)
 */
class ArchiveVerificationCoordinator(
    private val reader: DeltaBundleReader = DeltaBundleReader()
) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Mode 1: Fast (`< 2s`) zero-download catalog continuity & metadata audit.
     */
    fun auditCatalog(
        sourceDeviceId: String,
        endpointLabel: String,
        bundles: List<RemoteBundleDescriptor>,
        hasPassphraseConfigured: Boolean
    ): ArchiveVerificationReport {
        val startMs = System.currentTimeMillis()
        val ordered = bundles.sortedBy { it.fileName }
        val warnings = mutableListOf<String>()
        val failures = mutableListOf<String>()

        if (ordered.isEmpty()) {
            failures.add("Remote catalog contains 0 backup bundles for '$sourceDeviceId'.")
        }

        var encryptedCount = 0
        var unencryptedCount = 0
        var totalBytes = 0L
        var passed = 0
        var failed = 0
        var previousTsMs: Long? = null
        var previousId = ""

        for (b in ordered) {
            if (b.isEncrypted) encryptedCount++ else unencryptedCount++
            if (b.sizeBytes > 0L) totalBytes += b.sizeBytes

            val badSha = b.sha256.isNotBlank() && !SHA256_HEX_REGEX.matches(b.sha256.trim().lowercase(Locale.US))
            if (badSha) {
                failed++
                failures.add("${b.fileName}: malformed catalog SHA-256 '${b.sha256.take(16)}'")
            } else {
                passed++
            }

            if (b.sizeBytes <= 0L) {
                warnings.add("${b.fileName}: catalog reported 0 or unknown size")
            }

            val tsMs = parseBundleTimestampUtcMs(b.bundleId) ?: parseBundleTimestampUtcMs(b.fileName)
            val prev = previousTsMs
            if (tsMs != null && prev != null && tsMs - prev > GAP_WARNING_THRESHOLD_MS) {
                val days = (tsMs - prev) / (24L * 3600L * 1000L)
                warnings.add("Timeline gap of ${days}d between $previousId and ${b.bundleId}")
            }
            if (tsMs != null) {
                previousTsMs = tsMs
                previousId = b.bundleId
            }
        }

        if (encryptedCount > 0 && unencryptedCount > 0) {
            warnings.add("Mixed encryption archive ($encryptedCount encrypted .aimenc + $unencryptedCount raw .zip)")
        }
        if (encryptedCount > 0 && !hasPassphraseConfigured) {
            warnings.add("$encryptedCount encrypted AIMENC1 bundle(s) require passphrase before Deep Scrub or Restore")
        }

        return ArchiveVerificationReport(
            mode = ArchiveVerifyMode.QUICK_CATALOG,
            sourceDeviceId = sourceDeviceId,
            endpointLabel = endpointLabel,
            verifiedAtIso = nowUtcIso(),
            totalBundles = ordered.size,
            passedBundles = passed,
            failedBundles = failed,
            encryptedBundles = encryptedCount,
            unencryptedBundles = unencryptedCount,
            totalArchiveBytes = totalBytes,
            bytesScrubbed = 0L,
            oldestBundleId = ordered.firstOrNull()?.bundleId.orEmpty(),
            newestBundleId = ordered.lastOrNull()?.bundleId.orEmpty(),
            warnings = warnings.take(MAX_REPORT_NOTES),
            failures = failures.take(MAX_REPORT_NOTES),
            durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        )
    }

    /**
     * Mode 2: Full cryptographic & structural scrub across remote bundles using `O(1)` 1-bundle temp space.
     */
    fun deepScrubRemoteArchive(
        destination: SyncDestination,
        sourceDeviceId: String,
        endpointLabel: String,
        bundles: List<RemoteBundleDescriptor>,
        passphrase: String?,
        tempWorkDir: File,
        isCancelled: () -> Boolean = { false },
        onProgress: (RestoreProgress) -> Unit = {}
    ): ArchiveVerificationReport {
        require(bundles.isNotEmpty()) { "No remote bundles selected to verify" }
        val startMs = System.currentTimeMillis()
        if (!tempWorkDir.exists()) tempWorkDir.mkdirs()

        val ordered = bundles.sortedBy { it.fileName }
        val total = ordered.size
        val catalogTotalBytes = ordered.sumOf { it.sizeBytes.coerceAtLeast(0L) }

        var passed = 0
        var failed = 0
        var encryptedCount = 0
        var unencryptedCount = 0
        var bytesScrubbed = 0L
        var totalSms = 0
        var totalMms = 0
        var totalMedia = 0
        var totalCalls = 0
        var totalAudio = 0
        val warnings = mutableListOf<String>()
        val failures = mutableListOf<String>()

        for ((idx, descriptor) in ordered.withIndex()) {
            if (isCancelled()) {
                warnings.add("Deep scrub cancelled by operator after $idx/$total bundle(s)")
                break
            }
            val stepNum = idx + 1
            onProgress(
                RestoreProgress(
                    stage = "Scrubbing Bundle $stepNum / $total",
                    detail = descriptor.fileName,
                    processed = idx,
                    total = total
                )
            )

            if (descriptor.isEncrypted) encryptedCount++ else unencryptedCount++
            val safeName = descriptor.fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val scratchFile = File(tempWorkDir, "verify_${stepNum}_$safeName")

            try {
                when (val dl = destination.downloadRemoteBundle(sourceDeviceId, descriptor, scratchFile)) {
                    is RemoteBundleDownloadResult.Failure -> {
                        failed++
                        if (failures.size < MAX_REPORT_NOTES) {
                            failures.add("${descriptor.fileName}: download/SHA-256 failed (${dl.reason})")
                        }
                    }
                    is RemoteBundleDownloadResult.Downloaded -> {
                        val expectedSha = descriptor.sha256.trim().lowercase(Locale.US)
                        val outcome = scrubSingleBundleFile(
                            sourceFile = dl.file,
                            displayFileName = descriptor.fileName,
                            expectedOuterSha256Hex = expectedSha,
                            passphrase = passphrase,
                            tempWorkDir = tempWorkDir
                        )
                        bytesScrubbed += outcome.bytesScrubbed
                        if (outcome.passed) {
                            passed++
                            totalSms += outcome.smsCount
                            totalMms += outcome.mmsCount
                            totalMedia += outcome.mediaCount
                            totalCalls += outcome.callCount
                            totalAudio += outcome.audioCount
                        } else {
                            failed++
                            if (failures.size < MAX_REPORT_NOTES) {
                                failures.add("${descriptor.fileName}: ${outcome.failureReason ?: "integrity verification failed"}")
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                failed++
                if (failures.size < MAX_REPORT_NOTES) {
                    failures.add("${descriptor.fileName}: ${e.message ?: e::class.java.simpleName}")
                }
            } finally {
                if (scratchFile.exists()) {
                    scratchFile.delete()
                }
            }
        }

        onProgress(
            RestoreProgress(
                stage = "Verification Complete",
                detail = "$passed / $total bundles healthy",
                processed = total,
                total = total
            )
        )

        return ArchiveVerificationReport(
            mode = ArchiveVerifyMode.DEEP_SCRUB,
            sourceDeviceId = sourceDeviceId,
            endpointLabel = endpointLabel,
            verifiedAtIso = nowUtcIso(),
            totalBundles = total,
            passedBundles = passed,
            failedBundles = failed,
            encryptedBundles = encryptedCount,
            unencryptedBundles = unencryptedCount,
            totalArchiveBytes = if (catalogTotalBytes > 0L) catalogTotalBytes else bytesScrubbed,
            bytesScrubbed = bytesScrubbed,
            oldestBundleId = ordered.firstOrNull()?.bundleId.orEmpty(),
            newestBundleId = ordered.lastOrNull()?.bundleId.orEmpty(),
            totalRecoverableSms = totalSms,
            totalRecoverableMms = totalMms,
            totalRecoverableMedia = totalMedia,
            totalRecoverableCalls = totalCalls,
            totalRecoverableAudio = totalAudio,
            warnings = warnings.take(MAX_REPORT_NOTES),
            failures = failures.take(MAX_REPORT_NOTES),
            durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        )
    }

    /**
     * Deep-scrubs a single local `.zip` or `.zip.aimenc` bundle with zero handset writes.
     */
    fun scrubLocalBundle(
        sourceFile: File,
        passphrase: String?,
        tempWorkDir: File
    ): ArchiveVerificationReport {
        val startMs = System.currentTimeMillis()
        if (!tempWorkDir.exists()) tempWorkDir.mkdirs()
        val encrypted = reader.isAimEncFile(sourceFile)
        val outcome = scrubSingleBundleFile(
            sourceFile = sourceFile,
            displayFileName = sourceFile.name,
            expectedOuterSha256Hex = "",
            passphrase = passphrase,
            tempWorkDir = tempWorkDir
        )
        val failures = if (outcome.passed) emptyList() else listOf("${sourceFile.name}: ${outcome.failureReason}")
        return ArchiveVerificationReport(
            mode = ArchiveVerifyMode.DEEP_SCRUB,
            sourceDeviceId = "local-file",
            endpointLabel = sourceFile.name,
            verifiedAtIso = nowUtcIso(),
            totalBundles = 1,
            passedBundles = if (outcome.passed) 1 else 0,
            failedBundles = if (outcome.passed) 0 else 1,
            encryptedBundles = if (encrypted) 1 else 0,
            unencryptedBundles = if (encrypted) 0 else 1,
            totalArchiveBytes = sourceFile.length().coerceAtLeast(0L),
            bytesScrubbed = outcome.bytesScrubbed,
            oldestBundleId = outcome.bundleId,
            newestBundleId = outcome.bundleId,
            totalRecoverableSms = outcome.smsCount,
            totalRecoverableMms = outcome.mmsCount,
            totalRecoverableMedia = outcome.mediaCount,
            totalRecoverableCalls = outcome.callCount,
            totalRecoverableAudio = outcome.audioCount,
            failures = failures,
            durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        )
    }

    fun scrubSingleBundleFile(
        sourceFile: File,
        displayFileName: String = sourceFile.name,
        expectedOuterSha256Hex: String = "",
        passphrase: String? = null,
        tempWorkDir: File
    ): BundleScrubOutcome {
        val fallbackId = displayFileName
            .removeSuffix(".zip.aimenc")
            .removeSuffix(".aimenc")
            .removeSuffix(".zip")

        if (!sourceFile.exists() || !sourceFile.isFile || sourceFile.length() <= 0L) {
            return BundleScrubOutcome(
                fileName = displayFileName,
                bundleId = fallbackId,
                passed = false,
                failureReason = "Bundle file is missing or 0 bytes"
            )
        }

        val encrypted = reader.isAimEncFile(sourceFile)
        val outerSize = sourceFile.length()
        val actualSha = reader.computeSha256Hex(sourceFile)
        val cleanExpectedSha = expectedOuterSha256Hex.trim().lowercase(Locale.US)
        if (cleanExpectedSha.length == 64 && actualSha != cleanExpectedSha) {
            return BundleScrubOutcome(
                fileName = displayFileName,
                bundleId = fallbackId,
                passed = false,
                bytesScrubbed = outerSize,
                sha256Hex = actualSha,
                isEncrypted = encrypted,
                failureReason = "Outer SHA-256 mismatch (expected ${cleanExpectedSha.take(12)}..., got ${actualSha.take(12)}...)"
            )
        }

        return try {
            reader.prepareReadableZip(sourceFile, passphrase, tempWorkDir).use { prepared ->
                val zipFile = prepared.zipFile

                // Layer 3: Full streaming ZipInputStream read verifying IEEE 802.3 CRC-32 on every entry
                val zipEntriesSeen = LinkedHashMap<String, Long>()
                val crcBuf = ByteArray(IO_BUFFER_SIZE)
                var streamedEntryCount = 0
                FileInputStream(zipFile).use { fis ->
                    ZipInputStream(fis).use { zis ->
                        while (true) {
                            val entry = zis.nextEntry ?: break
                            if (!entry.isDirectory) {
                                val safePath = RestoreDeduplicationPolicy.sanitizeSafeZipPath(entry.name)
                                    ?: throw SecurityException("Unsafe zip-slip entry path '${entry.name}'")
                                var entryBytes = 0L
                                while (true) {
                                    val n = zis.read(crcBuf)
                                    if (n <= 0) break
                                    entryBytes += n
                                }
                                zipEntriesSeen[safePath] = entryBytes
                                streamedEntryCount++
                            }
                            zis.closeEntry()
                        }
                    }
                }

                if (streamedEntryCount == 0) {
                    return BundleScrubOutcome(
                        fileName = displayFileName,
                        bundleId = fallbackId,
                        passed = false,
                        bytesScrubbed = outerSize,
                        sha256Hex = actualSha,
                        isEncrypted = encrypted,
                        failureReason = "Corrupt or truncated ZIP archive (0 readable entries)"
                    )
                }

                // Layer 4 & 5: Random-access manifest.json parse, SAX XML validation, & media reference reconciliation
                val manifest: DeltaManifest = ZipFile(zipFile).use { zf ->
                    val mfEntry = zf.getEntry(DeltaBundleReader.MANIFEST_PATH)
                    if (mfEntry == null) {
                        null
                    } else {
                        val rawJson = zf.getInputStream(mfEntry).bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                        json.decodeFromString<DeltaManifest>(rawJson)
                    }
                } ?: return BundleScrubOutcome(
                    fileName = displayFileName,
                    bundleId = fallbackId,
                    passed = false,
                    bytesScrubbed = outerSize,
                    sha256Hex = actualSha,
                    isEncrypted = encrypted,
                    failureReason = "Missing manifest.json inside delta ZIP"
                )

                var parsedSms = 0
                var parsedMms = 0
                val missingMediaRefs = mutableListOf<String>()
                reader.streamSmsAndMms(
                    zipFile = zipFile,
                    onSms = { parsedSms++ },
                    onMms = { mmsRecord, _ ->
                        parsedMms++
                        for (part in mmsRecord.parts) {
                            val mediaPath = part.mediaZipPath
                            if (!mediaPath.isNullOrBlank()) {
                                val mediaSize = zipEntriesSeen[mediaPath]
                                if (mediaSize == null) {
                                    missingMediaRefs.add(mediaPath)
                                }
                            }
                        }
                    }
                )

                if (missingMediaRefs.isNotEmpty()) {
                    return BundleScrubOutcome(
                        fileName = displayFileName,
                        bundleId = manifest.bundleId,
                        passed = false,
                        bytesScrubbed = outerSize,
                        sha256Hex = actualSha,
                        isEncrypted = encrypted,
                        failureReason = "Missing ${missingMediaRefs.size} referenced MMS media entry(s) (first: ${missingMediaRefs.first()})"
                    )
                }

                var parsedCalls = 0
                reader.streamCalls(zipFile = zipFile, onCall = { parsedCalls++ })

                val missingAudioRefs = manifest.audioFiles.filter { rawAudioPath ->
                    val safe = RestoreDeduplicationPolicy.sanitizeSafeZipPath(rawAudioPath)
                    safe == null || safe !in zipEntriesSeen
                }
                if (missingAudioRefs.isNotEmpty()) {
                    return BundleScrubOutcome(
                        fileName = displayFileName,
                        bundleId = manifest.bundleId,
                        passed = false,
                        bytesScrubbed = outerSize,
                        sha256Hex = actualSha,
                        isEncrypted = encrypted,
                        failureReason = "Missing ${missingAudioRefs.size} referenced audio entry(s) (first: ${missingAudioRefs.first()})"
                    )
                }

                val actualMediaEntries = zipEntriesSeen.keys.count { it.startsWith("media/") }
                val actualAudioPayloads = zipEntriesSeen.keys.count { path ->
                    path.startsWith("audio/") &&
                        !path.contains("/.props/") &&
                        !path.endsWith(".json", ignoreCase = true)
                }

                val mismatches = mutableListOf<String>()
                if (manifest.counts.sms != parsedSms) {
                    mismatches.add("sms manifest=${manifest.counts.sms} xml=$parsedSms")
                }
                if (manifest.counts.mms != parsedMms) {
                    mismatches.add("mms manifest=${manifest.counts.mms} xml=$parsedMms")
                }
                if (manifest.counts.calls != parsedCalls) {
                    mismatches.add("calls manifest=${manifest.counts.calls} xml=$parsedCalls")
                }
                if (manifest.counts.media != actualMediaEntries) {
                    mismatches.add("media manifest=${manifest.counts.media} zip=$actualMediaEntries")
                }
                if (manifest.counts.audio != actualAudioPayloads) {
                    mismatches.add("audio manifest=${manifest.counts.audio} zip=$actualAudioPayloads")
                }

                if (mismatches.isNotEmpty()) {
                    return BundleScrubOutcome(
                        fileName = displayFileName,
                        bundleId = manifest.bundleId,
                        passed = false,
                        bytesScrubbed = outerSize,
                        sha256Hex = actualSha,
                        isEncrypted = encrypted,
                        failureReason = "Manifest count mismatch (${mismatches.joinToString(", ")})"
                    )
                }

                BundleScrubOutcome(
                    fileName = displayFileName,
                    bundleId = manifest.bundleId.ifBlank { fallbackId },
                    passed = true,
                    bytesScrubbed = outerSize,
                    sha256Hex = actualSha,
                    isEncrypted = encrypted,
                    smsCount = parsedSms,
                    mmsCount = parsedMms,
                    mediaCount = actualMediaEntries,
                    callCount = parsedCalls,
                    audioCount = actualAudioPayloads
                )
            }
        } catch (e: Exception) {
            BundleScrubOutcome(
                fileName = displayFileName,
                bundleId = fallbackId,
                passed = false,
                bytesScrubbed = outerSize,
                sha256Hex = actualSha,
                isEncrypted = encrypted,
                failureReason = "${e::class.java.simpleName}: ${e.message ?: "corrupt archive or wrong AIMENC1 passphrase"}"
            )
        }
    }

    internal fun parseBundleTimestampUtcMs(idOrName: String): Long? {
        val match = BUNDLE_TS_REGEX.find(idOrName) ?: return null
        return try {
            val fmt = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
                isLenient = false
            }
            fmt.parse(match.value)?.time
        } catch (_: Exception) {
            null
        }
    }

    private fun nowUtcIso(): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date())

    companion object {
        private const val IO_BUFFER_SIZE = 32 * 1024
        private const val MAX_REPORT_NOTES = 25
        private const val GAP_WARNING_THRESHOLD_MS = 14L * 24L * 3600L * 1000L // 14 days
        private val SHA256_HEX_REGEX = Regex("^[0-9a-f]{64}$")
        private val BUNDLE_TS_REGEX = Regex("20\\d{6}T\\d{6}Z")
    }
}
