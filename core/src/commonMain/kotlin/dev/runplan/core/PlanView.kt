package dev.runplan.core

/** What to write under one block of a session's picture. [share] is its part of the width, 0..1. */
data class BlockLabel(val top: String, val sub: String, val share: Double)

/** One session of a week for the week-by-week picture: [amount] is km (minutes for beginners). */
data class WeekBlock(val id: String, val amount: Double, val zone: Zone?, val done: Boolean)

data class WeekColumn(val week: Int, val blocks: List<WeekBlock>, val race: Boolean) {
    val total: Double get() = blocks.sumOf { it.amount }
}

/** One day of the week strip. [zone] colours it, null [workout] is a rest day. */
data class DayDot(val epochDay: Long, val workout: Workout?, val done: Boolean, val ran: Boolean, val today: Boolean)

/** Numbers behind the pictures on the Plan page and the home screen widgets. */
object PlanView {
    /** Labels narrower than this share of the picture don't fit. */
    private const val MIN_SHARE = 0.13

    /** The hardest zone in a session, for its colour. Runs without a target count as easy. */
    fun keyZone(w: Workout): Zone? = w.flatSteps().mapNotNull { it.shapeZone }.maxByOrNull { INTENSITY.indexOf(it) }

    /** The hardest zone in a recorded run: "H" is a hill effort, no code is a run without a target. */
    fun keyZone(steps: List<StepResult>): Zone =
        steps.mapNotNull(::zoneOf).maxByOrNull { INTENSITY.indexOf(it) } ?: Zone.E

    /** The zone to draw a recorded step in: null (grey) for recoveries, waits and walks, easy for running without a target. */
    fun zoneOf(s: StepResult): Zone? = when {
        s.zoneCode == RunStep.HILL_CODE -> Zone.I
        s.zoneCode.isNotEmpty() -> Zone.entries.firstOrNull { it.code == s.zoneCode }
        s.label == "Free run" || s.label == "Run" || Regex("(Run|Rep) \\d+ of \\d+").matches(s.label) -> Zone.E
        else -> null
    }

    private val INTENSITY = listOf(Zone.E, Zone.M, Zone.HM, Zone.T, Zone.G, Zone.I, Zone.R)

    /** Seconds a step takes in the picture. Waiting at the start line is drawn as a minute. */
    fun pictureSecs(s: Step, p: Paces): Double =
        s.estSecs ?: s.metres?.let { it / 1000 * (s.zone?.let(p::centre) ?: p.jog) } ?: if (s.kind == StepKind.READY) 60.0 else 600.0

    /** A label for each block of [w], in order, left blank where the block is too narrow for one. */
    fun labels(w: Workout, p: Paces): List<BlockLabel> {
        fun sub(s: Step) = when {
            s.zone == Zone.E -> "Easy"
            s.zone != null -> "${Fmt.pace(p.centre(s.zone))} /km"
            s.hill -> if (s.kind == StepKind.INTERVAL) "Uphill" else ""
            s.walk -> "Walk"
            s.kind == StepKind.INTERVAL && !s.isOpen -> "Run"
            else -> ""
        }
        val raw = w.blocks.map { b ->
            when (b) {
                is Single -> BlockLabel(if (b.step.isOpen) "" else Fmt.amount(b.step), sub(b.step), pictureSecs(b.step, p))
                is Repeat -> {
                    val main = b.steps.firstOrNull { it.kind == StepKind.INTERVAL } ?: b.steps.first()
                    val mixed = b.steps.count { it.kind == StepKind.INTERVAL } > 1
                    BlockLabel(if (mixed) "${b.times} rounds" else "${b.times} × ${Fmt.amount(main)}", sub(main), b.times * b.steps.sumOf { pictureSecs(it, p) })
                }
            }
        }
        val total = raw.sumOf { it.share }.coerceAtLeast(1.0)
        return raw.map { l -> (l.share / total).let { if (it < MIN_SHARE) BlockLabel("", "", it) else l.copy(share = it) } }
    }

