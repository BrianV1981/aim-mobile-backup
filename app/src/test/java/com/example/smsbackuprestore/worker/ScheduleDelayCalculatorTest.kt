package com.example.smsbackuprestore.worker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class ScheduleDelayCalculatorTest {

    @Test
    fun parseTimeHhMm_validatesStrict24HourBounds() {
        assertEquals(8 to 5, ScheduleDelayCalculator.parseTimeHhMm("8:05"))
        assertEquals(22 to 30, ScheduleDelayCalculator.parseTimeHhMm("22:30"))
        assertEquals(0 to 0, ScheduleDelayCalculator.parseTimeHhMm("00:00"))
        assertEquals(23 to 59, ScheduleDelayCalculator.parseTimeHhMm("23:59"))

        assertNull(ScheduleDelayCalculator.parseTimeHhMm(""))
        assertNull(ScheduleDelayCalculator.parseTimeHhMm("24:00"))
        assertNull(ScheduleDelayCalculator.parseTimeHhMm("12:60"))
        assertNull(ScheduleDelayCalculator.parseTimeHhMm("abc"))
        assertNull(ScheduleDelayCalculator.parseTimeHhMm("12:5"))
    }

    @Test
    fun computeInitialDelayMs_schedulesSameDayWhenFuture_orNextDayWhenPast() {
        val utc = TimeZone.getTimeZone("UTC")
        val now = Calendar.getInstance(utc).apply {
            set(2026, Calendar.DECEMBER, 26, 14, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        // 16:30 today -> 2.5 hours = 9,000,000 ms
        val futureDelay = ScheduleDelayCalculator.computeInitialDelayMs("16:30", now, utc)
        assertEquals(150L * 60L * 1000L, futureDelay)

        // 10:00 already passed today -> 20 hours until tomorrow 10:00
        val pastDelay = ScheduleDelayCalculator.computeInitialDelayMs("10:00", now, utc)
        assertEquals(20L * 60L * 60L * 1000L, pastDelay)

        // Exact current minute -> schedules next day (24 hours)
        val exactDelay = ScheduleDelayCalculator.computeInitialDelayMs("14:00", now, utc)
        assertEquals(24L * 60L * 60L * 1000L, exactDelay)

        // Blank or invalid -> 0 ms
        assertEquals(0L, ScheduleDelayCalculator.computeInitialDelayMs("", now, utc))
        assertEquals(0L, ScheduleDelayCalculator.computeInitialDelayMs("99:99", now, utc))
    }

    @Test
    fun normalizeAndFormatIntervalLabel_handlesCustomIntervals() {
        assertEquals(15L, ScheduleDelayCalculator.normalizeIntervalMinutes(5L))
        assertEquals(15L, ScheduleDelayCalculator.normalizeIntervalMinutes(15L))
        assertEquals(10_080L, ScheduleDelayCalculator.normalizeIntervalMinutes(99_999L))

        assertEquals("15m", ScheduleDelayCalculator.formatIntervalLabel(15L))
        assertEquals("45m", ScheduleDelayCalculator.formatIntervalLabel(45L))
        assertEquals("1h", ScheduleDelayCalculator.formatIntervalLabel(60L))
        assertEquals("1h 30m", ScheduleDelayCalculator.formatIntervalLabel(90L))
        assertEquals("24h", ScheduleDelayCalculator.formatIntervalLabel(1440L))
    }
}
