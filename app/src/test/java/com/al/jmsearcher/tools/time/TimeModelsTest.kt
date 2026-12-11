package com.al.jmsearcher.tools.time

import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeModelsTest {

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")
    private val shanghai: TimeZone = TimeZone.getTimeZone("GMT+08:00")

    /* ------------------------------------------------------------ 时间戳 */

    @Test
    fun tenDigitsAreSeconds() {
        val parsed = parseTimestamp("1700000000").getOrThrow()

        assertEquals(TimestampUnit.SECONDS, parsed.unit)
        assertEquals(1_700_000_000_000L, parsed.millis)
    }

    @Test
    fun thirteenDigitsAreMillis() {
        val parsed = parseTimestamp("1700000000123").getOrThrow()

        assertEquals(TimestampUnit.MILLIS, parsed.unit)
        assertEquals(1_700_000_000_123L, parsed.millis)
    }

    @Test
    fun sixteenDigitsAreMicros() {
        val parsed = parseTimestamp("1700000000123456").getOrThrow()

        assertEquals(TimestampUnit.MICROS, parsed.unit)
        assertEquals(1_700_000_000_123L, parsed.millis)
    }

    @Test
    fun nineteenDigitsAreNanos() {
        val parsed = parseTimestamp("1700000000123456789").getOrThrow()

        assertEquals(TimestampUnit.NANOS, parsed.unit)
        assertEquals(1_700_000_000_123L, parsed.millis)
    }

    @Test
    fun decimalIsSecondsWithFraction() {
        val parsed = parseTimestamp("1700000000.5").getOrThrow()

        assertTrue(parsed.isDecimal)
        assertEquals(1_700_000_000_500L, parsed.millis)
    }

    @Test
    fun separatorsAreIgnored() {
        val parsed = parseTimestamp(" 1_700,000 000 ").getOrThrow()

        assertEquals(TimestampUnit.SECONDS, parsed.unit)
        assertEquals(1_700_000_000_000L, parsed.millis)
    }

    @Test
    fun negativeTimestampGoesBeforeEpoch() {
        val parsed = parseTimestamp("-86400").getOrThrow()

        assertEquals(-86_400_000L, parsed.millis)
    }

    @Test
    fun rejectsNonDigits() {
        assertTrue(parseTimestamp("1700000000abc").isFailure)
        assertTrue(parseTimestamp("").isFailure)
        assertTrue(parseTimestamp("17000000001234567890").isFailure)
    }

    /* -------------------------------------------------------------- 展示 */

    @Test
    fun clockViewFormatsEpochInUtc() {
        val view = clockView(0L, now = 0L, zone = utc)

        assertEquals("1970-01-01 00:00:00", view.localDateTime)
        assertEquals("1970-01-01 00:00:00", view.utcDateTime)
        assertEquals("1970-01-01T00:00:00+00:00", view.isoDateTime)
        assertEquals("星期四", view.weekday)
        assertEquals(0L, view.seconds)
    }

    @Test
    fun clockViewHonoursZoneOffset() {
        val view = clockView(0L, now = 0L, zone = shanghai)

        assertEquals("1970-01-01 08:00:00", view.localDateTime)
        assertEquals("1970-01-01T08:00:00+08:00", view.isoDateTime)
        assertEquals("1970-01-01 00:00:00", view.utcDateTime)
        assertTrue(view.zoneLabel.contains("GMT+08:00"))
    }

    @Test
    fun relativeTextCoversBothDirections() {
        val now = 1_700_000_000_000L

        assertEquals("3 小时后", relativeText(now + 3 * 3_600_000L, now))
        assertEquals("1 分钟前", relativeText(now - 90_000L, now))
        assertEquals("2 天前", relativeText(now - 2 * 86_400_000L, now))
        assertEquals("就是现在", relativeText(now + 300L, now))
    }

    /* -------------------------------------------------------------- 日期 */

    @Test
    fun parsesPlainDateTime() {
        assertEquals(0L, parseDateTime("1970-01-01 00:00:00", utc).getOrThrow())
        assertEquals(3_600_000L, parseDateTime("1970-01-01 01:00", utc).getOrThrow())
    }

    @Test
    fun parsesDateOnlyAsMidnight() {
        assertEquals(0L, parseDateTime("1970-01-01", utc).getOrThrow())
    }

    @Test
    fun parsesSlashAndChineseDate() {
        val slashed = parseDateTime("2026/12/11 16:41", utc).getOrThrow()
        val chinese = parseDateTime("2026年12月11日 16:41", utc).getOrThrow()

        assertEquals(slashed, chinese)
    }

    @Test
    fun parsesIsoWithOffset() {
        val withOffset = parseDateTime("2026-12-11T16:41:59+08:00", utc).getOrThrow()
        val inUtc = parseDateTime("2026-12-11 08:41:59", utc).getOrThrow()

        assertEquals(inUtc, withOffset)
    }

    @Test
    fun parsesIsoWithZulu() {
        assertEquals(
            parseDateTime("2026-12-11 08:41:59", utc).getOrThrow(),
            parseDateTime("2026-12-11T08:41:59Z", utc).getOrThrow(),
        )
    }

    @Test
    fun rejectsUnknownDateFormats() {
        assertTrue(parseDateTime("下午四点", utc).isFailure)
        assertTrue(parseDateTime("", utc).isFailure)
        assertTrue(parseDateTime("2026-13-45", utc).isFailure)
    }

    /* -------------------------------------------------------------- 间隔 */

    @Test
    fun dateSpanCountsCalendarDays() {
        val from = parseDateTime("2026-01-01", utc).getOrThrow()
        val to = parseDateTime("2026-01-08", utc).getOrThrow()
        val span = dateSpan(from, to, utc)

        assertEquals(7L, span.days)
        assertEquals(8L, span.inclusiveDays)
        assertEquals(1L, span.weeks)
        assertEquals(0L, span.remainderDays)
        // 2026-01-01 是周四：周四~周四共 6 个工作日
        assertEquals(6L, span.weekdays)
    }

    @Test
    fun dateSpanSameDayIsZero() {
        val day = parseDateTime("2026-12-11", utc).getOrThrow()
        val span = dateSpan(day, day, utc)

        assertEquals(0L, span.days)
        assertEquals(1L, span.inclusiveDays)
        assertEquals(0L, span.weeks)
    }

    @Test
    fun dateSpanKeepsDirection() {
        val from = parseDateTime("2026-01-08", utc).getOrThrow()
        val to = parseDateTime("2026-01-01", utc).getOrThrow()
        val span = dateSpan(from, to, utc)

        assertEquals(-7L, span.days)
        assertEquals(7L, span.absDays)
        assertTrue(span.isReverse)
    }

    @Test
    fun dayIndexIsStableAcrossZoneBoundary() {
        // 同一时刻在 UTC 与 GMT+08:00 下可能落在不同自然日
        val millis = parseDateTime("2026-12-11T17:30:00Z", utc).getOrThrow()

        assertEquals(0L, dayIndex(millis, utc) - dayIndex(millis, utc))
        assertEquals(1L, dayIndex(millis, shanghai) - dayIndex(millis, utc))
    }

    @Test
    fun weekdayCountSkippedForHugeRanges() {
        val from = parseDateTime("1900-01-01", utc).getOrThrow()
        val to = parseDateTime("2100-01-01", utc).getOrThrow()

        assertEquals(-1L, dateSpan(from, to, utc).weekdays)
    }

    @Test
    fun parseResultKeepsDigitCount() {
        val parsed = parseTimestamp("1700000000").getOrThrow()

        assertEquals(10, parsed.digits)
        assertNotNull(parsed)
        assertNull(parseTimestamp("abc").getOrNull())
    }

    /* -------------------------------------------------------- 选择器换算 */

    @Test
    fun dayStartIsPickersUtcMidnight() {
        val millis = parseDateTime("2026-12-11 16:41:59", utc).getOrThrow()

        // DatePicker 的 selectedDateMillis 是「所选日期的 UTC 零点」
        assertEquals(parseDateTime("2026-12-11", utc).getOrThrow(), dayStartUtcMillis(millis, utc))
        assertEquals("2026-12-11", dateTextOfUtcMillis(dayStartUtcMillis(millis, utc)))
    }

    @Test
    fun dayStartHandlesZoneOffset() {
        // 上海时间 12-11 08:00 仍是本地 12-11，不能因为 UTC 是 12-11 00:00 就错位
        val millis = parseDateTime("2026-12-11 08:00:00", shanghai).getOrThrow()
        val start = dayStartUtcMillis(millis, shanghai)

        assertEquals("2026-12-11", dateTextOfUtcMillis(start))
        assertEquals("2026-12-12", dateTextOfUtcMillis(dayStartUtcMillis(millis + 86_400_000L, shanghai)))
    }

    @Test
    fun splitsDateAndTimeParts() {
        val millis = parseDateTime("2026-12-11 07:05:59", shanghai).getOrThrow()

        assertEquals("2026-12-11", datePartOf(millis, shanghai))
        assertEquals("07:05", timePartOf(millis, shanghai))
        assertEquals(7, hourOfTimeText(timePartOf(millis, shanghai)))
        assertEquals(5, minuteOfTimeText(timePartOf(millis, shanghai)))
    }

    @Test
    fun timeTextParsingFallsBack() {
        assertEquals(12, hourOfTimeText("", fallback = 12))
        assertEquals(30, minuteOfTimeText("abc", fallback = 30))
        assertEquals(23, hourOfTimeText("23:59"))
    }
}
