package com.example.smsbackuprestore.data.restore

import com.example.smsbackuprestore.data.model.CallLogEntry
import com.example.smsbackuprestore.data.model.DeltaManifest
import com.example.smsbackuprestore.data.model.SmsMessage
import java.io.InputStream

data class RestoreOptions(
    val restoreSms: Boolean = true,
    val restoreMms: Boolean = true,
    val restoreCalls: Boolean = true,
    val restoreAudio: Boolean = true
) {
    val anySelected: Boolean
        get() = restoreSms || restoreMms || restoreCalls || restoreAudio
}

data class BundleInspection(
    val sourceFileName: String,
    val isEncrypted: Boolean,
    val requiresPassphrase: Boolean,
    val manifest: DeltaManifest? = null,
    val bundleId: String = "",
    val deviceId: String = "",
    val createdAtIso: String = "",
    val smsCount: Int = 0,
    val mmsCount: Int = 0,
    val mediaEntryCount: Int = 0,
    val callCount: Int = 0,
    val audioEntryCount: Int = 0,
    val sizeBytes: Long = 0L,
    val sha256Hex: String = ""
) {
    val totalRestorableItems: Int
        get() = smsCount + mmsCount + callCount + audioEntryCount
}

data class RestoredMmsPart(
    val seq: Int,
    val contentType: String,
    val name: String?,
    val text: String?,
    val mediaZipPath: String?
)

data class RestoredMmsRecord(
    val address: String,
    val dateMs: Long,
    val msgBox: Int,
    val read: Int,
    val dateSentMs: Long,
    val locked: Int,
    val subscriptionId: Int = -1,
    val parts: List<RestoredMmsPart> = emptyList()
)

data class RestoreProgress(
    val stage: String,
    val detail: String,
    val processed: Int = 0,
    val total: Int = 0
)

enum class InsertOutcome {
    INSERTED,
    SKIPPED_DUPLICATE,
    FAILED
}

data class MmsInsertResult(
    val outcome: InsertOutcome,
    val mediaPartsWritten: Int = 0,
    val errorDetail: String? = null
)

data class AudioExtractOutcome(
    val extracted: Boolean,
    val skippedExisting: Boolean = false,
    val errorDetail: String? = null
)

data class RestoreSummary(
    val bundleId: String,
    val deviceId: String,
    val bundlesRestored: Int = 1,
    val bytesDownloaded: Long = 0L,
    val smsInserted: Int = 0,
    val smsSkippedDuplicate: Int = 0,
    val mmsInserted: Int = 0,
    val mmsSkippedDuplicate: Int = 0,
    val mmsMediaRestored: Int = 0,
    val callsInserted: Int = 0,
    val callsSkippedDuplicate: Int = 0,
    val audioExtracted: Int = 0,
    val audioSkippedExisting: Int = 0,
    val audioOutputLabel: String = "",
    val errors: List<String> = emptyList(),
    val durationMs: Long = 0L
) {
    val totalInserted: Int
        get() = smsInserted + mmsInserted + callsInserted + audioExtracted

    val totalSkipped: Int
        get() = smsSkippedDuplicate + mmsSkippedDuplicate + callsSkippedDuplicate + audioSkippedExisting
}

/**
 * Strictly additive, zero-deletion handset restore sink.
 * Implementations MUST NEVER delete or overwrite existing handset messages, calls, or audio files.
 */
interface HandsetRestoreTarget {
    fun insertSmsIfMissing(sms: SmsMessage): InsertOutcome

    fun insertMmsIfMissing(
        mms: RestoredMmsRecord,
        openMediaStream: (String) -> InputStream?
    ): MmsInsertResult

    fun insertCallIfMissing(call: CallLogEntry): InsertOutcome

    fun extractAudioEntryIfMissing(
        relativeZipPath: String,
        openEntryStream: () -> InputStream?
    ): AudioExtractOutcome

    fun audioDestinationLabel(): String = ""
}
