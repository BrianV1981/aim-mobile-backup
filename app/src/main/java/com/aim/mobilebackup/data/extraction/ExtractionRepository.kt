package com.aim.mobilebackup.data.extraction

import com.aim.mobilebackup.data.model.CallLogEntry
import com.aim.mobilebackup.data.model.MmsMessage
import com.aim.mobilebackup.data.model.SmsMessage
import kotlinx.coroutines.flow.Flow

class ExtractionRepository(
    private val smsEngine: SmsExtractionEngine,
    private val mmsEngine: MmsExtractionEngine,
    private val callLogEngine: CallLogExtractionEngine
) {
    fun extractSmsDelta(sinceTimestampMs: Long = 0L): Flow<SmsMessage> =
        smsEngine.extractSms(sinceTimestampMs)

    fun extractMmsDelta(sinceTimestampSec: Long = 0L): Flow<MmsMessage> =
        mmsEngine.extractMms(sinceTimestampSec)

    fun extractCallLogsDelta(sinceTimestampMs: Long = 0L): Flow<CallLogEntry> =
        callLogEngine.extractCallLogs(sinceTimestampMs)

    fun getSmsCount(sinceTimestampMs: Long = 0L): Int = smsEngine.getCount(sinceTimestampMs)

    fun getMmsCount(sinceTimestampSec: Long = 0L): Int = mmsEngine.getCount(sinceTimestampSec)

    fun getCallLogCount(sinceTimestampMs: Long = 0L): Int = callLogEngine.getCount(sinceTimestampMs)
}
