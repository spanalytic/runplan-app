package dev.runplan.core

import kotlin.math.abs
import kotlin.math.roundToInt

/** What the summary page needs from a run and the ones before it. */
data class RunFacts(
    val title: String,
    val startMs: Long,
    val metres: Double,
    val steps: List<StepResult>,
    val efforts: List<Effort> = emptyList(),
)

enum class HighlightKind { BEST, QUICKER, LONGEST }

/** Something worth celebrating about a run: "5:13" and "fastest km yet". */
data class Highlight(val kind: HighlightKind, val value: String, val text: String)

/** How a run went, in a few numbers for the pictures on the summary page. */
object AfterRun {
    private val HARD_ZONES = setOf(Zone.M, Zone.HM, Zone.T, Zone.I, Zone.R, Zone.G).map { it.code }.toSet()

    /** The parts run at a target pace: intervals, tempo or the race, not the easy running around them. */
    fun hardParts(steps: List<StepResult>): List<StepResult> =
        steps.filter { it.zoneCode in HARD_ZONES && it.fast.isFinite() && it.slow.isFinite() && it.pace.isFinite() && it.sec >= 10 }

    /** "Your 4 intervals", "Your tempo run", "Your race". */
    fun title(parts: List<StepResult>): String = when {
        parts.size > 1 -> "Your ${parts.size} intervals"
        parts.firstOrNull()?.zoneCode == Zone.G.code -> "Your race"
        parts.firstOrNull()?.zoneCode == Zone.T.code -> "Your tempo"
        parts.firstOrNull()?.zoneCode == Zone.M.code -> "Your marathon pace"
        parts.firstOrNull()?.zoneCode == Zone.HM.code -> "Your half-marathon pace"
        else -> "Your interval"
    }

    /** Seconds per km slower (positive) or quicker (negative) than the middle of the part's target. */
    fun offTarget(p: StepResult): Double = p.pace - (p.fast + p.slow) / 2

    /**
     * A line from slower (0) to quicker (1) that every part is drawn on, with the middle of its own
     * target at the centre. It never gets so wide that the target shrinks to nothing: a part a long
     * way off sits at the end.
     */
    class TargetLine(parts: List<StepResult>) {
        private val reach = parts.maxOf { (it.slow - it.fast) / 2 }.let { half ->
            parts.maxOf { abs(offTarget(it)) }.coerceIn(half + 8, half + 20)
        }
        /** The target, when every part had the same one. */
        val target: StepResult? = parts[0].takeIf { a -> parts.all { Fmt.band(it.fast, it.slow) == Fmt.band(a.fast, a.slow) } }

        fun at(p: StepResult): Double = (0.5 - offTarget(p) / reach / 2).coerceIn(0.0, 1.0)

        /** Where the part's target starts (its slow end) and stops (its quick end). */
        fun band(p: StepResult): ClosedFloatingPointRange<Double> = ((p.slow - p.fast) / 4 / reach).let { 0.5 - it..0.5 + it }

        /** The target with the allowance either side of it: inside here a part still counts as on target. */
        fun allowed(p: StepResult): ClosedFloatingPointRange<Double> = (StepResult.GRACE / 2 / reach).let { band(p).start - it..band(p).endInclusive + it }
    }

    /** "4 of 4 on target", or for a run with only easy running, whether it stayed easy. Null with nothing to judge. */
    fun verdict(steps: List<StepResult>): WeekChip? {
        val hard = hardParts(steps)
        if (hard.isNotEmpty()) {
            val ok = hard.count { it.onOrAhead == true }
            return WeekChip(if (hard.size == 1) (if (ok == 1) "On target" else "Off target") else "$ok of ${hard.size} on target", ok == hard.size)
        }
        val easy = steps.filter { it.zoneCode == Zone.E.code && it.sec >= 300 }.mapNotNull { it.hit }
        if (easy.isEmpty()) return null
        return if (easy.all { it }) WeekChip("Stayed easy", true) else WeekChip("A bit quick for easy", false)
    }

    /**
     * A race kilometre by kilometre against the race plan: results with the plan's pace as their
     * target. [atMetres] gives the seconds since the race started at a distance into it.
     */
    fun raceSplits(race: StepResult, atMetres: (Double) -> Double?): List<StepResult> {
        if (race.zoneCode != Zone.G.code || !race.fast.isFinite() || !race.slow.isFinite()) return emptyList()
        val dist = Goal.entries.map { it.distance.metres }.minBy { abs(it - race.metres) }
        if (race.metres < dist * 0.98) return emptyList()      // stopped early
        val plan = RacePlan.of(dist, roundHalfUp((race.fast + race.slow) / 2 * dist / 1000).toDouble())
        var last = 0.0
        return plan.blocks().mapIndexed { i, s ->
            val at = (if (i == plan.blocks().lastIndex) race.sec else atMetres(s.toM)) ?: return emptyList()
            val km = if (s.metres < 1500) "Kilometre ${(s.toM / 1000).toInt()}" else "To ${(s.toM / 1000).toInt()} km"
            StepResult(km, Zone.G.code, s.pace - Paces.TOLERANCE, s.pace + Paces.TOLERANCE, at - last, s.metres).also { last = at }
        }
    }

