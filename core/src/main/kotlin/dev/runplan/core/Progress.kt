package dev.runplan.core

import kotlin.math.roundToInt

/** What the progress page needs from a saved run. */
data class RunSummary(
    val epochDay: Long,
    val metres: Double,
    val sec: Double,
    val workoutId: String? = null,
    val steps: List<StepResult> = emptyList(),
)

/** Where the runner is in their plan. [week] is 0 before the plan's first week. */
data class PlanStatus(
    val week: Int,
    val weeks: Int,
    val startsIn: Long,
    val daysLeft: Long,
    val done: Int,
    val total: Int,
    val weekDone: Int,
    val weekTotal: Int,
) {
    val finished: Boolean get() = total > 0 && done == total || daysLeft < 0
}

data class Milestone(val title: String, val epochDay: Long)

/** How the last few paced sessions went against the plan's current paces. */
enum class PaceVerdict { NOT_ENOUGH, ON_TARGET, AHEAD, BEHIND }

/**
 * [ratio] is achieved pace over target pace across those sessions (below 1 = faster).
 * [suggestedSec] is a new recent race time for the profile when the paces should change.
 */
data class PaceCheck(
    val verdict: PaceVerdict,
    val sessions: Int,
    val ratio: Double = 1.0,
    val suggestedSec: Double? = null,
    /** Achieved pace over the targets each step was run to (below 1 = faster): what the gauge shows. */
    val targetRatio: Double = 1.0,
)

/**
 * A week in a few plain sentences. [current] is true for this week, false for last week.
 * [days] is how much was run each day, Monday first (km, or minutes for beginners), and
 * [chips] the same week as a few short labels for the page.
 */
data class WeekSummary(
    val startEpochDay: Long,
    val current: Boolean,
    val lines: List<String>,
    val days: List<Double> = emptyList(),
    val total: Double = 0.0,
    val chips: List<WeekChip> = emptyList(),
)

/** A short label about a week. [good]: true for a tick, false for a gentle warning, null for plain. */
data class WeekChip(val text: String, val good: Boolean?)

/** The next milestone: its title, how far along the runner is in words, and as a fraction. */
data class NextMilestone(val title: String, val have: String, val fraction: Double)

object Progress {
    /** Stored zone code of a beginner's running step: no zone, not a walk. */
    private const val RUN_CODE = ""

    fun planStatus(plan: Plan, done: Set<String>, today: Long): PlanStatus {
        // week 1 is the week of the first session (recovery weeks start a couple of days after the start day)
        val week0 = plan.workouts.minByOrNull { it.planDay }?.let { PlanBuilder.mondayOf(it.planDay) - 7L * (it.week - 1) }
            ?: PlanBuilder.mondayOf(plan.profile.startEpochDay)
        val week = if (today < week0) 0 else ((today - week0) / 7 + 1).toInt().coerceAtMost(plan.weeks)
        val monday = PlanBuilder.mondayOf(today)
        val thisWeek = plan.workouts.filter { it.epochDay in monday until monday + 7 }
        return PlanStatus(
            week = week,
            weeks = plan.weeks,
            // recovery weeks start with a couple of rest days: count to the first easy run
            startsIn = ((plan.workouts.firstOrNull { it.phase == Phase.RECOVER }?.epochDay ?: plan.profile.startEpochDay) - today).coerceAtLeast(0),
            daysLeft = plan.profile.raceEpochDay - today,
            done = plan.workouts.count { it.id in done },
            total = plan.workouts.size,
            weekDone = thisWeek.count { it.id in done },
            weekTotal = thisWeek.size,
        )
    }

    /** Running steps of a beginner session (not the walks). */
    private fun runSteps(r: RunSummary) = if (r.workoutId == null) emptyList() else r.steps.filter { it.zoneCode == RUN_CODE }

    /** Longest stretch of running without a walk break in beginner sessions, in seconds, and the day it was run. */
    fun longestNonStop(runs: List<RunSummary>): Pair<Double, Long>? =
        runs.flatMap { r -> runSteps(r).map { it.sec to r.epochDay } }
            .filter { it.first > 0 }
            .maxWithOrNull(compareBy<Pair<Double, Long>> { it.first }.thenByDescending { it.second })

    /** Longest run (not walk) in a session, in seconds. */
    fun longestRunStep(w: Workout): Double =
        w.flatSteps().filter { it.kind == StepKind.INTERVAL && !it.walk }.maxOfOrNull { it.secs ?: 0.0 } ?: 0.0

