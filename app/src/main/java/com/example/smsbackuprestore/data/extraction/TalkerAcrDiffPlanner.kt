package com.example.smsbackuprestore.data.extraction

import com.example.smsbackuprestore.data.model.DeltaSyncConfig
import com.example.smsbackuprestore.data.model.SyncedAudioManifest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class AudioAttachmentRef(
    val relativePath: String,
    val sizeBytes: Long,
    val sourceRef: String
)

data class DiscoveredAudioFile(
    val fileName: String,
    val relativePath: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val sourceRef: String,
    val sidecarRelativePath: String? = null,
    val sidecarSizeBytes: Long = 0L,
    val sidecarSourceRef: String? = null,
    val attachments: List<AudioAttachmentRef> = emptyList()
) {
    val totalBytesWithSidecar: Long
        get() = sizeBytes + sidecarSizeBytes + attachments.sumOf { it.sizeBytes }
}

data class AudioBatchPlan(
    val selected: List<DiscoveredAudioFile>,
    val totalDiscoveredCount: Int,
    val totalPendingCount: Int,
    val remainingAfterBatchCount: Int,
    val skippedByCutoffCount: Int,
    val skippedAlreadySyncedCount: Int,
    val skippedOversizeCount: Int,
    val batchBytes: Long
)

/**
 * Pure-JVM planner for Stream 4 (TalkerACR audio).
 * Protects against the 15,000+ historical .amr flood by enforcing:
 * 1) synced_audio_manifest.json deduplication (matching path + size + mtime)
 * 2) Configurable baseline cutoff date (YYYY-MM-DD, e.g., 2026-11-09)
 * 3) Per-bundle byte & file count caps (default <= 50 MB / 200 files) so uploads stay well below HTTP 413 (250 MB)
 */
object TalkerAcrDiffPlanner {

    private val SUPPORTED_AUDIO_EXTENSIONS = setOf("amr", "m4a", "wav", "mp3", "ogg", "3gp", "aac", "flac")
    private val SUPPORTED_ATTACHMENT_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
    private val ISO_DATE_REGEX = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$")
    private val FILENAME_DATE_REGEX = Regex("(20\\d{2})[-_]?([01]\\d)[-_]?([0-3]\\d)")

    fun isSupportedAudioFileName(fileName: String): Boolean {
        val dotIdx = fileName.lastIndexOf('.')
        if (dotIdx <= 0 || dotIdx == fileName.lastIndex) return false
        val ext = fileName.substring(dotIdx + 1).lowercase(Locale.US)
        return ext in SUPPORTED_AUDIO_EXTENSIONS
    }

    fun isSupportedBookmarkAttachmentName(fileName: String): Boolean {
        val dotIdx = fileName.lastIndexOf('.')
        if (dotIdx <= 0 || dotIdx == fileName.lastIndex) return false
        val ext = fileName.substring(dotIdx + 1).lowercase(Locale.US)
        return ext in SUPPORTED_ATTACHMENT_EXTENSIONS
    }

    /**
     * Parses a YYYY-MM-DD cutoff date into UTC start-of-day epoch milliseconds.
     * Returns null if blank or malformed.
     */
    fun parseBaselineCutoffMs(cutoffDate: String): Long? {
        val trimmed = cutoffDate.trim()
        if (trimmed.isBlank()) return null
        if (!ISO_DATE_REGEX.matches(trimmed)) return null
        return try {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
                isLenient = false
            }
            sdf.parse(trimmed)?.time
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Attempts to parse a YYYYMMDD / YYYY-MM-DD date embedded in a TalkerACR filename
     * (e.g. phone_20261110-101530_15550199.amr) as UTC start-of-day ms.
     */
    fun parseFilenameDateMs(fileName: String): Long? {
        val match = FILENAME_DATE_REGEX.find(fileName) ?: return null
        val y = match.groupValues[1]
        val m = match.groupValues[2]
        val d = match.groupValues[3]
        return parseBaselineCutoffMs("$y-$m-$d")
    }

    fun planNextBatch(
        discoveredFiles: List<DiscoveredAudioFile>,
        syncedManifest: SyncedAudioManifest,
        baselineCutoffDate: String = "",
        maxBatchBytes: Long = DeltaSyncConfig.DEFAULT_MAX_AUDIO_BATCH_BYTES,
        maxBatchCount: Int = DeltaSyncConfig.DEFAULT_MAX_AUDIO_BATCH_COUNT,
        maxSingleItemBytes: Long = DeltaSyncConfig.MAX_SINGLE_AUDIO_ITEM_BYTES
    ): AudioBatchPlan {
        val cutoffMs = parseBaselineCutoffMs(baselineCutoffDate)
        val effectiveMaxBytes = maxBatchBytes.coerceAtLeast(1L)
        val effectiveMaxCount = maxBatchCount.coerceAtLeast(1)

        var skippedAlreadySynced = 0
        var skippedByCutoff = 0
        var skippedOversize = 0

        val pending = mutableListOf<DiscoveredAudioFile>()

        for (file in discoveredFiles) {
            if (file.sizeBytes <= 0L) continue

            val existing = syncedManifest.entries[file.relativePath]
            if (existing != null &&
                existing.sizeBytes == file.sizeBytes &&
                existing.lastModifiedMs == file.lastModifiedMs
            ) {
                skippedAlreadySynced++
                continue
            }

            if (cutoffMs != null) {
                // Use filename date when available (immune to copy/transfer mtime drift),
                // otherwise fall back to filesystem lastModifiedMs.
                val effectiveTimestampMs = parseFilenameDateMs(file.fileName) ?: file.lastModifiedMs
                if (effectiveTimestampMs > 0L && effectiveTimestampMs < cutoffMs) {
                    skippedByCutoff++
                    continue
                }
            }

            if (file.totalBytesWithSidecar > maxSingleItemBytes) {
                skippedOversize++
                continue
            }

            pending.add(file)
        }

        // Chronological oldest-first catch-up with deterministic filename tie-breaker
        pending.sortWith(compareBy<DiscoveredAudioFile> { it.lastModifiedMs }.thenBy { it.fileName })

        val selected = mutableListOf<DiscoveredAudioFile>()
        var batchBytes = 0L

        for (candidate in pending) {
            if (selected.size >= effectiveMaxCount) break
            val itemBytes = candidate.totalBytesWithSidecar
            if (selected.isEmpty()) {
                // Always allow at least 1 item (already guarded <= maxSingleItemBytes) so huge calls never deadlock the queue
                selected.add(candidate)
                batchBytes += itemBytes
            } else if (batchBytes + itemBytes <= effectiveMaxBytes) {
                selected.add(candidate)
                batchBytes += itemBytes
            } else {
                break
            }
        }

        return AudioBatchPlan(
            selected = selected,
            totalDiscoveredCount = discoveredFiles.size,
            totalPendingCount = pending.size,
            remainingAfterBatchCount = (pending.size - selected.size).coerceAtLeast(0),
            skippedByCutoffCount = skippedByCutoff,
            skippedAlreadySyncedCount = skippedAlreadySynced,
            skippedOversizeCount = skippedOversize,
            batchBytes = batchBytes
        )
    }
}
