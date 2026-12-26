package com.example.smsbackuprestore.data.extraction

import android.content.ContentResolver
import android.database.Cursor
import android.provider.Telephony
import com.example.smsbackuprestore.data.model.SmsMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

class SmsExtractionEngine(private val contentResolver: ContentResolver) {

    fun getCount(sinceTimestampMs: Long = 0L): Int {
        val sql = WatermarkQueryBuilder.buildMillisecondSelection(Telephony.Sms.DATE, sinceTimestampMs)
        var count = 0
        val cursor: Cursor? = contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms._ID),
            sql.selection,
            sql.selectionArgs,
            null
        )
        cursor?.use { count = it.count }
        return count
    }

    /**
     * Streams SMS messages newer than [sinceTimestampMs] (strictly read-only).
     */
    fun extractSms(sinceTimestampMs: Long = 0L): Flow<SmsMessage> = flow {
        val projection = arrayOf(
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

        val sql = WatermarkQueryBuilder.buildMillisecondSelection(Telephony.Sms.DATE, sinceTimestampMs)

        val cursor: Cursor? = contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            projection,
            sql.selection,
            sql.selectionArgs,
            "${Telephony.Sms.DATE} ASC"
        )

        cursor?.use { c ->
            val addressIdx = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val dateIdx = c.getColumnIndexOrThrow(Telephony.Sms.DATE)
            val typeIdx = c.getColumnIndexOrThrow(Telephony.Sms.TYPE)
            val bodyIdx = c.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val readIdx = c.getColumnIndexOrThrow(Telephony.Sms.READ)
            val dateSentIdx = c.getColumnIndex(Telephony.Sms.DATE_SENT)
            val lockedIdx = c.getColumnIndex(Telephony.Sms.LOCKED)
            val subIdIdx = c.getColumnIndex(Telephony.Sms.SUBSCRIPTION_ID)

            while (c.moveToNext()) {
                val address = c.getString(addressIdx) ?: ""
                val date = c.getLong(dateIdx)
                val type = c.getInt(typeIdx)
                val body = c.getString(bodyIdx) ?: ""
                val read = c.getInt(readIdx)
                val dateSent = if (dateSentIdx != -1) c.getLong(dateSentIdx) else 0L
                val locked = if (lockedIdx != -1) c.getInt(lockedIdx) else 0
                val subId = if (subIdIdx != -1) c.getInt(subIdIdx) else -1

                emit(
                    SmsMessage(
                        address = address,
                        date = date,
                        type = type,
                        body = body,
                        read = read,
                        dateSent = dateSent,
                        locked = locked,
                        subscriptionId = subId,
                        contactName = null
                    )
                )
            }
        }
    }.flowOn(Dispatchers.IO)
}