    /** The next session not yet done, from [today] on. */
    fun nextSession(plan: Plan, done: Set<String>, today: Long): Workout? =
        plan.workouts.filter { it.epochDay >= today && it.id !in done }.minByOrNull { it.epochDay }

    /**
     * Weeks in a row that count: every planned session done, or at least one run in a week with
     * nothing planned. This week counts once it's complete but never breaks the streak while it's under way.
     */
    fun streak(plan: Plan?, done: Set<String>, runDays: List<Long>, today: Long): Int {
        if (runDays.isEmpty() && done.isEmpty()) return 0
        fun counts(monday: Long) = weekCounts(plan, done, runDays, monday)
        val first = PlanBuilder.mondayOf(
            listOfNotNull(runDays.minOrNull(), plan?.workouts?.filter { it.id in done }?.minOfOrNull { it.epochDay }).min()
        )
        val thisMonday = PlanBuilder.mondayOf(today)
        var n = if (counts(thisMonday)) 1 else 0
        var m = thisMonday - 7
        while (m >= first && counts(m)) { n++; m -= 7 }
        return n
    }

    private fun weekCounts(plan: Plan?, done: Set<String>, runDays: List<Long>, monday: Long): Boolean {
        val planned = plan?.workouts?.filter { it.epochDay in monday until monday + 7 }.orEmpty()
        return if (planned.isNotEmpty()) planned.all { it.id in done } else runDays.any { it in monday until monday + 7 }
    }

    /**
     * The last [weeks] weeks for the streak picture, oldest first: true when the week counts
     * (as in [streak]). The last is this week: null while it's under way and doesn't count yet.
     */
    fun streakWeeks(plan: Plan?, done: Set<String>, runDays: List<Long>, today: Long, weeks: Int = 12): List<Boolean?> {
        val thisMonday = PlanBuilder.mondayOf(today)
        return (weeks - 1 downTo 0).map { k ->
            val counts = weekCounts(plan, done, runDays, thisMonday - 7L * k)
            if (k == 0 && !counts) null else counts
        }
    }

    /** Short text for a milestone's badge: its number ("50", "5K"), or a tick for finishing a plan. */
    fun badge(m: Milestone): String {
        val t = m.title
        return when {
            t.startsWith("Finished") -> "✓"
            t == "Your first run" -> "1"
            "half marathon" in t -> "21K"
            "marathon" in t -> "42K"
            t.startsWith("First ") && " km run" in t -> t.removePrefix("First ").substringBefore(" km") + "K"
            else -> Regex("\\d+").find(t)?.value ?: "★"
        }
    }

    private val KM_TOTALS = listOf(50, 100, 250, 500, 1000, 1500, 2000, 3000, 4000, 5000)
    private val RUN_COUNTS = listOf(10, 25, 50, 100, 200, 300, 500)
    private val ONE_RUN = listOf(5000.0 to "First 5 km run", 10000.0 to "First 10 km run", 21097.5 to "First half marathon distance", 42195.0 to "First marathon distance")
    private val NON_STOP_MIN = listOf(5, 10, 20, 30)

    /** Title of the milestone for finishing [plan]. */
    fun finishedTitle(plan: Plan): String = when {
        plan.profile.beginner -> "Finished the Couch to 5K plan"
        else -> "Finished your ${plan.profile.goal.label.let { if (it.endsWith("K")) it else it.lowercase() }} plan"
    }

    /**
     * Milestones reached, oldest first. Beginners get time-based ones instead of distances.
     * [past] are milestones kept from earlier plans (finishing them).
     */
    fun milestones(runs: List<RunSummary>, plan: Plan?, done: Set<String>, past: List<Milestone> = emptyList()): List<Milestone> {
        val rs = runs.sortedBy { it.epochDay }
        if (rs.isEmpty()) return emptyList()
        val beginner = plan?.profile?.beginner == true
        val out = ArrayList<Milestone>(past)
        out += Milestone("Your first run", rs.first().epochDay)
        RUN_COUNTS.forEach { n -> if (rs.size >= n) out += Milestone("$n runs", rs[n - 1].epochDay) }
        if (beginner) {
            NON_STOP_MIN.forEach { m ->
                rs.firstOrNull { r -> runSteps(r).any { it.sec >= m * 60 - 5 } }?.let { out += Milestone("Ran $m minutes without stopping", it.epochDay) }
            }
        } else {
            ONE_RUN.forEach { (m, title) -> rs.firstOrNull { it.metres >= m }?.let { out += Milestone(title, it.epochDay) } }
            var total = 0.0
            val left = KM_TOTALS.toMutableList()
            for (r in rs) {
                total += r.metres / 1000
                while (left.isNotEmpty() && total >= left.first()) out += Milestone("${left.removeAt(0)} km in total", r.epochDay)
            }
        }
        if (plan != null && plan.workouts.isNotEmpty() && plan.workouts.all { it.id in done }) {
            out += Milestone(finishedTitle(plan), plan.workouts.maxOf { it.epochDay })
        }
        return out.sortedBy { it.epochDay }
    }

