package com.aim.mobilebackup.data.state

import com.aim.mobilebackup.data.model.DeltaAckReceipt
import com.aim.mobilebackup.data.model.DeltaCounts
import com.aim.mobilebackup.data.model.DeltaWatermarksPayload
import com.aim.mobilebackup.data.model.SyncWatermarks
import com.aim.mobilebackup.data.model.SyncedAudioEntry
import com.aim.mobilebackup.data.model.SyncedAudioManifest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Atomic file-backed persistence for stream watermarks and synced TalkerACR audio manifest.
 * Enforces the Two-Phase SHA-256 ACK invariant: watermarks and synced_audio_manifest.json
 * ONLY advance when commitAcknowledgedDelta() verifies matching bundle_id + sha256 + status=="accepted".
 */
class WatermarkStore(private val stateDir: File) {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val watermarksFile: File
        get() = File(stateDir, WATERMARKS_FILENAME)

    private val audioManifestFile: File
        get() = File(stateDir, SYNCED_AUDIO_MANIFEST_FILENAME)

    @Synchronized
    fun readWatermarks(): SyncWatermarks {
        val file = watermarksFile
        if (!file.exists()) return SyncWatermarks()
        return try {
            json.decodeFromString<SyncWatermarks>(file.readText(StandardCharsets.UTF_8))
        } catch (_: Exception) {
            SyncWatermarks()
        }
    }

    @Synchronized
    fun readSyncedAudioManifest(): SyncedAudioManifest {
        val file = audioManifestFile
        if (!file.exists()) return SyncedAudioManifest()
        return try {
            json.decodeFromString<SyncedAudioManifest>(file.readText(StandardCharsets.UTF_8))
        } catch (_: Exception) {
            SyncedAudioManifest()
        }
    }

    /**
     * Verifies the server ACK receipt and atomically advances watermarks + synced audio manifest.
     * Returns true if committed; returns false without mutating any state if verification fails.
     */
    @Synchronized
    fun commitAcknowledgedDelta(
        sentBundleId: String,
        expectedSha256Hex: String,
        receipt: DeltaAckReceipt,
        candidateWatermarks: DeltaWatermarksPayload,
        shippedCounts: DeltaCounts,
        shippedAudioEntries: List<SyncedAudioEntry>,
        bundleBytes: Long,
        acknowledgedAtIso: String
    ): Boolean {
        if (!isReceiptValid(sentBundleId, expectedSha256Hex, receipt)) {
            return false
        }

        val current = readWatermarks()
        val updated = SyncWatermarks(
            lastSmsTsMs = maxOf(current.lastSmsTsMs, candidateWatermarks.smsMaxTsMs),
            lastMmsTsSec = maxOf(current.lastMmsTsSec, candidateWatermarks.mmsMaxTsSec),
            lastCallTsMs = maxOf(current.lastCallTsMs, candidateWatermarks.callMaxTsMs),
            lastSyncAtIso = receipt.receivedAt.ifBlank { acknowledgedAtIso },
            lastBundleId = sentBundleId,
            lastBundleSha256 = expectedSha256Hex.lowercase(),
            lastBundleBytes = if (receipt.bytesReceived > 0L) receipt.bytesReceived else bundleBytes,
            lastCounts = shippedCounts
        )

        if (shippedAudioEntries.isNotEmpty()) {
            val currentAudio = readSyncedAudioManifest()
            val mergedEntries = currentAudio.entries.toMutableMap()
            for (entry in shippedAudioEntries) {
                mergedEntries[entry.relativePath] = entry
            }
            writeAtomically(
                audioManifestFile,
                json.encodeToString(SyncedAudioManifest(schemaVersion = "1.0", entries = mergedEntries))
            )
        }

        writeAtomically(watermarksFile, json.encodeToString(updated))
        return true
    }

    @Synchronized
    fun resetAllState() {
        if (watermarksFile.exists()) watermarksFile.delete()
        if (audioManifestFile.exists()) audioManifestFile.delete()
    }

    /**
     * Atomically restores stream watermarks and synced audio deduplication state from a verified
     * Same-Device Migration `.aimprofile` (used during signing-key cutovers or handset replacements).
     */
    @Synchronized
    fun restoreMigrationState(
        watermarks: SyncWatermarks,
        audioManifest: SyncedAudioManifest
    ) {
        writeAtomically(
            audioManifestFile,
            json.encodeToString(
                SyncedAudioManifest(
                    schemaVersion = audioManifest.schemaVersion.ifBlank { "1.0" },
                    entries = audioManifest.entries
                )
            )
        )
        writeAtomically(watermarksFile, json.encodeToString(watermarks))
    }

    private fun writeAtomically(target: File, content: String) {
        if (!stateDir.exists()) {
            stateDir.mkdirs()
        }
        val tmp = File(stateDir, "${target.name}.tmp")
        tmp.writeText(content, StandardCharsets.UTF_8)
        if (!tmp.renameTo(target)) {
            if (target.exists()) {
                target.delete()
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    companion object {
        const val WATERMARKS_FILENAME = "delta_watermarks.json"
        const val SYNCED_AUDIO_MANIFEST_FILENAME = "synced_audio_manifest.json"
        private val SHA256_REGEX = Regex("^[0-9a-f]{64}$")

        fun isReceiptValid(
            sentBundleId: String,
            expectedSha256Hex: String,
            receipt: DeltaAckReceipt
        ): Boolean {
            val normalizedExpected = expectedSha256Hex.trim().lowercase()
            val normalizedActual = receipt.sha256.trim().lowercase()
            if (!SHA256_REGEX.matches(normalizedExpected)) return false
            if (receipt.status.trim().lowercase() != "accepted") return false
            if (receipt.bundleId != sentBundleId) return false
            if (normalizedActual != normalizedExpected) return false
            return true
        }
    }
}
