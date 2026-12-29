package dev.runplan.core

/**
 * A calendar day, stored as days since 1 January 1970 (the "epoch day" used all through the app).
 * Written here rather than with java.time so the same code runs on Android, iPhone and the watches.
 */
data class Day(val epochDay: Long) : Comparable<Day> {
    val year: Int
    /** 1 to 12. */
    val month: Int
    val dayOfMonth: Int

    init {
        // days to year/month/day, counting years from 1 March so a leap day falls at the end
        val z = epochDay + 719_468
        val era = z.floorDiv(146_097)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        dayOfMonth = (doy - (153 * mp + 2) / 5 + 1).toInt()
        month = (if (mp < 10) mp + 3 else mp - 9).toInt()
        year = (yoe + era * 400 + if (month <= 2) 1 else 0).toInt()
    }

    /** 0 = Monday .. 6 = Sunday. */
    val weekday: Int get() = (epochDay + 3).mod(7L).toInt()
    val weekdayName: String get() = WEEKDAYS[weekday]
    val monthName: String get() = MONTHS[month - 1]

    fun plusDays(n: Long) = Day(epochDay + n)

    /** The first of the month [n] months on (or back). */
    fun firstOfMonth(n: Int = 0): Day {
        val m = year * 12 + (month - 1) + n
        return of(m.floorDiv(12), m.mod(12) + 1, 1)
    }

    val firstOfYear: Day get() = of(year, 1, 1)

    override fun compareTo(other: Day) = epochDay.compareTo(other.epochDay)

    /** "2026-12-28". */
    override fun toString() = "${year.toString().padStart(4, '0')}-${two(month)}-${two(dayOfMonth)}"

    /**
     * The day in words, in British English. Pattern letters: EEEE "Monday", EEE "Mon", d "28",
     * MMMM "December", MMM "Dec", M "12", yyyy "2026". Anything else is copied as it is.
     */
    fun format(pattern: String): String = buildString {
        var i = 0
        while (i < pattern.length) {
            val c = pattern[i]
            var n = 1
            while (i + n < pattern.length && pattern[i + n] == c) n++
            when (c) {
                'E' -> append(if (n >= 4) weekdayName else weekdayName.take(3))
                'd' -> append(dayOfMonth.toString().padStart(n, '0'))
                'M' -> append(when {
                    n >= 4 -> monthName
                    n == 3 -> SHORT_MONTHS[month - 1]
                    else -> month.toString().padStart(n, '0')
                })
                'y' -> append(year)
                else -> append(pattern, i, i + n)
            }
            i += n
        }
    }

    companion object {
        private val WEEKDAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
        private val MONTHS = listOf(
            "January", "February", "March", "April", "May", "June",
            "July", "August", "September", "October", "November", "December",
        )
        /** As British English writes them: "Sept" has four letters. */
        private val SHORT_MONTHS = MONTHS.map { if (it == "September") "Sept" else it.take(3) }

        private fun two(n: Int) = n.toString().padStart(2, '0')

        fun of(year: Int, month: Int, dayOfMonth: Int): Day {
            val y = (if (month <= 2) year - 1 else year).toLong()
            val era = y.floorDiv(400L)
            val yoe = y - era * 400
            val doy = (153 * (month + if (month > 2) -3 else 9) + 2) / 5 + dayOfMonth - 1
            val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
            return Day(era * 146_097 + doe - 719_468)
        }

        /** Reads "2026-12-28". */
        fun parse(iso: String): Day {
            val (y, m, d) = iso.split('-').map { it.toInt() }
            return of(y, m, d).also { require(it.toString() == iso) { "Not a date: $iso" } }
        }

        /** Today, by the phone's clock and time zone. */
        fun today(): Day = Day(Dates.epochDay(wallClockMs()))
    }
}

/** Milliseconds since 1970 by the wall clock. */
expect fun wallClockMs(): Long

/** How far local time is ahead of UTC at [wallMs], in milliseconds (summer time included). */
expect fun localOffsetMs(wallMs: Long): Long

object Dates {
    /** The local calendar day (epoch day) a wall-clock time falls on: a run is filed under the day it started. */
    fun epochDay(wallMs: Long, offsetMs: Long = localOffsetMs(wallMs)): Long = (wallMs + offsetMs).floorDiv(DAY_MS)

    /** "2026-10-14T18:03:21.250Z", with no fraction when it is on the second. Used in GPX and TCX files. */
    fun isoInstant(wallMs: Long): String {
        val day = Day(wallMs.floorDiv(DAY_MS))
        val ms = wallMs.mod(DAY_MS)
        fun two(n: Long) = n.toString().padStart(2, '0')
        val fraction = (ms % 1000).let { if (it == 0L) "" else "." + it.toString().padStart(3, '0') }
        return "${day}T${two(ms / 3_600_000)}:${two(ms / 60_000 % 60)}:${two(ms / 1000 % 60)}${fraction}Z"
    }

    private const val DAY_MS = 86_400_000L
}
