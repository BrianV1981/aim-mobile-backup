package com.example.smsbackuprestore.data.extraction

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatermarkQueryBuilderTest {

    @Test
    fun zeroWatermark_returnsZeroSinceAndNullSqlSelection() {
        assertEquals(0L, WatermarkQueryBuilder.computeSmsSinceMs(0L))
        assertEquals(0L, WatermarkQueryBuilder.computeCallSinceMs(0L))
        assertEquals(0L, WatermarkQueryBuilder.computeMmsSinceSec(0L))

        val smsSql = WatermarkQueryBuilder.buildMillisecondSelection("date", 0L)
        assertNull(smsSql.selection)
        assertNull(smsSql.selectionArgs)

        val mmsSql = WatermarkQueryBuilder.buildMmsSelection("date", 0L)
        assertNull(mmsSql.selection)
        assertNull(mmsSql.selectionArgs)
    }

    @Test
    fun overlapBuffer_subtractsFiveMinutesAndNeverGoesNegative() {
        assertEquals(1_766_750_100_000L, WatermarkQueryBuilder.computeSmsSinceMs(1_766_750_400_000L))
        assertEquals(1_766_749_500_000L, WatermarkQueryBuilder.computeCallSinceMs(1_766_749_800_000L))
        assertEquals(1_766_750_090L, WatermarkQueryBuilder.computeMmsSinceSec(1_766_750_390L))

        // Clamped at 0 when watermark < 5 min
        assertEquals(0L, WatermarkQueryBuilder.computeSmsSinceMs(120_000L))
        assertEquals(0L, WatermarkQueryBuilder.computeMmsSinceSec(120L))
    }

    @Test
    fun mmsDualScaleSelection_handlesBothSecondsAndMilliseconds() {
        val sinceSec = 1_766_750_090L
        val sql = WatermarkQueryBuilder.buildMmsSelection("date", sinceSec)

        val selection = sql.selection!!
        assertTrue(selection.contains("date < 10000000000 AND date > ?"))
        assertTrue(selection.contains("date >= 10000000000 AND date > ?"))
        assertArrayEquals(
            arrayOf("1766750090", "1766750090000"),
            sql.selectionArgs
        )
    }

    @Test
    fun mmsDateNormalization_convertsSecondsAndPreservesMilliseconds() {
        assertEquals(1_766_750_390_000L, WatermarkQueryBuilder.normalizeMmsDateToMs(1_766_750_390L))
        assertEquals(1_766_750_390_000L, WatermarkQueryBuilder.normalizeMmsDateToMs(1_766_750_390_000L))

        assertEquals(1_766_750_390L, WatermarkQueryBuilder.normalizeMmsDateToSec(1_766_750_390L))
        assertEquals(1_766_750_390L, WatermarkQueryBuilder.normalizeMmsDateToSec(1_766_750_390_000L))
    }
}