    /** The next milestone to aim for, in words. */
    fun nextMilestone(runs: List<RunSummary>, plan: Plan?): String? {
        if (plan?.profile?.beginner == true) {
            val best = longestNonStop(runs)?.first ?: 0.0
            val next = NON_STOP_MIN.firstOrNull { best < it * 60 - 5 } ?: return null
            return "Run $next minutes without stopping"
        }
        val total = runs.sumOf { it.metres } / 1000
        val next = KM_TOTALS.firstOrNull { total < it } ?: return null
        return "$next km in total: ${(next - total).roundToInt().coerceAtLeast(1)} km to go"
    }

    /** The next milestone with how far along the runner is, for a progress bar. */
    fun nextMilestoneProgress(runs: List<RunSummary>, plan: Plan?): NextMilestone? {
        if (plan?.profile?.beginner == true) {
            val best = longestNonStop(runs)?.first ?: 0.0
            val next = NON_STOP_MIN.firstOrNull { best < it * 60 - 5 } ?: return null
            return NextMilestone("Run $next minutes without stopping", "${(best / 60).toInt()} min", best / (next * 60))
        }
        val total = runs.sumOf { it.metres } / 1000
        val next = KM_TOTALS.firstOrNull { total < it } ?: return null
        return NextMilestone("$next km in total", "${total.toInt()} km", total / next)
    }

    /** Paced steps worth judging: a race-type zone (not easy, not short fast reps), at least a minute long. */
    private val CHECKED_ZONES = setOf(Zone.M, Zone.HM, Zone.T, Zone.I, Zone.G)

    private fun pacedSteps(r: RunSummary): List<Pair<StepResult, Zone>> = r.steps.mapNotNull { s ->
        val z = Zone.entries.firstOrNull { it.code == s.zoneCode }?.takeIf { it in CHECKED_ZONES } ?: return@mapNotNull null
        if (s.sec >= 60 && s.metres > 200 && s.pace.isFinite()) s to z else null
    }

    /**
     * Looks at the last 3 sessions with paced work in the past 6 weeks. Each step is judged against
     * the target it was run to (stored with the step), so sessions run before a pace change, such as
     * a new plan after a race, aren't marked slow against paces they were never set.
     * Ahead: at least two sessions mostly faster than their targets and none mostly slower. Behind: the reverse.
     * A change is only suggested when the runs also differ from the plan's current paces in the same
     * direction: if the paces have already moved on, they suit the runner.
     */
    fun paceCheck(runs: List<RunSummary>, profile: Profile, paces: Paces, today: Long): PaceCheck {
        val sessions = runs.filter { it.epochDay in (today - 41)..today }
            .map { it to pacedSteps(it) }.filter { it.second.size >= 2 }
            .sortedByDescending { it.first.epochDay }.take(3)
        if (sessions.size < 2) return PaceCheck(PaceVerdict.NOT_ENOUGH, sessions.size)
        var ahead = 0
        var behind = 0
        val ratios = ArrayList<Double>()   // against the targets they were run to
        val nowRatios = ArrayList<Double>()   // against the plan's current paces
        for ((_, steps) in sessions) {
            var fast = 0
            var slow = 0
            for ((s, z) in steps) {
                // older saves may lack a target: fall back to the current paces
                val (lo, hi) = if (s.fast.isFinite() && s.slow.isFinite() && s.fast < s.slow) s.fast to s.slow else paces.band(z)
                if (s.pace < lo - 3) fast++
                if (s.pace > hi + 3) slow++
                ratios += s.pace / ((lo + hi) / 2)
                nowRatios += s.pace / paces.centre(z)
            }
            if (fast * 3 >= steps.size * 2) ahead++
            if (slow * 2 >= steps.size) behind++
        }
        val ratio = ratios.sorted()[ratios.size / 2]
        val nowRatio = nowRatios.sorted()[nowRatios.size / 2]
        val verdict = when {
            ahead >= 2 && behind == 0 && ratio < 0.99 && nowRatio < 0.99 -> PaceVerdict.AHEAD
            behind >= 2 && ahead == 0 && ratio > 1.01 && nowRatio > 1.01 -> PaceVerdict.BEHIND
            else -> PaceVerdict.ON_TARGET
        }
        val suggested = if (verdict == PaceVerdict.AHEAD || verdict == PaceVerdict.BEHIND) profile.recentSec * nowRatio.coerceIn(0.97, 1.03) else null
        return PaceCheck(verdict, sessions.size, nowRatio, suggested, ratio)
    }

