package com.aim.mobilebackup.data.restore

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.CallLog
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.aim.mobilebackup.data.extraction.WatermarkQueryBuilder
import com.aim.mobilebackup.data.model.CallLogEntry
import com.aim.mobilebackup.data.model.SmsMessage
import com.aim.mobilebackup.data.state.DiagnosticLog
import com.aim.mobilebackup.rcs.RcsRoleHelper
import java.io.File
import java.io.InputStream

/**
 * Android ContentResolver implementation of [HandsetRestoreTarget].
 *
 * Strictly additive (Zero-Deletion Handset Policy):
 * - NEVER executes ContentResolver.delete or overwrites existing audio files
 * - Queries existing rows before insert to prevent duplicates across repeated restores
 * - Streams raw binary MMS media directly into Telephony MMS part OutputStreams
 */
class AndroidHandsetRestoreTarget(
    private val context: Context,
    private val bundleId: String
) : HandsetRestoreTarget {

    private val resolver = context.contentResolver
    private val safeBundleFolderName = bundleId
        .replace(Regex("[^a-zA-Z0-9._-]"), "_")
        .ifBlank { "restored_bundle" }

    private val audioOutputRoot: File by lazy {
        val canUseSharedDocuments = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Environment.isExternalStorageManager()
            } catch (_: Exception) {
                false
            }
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
        val baseDir = if (canUseSharedDocuments) {
            File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                "AIMRestoredAudio"
            )
        } else {
            File(
                context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir,
                "AIMRestoredAudio"
            )
        }
        File(baseDir, safeBundleFolderName)
    }

    override fun audioDestinationLabel(): String = audioOutputRoot.absolutePath

    override fun insertSmsIfMissing(sms: SmsMessage): InsertOutcome {
        if (!RcsRoleHelper.isHoldingDefaultSmsRole(context)) {
            return InsertOutcome.FAILED
        }
        if (smsExists(sms)) {
            return InsertOutcome.SKIPPED_DUPLICATE
        }
        return try {
            val values = ContentValues().apply {
                put(Telephony.Sms.ADDRESS, sms.address)
                put(Telephony.Sms.DATE, sms.date)
                put(Telephony.Sms.TYPE, sms.type)
                put(Telephony.Sms.BODY, sms.body)
                put(Telephony.Sms.READ, sms.read)
                put(Telephony.Sms.SEEN, 1)
                if (sms.dateSent > 0L) {
                    put(Telephony.Sms.DATE_SENT, sms.dateSent)
                }
                put(Telephony.Sms.LOCKED, sms.locked)
                if (sms.subscriptionId >= 0) {
                    put(Telephony.Sms.SUBSCRIPTION_ID, sms.subscriptionId)
                }
            }
            val inserted = resolver.insert(Telephony.Sms.CONTENT_URI, values)
            if (inserted != null) InsertOutcome.INSERTED else InsertOutcome.FAILED
        } catch (e: Exception) {
            DiagnosticLog.recordError("RestoreTarget", "SMS insert failed", e)
            InsertOutcome.FAILED
        }
    }

    override fun insertMmsIfMissing(
        mms: RestoredMmsRecord,
        openMediaStream: (String) -> InputStream?
    ): MmsInsertResult {
        if (!RcsRoleHelper.isHoldingDefaultSmsRole(context)) {
            return MmsInsertResult(
                outcome = InsertOutcome.FAILED,
                errorDetail = "Temporary Default SMS role required to restore MMS"
            )
        }

        val dateSec = WatermarkQueryBuilder.normalizeMmsDateToSec(mms.dateMs)
        val dateSentSec = if (mms.dateSentMs > 0L) {
            WatermarkQueryBuilder.normalizeMmsDateToSec(mms.dateSentMs)
        } else {
            dateSec
        }
        val textHint = mms.parts.firstOrNull { it.contentType == "text/plain" }?.text

        if (mmsExists(mms.address, dateSec, mms.msgBox, textHint)) {
            return MmsInsertResult(InsertOutcome.SKIPPED_DUPLICATE)
        }

        return try {
            val threadId = resolveThreadId(mms.address)
            val mType = if (mms.msgBox == Telephony.Mms.MESSAGE_BOX_SENT) {
                MMS_M_TYPE_SEND_REQ
            } else {
                MMS_M_TYPE_RETRIEVE_CONF
            }

            val mmsValues = ContentValues().apply {
                if (threadId > 0L) {
                    put(Telephony.Mms.THREAD_ID, threadId)
                }
                put(Telephony.Mms.DATE, dateSec)
                put(Telephony.Mms.DATE_SENT, dateSentSec)
                put(Telephony.Mms.MESSAGE_BOX, mms.msgBox)
                put(Telephony.Mms.READ, mms.read)
                put(Telephony.Mms.SEEN, 1)
                put(Telephony.Mms.LOCKED, mms.locked)
                put(Telephony.Mms.MESSAGE_TYPE, mType)
                put(Telephony.Mms.MMS_VERSION, MMS_VERSION_1_2)
                put(Telephony.Mms.CONTENT_TYPE, "application/vnd.wap.multipart.related")
                if (mms.subscriptionId >= 0) {
                    put(Telephony.Mms.SUBSCRIPTION_ID, mms.subscriptionId)
                }
            }

            val mmsUri = resolver.insert(Telephony.Mms.CONTENT_URI, mmsValues)
                ?: return MmsInsertResult(
                    outcome = InsertOutcome.FAILED,
                    errorDetail = "ContentResolver returned null for MMS insert"
                )
            val mmsId = mmsUri.lastPathSegment
                ?: return MmsInsertResult(
                    outcome = InsertOutcome.FAILED,
                    errorDetail = "Unable to resolve inserted MMS ID"
                )

            // Insert sender/recipient address
            if (mms.address.isNotBlank()) {
                val addrUri = Uri.parse("content://mms/$mmsId/addr")
                val addrType = if (mms.msgBox == Telephony.Mms.MESSAGE_BOX_SENT) {
                    PDU_HEADER_TO
                } else {
                    PDU_HEADER_FROM
                }
                val addrValues = ContentValues().apply {
                    put(Telephony.Mms.Addr.ADDRESS, mms.address)
                    put(Telephony.Mms.Addr.TYPE, addrType)
                    put(Telephony.Mms.Addr.CHARSET, UTF8_CHARSET)
                }
                resolver.insert(addrUri, addrValues)
            }

            // Insert text & binary parts
            val partBaseUri = Uri.parse("content://mms/$mmsId/part")
            var mediaWritten = 0
            for ((index, part) in mms.parts.withIndex()) {
                val safeName = part.name?.takeIf { it.isNotBlank() } ?: "part_$index"
                if (part.contentType.equals("text/plain", ignoreCase = true)) {
                    val partValues = ContentValues().apply {
                        put(Telephony.Mms.Part.SEQ, part.seq)
                        put(Telephony.Mms.Part.CONTENT_TYPE, "text/plain")
                        put(Telephony.Mms.Part.NAME, safeName)
                        put(Telephony.Mms.Part.CHARSET, UTF8_CHARSET)
                        put(Telephony.Mms.Part.TEXT, part.text ?: "")
                    }
                    resolver.insert(partBaseUri, partValues)
                } else if (!part.mediaZipPath.isNullOrBlank()) {
                    val partValues = ContentValues().apply {
                        put(Telephony.Mms.Part.SEQ, part.seq)
                        put(Telephony.Mms.Part.CONTENT_TYPE, part.contentType)
                        put(Telephony.Mms.Part.NAME, safeName)
                        put(Telephony.Mms.Part.FILENAME, safeName)
                        put(Telephony.Mms.Part.CONTENT_LOCATION, safeName)
                    }
                    val insertedPartUri = resolver.insert(partBaseUri, partValues)
                    if (insertedPartUri != null) {
                        val sourceStream = openMediaStream(part.mediaZipPath)
                        if (sourceStream != null) {
                            sourceStream.use { input ->
                                resolver.openOutputStream(insertedPartUri)?.use { output ->
                                    input.copyTo(output, IO_BUFFER_SIZE)
                                    mediaWritten++
                                }
                            }
                        }
                    }
                }
            }

            MmsInsertResult(InsertOutcome.INSERTED, mediaPartsWritten = mediaWritten)
        } catch (e: Exception) {
            DiagnosticLog.recordError("RestoreTarget", "MMS insert failed", e)
            MmsInsertResult(
                outcome = InsertOutcome.FAILED,
                errorDetail = e.message ?: e::class.java.simpleName
            )
        }
    }

    override fun insertCallIfMissing(call: CallLogEntry): InsertOutcome {
        val hasWriteCallLog = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_CALL_LOG
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasWriteCallLog) {
            return InsertOutcome.FAILED
        }
        if (callExists(call)) {
            return InsertOutcome.SKIPPED_DUPLICATE
        }
        return try {
            val values = ContentValues().apply {
                put(CallLog.Calls.NUMBER, call.number)
                put(CallLog.Calls.DATE, call.date)
                put(CallLog.Calls.DURATION, call.duration)
                put(CallLog.Calls.TYPE, call.type)
                put(CallLog.Calls.NUMBER_PRESENTATION, call.presentation)
                put(CallLog.Calls.NEW, 0)
                if (!call.contactName.isNullOrBlank()) {
                    put(CallLog.Calls.CACHED_NAME, call.contactName)
                }
            }
            val inserted = resolver.insert(CallLog.Calls.CONTENT_URI, values)
            if (inserted != null) InsertOutcome.INSERTED else InsertOutcome.FAILED
        } catch (e: Exception) {
            DiagnosticLog.recordError("RestoreTarget", "CallLog insert failed", e)
            InsertOutcome.FAILED
        }
    }

    override fun extractAudioEntryIfMissing(
        relativeZipPath: String,
        openEntryStream: () -> InputStream?
    ): AudioExtractOutcome {
        return DeltaBundleReader.extractNonDestructiveToDirectory(
            relativeZipPath = relativeZipPath,
            openStream = openEntryStream,
            targetRootDir = audioOutputRoot
        )
    }

    private fun smsExists(sms: SmsMessage): Boolean {
        val targetBody = sms.body.trim()
        return try {
            resolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY),
                "${Telephony.Sms.DATE} = ? AND ${Telephony.Sms.TYPE} = ?",
                arrayOf(sms.date.toString(), sms.type.toString()),
                null
            )?.use { cursor ->
                val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                while (cursor.moveToNext()) {
                    val existingAddr = if (addrIdx >= 0) cursor.getString(addrIdx).orEmpty() else ""
                    val existingBody = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty().trim() else ""
                    if (existingBody == targetBody &&
                        RestoreDeduplicationPolicy.addressesMatch(existingAddr, sms.address)
                    ) {
                        return true
                    }
                }
                false
            } ?: false
        } catch (_: Exception) {
            false
        }
    }

    private fun mmsExists(
        address: String,
        dateSec: Long,
        msgBox: Int,
        textHint: String?
    ): Boolean {
        val candidateIds = mutableListOf<String>()
        try {
            resolver.query(
                Telephony.Mms.CONTENT_URI,
                arrayOf(Telephony.Mms._ID),
                "${Telephony.Mms.DATE} = ? AND ${Telephony.Mms.MESSAGE_BOX} = ?",
                arrayOf(dateSec.toString(), msgBox.toString()),
                null
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(Telephony.Mms._ID)
                while (cursor.moveToNext()) {
                    if (idIdx >= 0) {
                        cursor.getString(idIdx)?.let { candidateIds.add(it) }
                    }
                }
            }
        } catch (_: Exception) {
            return false
        }

        if (candidateIds.isEmpty()) return false

        val normalizedHint = textHint?.trim().orEmpty()
        for (mid in candidateIds) {
            val addrMatches = queryMmsAddresses(mid).any { existingAddr ->
                RestoreDeduplicationPolicy.addressesMatch(existingAddr, address)
            }
            if (!addrMatches) continue
            if (normalizedHint.isEmpty()) return true
            val existingText = queryMmsTextHint(mid).trim()
            if (existingText == normalizedHint) return true
        }
        return false
    }

    private fun queryMmsAddresses(mmsId: String): List<String> {
        val addresses = mutableListOf<String>()
        try {
            resolver.query(
                Uri.parse("content://mms/$mmsId/addr"),
                arrayOf(Telephony.Mms.Addr.ADDRESS),
                null,
                null,
                null
            )?.use { cursor ->
                val idx = cursor.getColumnIndex(Telephony.Mms.Addr.ADDRESS)
                while (cursor.moveToNext()) {
                    if (idx >= 0) {
                        cursor.getString(idx)?.takeIf { it.isNotBlank() }?.let { addresses.add(it) }
                    }
                }
            }
        } catch (_: Exception) {
            // Ignored
        }
        return addresses
    }

    private fun queryMmsTextHint(mmsId: String): String {
        return try {
            resolver.query(
                Uri.parse("content://mms/$mmsId/part"),
                arrayOf(Telephony.Mms.Part.CONTENT_TYPE, Telephony.Mms.Part.TEXT),
                null,
                null,
                null
            )?.use { cursor ->
                val ctIdx = cursor.getColumnIndex(Telephony.Mms.Part.CONTENT_TYPE)
                val textIdx = cursor.getColumnIndex(Telephony.Mms.Part.TEXT)
                while (cursor.moveToNext()) {
                    val ct = if (ctIdx >= 0) cursor.getString(ctIdx).orEmpty() else ""
                    if (ct.equals("text/plain", ignoreCase = true) && textIdx >= 0) {
                        return cursor.getString(textIdx).orEmpty()
                    }
                }
                ""
            } ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun callExists(call: CallLogEntry): Boolean {
        return try {
            resolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER),
                "${CallLog.Calls.DATE} = ? AND ${CallLog.Calls.TYPE} = ? AND ${CallLog.Calls.DURATION} = ?",
                arrayOf(call.date.toString(), call.type.toString(), call.duration.toString()),
                null
            )?.use { cursor ->
                val numIdx = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                while (cursor.moveToNext()) {
                    val existing = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                    if (RestoreDeduplicationPolicy.addressesMatch(existing, call.number)) {
                        return true
                    }
                }
                false
            } ?: false
        } catch (_: Exception) {
            false
        }
    }

    private fun resolveThreadId(address: String): Long {
        if (address.isBlank()) return -1L
        return try {
            Telephony.Threads.getOrCreateThreadId(context, setOf(address))
        } catch (_: Exception) {
            -1L
        }
    }

    companion object {
        private const val IO_BUFFER_SIZE = 32 * 1024
        private const val UTF8_CHARSET = 106
        private const val PDU_HEADER_FROM = 137
        private const val PDU_HEADER_TO = 151
        private const val MMS_M_TYPE_SEND_REQ = 128
        private const val MMS_M_TYPE_RETRIEVE_CONF = 132
        private const val MMS_VERSION_1_2 = 18
    }
}
