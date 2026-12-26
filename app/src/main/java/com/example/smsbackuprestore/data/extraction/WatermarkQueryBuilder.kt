package com.example.smsbackuprestore.data.extraction

data class SqlSelection(
    val selection: String?,
    val selectionArgs: Array<String>?
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SqlSelection) return false
        if (selection != other.selection) return false
        if (selectionArgs != null) {
            if (other.selectionArgs == null) return false
            if (!selectionArgs.contentEquals(other.selectionArgs)) return false
        } else if (other.selectionArgs != null) return false
        return true
    }

    override fun hashCode(): Int {
        var result = selection?.hashCode() ?: 0
        result = 31 * result + (selectionArgs?.contentHashCode() ?: 0)
        return result
    }
}

/**
 * Pure-JVM watermark window and SQL predicate builder.
 * Handles the -5 minute self-healing overlap buffer and the Android Telephony.Mms.DATE
 * seconds (10-digit) vs milliseconds (13-digit) scale discrepancy.
 */
object WatermarkQueryBuilder {
    const val OVERLAP_BUFFER_MS: Long = 300_000L // 5 minutes
    const val OVERLAP_BUFFER_SEC: Long = 300L    // 5 minutes
    const val MMS_SECONDS_THRESHOLD: Long = 10_000_000_000L

    fun computeSmsSinceMs(lastSmsWatermarkMs: Long): Long {
        if (lastSmsWatermarkMs <= 0L) return 0L
        return maxOf(0L, lastSmsWatermarkMs - OVERLAP_BUFFER_MS)
    }

    fun computeCallSinceMs(lastCallWatermarkMs: Long): Long {
        if (lastCallWatermarkMs <= 0L) return 0L
        return maxOf(0L, lastCallWatermarkMs - OVERLAP_BUFFER_MS)
    }

    fun computeMmsSinceSec(lastMmsWatermarkSec: Long): Long {
        if (lastMmsWatermarkSec <= 0L) return 0L
        return maxOf(0L, lastMmsWatermarkSec - OVERLAP_BUFFER_SEC)
    }

    fun buildMillisecondSelection(dateColumn: String, sinceMs: Long): SqlSelection {
        if (sinceMs <= 0L) return SqlSelection(null, null)
        return SqlSelection(
            selection = "$dateColumn > ?",
            selectionArgs = arrayOf(sinceMs.toString())
        )
    }

    /**
     * Dual-scale SQLite predicate for content://mms where AOSP stores seconds (10-digit)
     * while some OEM providers store milliseconds (13-digit).
     */
    fun buildMmsSelection(dateColumn: String, sinceSec: Long): SqlSelection {
        if (sinceSec <= 0L) return SqlSelection(null, null)
        val sinceMs = sinceSec * 1000L
        return SqlSelection(
            selection = "(($dateColumn < $MMS_SECONDS_THRESHOLD AND $dateColumn > ?) OR ($dateColumn >= $MMS_SECONDS_THRESHOLD AND $dateColumn > ?))",
            selectionArgs = arrayOf(sinceSec.toString(), sinceMs.toString())
        )
    }

    fun normalizeMmsDateToMs(rawDate: Long): Long {
        if (rawDate <= 0L) return 0L
        return if (rawDate < MMS_SECONDS_THRESHOLD) rawDate * 1000L else rawDate
    }

    fun normalizeMmsDateToSec(rawDate: Long): Long {
        if (rawDate <= 0L) return 0L
        return if (rawDate >= MMS_SECONDS_THRESHOLD) rawDate / 1000L else rawDate
    }
}
