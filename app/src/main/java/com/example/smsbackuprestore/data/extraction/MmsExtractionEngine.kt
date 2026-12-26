package com.example.smsbackuprestore.data.extraction

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.provider.Telephony
import com.example.smsbackuprestore.data.model.MmsMessage
import com.example.smsbackuprestore.data.model.MmsPart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

class MmsExtractionEngine(private val contentResolver: ContentResolver) {

    fun getCount(sinceTimestampSec: Long = 0L): Int {
        val sql = WatermarkQueryBuilder.buildMmsSelection(Telephony.Mms.DATE, sinceTimestampSec)
        var count = 0
        val cursor: Cursor? = contentResolver.query(
            Telephony.Mms.CONTENT_URI,
            arrayOf(Telephony.Mms._ID),
            sql.selection,
            sql.selectionArgs,
            null
        )
        cursor?.use { count = it.count }
        return count
    }

    /**
     * Streams MMS messages newer than [sinceTimestampSec] using a dual-scale SQLite predicate
     * to handle both AOSP seconds (10-digit) and vendor millisecond (13-digit) rows.
     */
    fun extractMms(sinceTimestampSec: Long = 0L): Flow<MmsMessage> = flow {
        val projection = arrayOf(
            Telephony.Mms._ID,
            Telephony.Mms.DATE,
            Telephony.Mms.DATE_SENT,
            Telephony.Mms.MESSAGE_BOX,
            Telephony.Mms.READ,
            Telephony.Mms.LOCKED,
            Telephony.Mms.SUBSCRIPTION_ID
        )

        val sql = WatermarkQueryBuilder.buildMmsSelection(Telephony.Mms.DATE, sinceTimestampSec)

        val cursor: Cursor? = contentResolver.query(
            Telephony.Mms.CONTENT_URI,
            projection,
            sql.selection,
            sql.selectionArgs,
            "${Telephony.Mms.DATE} ASC"
        )

        cursor?.use { c ->
            val idIdx = c.getColumnIndexOrThrow(Telephony.Mms._ID)
            val dateIdx = c.getColumnIndexOrThrow(Telephony.Mms.DATE)
            val dateSentIdx = c.getColumnIndex(Telephony.Mms.DATE_SENT)
            val msgBoxIdx = c.getColumnIndexOrThrow(Telephony.Mms.MESSAGE_BOX)
            val readIdx = c.getColumnIndexOrThrow(Telephony.Mms.READ)
            val lockedIdx = c.getColumnIndex(Telephony.Mms.LOCKED)
            val subIdIdx = c.getColumnIndex(Telephony.Mms.SUBSCRIPTION_ID)

            while (c.moveToNext()) {
                val mmsId = c.getString(idIdx)
                val rawDate = c.getLong(dateIdx)
                val normalizedDateMs = WatermarkQueryBuilder.normalizeMmsDateToMs(rawDate)

                val rawDateSent = if (dateSentIdx != -1) c.getLong(dateSentIdx) else 0L
                val normalizedDateSentMs = WatermarkQueryBuilder.normalizeMmsDateToMs(rawDateSent)

                val msgBox = c.getInt(msgBoxIdx)
                val read = c.getInt(readIdx)
                val locked = if (lockedIdx != -1) c.getInt(lockedIdx) else 0
                val subId = if (subIdIdx != -1) c.getInt(subIdIdx) else -1

                val address = getMmsAddress(mmsId)
                val parts = getMmsParts(mmsId)
                val textBody = parts.firstOrNull { it.contentType == "text/plain" }?.text

                emit(
                    MmsMessage(
                        mmsId = mmsId,
                        address = address,
                        date = normalizedDateMs,
                        msgBox = msgBox,
                        read = read,
                        dateSent = normalizedDateSentMs,
                        locked = locked,
                        subscriptionId = subId,
                        textBody = textBody,
                        parts = parts
                    )
                )
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun getMmsAddress(mmsId: String): String {
        val uri = Uri.parse("content://mms/$mmsId/addr")
        val projection = arrayOf("address", "type")
        var address = "Unknown"

        contentResolver.query(uri, projection, null, null, null)?.use { c ->
            val addrIdx = c.getColumnIndexOrThrow("address")
            val addresses = mutableListOf<String>()
            while (c.moveToNext()) {
                val addr = c.getString(addrIdx)
                if (!addr.isNullOrBlank() && addr != "insert-address-token") {
                    addresses.add(addr)
                }
            }
            if (addresses.isNotEmpty()) {
                address = addresses.distinct().joinToString("~")
            }
        }
        return address
    }

    private fun getMmsParts(mmsId: String): List<MmsPart> {
        val uri = Uri.parse("content://mms/part")
        val selection = "mid = ?"
        val selectionArgs = arrayOf(mmsId)
        val parts = mutableListOf<MmsPart>()

        contentResolver.query(uri, null, selection, selectionArgs, null)?.use { c ->
            val partIdIdx = c.getColumnIndexOrThrow("_id")
            val ctIdx = c.getColumnIndexOrThrow("ct")
            val nameIdx = c.getColumnIndex("name")
            val clIdx = c.getColumnIndex("cl")
            val textIdx = c.getColumnIndex("text")

            while (c.moveToNext()) {
                val partId = c.getString(partIdIdx)
                val contentType = c.getString(ctIdx) ?: ""
                val rawName = if (nameIdx != -1) c.getString(nameIdx) else null
                val contentLoc = if (clIdx != -1) c.getString(clIdx) else null
                val name = rawName?.takeIf { it.isNotBlank() && it != "null" }
                    ?: contentLoc?.takeIf { it.isNotBlank() && it != "null" }
                var text: String? = null

                if (contentType == "text/plain") {
                    text = if (textIdx != -1) c.getString(textIdx) else null
                    if (text == null) {
                        text = readTextPart(partId)
                    }
                }

                val dataUri = "content://mms/part/$partId"
                parts.add(
                    MmsPart(
                        partId = partId,
                        contentType = contentType,
                        name = name,
                        text = text,
                        dataUri = dataUri
                    )
                )
            }
        }
        return parts
    }

    private fun readTextPart(partId: String): String? {
        val partUri = Uri.parse("content://mms/part/$partId")
        return try {
            contentResolver.openInputStream(partUri)?.use { inputStream ->
                inputStream.bufferedReader().use { it.readText() }
            }
        } catch (_: Exception) {
            null
        }
    }
}
