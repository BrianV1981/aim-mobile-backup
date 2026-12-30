package com.aim.mobilebackup.data.extraction

import android.content.ContentResolver
import android.database.Cursor
import android.provider.CallLog
import com.aim.mobilebackup.data.model.CallLogEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

class CallLogExtractionEngine(private val contentResolver: ContentResolver) {

    fun getCount(sinceTimestampMs: Long = 0L): Int {
        val sql = WatermarkQueryBuilder.buildMillisecondSelection(CallLog.Calls.DATE, sinceTimestampMs)
        var count = 0
        val cursor: Cursor? = contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls._ID),
            sql.selection,
            sql.selectionArgs,
            null
        )
        cursor?.use { count = it.count }
        return count
    }

    /**
     * Streams Call Log entries newer than [sinceTimestampMs] (strictly read-only).
     */
    fun extractCallLogs(sinceTimestampMs: Long = 0L): Flow<CallLogEntry> = flow {
        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION,
            CallLog.Calls.TYPE,
            CallLog.Calls.NUMBER_PRESENTATION,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.PHONE_ACCOUNT_ID
        )

        val sql = WatermarkQueryBuilder.buildMillisecondSelection(CallLog.Calls.DATE, sinceTimestampMs)

        val cursor: Cursor? = contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            projection,
            sql.selection,
            sql.selectionArgs,
            "${CallLog.Calls.DATE} ASC"
        )

        cursor?.use { c ->
            val numberIdx = c.getColumnIndexOrThrow(CallLog.Calls.NUMBER)
            val dateIdx = c.getColumnIndexOrThrow(CallLog.Calls.DATE)
            val durationIdx = c.getColumnIndexOrThrow(CallLog.Calls.DURATION)
            val typeIdx = c.getColumnIndexOrThrow(CallLog.Calls.TYPE)
            val presentationIdx = c.getColumnIndex(CallLog.Calls.NUMBER_PRESENTATION)
            val nameIdx = c.getColumnIndex(CallLog.Calls.CACHED_NAME)
            val subIdIdx = c.getColumnIndex("subscription_id")
            val phoneAccountIdIdx = c.getColumnIndex(CallLog.Calls.PHONE_ACCOUNT_ID)

            while (c.moveToNext()) {
                val number = c.getString(numberIdx) ?: ""
                val date = c.getLong(dateIdx)
                val duration = c.getLong(durationIdx)
                val type = c.getInt(typeIdx)
                val presentation = if (presentationIdx != -1) c.getInt(presentationIdx) else 1
                val name = if (nameIdx != -1) c.getString(nameIdx) else null

                val subId = runCatching {
                    val raw = when {
                        subIdIdx != -1 -> c.getString(subIdIdx)
                        phoneAccountIdIdx != -1 -> c.getString(phoneAccountIdIdx)
                        else -> null
                    }
                    raw?.trim()?.toIntOrNull() ?: -1
                }.getOrDefault(-1)

                emit(
                    CallLogEntry(
                        number = number,
                        date = date,
                        duration = duration,
                        type = type,
                        presentation = presentation,
                        subscriptionId = subId,
                        contactName = name
                    )
                )
            }
        }
    }.flowOn(Dispatchers.IO)
}
