package com.hermes.agent.work

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class NextRunAlignerTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int) =
        ZonedDateTime.of(y, m, d, h, min, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun `a daily job that ran at 14 00 is next due at the following 08 00`() {
        val next = NextRunAligner.nextDailyAt(LocalTime.of(8, 0), at(2026, 12, 24, 14, 0), zone)
        assertEquals(at(2026, 12, 25, 8, 0), next)
    }

    @Test
    fun `a daily job that ran just before its hour is due later today`() {
        val next = NextRunAligner.nextDailyAt(LocalTime.of(8, 0), at(2026, 12, 25, 7, 59), zone)
        assertEquals(at(2026, 12, 25, 8, 0), next)
    }

    @Test
    fun `a weekly Monday 21 00 job that ran late on Tuesday is next due the following Monday`() {
        // 2026-12-22 is a Tuesday; the next Monday is 2026-12-28.
        val next = NextRunAligner.nextCronAt("0 21 * * 1", at(2026, 12, 22, 3, 0), zone)
        assertEquals(at(2026, 12, 28, 21, 0), next)
    }

    @Test
    fun `an expression that cannot be read is not aligned`() {
        assertNull(NextRunAligner.nextCronAt("every tuesday", at(2026, 12, 22, 3, 0), zone))
    }
}