    /**
     * Where the pace check's marker sits on a slower | on target | quicker gauge of three equal
     * parts, 0 (left, slower) to 1 (right, quicker). From the runs against the targets they were run
     * to, 3% off target reaching the edge of the middle part, and always inside the verdict's part,
     * so the marker never disagrees with the words.
     */
    fun gaugePosition(check: PaceCheck): Double {
        val raw = 0.5 + (1 - check.targetRatio) / 0.03 / 6
        return when (check.verdict) {
            PaceVerdict.AHEAD -> raw.coerceIn(0.70, 0.96)
            PaceVerdict.BEHIND -> raw.coerceIn(0.04, 0.30)
            else -> raw.coerceIn(0.36, 0.64)
        }
    }

    /**
     * Predicted race time (s) at the end of [plan], for the Fitness card. The plan's race-day
     * target, unless [vdot] (the runner's recent best effort) projected over the training weeks
     * still to come ([Vdot.projected], race week included, recovery weeks not) is quicker. Null
     * for a beginner plan or once race day has passed.
     */
    fun endOfPlanSec(plan: Plan, vdot: Double?, today: Long): Double? {
        if (plan.profile.beginner || today > plan.profile.raceEpochDay) return null
        val target = plan.raceTargetSec
        if (vdot == null) return target
        val monday = PlanBuilder.mondayOf(today)
        val weeksLeft = plan.workouts.filter { it.phase != Phase.RECOVER && it.epochDay >= monday }.map { it.week }.distinct().size
        val (lo, hi) = Vdot.projected(vdot, weeksLeft)
        val dist = plan.profile.goal.distance.metres
        return minOf(target, Vdot.roundTime(Vdot.predictTime((lo + hi) / 2, dist), dist))
    }

    /**
     * Easy running pace (s/km) by week, oldest first, each averaged with the two weeks before so
     * the line stays calm. Counts easy steps of at least 5 minutes from plan and built sessions.
     */
    fun easyTrend(runs: List<RunSummary>, today: Long, weeks: Int = 12): List<Pair<Long, Double>> {
        val byWeek = HashMap<Long, Pair<Double, Double>>()   // monday -> (sec, metres)
        for (r in runs) for (s in r.steps) {
            if (s.zoneCode != Zone.E.code || s.sec < 300 || s.metres < 500) continue
            val m = PlanBuilder.mondayOf(r.epochDay)
            val (a, b) = byWeek[m] ?: (0.0 to 0.0)
            byWeek[m] = (a + s.sec) to (b + s.metres)
        }
        val thisMonday = PlanBuilder.mondayOf(today)
        return (weeks - 1 downTo 0).mapNotNull { k ->
            val m = thisMonday - 7L * k
            if (m !in byWeek) return@mapNotNull null
            val window = (0..2).mapNotNull { byWeek[m - 7L * it] }
            m to window.sumOf { it.first } / (window.sumOf { it.second } / 1000)
        }
    }

    /** One line on the easy trend, or null with too little to go on. */
    fun easyTrendLine(trend: List<Pair<Long, Double>>, since: String): String? {
        if (trend.size < 3) return null
        val diff = (trend.first().second - trend.last().second).roundToInt()
        return when {
            diff >= 3 -> "Your easy running is $diff s/km quicker than in $since, at the same easy effort. That's your fitness growing."
            diff <= -3 -> "Your easy running is ${-diff} s/km slower than in $since. Heat, hills and tiredness all play a part, so keep it easy."
            else -> "Your easy pace has held steady since $since."
        }
    }

