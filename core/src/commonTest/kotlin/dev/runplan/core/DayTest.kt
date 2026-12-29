package dev.runplan.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DayTest {
    @Test fun knownDays() {
        assertEquals("1970-01-01", Day(0).toString())
        assertEquals("2026-12-28", Day(20815).toString())
        assertEquals("Monday 28 December", Day.parse("2026-12-28").format("EEEE d MMMM"))
        assertEquals("Sun 3 Jan", Day.parse("2027-01-03").format("EEE d MMM"))
        assertEquals("9 Sept", Day.parse("2026-09-09").format("d MMM"))
        assertEquals("29/2", Day.parse("2028-02-29").format("d/M"))
        assertFailsWith<IllegalArgumentException> { Day.parse("2026-02-30") }
    }

    @Test fun everyDayOfTwoCenturiesFollowsOnFromTheLast() {
        var d = Day.of(1960, 1, 1)
        while (d.year < 2160) {
            val next = d.plusDays(1)
            assertEquals(d, Day.of(d.year, d.month, d.dayOfMonth))
            assertEquals((d.weekday + 1) % 7, next.weekday)
            assertTrue(next.dayOfMonth == d.dayOfMonth + 1 || (next.dayOfMonth == 1 && next.month == d.month % 12 + 1), "$d to $next")
            d = next
        }
    }

    @Test fun firstsOfTheMonth() {
        val d = Day.parse("2026-01-31")
        assertEquals("2025-12-01", d.firstOfMonth(-1).toString())
        assertEquals("2027-02-01", d.firstOfMonth(13).toString())
        assertEquals("2026-01-01", d.firstOfYear.toString())
    }

    @Test fun instantsInUtc() {
        assertEquals("2026-12-28T00:00:00Z", Dates.isoInstant(20815 * 86_400_000L))
        assertEquals("2026-12-28T13:05:09.040Z", Dates.isoInstant(20815 * 86_400_000L + 47_109_040))
    }

    @Test fun fixedDecimals() {
        assertEquals("5.3", fixed(5.25, 1))
        assertEquals("0.0", fixed(0.04, 1))
        assertEquals("0.1", fixed(0.05, 1))
        assertEquals("10.0", fixed(9.96, 1))
        assertEquals("100", fixed(99.5, 0))
        assertEquals("1", fixed(0.5, 0))
        assertEquals("0", fixed(0.2, 0))
        assertEquals("-1.26", fixed(-1.2551, 2))
        assertEquals("53.2700000", fixed(53.27, 7))
        assertEquals("0.0000123", fixed(1.234e-5, 7))
        assertEquals("12345678.0", fixed(1.2345678e7, 1))
        assertEquals("NaN", fixed(Double.NaN, 1))
    }

    @Test fun todayIsAfterThisWasWritten() {
        assertTrue(Day.today() >= Day.parse("2026-12-28"))
        assertTrue(localOffsetMs(wallClockMs()) in -14 * 3_600_000L..14 * 3_600_000L)
    }
}