    /**
     * The same from the GPS track, for a race that began at [startMs] on the track's clock. Empty if
     * the track doesn't cover it, or doesn't add up to the race's time (it was paused).
     */
    fun raceSplits(race: StepResult, startMs: Long, track: List<TrackPoint>): List<StepResult> {
        val pts = track.filter { it.dist.isFinite() }
        val i = pts.indexOfFirst { it.tMs >= startMs }
        if (i < 0) return emptyList()
        fun between(a: TrackPoint, b: TrackPoint, f: Double) = a.tMs + f * (b.tMs - a.tMs)
        val from = if (i == 0) pts[0].dist else {
            val (a, b) = pts[i - 1] to pts[i]
            a.dist + (b.dist - a.dist) * (startMs - a.tMs) / (b.tMs - a.tMs).coerceAtLeast(1)
        }
        fun secAt(m: Double): Double? {
            val j = (i until pts.size).firstOrNull { pts[it].dist >= from + m } ?: return null
            if (j == 0) return null
            val (a, b) = pts[j - 1] to pts[j]
            return (between(a, b, if (b.dist > a.dist) (from + m - a.dist) / (b.dist - a.dist) else 1.0) - startMs) / 1000
        }
        val end = secAt(race.metres - 20) ?: return emptyList()
        if (abs(end + 20 * race.pace / 1000 - race.sec) > 10) return emptyList()
        return raceSplits(race, ::secAt).takeIf { ks -> ks.all { it.sec > 0 } } ?: emptyList()
    }

    /** Runs that hold a best time, as start time to the longest distance they hold it over ("5K"). One go at a distance isn't a best yet. */
    fun records(runs: List<RunFacts>): Map<Long, String> =
        runs.flatMap { r -> r.efforts.map { it to r.startMs } }.groupBy { it.first.label }.values.filter { it.size > 1 }
            .map { xs -> xs.minWith(compareBy({ it.first.sec }, { it.second })) }
            .groupBy({ it.second }, { it.first }).mapValues { (_, es) -> es.maxBy { it.metres }.label }

    private fun effortWords(label: String) = when (label) {
        "1 km" -> "fastest kilometre yet"
        "1 mile" -> "fastest mile yet"
        "Half" -> "best half marathon yet"
        "Marathon" -> "best marathon yet"
        else -> "best $label yet"
    }

    /** Up to [max] good things about [run] compared with the [earlier] ones, best first. */
    fun highlights(run: RunFacts, earlier: List<RunFacts>, max: Int = 2): List<Highlight> {
        val before = earlier.filter { it.startMs < run.startMs }
        if (before.isEmpty()) return emptyList()
        // a first go at a distance isn't a record: it needs an earlier time to beat
        val bests = run.efforts.sortedByDescending { it.metres }.filter { e ->
            before.flatMap { it.efforts }.filter { it.label == e.label }.minOfOrNull { it.sec }?.let { e.sec < it - 0.5 } == true
        }.map { Highlight(HighlightKind.BEST, Fmt.duration(it.sec), effortWords(it.label)) }

        val quicker = hardParts(run.steps).takeIf { it.isNotEmpty() }?.let { now ->
            val zone = now.first().zoneCode
            fun pace(xs: List<StepResult>) = xs.sumOf { it.sec } / (xs.sumOf { it.metres } / 1000)
            before.filter { it.title == run.title }.sortedByDescending { it.startMs }
                .firstNotNullOfOrNull { r -> hardParts(r.steps).filter { it.zoneCode == zone }.takeIf { it.isNotEmpty() } }
                ?.let { (pace(it) - pace(now.filter { p -> p.zoneCode == zone })).roundToInt() }
                ?.takeIf { it >= 2 }
                ?.let { Highlight(HighlightKind.QUICKER, "$it s/km", "quicker than last time") }
        }
        val longest = before.takeIf { it.size >= 3 && run.metres >= it.maxOf { r -> r.metres } + 100 }
            ?.let { Highlight(HighlightKind.LONGEST, "${Fmt.km(run.metres, 1)} km", "longest run yet") }

        return (listOfNotNull(bests.firstOrNull(), quicker, longest) + bests.drop(1)).take(max)
    }
}
