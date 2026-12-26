package com.example.smsbackuprestore.worker

import com.example.smsbackuprestore.data.model.DeltaSyncConfig
import java.util.Calendar
import java.util.TimeZone

/**
 * Pure-JVM helpers for custom periodic sync intervals, optional daily clock-time alignment
 * (WorkManager initialDelay), and human-readable interval formatting.
 */
object ScheduleDelayCalculator {
    private val HH_MM_REGEX = Regex("^(\\d{1,2}):(\\d{2})$")

    fun parseTimeHhMm(raw: String): Pair<Int, Int>? {
        val match = HH_MM_REGEX.matchEntire(raw.trim()) ?: return null
        val hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour to minute
    }

    fun normalizeIntervalMinutes(rawMinutes: Long): Long {
        return rawMinutes.coerceIn(
            DeltaSyncConfig.MIN_SYNC_INTERVAL_MINUTES,
            DeltaSyncConfig.MAX_SYNC_INTERVAL_MINUTES
        )
    }

    /**
     * Computes milliseconds until the next occurrence of preferredTimeHhMm (24-hour local clock).
     * Returns 0L if blank or invalid.
     */
    fun computeInitialDelayMs(
        preferredTimeHhMm: String,
        nowEpochMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        val (targetHour, targetMinute) = parseTimeHhMm(preferredTimeHhMm) ?: return 0L
        val target = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowEpochMs
            set(Calendar.HOUR_OF_DAY, targetHour)
            set(Calendar.MINUTE, targetMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (target.timeInMillis <= nowEpochMs) {
            target.add(Calendar.DAY_OF_YEAR, 1)
        }
        return (target.timeInMillis - nowEpochMs).coerceAtLeast(0L)
    }

    fun formatIntervalLabel(intervalMinutes: Long): String {
        val mins = normalizeIntervalMinutes(intervalMinutes)
        if (mins < 60L) return "${mins}m"
        val hours = mins / 60L
        val remMins = mins % 60L
        return if (remMins == 0L) "${hours}h" else "${hours}h ${remMins}m"
    }
}