    /** Every week of the plan with its sessions stacked in day order. */
    fun weeks(plan: Plan, done: Set<String>): List<WeekColumn> = plan.byWeek().entries.sortedBy { it.key }.map { (n, ws) ->
        WeekColumn(
            n,
            ws.sortedBy { it.epochDay }.map { w ->
                val (km, min) = w.estimate(plan.paces)
                WeekBlock(w.id, if (plan.profile.beginner) min else km, keyZone(w), w.id in done)
            },
            race = ws.any { it.type == SessionType.RACE },
        )
    }

    /** The week the plan is in on [today]: the week of the next session, or the last week once they're all past. */
    fun currentWeek(plan: Plan, today: Long): Int = plan.workouts.firstOrNull { it.epochDay >= today }?.week ?: plan.weeks

    /** Monday to Sunday of the week [today] is in. */
    fun strip(plan: Plan?, done: Set<String>, runDays: Set<Long>, today: Long): List<DayDot> {
        val monday = PlanBuilder.mondayOf(today)
        return (0 until 7).map { i ->
            val day = monday + i
            val w = plan?.on(day)
            DayDot(day, w, w != null && w.id in done, day in runDays, day == today)
        }
    }
}

/** What the "next workout" widget says. [startId] is the session its button starts, null when there's nothing to start. */
data class NextUp(val label: String, val title: String, val workout: Workout?, val startId: String?, val km: Double? = null, val minutes: Int? = null)

/** The countdown widget: "9", "days to go" and how much of the plan is done, 0..1. */
data class Countdown(val big: String, val small: String, val done: Double)

/** The "this week" widget: run so far and planned, in km (minutes for beginners). */
data class WeekGlance(val ran: Double, val planned: Double, val unit: String, val days: List<DayDot>)

object Widgets {
    fun next(plan: Plan?, done: Set<String>, today: Long): NextUp {
        if (plan == null) return NextUp("RunPlan", "Set up your plan", null, null)
        val status = Progress.planStatus(plan, done, today)
        if (status.finished) return NextUp("Plan complete", "Start a new plan", null, null)
        val now = plan.on(today)
        val w = if (now != null && now.id !in done) now else Progress.nextSession(plan, done, today + 1)
        if (w == null) return NextUp("Today", if (now != null) "All done" else "Rest day", null, null)
        val (km, min) = w.estimate(plan.paces)
        val label = when {
            w.epochDay == today -> "Today"
            now != null -> "Done today. Next, ${Ease.dayWord(w.epochDay, today).removePrefix("on ")}"
            else -> "Rest day. Next, ${Ease.dayWord(w.epochDay, today).removePrefix("on ")}"
        }
        return NextUp(label, w.type.label, w, w.id.takeIf { w.epochDay == today }, km.takeIf { !plan.profile.beginner }, roundHalfUp(min).toInt())
    }

    fun countdown(plan: Plan?, done: Set<String>, today: Long): Countdown {
        if (plan == null) return Countdown("–", "no plan yet", 0.0)
        val s = Progress.planStatus(plan, done, today)
        val fraction = if (s.total == 0) 0.0 else s.done.toDouble() / s.total
        val end = if (plan.profile.beginner) "to go" else "to race day"
        return when {
            s.finished -> Countdown("✓", "plan done", 1.0)
            s.daysLeft == 0L -> Countdown(if (plan.profile.beginner) "Last day" else "Race day", "today", fraction)
            else -> Countdown("${s.daysLeft}", "${if (s.daysLeft == 1L) "day" else "days"} $end", fraction)
        }
    }

    fun week(plan: Plan?, done: Set<String>, runs: List<RunStat>, today: Long): WeekGlance {
        val beginner = plan?.profile?.beginner == true
        val monday = PlanBuilder.mondayOf(today)
        val week = runs.filter { it.epochDay in monday until monday + 7 }
        val planned = plan?.workouts?.filter { it.epochDay in monday until monday + 7 }.orEmpty()
            .sumOf { w -> w.estimate(plan!!.paces).let { if (beginner) it.second else it.first } }
        return WeekGlance(
            ran = if (beginner) week.sumOf { it.sec } / 60 else week.sumOf { it.metres } / 1000,
            planned = planned, unit = if (beginner) "min" else "km",
            days = PlanView.strip(plan, done, runs.map { it.epochDay }.toSet(), today),
        )
    }
}