    /**
     * This week in plain words, or last week while this week has no runs yet.
     * Beginners hear about time, not distance or pace.
     */
    fun weekSummary(plan: Plan?, done: Set<String>, runs: List<RunSummary>, today: Long): WeekSummary? {
        val thisMonday = PlanBuilder.mondayOf(today)
        fun inWeek(m: Long) = runs.filter { it.epochDay in m until m + 7 }
        val current = inWeek(thisMonday).isNotEmpty()
        val monday = if (current) thisMonday else thisMonday - 7
        val week = inWeek(monday)
        if (week.isEmpty()) return null
        val beginner = plan?.profile?.beginner == true
        val lines = ArrayList<String>()
        val chips = ArrayList<WeekChip>()
        val days = (0 until 7).map { d -> week.filter { it.epochDay == monday + d }.let { rs -> if (beginner) rs.sumOf { it.sec } / 60 else rs.sumOf { it.metres } / 1000 } }

        val planned = plan?.workouts?.filter { it.epochDay in monday until monday + 7 }.orEmpty()
        if (planned.isNotEmpty()) {
            val n = planned.count { it.id in done }
            val left = planned.any { it.id !in done && it.epochDay >= today }
            lines += when {
                n == planned.size -> if (planned.size == 1) "Your session is done." else "All ${planned.size} sessions done."
                current && left -> "$n of ${planned.size} sessions done so far."
                else -> "$n of ${planned.size} sessions done."
            }
            chips += when {
                n == planned.size -> WeekChip(if (planned.size == 1) "Session done" else "All ${planned.size} sessions done", true)
                current && left -> WeekChip("$n of ${planned.size} sessions so far", null)
                else -> WeekChip("$n of ${planned.size} sessions done", false)
            }
        }

        val sec = week.sumOf { it.sec }
        val runsWord = if (week.size == 1) "1 run" else "${week.size} runs"
        if (beginner) {
            lines += "${Fmt.estimate(sec)} of running and walking over $runsWord."
            longestNonStop(week)?.let { (s, _) ->
                val m = Fmt.minutes(((s / 60).roundToInt() * 60).toDouble())
                lines += "Longest run without stopping: $m."
                chips += WeekChip("Ran $m without stopping", true)
            }
            return WeekSummary(monday, current, lines, days, sec / 60, chips)
        }

        val km = week.sumOf { it.metres } / 1000
        lines += "%.1f km in ${Fmt.duration(sec)} over $runsWord.".format(km)
        if (!current) {
            val before = inWeek(monday - 7).sumOf { it.metres } / 1000
            if (before > 0) lines += when {
                km - before >= 0.5 -> "%.1f km more than the week before.".format(km - before)
                before - km >= 0.5 -> "%.1f km less than the week before.".format(before - km)
                else -> "About the same distance as the week before."
            }
            if (before > 0) chips += when {
                km - before >= 0.5 -> WeekChip("%.1f km more than the week before".format(km - before), null)
                before - km >= 0.5 -> WeekChip("%.1f km less than the week before".format(before - km), null)
                else -> WeekChip("Same distance as the week before", null)
            }
        }
        if (week.size > 1) week.maxBy { it.metres }.let {
            lines += "Longest run: %.1f km.".format(it.metres / 1000)
            chips += WeekChip("Longest run %.1f km".format(it.metres / 1000), null)
        }

        val paced = week.flatMap { pacedSteps(it) }.mapNotNull { it.first.onOrAhead }
        if (paced.isNotEmpty()) {
            val ok = paced.count { it }
            lines += when (ok) {
                paced.size -> if (paced.size == 1) "Your paced effort was on or ahead of target." else "All ${paced.size} paced efforts were on or ahead of target."
                else -> "$ok of ${paced.size} paced efforts were on or ahead of target."
            }
            chips += if (ok == paced.size) WeekChip("Paces on target", true) else WeekChip("$ok of ${paced.size} paces on target", false)
        }
        val easy = week.flatMap { r -> r.steps.filter { it.zoneCode == Zone.E.code && it.sec >= 300 } }.mapNotNull { it.hit }
        if (easy.isNotEmpty()) {
            val tooFast = easy.count { !it }
            lines += if (tooFast == 0) "Easy running stayed easy." else "Some easy running was quicker than easy pace. Slower is fine on easy days."
            chips += if (tooFast == 0) WeekChip("Easy stayed easy", true) else WeekChip("Easy runs a bit quick", false)
        }
        return WeekSummary(monday, current, lines, days, km, chips)
    }

    /** How much a pace change moves a pace, in s/km (negative = quicker). */
    fun paceShift(from: Paces, to: Paces): Int = (to.threshold - from.threshold).roundToInt()
}
