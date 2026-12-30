package com.aim.mobilebackup.testutil

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.CallLog
import android.provider.Telephony
import androidx.test.core.app.ApplicationProvider
import com.aim.mobilebackup.data.extraction.WatermarkQueryBuilder
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.io.FileNotFoundException
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicLong

/**
 * Deterministic in-memory Android [ContentProvider] backing `content://sms`, `content://mms`,
 * `content://mms-sms`, and `content://call_log` for headless Robolectric OS-boundary testing.
 *
 * Streams real binary MMS attachment payloads via [ParcelFileDescriptor] files and tracks every
 * `insert`, `update`, and `delete` call so suites can mathematically assert the Zero-Deletion
 * Handset Policy (`deleteCallCount == 0`).
 */
class FakeHandsetTelephonyProvider(
    private val appContext: Context,
    private val blobStorageDir: File
) : ContentProvider() {

    data class SmsRow(
        val id: Long,
        val address: String?,
        val date: Long,
        val type: Int,
        val body: String?,
        val read: Int = 1,
        val dateSent: Long = 0L,
        val locked: Int = 0,
        val subscriptionId: Int = -1
    )

    data class MmsRow(
        val id: Long,
        val rawDate: Long,
        val rawDateSent: Long = 0L,
        val msgBox: Int = Telephony.Mms.MESSAGE_BOX_INBOX,
        val read: Int = 1,
        val locked: Int = 0,
        val subscriptionId: Int = -1,
        val threadId: Long = 1L
    )

    data class MmsAddrRow(
        val id: Long,
        val mid: String,
        val address: String?,
        val type: Int = 137,
        val charset: Int = 106
    )

    data class MmsPartRow(
        val id: Long,
        val mid: String,
        val seq: Int = 0,
        val contentType: String?,
        val name: String? = null,
        val fileName: String? = null,
        val contentLocation: String? = null,
        val text: String? = null
    )

    data class CallRow(
        val id: Long,
        val number: String?,
        val date: Long,
        val duration: Long,
        val type: Int,
        val presentation: Int = 1,
        val cachedName: String? = null,
        val phoneAccountId: String? = null,
        val subscriptionId: Int? = null
    )

    private val idSeq = AtomicLong(100L)
    private val threadByRecipient = linkedMapOf<String, Long>()

    val smsRows = mutableListOf<SmsRow>()
    val mmsRows = mutableListOf<MmsRow>()
    val mmsAddrRows = mutableListOf<MmsAddrRow>()
    val mmsPartRows = mutableListOf<MmsPartRow>()
    val callRows = mutableListOf<CallRow>()

    private val partFiles = linkedMapOf<String, File>()
    val brokenPartIds = mutableSetOf<String>()

    var returnNullCursors: Boolean = false
    var omitOptionalVendorColumns: Boolean = false

    var insertCallCount: Int = 0
        private set
    var updateCallCount: Int = 0
        private set
    var deleteCallCount: Int = 0
        private set
    val deletedUris = mutableListOf<Uri>()

    override fun onCreate(): Boolean {
        blobStorageDir.mkdirs()
        return true
    }

    fun clearAllDataPreservingCounters() {
        smsRows.clear()
        mmsRows.clear()
        mmsAddrRows.clear()
        mmsPartRows.clear()
        callRows.clear()
        partFiles.clear()
        brokenPartIds.clear()
    }

    fun seedSms(
        address: String?,
        dateMs: Long,
        type: Int = Telephony.Sms.MESSAGE_TYPE_INBOX,
        body: String?,
        read: Int = 1,
        dateSentMs: Long = dateMs,
        locked: Int = 0,
        subscriptionId: Int = 1
    ): Long {
        val id = idSeq.incrementAndGet()
        smsRows.add(
            SmsRow(
                id = id,
                address = address,
                date = dateMs,
                type = type,
                body = body,
                read = read,
                dateSent = dateSentMs,
                locked = locked,
                subscriptionId = subscriptionId
            )
        )
        return id
    }

    fun seedMms(
        rawDate: Long,
        rawDateSent: Long = rawDate,
        msgBox: Int = Telephony.Mms.MESSAGE_BOX_INBOX,
        addresses: List<String>,
        read: Int = 1,
        locked: Int = 0,
        subscriptionId: Int = 1
    ): String {
        val id = idSeq.incrementAndGet()
        val mid = id.toString()
        mmsRows.add(
            MmsRow(
                id = id,
                rawDate = rawDate,
                rawDateSent = rawDateSent,
                msgBox = msgBox,
                read = read,
                locked = locked,
                subscriptionId = subscriptionId
            )
        )
        for (addr in addresses) {
            mmsAddrRows.add(
                MmsAddrRow(
                    id = idSeq.incrementAndGet(),
                    mid = mid,
                    address = addr
                )
            )
        }
        return mid
    }

    fun seedMmsPart(
        mid: String,
        contentType: String,
        name: String? = null,
        contentLocation: String? = null,
        textColumnValue: String? = null,
        binaryPayload: ByteArray? = null,
        seq: Int = 0
    ): String {
        val id = idSeq.incrementAndGet()
        val partId = id.toString()
        mmsPartRows.add(
            MmsPartRow(
                id = id,
                mid = mid,
                seq = seq,
                contentType = contentType,
                name = name,
                fileName = name,
                contentLocation = contentLocation,
                text = textColumnValue
            )
        )
        val backing = File(blobStorageDir, "part_$partId.bin")
        if (binaryPayload != null) {
            backing.writeBytes(binaryPayload)
        } else if (textColumnValue != null) {
            backing.writeBytes(textColumnValue.toByteArray(StandardCharsets.UTF_8))
        } else {
            backing.writeBytes(ByteArray(0))
        }
        partFiles[partId] = backing
        bindPartStreams(partId)
        return partId
    }

    private fun bindPartStreams(partId: String) {
        val partUri = Uri.parse("content://mms/part/$partId")
        val shadowResolver = Shadows.shadowOf(appContext.contentResolver)
        shadowResolver.registerInputStreamSupplier(partUri) {
            if (partId in brokenPartIds) {
                throw IllegalStateException("Simulated unreadable MMS part $partId")
            }
            val backing = partFiles[partId]
                ?: throw IllegalStateException("Missing MMS part backing file for $partId")
            backing.inputStream()
        }
        shadowResolver.registerOutputStreamSupplier(partUri) {
            val backing = partFiles.getOrPut(partId) { File(blobStorageDir, "part_$partId.bin") }
            backing.parentFile?.mkdirs()
            backing.outputStream()
        }
    }

    fun readPartBytes(partId: String): ByteArray? {
        val f = partFiles[partId] ?: return null
        return if (f.exists()) f.readBytes() else null
    }

    fun seedCall(
        number: String?,
        dateMs: Long,
        durationSec: Long,
        type: Int = CallLog.Calls.INCOMING_TYPE,
        presentation: Int = CallLog.Calls.PRESENTATION_ALLOWED,
        cachedName: String? = null,
        phoneAccountId: String? = null,
        subscriptionId: Int? = null
    ): Long {
        val id = idSeq.incrementAndGet()
        callRows.add(
            CallRow(
                id = id,
                number = number,
                date = dateMs,
                duration = durationSec,
                type = type,
                presentation = presentation,
                cachedName = cachedName,
                phoneAccountId = phoneAccountId,
                subscriptionId = subscriptionId
            )
        )
        return id
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        if (returnNullCursors) return null

        val authority = uri.authority.orEmpty()
        val segments = uri.pathSegments

        return when (authority) {
            "sms" -> querySms(selection, selectionArgs)
            "mms" -> when {
                segments.isEmpty() -> queryMms(selection, selectionArgs)
                segments.size == 2 && segments[1] == "addr" -> queryMmsAddr(segments[0])
                segments.size == 1 && segments[0] == "part" -> {
                    val mid = if (selection?.contains("mid") == true && !selectionArgs.isNullOrEmpty()) {
                        selectionArgs[0]
                    } else {
                        null
                    }
                    queryMmsParts(mid)
                }
                segments.size == 2 && segments[1] == "part" -> queryMmsParts(segments[0])
                else -> MatrixCursor(arrayOf("_id"))
            }
            "mms-sms" -> {
                if (segments.firstOrNull() == "threadID") {
                    val recipient = uri.getQueryParameter("recipient").orEmpty()
                    val threadId = threadByRecipient.getOrPut(recipient) { idSeq.incrementAndGet() }
                    MatrixCursor(arrayOf("_id")).apply { addRow(arrayOf<Any>(threadId)) }
                } else {
                    MatrixCursor(arrayOf("_id"))
                }
            }
            "call_log" -> queryCalls(selection, selectionArgs)
            else -> null
        }
    }

    private fun querySms(selection: String?, args: Array<out String>?): Cursor {
        val filtered = smsRows.filter { row ->
            when {
                selection.isNullOrBlank() -> true
                selection == "${Telephony.Sms.DATE} > ?" ->
                    row.date > (args?.getOrNull(0)?.toLongOrNull() ?: 0L)
                selection == "${Telephony.Sms.DATE} = ? AND ${Telephony.Sms.TYPE} = ?" ->
                    row.date == (args?.getOrNull(0)?.toLongOrNull() ?: -1L) &&
                        row.type == (args?.getOrNull(1)?.toIntOrNull() ?: -1)
                else -> true
            }
        }.sortedBy { it.date }

        val cols = if (omitOptionalVendorColumns) {
            arrayOf(
                Telephony.Sms._ID,
                Telephony.Sms.ADDRESS,
                Telephony.Sms.DATE,
                Telephony.Sms.TYPE,
                Telephony.Sms.BODY,
                Telephony.Sms.READ
            )
        } else {
            arrayOf(
                Telephony.Sms._ID,
                Telephony.Sms.ADDRESS,
                Telephony.Sms.DATE,
                Telephony.Sms.TYPE,
                Telephony.Sms.BODY,
                Telephony.Sms.READ,
                Telephony.Sms.DATE_SENT,
                Telephony.Sms.LOCKED,
                Telephony.Sms.SUBSCRIPTION_ID
            )
        }

        val cursor = MatrixCursor(cols)
        for (row in filtered) {
            if (omitOptionalVendorColumns) {
                cursor.addRow(arrayOf<Any?>(row.id, row.address, row.date, row.type, row.body, row.read))
            } else {
                cursor.addRow(
                    arrayOf<Any?>(
                        row.id,
                        row.address,
                        row.date,
                        row.type,
                        row.body,
                        row.read,
                        row.dateSent,
                        row.locked,
                        row.subscriptionId
                    )
                )
            }
        }
        return cursor
    }

    private fun queryMms(selection: String?, args: Array<out String>?): Cursor {
        val filtered = mmsRows.filter { row ->
            when {
                selection.isNullOrBlank() -> true
                selection.contains(WatermarkQueryBuilder.MMS_SECONDS_THRESHOLD.toString()) -> {
                    val sinceSec = args?.getOrNull(0)?.toLongOrNull() ?: 0L
                    val sinceMs = args?.getOrNull(1)?.toLongOrNull() ?: 0L
                    (row.rawDate < WatermarkQueryBuilder.MMS_SECONDS_THRESHOLD && row.rawDate > sinceSec) ||
                        (row.rawDate >= WatermarkQueryBuilder.MMS_SECONDS_THRESHOLD && row.rawDate > sinceMs)
                }
                selection == "${Telephony.Mms.DATE} = ? AND ${Telephony.Mms.MESSAGE_BOX} = ?" -> {
                    val targetSec = args?.getOrNull(0)?.toLongOrNull() ?: -1L
                    val targetBox = args?.getOrNull(1)?.toIntOrNull() ?: -1
                    WatermarkQueryBuilder.normalizeMmsDateToSec(row.rawDate) == targetSec &&
                        row.msgBox == targetBox
                }
                else -> true
            }
        }.sortedBy { WatermarkQueryBuilder.normalizeMmsDateToMs(it.rawDate) }

        val cols = if (omitOptionalVendorColumns) {
            arrayOf(
                Telephony.Mms._ID,
                Telephony.Mms.DATE,
                Telephony.Mms.MESSAGE_BOX,
                Telephony.Mms.READ
            )
        } else {
            arrayOf(
                Telephony.Mms._ID,
                Telephony.Mms.DATE,
                Telephony.Mms.DATE_SENT,
                Telephony.Mms.MESSAGE_BOX,
                Telephony.Mms.READ,
                Telephony.Mms.LOCKED,
                Telephony.Mms.SUBSCRIPTION_ID
            )
        }

        val cursor = MatrixCursor(cols)
        for (row in filtered) {
            if (omitOptionalVendorColumns) {
                cursor.addRow(arrayOf<Any?>(row.id.toString(), row.rawDate, row.msgBox, row.read))
            } else {
                cursor.addRow(
                    arrayOf<Any?>(
                        row.id.toString(),
                        row.rawDate,
                        row.rawDateSent,
                        row.msgBox,
                        row.read,
                        row.locked,
                        row.subscriptionId
                    )
                )
            }
        }
        return cursor
    }

    private fun queryMmsAddr(mid: String): Cursor {
        val cursor = MatrixCursor(arrayOf("address", "type", "charset"))
        for (row in mmsAddrRows.filter { it.mid == mid }) {
            cursor.addRow(arrayOf<Any?>(row.address, row.type, row.charset))
        }
        return cursor
    }

    private fun queryMmsParts(mid: String?): Cursor {
        val cursor = MatrixCursor(arrayOf("_id", "mid", "seq", "ct", "name", "fn", "cl", "text"))
        val rows = if (mid != null) mmsPartRows.filter { it.mid == mid } else mmsPartRows
        for (row in rows) {
            cursor.addRow(
                arrayOf<Any?>(
                    row.id.toString(),
                    row.mid,
                    row.seq,
                    row.contentType,
                    row.name,
                    row.fileName,
                    row.contentLocation,
                    row.text
                )
            )
        }
        return cursor
    }

    private fun queryCalls(selection: String?, args: Array<out String>?): Cursor {
        val filtered = callRows.filter { row ->
            when {
                selection.isNullOrBlank() -> true
                selection == "${CallLog.Calls.DATE} > ?" ->
                    row.date > (args?.getOrNull(0)?.toLongOrNull() ?: 0L)
                selection == "${CallLog.Calls.DATE} = ? AND ${CallLog.Calls.TYPE} = ? AND ${CallLog.Calls.DURATION} = ?" ->
                    row.date == (args?.getOrNull(0)?.toLongOrNull() ?: -1L) &&
                        row.type == (args?.getOrNull(1)?.toIntOrNull() ?: -1) &&
                        row.duration == (args?.getOrNull(2)?.toLongOrNull() ?: -1L)
                else -> true
            }
        }.sortedBy { it.date }

        val cols = if (omitOptionalVendorColumns) {
            arrayOf(
                CallLog.Calls._ID,
                CallLog.Calls.NUMBER,
                CallLog.Calls.DATE,
                CallLog.Calls.DURATION,
                CallLog.Calls.TYPE
            )
        } else {
            arrayOf(
                CallLog.Calls._ID,
                CallLog.Calls.NUMBER,
                CallLog.Calls.DATE,
                CallLog.Calls.DURATION,
                CallLog.Calls.TYPE,
                CallLog.Calls.NUMBER_PRESENTATION,
                CallLog.Calls.CACHED_NAME,
                CallLog.Calls.PHONE_ACCOUNT_ID
            )
        }

        val cursor = MatrixCursor(cols)
        for (row in filtered) {
            if (omitOptionalVendorColumns) {
                cursor.addRow(arrayOf<Any?>(row.id, row.number, row.date, row.duration, row.type))
            } else {
                cursor.addRow(
                    arrayOf<Any?>(
                        row.id,
                        row.number,
                        row.date,
                        row.duration,
                        row.type,
                        row.presentation,
                        row.cachedName,
                        row.phoneAccountId
                    )
                )
            }
        }
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? {
        insertCallCount++
        val cv = values ?: ContentValues()
        val authority = uri.authority.orEmpty()
        val segments = uri.pathSegments

        return when (authority) {
            "sms" -> {
                val id = idSeq.incrementAndGet()
                smsRows.add(
                    SmsRow(
                        id = id,
                        address = cv.getAsString(Telephony.Sms.ADDRESS),
                        date = cv.getAsLong(Telephony.Sms.DATE) ?: 0L,
                        type = cv.getAsInteger(Telephony.Sms.TYPE) ?: Telephony.Sms.MESSAGE_TYPE_INBOX,
                        body = cv.getAsString(Telephony.Sms.BODY),
                        read = cv.getAsInteger(Telephony.Sms.READ) ?: 1,
                        dateSent = cv.getAsLong(Telephony.Sms.DATE_SENT) ?: 0L,
                        locked = cv.getAsInteger(Telephony.Sms.LOCKED) ?: 0,
                        subscriptionId = cv.getAsInteger(Telephony.Sms.SUBSCRIPTION_ID) ?: -1
                    )
                )
                Uri.parse("content://sms/$id")
            }
            "mms" -> when {
                segments.isEmpty() -> {
                    val id = idSeq.incrementAndGet()
                    mmsRows.add(
                        MmsRow(
                            id = id,
                            rawDate = cv.getAsLong(Telephony.Mms.DATE) ?: 0L,
                            rawDateSent = cv.getAsLong(Telephony.Mms.DATE_SENT) ?: 0L,
                            msgBox = cv.getAsInteger(Telephony.Mms.MESSAGE_BOX) ?: Telephony.Mms.MESSAGE_BOX_INBOX,
                            read = cv.getAsInteger(Telephony.Mms.READ) ?: 1,
                            locked = cv.getAsInteger(Telephony.Mms.LOCKED) ?: 0,
                            subscriptionId = cv.getAsInteger(Telephony.Mms.SUBSCRIPTION_ID) ?: -1,
                            threadId = cv.getAsLong(Telephony.Mms.THREAD_ID) ?: 1L
                        )
                    )
                    Uri.parse("content://mms/$id")
                }
                segments.size == 2 && segments[1] == "addr" -> {
                    val mid = segments[0]
                    val id = idSeq.incrementAndGet()
                    mmsAddrRows.add(
                        MmsAddrRow(
                            id = id,
                            mid = mid,
                            address = cv.getAsString(Telephony.Mms.Addr.ADDRESS),
                            type = cv.getAsInteger(Telephony.Mms.Addr.TYPE) ?: 137,
                            charset = cv.getAsInteger(Telephony.Mms.Addr.CHARSET) ?: 106
                        )
                    )
                    Uri.parse("content://mms/$mid/addr/$id")
                }
                (segments.size == 2 && segments[1] == "part") || (segments.size == 1 && segments[0] == "part") -> {
                    val mid = if (segments.size == 2) segments[0] else cv.getAsString("mid").orEmpty()
                    val id = idSeq.incrementAndGet()
                    val partId = id.toString()
                    val textVal = cv.getAsString(Telephony.Mms.Part.TEXT)
                    mmsPartRows.add(
                        MmsPartRow(
                            id = id,
                            mid = mid,
                            seq = cv.getAsInteger(Telephony.Mms.Part.SEQ) ?: 0,
                            contentType = cv.getAsString(Telephony.Mms.Part.CONTENT_TYPE),
                            name = cv.getAsString(Telephony.Mms.Part.NAME),
                            fileName = cv.getAsString(Telephony.Mms.Part.FILENAME),
                            contentLocation = cv.getAsString(Telephony.Mms.Part.CONTENT_LOCATION),
                            text = textVal
                        )
                    )
                    val backing = File(blobStorageDir, "part_$partId.bin")
                    if (textVal != null) {
                        backing.writeBytes(textVal.toByteArray(StandardCharsets.UTF_8))
                    } else {
                        backing.writeBytes(ByteArray(0))
                    }
                    partFiles[partId] = backing
                    bindPartStreams(partId)
                    Uri.parse("content://mms/part/$partId")
                }
                else -> null
            }
            "call_log" -> {
                val id = idSeq.incrementAndGet()
                callRows.add(
                    CallRow(
                        id = id,
                        number = cv.getAsString(CallLog.Calls.NUMBER),
                        date = cv.getAsLong(CallLog.Calls.DATE) ?: 0L,
                        duration = cv.getAsLong(CallLog.Calls.DURATION) ?: 0L,
                        type = cv.getAsInteger(CallLog.Calls.TYPE) ?: CallLog.Calls.INCOMING_TYPE,
                        presentation = cv.getAsInteger(CallLog.Calls.NUMBER_PRESENTATION) ?: 1,
                        cachedName = cv.getAsString(CallLog.Calls.CACHED_NAME)
                    )
                )
                Uri.parse("content://call_log/calls/$id")
            }
            else -> null
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val partId = uri.lastPathSegment
            ?: throw FileNotFoundException("Missing MMS part segment in $uri")
        if (partId in brokenPartIds) {
            throw FileNotFoundException("Simulated unreadable MMS part $partId")
        }
        val backing = partFiles.getOrPut(partId) {
            File(blobStorageDir, "part_$partId.bin").apply {
                parentFile?.mkdirs()
                if (!exists()) writeBytes(ByteArray(0))
            }
        }
        return ParcelFileDescriptor.open(backing, ParcelFileDescriptor.parseMode(mode))
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        deleteCallCount++
        deletedUris.add(uri)
        return 0
    }

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int {
        updateCallCount++
        return 0
    }

    override fun getType(uri: Uri): String? = null

    companion object {
        fun install(
            blobStorageDir: File,
            context: Context = ApplicationProvider.getApplicationContext()
        ): FakeHandsetTelephonyProvider {
            val provider = FakeHandsetTelephonyProvider(context, blobStorageDir)
            provider.attachInfo(
                context,
                ProviderInfo().apply {
                    authority = "sms;mms;mms-sms;call_log"
                    exported = true
                }
            )
            ShadowContentResolver.registerProviderInternal("sms", provider)
            ShadowContentResolver.registerProviderInternal("mms", provider)
            ShadowContentResolver.registerProviderInternal("mms-sms", provider)
            ShadowContentResolver.registerProviderInternal("call_log", provider)
            return provider
        }
    }
}
