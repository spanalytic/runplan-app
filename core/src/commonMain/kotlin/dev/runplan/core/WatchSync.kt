package dev.runplan.core

/*
 * What a watch that records on its own needs from the phone, and what it sends back:
 *
 *   phone -> watch: [WatchPlan], the next two weeks of sessions with every step's target worked out,
 *                   so the watch needs no plan rules, no paces and no phone nearby.
 *   watch -> phone: [WatchRun], the finished run with its track, saved like a run recorded on the phone.
 *
 * Both are plain text (fields split by a control character), so any watch can read and write them.
 * Fields are only ever added at the end of a line, and unknown lines are skipped, so an older app on
 * one side still understands a newer one on the other.
 */

private const val SEP = "\u001F"
private fun row(vararg f: Any?): String = f.joinToString(SEP) { (it ?: "").toString().replace(SEP, " ").replace('\n', ' ') }
private fun String.num(): Double = toDoubleOrNull() ?: Double.NaN
private fun flag(b: Boolean) = if (b) 1 else 0

/** A session as the watch shows and coaches it. [id] is the workout's id, null for a free run. */
data class WatchSession(
    val id: String?,
    val epochDay: Long,
    val title: String,
    /** "About 45 min, 6.2 km". */
    val about: String,
    val steps: List<RunStep>,
    val done: Boolean = false,
) {
    companion object {
        /** Just run: no target and no end, and it ticks nothing off. */
        fun free(epochDay: Long) = WatchSession(
            null, epochDay, SessionType.FREE.label, "Run as you like",
            listOf(RunStep(SessionType.FREE.label, StepKind.INTERVAL, null, null, null, Double.NaN, Double.NaN)),
        )
    }
}

data class WatchPlan(
    val sessions: List<WatchSession>,
    val voice: Boolean = true,
    val paceAlerts: Boolean = true,
    val splits: Boolean = true,
    /** Ids of watch runs the phone has saved, newest first. The watch keeps each run until its id is here. */
    val saved: List<String> = emptyList(),
) {
    val coach: CoachSettings get() = CoachSettings(voice, paceAlerts, splits)

    fun on(epochDay: Long): WatchSession? = sessions.firstOrNull { it.epochDay == epochDay }

    /** The next session still to do after [epochDay]. */
    fun nextAfter(epochDay: Long): WatchSession? = sessions.filter { it.epochDay > epochDay && !it.done }.minByOrNull { it.epochDay }

    /** The other sessions still to do this week and next, soonest first (a missed one earlier this week too). */
    fun others(today: Long): List<WatchSession> = sessions.filter { !it.done && it.epochDay != today }.sortedBy { it.epochDay }

    fun encode(): ByteArray = buildString {
        append(row(MAGIC, VERSION, flag(voice), flag(paceAlerts), flag(splits))).append('\n')
        append(row("R", *saved.toTypedArray())).append('\n')
        for (s in sessions) {
            append(row("S", s.id, s.epochDay, s.title, s.about, flag(s.done))).append('\n')
            for (t in s.steps) append(
                row(
                    "T", t.label, t.kind.name, t.secs, t.metres, t.zone?.name, t.fast, t.slow, t.typical,
                    flag(t.hill), flag(t.walk), flag(t.runWalk), flag(t.lastRun),
                ),
            ).append('\n')
        }
    }.encodeToByteArray()

    companion object {
        private const val MAGIC = "RUNPLAN-PLAN"
        private const val VERSION = 1
        /** Far enough that a watch away from the phone for a while still has the next session. */
        const val DAYS = 14

        /** The sessions from Monday of [today]'s week to [DAYS] from now, as [plan] shows them. */
        fun of(plan: Plan?, done: Set<String>, today: Long, coach: CoachSettings, saved: List<String> = emptyList()) = WatchPlan(
            if (plan == null) emptyList() else plan.workouts.filter { it.epochDay in Analytics.mondayOf(today)..today + DAYS }.sortedBy { it.epochDay }.map { w ->
                val (km, min) = w.estimate(plan.paces)
                val time = "About ${Fmt.estimate(min * 60)}"
                WatchSession(
                    w.id, w.epochDay, w.type.label,
                    if (plan.profile.beginner) time else "$time, ${Fmt.km(km * 1000, 1)} km",
                    RunStep.flatten(w, plan.paces), w.id in done,
                )
            },
            coach.voice, coach.paceAlerts, coach.splits, saved,
        )

        /** Null if it isn't a plan. A session with a step this version can't read is left out. */
        fun decode(bytes: ByteArray): WatchPlan? {
            val lines = bytes.decodeToString().split('\n')
            val head = lines.first().split(SEP)
            if (head.getOrNull(0) != MAGIC) return null
            val out = ArrayList<WatchSession>()
            var cur: WatchSession? = null
            var steps = ArrayList<RunStep>()
            var ok = true
            var saved = emptyList<String>()
            fun close() { cur?.let { if (ok && steps.isNotEmpty()) out += it.copy(steps = steps) } }
            for (l in lines.drop(1)) {
                val f = l.split(SEP)
                when (f[0]) {
                    "R" -> saved = f.drop(1).filter { it.isNotEmpty() }
                    "S" -> {
                        close()
                        steps = ArrayList(); ok = true
                        cur = runCatching { WatchSession(f[1].ifEmpty { null }, f[2].toLong(), f[3], f[4], emptyList(), f[5] == "1") }.getOrNull()
                    }
                    "T" -> runCatching {
                        RunStep(
                            f[1], StepKind.valueOf(f[2]), f[3].toDoubleOrNull(), f[4].toDoubleOrNull(),
                            f[5].ifEmpty { null }?.let { Zone.valueOf(it) }, f[6].num(), f[7].num(), f[8].num(),
                            f[9] == "1", f[10] == "1", f[11] == "1", f[12] == "1",
                        )
                    }.onSuccess { steps += it }.onFailure { ok = false }
                }
            }
            close()
            return WatchPlan(out, head.getOrNull(2) != "0", head.getOrNull(3) != "0", head.getOrNull(4) != "0", saved)
        }
    }
}

