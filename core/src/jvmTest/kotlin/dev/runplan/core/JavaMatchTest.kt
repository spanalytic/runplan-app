package dev.runplan.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

/** The shared date and number code against Java's own, which the app used before the iPhone version. */
class JavaMatchTest {
    @Test fun daysMatchJavaTime() {
        val patterns = listOf("EEEE d MMMM", "EEE d MMM", "EEEE d", "EEEE", "d MMM", "d/M", "MMM", "EEE", "LLLL yyyy", "yyyy-MM-dd")
        val java = patterns.map { DateTimeFormatter.ofPattern(it, Locale.UK) }
        for (e in -30_000L..60_000L step 7) {
            val a = LocalDate.ofEpochDay(e)
            val b = Day(e)
            assertEquals(a.toString(), b.toString())
            assertEquals(a.dayOfWeek.value - 1, b.weekday)
            patterns.forEachIndexed { i, p -> assertEquals(a.format(java[i]), b.format(p.replace('L', 'M'))) }
        }
    }

    @Test fun localDaysAndInstantsMatchJavaTime() {
        val zone = ZoneId.systemDefault()
        val r = java.util.Random(1)
        repeat(20_000) {
            val ms = r.nextInt(2_000_000_000).toLong() * 1000 + r.nextInt(1000)
            assertEquals(Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toEpochDay(), Dates.epochDay(ms))
            assertEquals(Instant.ofEpochMilli(ms).toString(), Dates.isoInstant(ms))
        }
    }

    @Test fun numbersMatchJavaFormat() {
        val r = java.util.Random(2)
        repeat(200_000) {
            val d = when (it % 4) {
                0 -> r.nextInt(100_000) / 1000.0          // like 12.345, where halves are common
                1 -> (r.nextDouble() - 0.5) * 400         // coordinates
                2 -> r.nextDouble() * 1e-3
                else -> r.nextDouble() * 1e6
            }
            for (n in listOf(0, 1, 2, 3, 7)) assertEquals(String.format(Locale.ROOT, "%.${n}f", d), fixed(d, n), "$d to $n")
        }
    }

    @Test fun madeUpNoiseMatchesJavaRandom() {
        val a = java.util.Random(7)
        val b = JavaRandom(7)
        repeat(1000) { assertEquals(a.nextGaussian(), b.nextGaussian(), 1e-12) }
    }
}