/** A run recorded on a watch: the same things the phone saves about its own runs. */
data class WatchRun(
    /** Start time in ms, as for runs recorded on the phone. Saving the same run twice is harmless. */
    val id: String,
    val epochDay: Long,
    val workoutId: String?,
    val title: String,
    val startMs: Long,
    /** Start on the watch's own clock, the one the track's times are on. */
    val startClockMs: Long,
    val sec: Double,
    val metres: Double,
    val steps: List<StepResult>,
    val splits: List<Double>,
    val stepStartsMs: List<Long>,
    val points: List<TrackPoint> = emptyList(),
) {
    /** Everything but the track. While recording, this small part is rewritten and the track only added to. */
    fun head(): String = buildString {
        append(row(MAGIC, VERSION, id, epochDay, workoutId, title, startMs, startClockMs, sec, metres)).append('\n')
        for (s in steps) append(row("L", s.label, s.zoneCode, s.fast, s.slow, s.sec, s.metres)).append('\n')
        append(row("K", *splits.toTypedArray())).append('\n')
        append(row("B", *stepStartsMs.toTypedArray())).append('\n')
        append(TRACK).append('\n')
    }

    fun encode(): ByteArray = buildString {
        append(head())
        points.forEach { append(TrackCsv.line(it)).append('\n') }
    }.encodeToByteArray()

    /** "6.20 km in 35:12". */
    val summary: String get() = "${Fmt.km(metres)} km in ${Fmt.duration(sec)}"

    companion object {
        private const val MAGIC = "RUNPLAN-RUN"
        private const val VERSION = 1
        private const val TRACK = "TRACK"

        /** Null if it isn't a run or its first line is damaged. A track cut short is kept as far as it goes. */
        fun decode(bytes: ByteArray): WatchRun? = runCatching {
            val lines = bytes.decodeToString().split('\n')
            val h = lines.first().split(SEP)
            require(h[0] == MAGIC)
            val steps = ArrayList<StepResult>()
            var splits = emptyList<Double>()
            var starts = emptyList<Long>()
            val points = ArrayList<TrackPoint>()
            var track = false
            for (l in lines.drop(1)) {
                if (track) { TrackCsv.parse(l)?.let { points += it }; continue }
                val f = l.split(SEP)
                when (f[0]) {
                    "L" -> steps += StepResult(f[1], f[2], f[3].num(), f[4].num(), f[5].toDouble(), f[6].toDouble())
                    "K" -> splits = f.drop(1).mapNotNull { it.toDoubleOrNull() }
                    "B" -> starts = f.drop(1).mapNotNull { it.toLongOrNull() }
                    TRACK -> track = true
                }
            }
            WatchRun(
                h[2], h[3].toLong(), h[4].ifEmpty { null }, h[5], h[6].toLong(), h[7].toLong(), h[8].toDouble(), h[9].toDouble(),
                steps, splits, starts, points,
            )
        }.getOrNull()
    }
}

/** Names shared by the iPhone and Apple Watch apps for what they pass each other. */
object AppleLink {
    /** iPhone to watch: a [WatchPlan]. */
    const val PLAN = "plan"
    /** Watch to iPhone: a [WatchRun] file's id. */
    const val ID = "id"
    /** Watch to iPhone: just opened, so send the plan as it is now. */
    const val HELLO = "hello"
}
