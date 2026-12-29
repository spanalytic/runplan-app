package dev.runplan.core

import kotlin.math.max
import kotlin.math.min

/** A concrete step during a run (repeats expanded, pace band resolved). Band is NaN when there is no target. */
data class RunStep(
    val label: String,
    val kind: StepKind,
    val secs: Double?,
    val metres: Double?,
    val zone: Zone?,
    val fast: Double,
    val slow: Double,
    /** Typical pace for this step (zone centre), for estimating duration. NaN when there is no zone. */
    val typical: Double = Double.NaN,
    /** Uphill by effort (or the way back down for a recovery). No pace target. */
    val hill: Boolean = false,
    /** Walked, not run (beginner sessions). */
    val walk: Boolean = false,
    /** Part of a beginner run/walk session: plain "run" and "walk" cues, no lap results. */
    val runWalk: Boolean = false,
    /** The last run of a run/walk session with several runs. */
    val lastRun: Boolean = false,
) {
    /** Stored/sent zone code: the zone, "H" for a hill effort, "W" for a walk, "" otherwise. */
    val zoneCode: String get() = zone?.code ?: when {
        walk -> WALK_CODE
        hill && kind == StepKind.INTERVAL -> HILL_CODE
        else -> ""
    }
    /** Zone used to colour and size the step in a workout shape: hill efforts show as hard, untargeted runs as easy. */
    val shapeZone: Zone? get() = shapeZoneOf(zone, kind, hill, walk)
    val hasTarget: Boolean get() = zone != null && fast.isFinite()
    /** Only a "no faster than" limit (easy running): there is no too-slow. */
    val capOnly: Boolean get() = hasTarget && !slow.isFinite()
    val isOpen: Boolean get() = secs == null && metres == null

    fun describe(): String {
        val amt = when {
            metres != null -> Fmt.distance(metres)
            secs != null -> if (secs < 120 && secs % 60 != 0.0) "${secs.toLong()} s" else Fmt.minutes(secs)
            else -> "Open"
        }
        return when {
            hasTarget -> "$amt @ ${Fmt.band(fast, slow)}"
            kind == StepKind.READY && isOpen -> "tap Continue"
            kind == StepKind.READY -> "$amt countdown"
            walk -> "$amt walk"
            runWalk -> "$amt run"
            hill && isOpen -> if (label == TO_HILL) "tap Next when you're there" else "tap Next at the bottom"
            hill && kind == StepKind.INTERVAL -> "$amt hard uphill"
            hill && kind == StepKind.RECOVERY -> "$amt rest"
            kind == StepKind.RECOVERY -> "$amt jog"
            else -> amt
        }
    }

    companion object {
        const val HILL_CODE = "H"
        const val WALK_CODE = "W"
        const val TO_HILL = "To the hill"
        /** A step's name for the screen: "Rep 2 of 5" is stored, "Interval 2 of 5" is shown, as the voice says it. */
        fun shown(label: String): String = if (label.startsWith("Rep ")) "Interval " + label.removePrefix("Rep ") else label

        /** The open wait between a race's warm-up and the race; it ends when you tap Continue. */
        const val READY_TO_RACE = "Ready to race"

        fun flatten(w: Workout, p: Paces): List<RunStep> {
            if (w.type == SessionType.RUN_WALK || w.type == SessionType.NON_STOP) return runWalkSteps(w)
            val out = ArrayList<RunStep>()
            fun add(st: Step, label: String) {
                val (f, s) = st.zone?.let { p.target(it) } ?: (Double.NaN to Double.NaN)
                out += RunStep(label, st.kind, st.secs, st.metres, st.zone, f, s, st.zone?.let { p.centre(it) } ?: Double.NaN, st.hill, st.walk)
            }
            fun baseLabel(st: Step) = when (st.kind) {
                StepKind.WARMUP -> "Warm-up"
                StepKind.COOLDOWN -> "Cool-down"
                StepKind.RECOVERY -> "Recovery"
                StepKind.INTERVAL -> if (w.type == SessionType.FREE) "Free run" else st.zone?.label ?: "Run"
                StepKind.READY -> if (st.isOpen) READY_TO_RACE else "Get ready"
            }
            for (b in w.blocks) when (b) {
                is Single -> add(b.step, if (b.step.hill && b.step.isOpen) TO_HILL else baseLabel(b.step))
                is Repeat -> for (i in 1..b.times) for (st in b.steps) {
                    val lbl = when (st.kind) {
                        StepKind.INTERVAL -> when {
                            !st.hill -> "Rep $i of ${b.times}"
                            w.type == SessionType.HILL_SPRINTS -> "Hill sprint $i of ${b.times}"
                            else -> "Hill rep $i of ${b.times}"
                        }
                        StepKind.RECOVERY -> when {
                            !st.hill -> "Recovery $i of ${b.times}"
                            st.isOpen -> "Back down"
                            else -> "Rest"
                        }
                        else -> baseLabel(st)
                    }
                    add(st, lbl)
                }
            }
            return out
        }

        /** Beginner session: "Warm-up walk", "Run 1 of 8", "Walk", ..., "Cool-down walk". No pace targets. */
        private fun runWalkSteps(w: Workout): List<RunStep> {
            val flat = w.flatSteps()
            val runs = flat.count { !it.walk }
            var n = 0
            return flat.map { st ->
                val label = when {
                    st.walk && st.kind == StepKind.WARMUP -> "Warm-up walk"
                    st.walk && st.kind == StepKind.COOLDOWN -> "Cool-down walk"
                    st.walk -> "Walk"
                    runs > 1 -> "Run ${++n} of $runs"
                    else -> "Run"
                }
                RunStep(
                    label, st.kind, st.secs, st.metres, null, Double.NaN, Double.NaN,
                    walk = st.walk, runWalk = true, lastRun = !st.walk && runs > 1 && n == runs,
                )
            }
        }
    }
}

enum class PaceStatus { NONE, IN_BAND, SLOW, FAST }

/** Things the phone should say or the watch should buzz for. */
sealed interface Cue {
    /** A new step begins. [prev] is the step just finished (null at the start of the run). */
    data class StepStart(
        val step: RunStep, val index: Int, val count: Int, val next: RunStep?, val prev: StepResult?,
        /** The step before was a [StepKind.READY] countdown that already announced this one. */
        val afterCountdown: Boolean = false,
        /** The step before was a recovery jog, whose result isn't read out. */
        val prevRecovery: Boolean = false,
        /** The countdown before this step already said "Go!", so the start needs no words. */
        val countedIn: Boolean = false,
    ) : Cue
    /** "10 seconds left" / "200 metres to go" (no full stop), announcing what comes next. */
    data class Countdown(val left: String, val next: RunStep?) : Cue
    data class Remaining(val text: String) : Cue
    /** Halfway through a step of 2 minutes or more, with the pace so far. */
    data class Halfway(val pace: Double, val step: RunStep) : Cue
    data class PaceAlert(val tooSlow: Boolean, val pace: Double, val step: RunStep) : Cue
    /** [live] is set in a race: the finish time the runner is on for. */
    data class Split(val km: Int, val secPerKm: Double, val live: RaceLive? = null) : Cue
    /**
     * The run is over. [lastLap] is the final step's result, null when the workout was a single
     * step (the summary already says it). [onTarget] of [targeted] paced steps were on or ahead of target.
     */
    data class Finished(
        val distanceM: Double,
        val sec: Double,
        val lastLap: StepResult?,
        val onTarget: Int = 0,
        val targeted: Int = 0,
    ) : Cue

    /**
     * Text for text-to-speech. Targets are spoken as the middle of the band. Each cue is written
     * as plain sentences: colons and label fragments ("Next: rep,") made the voice pause mid-phrase.
     */
    fun speech(): String = when (this) {
        is StepStart -> when {
            step.runWalk -> runWalkStart(this)
            step.kind == StepKind.READY && step.isOpen ->
                "Warm-up done. Tap Continue when the race starts." +
                    (next?.takeIf { it.hasTarget }?.let { " Your target is ${spokenPace((it.fast + it.slow) / 2)} per kilometre." } ?: "")
            step.kind == StepKind.READY ->
                "Get ready" + (next?.let { " to ${action(it)}" } ?: "") + "."
            // "Three. Two. One. Go!" was spoken as one utterance at the end of the countdown
            countedIn -> ""
            afterCountdown -> "Go!"
            step.hill && step.isOpen && step.label == RunStep.TO_HILL ->
                "Jog to the bottom of your hill and tap Next when you're there." + (prev?.let { " " + spokenResult(it) } ?: "")
            step.hill && step.isOpen ->
                if (next?.kind == StepKind.READY) "Jog back down and tap Next at the bottom to start the countdown."
                else "That was the last one. Jog back down and tap Next for the cool-down."
            // said the moment the effort ends, so it starts with what to do
            step.hill && step.kind == StepKind.RECOVERY ->
                "Stop and rest" + (step.secs?.let { " for ${spokenDuration(it)}" } ?: "") + "." + (prev?.let { " " + spokenResult(it) } ?: "")
            // a recovery jog: how long it lasts and how the rep went, no pace
            step.kind == StepKind.RECOVERY -> sentence(action(step)) + (prev?.let { " " + spokenResult(it) } ?: "")
            else -> buildString {
                append(if (index == 0) "Let's go." else opener(step)).append(' ')
                append(sentence(action(step)))
                // nothing about the recovery jog just finished
                if (!prevRecovery) prev?.let { append(' ').append(spokenResult(it)) }
            }
        }
        // the 10 s rest at the top of a hill rep needs no announcing
        is Countdown -> when {
            next == null || (next.hill && next.kind == StepKind.RECOVERY && !next.isOpen) -> "$left."
            next.runWalk -> "$left, then " + when {
                next.walk && next.kind == StepKind.COOLDOWN -> "cool down with a walk."
                next.walk -> "walk."
                else -> "run for ${spokenDuration(next.secs ?: 0.0)}."
            }
            // not "rep": text-to-speech reads "Next rep" as "next representation"
            isRep(next) -> "$left. Next interval is ${action(next)}."
            else -> "$left, then ${action(next)}."
        }
        is Remaining -> text
        is Halfway -> if (step.runWalk) "Halfway. Keep it steady and easy." else "Halfway. You're averaging ${spokenPace(pace)} per kilometre" +
            (verdict(pace, step.fast, step.slow)?.let { ", $it" } ?: "") + "."
        is PaceAlert -> when {
            step.capOnly -> "Ease off, you're at ${spokenPace(pace)}. Keep it slower than ${spokenPace(step.fast)}."
            else -> (if (tooSlow) "Speed up" else "Slow down") +
                ", you're at ${spokenPace(pace)} and the target is ${spokenPace((step.fast + step.slow) / 2)}."
        }
        is Split -> "Kilometre $km in ${spokenPace(secPerKm)}." + (live?.let { " " + spokenLive(it) } ?: "")
        is Finished -> buildString {
            append("Workout complete, good job.")
            lastLap?.let { append(' ').append(spokenResult(it)) }
            append(" You ran ").append(spokenDistance(distanceM)).append(" in ").append(spokenDuration(sec))
            if (distanceM >= 100) append(", averaging ").append(spokenPace(sec / (distanceM / 1000))).append(" per kilometre")
            append('.')
            if (targeted > 0) append(" $onTarget of $targeted paced ${if (targeted == 1) "step was" else "steps were"} on target.")
        }
    }

    companion object {
        /** Beginner cues: short and plain, no paces or lap results. */
        private fun runWalkStart(c: StepStart): String {
            val st = c.step
            val amt = spokenDuration(st.secs ?: 0.0)
            return when {
                st.walk && st.kind == StepKind.WARMUP -> "Let's go. Start by walking briskly for $amt."
                st.walk && st.kind == StepKind.COOLDOWN ->
                    (if (c.prev?.zoneCode != RunStep.WALK_CODE) "That's all the running done. " else "") + "Cool down by walking for $amt."
                st.walk -> (if (c.next?.kind == StepKind.COOLDOWN) "That's all the running done. " else "") + "Walk for $amt."
                else -> "Run for $amt, nice and easy." + if (st.lastRun) " Last one!" else ""
            }
        }

        private fun opener(st: RunStep): String = when (st.kind) {
            StepKind.WARMUP -> "Let's go."
            StepKind.COOLDOWN -> "Last one."
            StepKind.RECOVERY -> "Recover."
            StepKind.READY -> "Get ready."
            StepKind.INTERVAL -> if (st.hill || (st.zone != null && st.zone != Zone.E)) "Go!" else "Keep going."
        }

        private fun isRep(st: RunStep) = st.kind == StepKind.INTERVAL && !st.hill && st.label.startsWith("Rep ")

        private fun sentence(phrase: String) = phrase.replaceFirstChar { it.uppercase() } + "."

        /**
         * What to do in a step, as a phrase that reads on after "then" or "Next interval is":
         * "warm up for 15 minutes, no faster than 6 43 per kilometre", "3 minutes at 5 47 per kilometre",
         * "recover for 2 minutes", "run hard uphill for 1 minute".
         */
        fun action(st: RunStep): String {
            val amt = when {
                st.metres != null -> spokenDistance(st.metres)
                st.secs != null -> spokenDuration(st.secs)
                else -> null
            }
            val target = when {
                st.capOnly -> ", no faster than ${spokenPace(st.fast)} per kilometre"
                st.hasTarget -> " at ${spokenPace((st.fast + st.slow) / 2)} per kilometre"
                else -> ""
            }
            fun forAmt(verb: String) = if (amt != null) "$verb for $amt" else verb
            return when {
                st.hill && st.isOpen -> if (st.label == RunStep.TO_HILL) "jog to the bottom of your hill" else "jog back down"
                st.hill && st.kind == StepKind.INTERVAL -> forAmt(if (st.label.startsWith("Hill sprint")) "sprint hard uphill" else "run hard uphill")
                st.hill && st.kind == StepKind.RECOVERY -> forAmt("rest")
                st.kind == StepKind.READY -> if (st.isOpen) "get ready to race" else forAmt("get ready")
                st.kind == StepKind.WARMUP -> forAmt("warm up") + target
                st.kind == StepKind.COOLDOWN -> forAmt("cool down") + target
                st.kind == StepKind.RECOVERY -> forAmt("recover")
                amt == null -> "run as you like"
                isRep(st) -> amt + target
                st.zone == Zone.E -> "easy running for $amt$target"
                st.zone != null -> "${st.zone.word} for $amt$target"
                else -> "run for $amt"
            }
        }

        /** "That lap was 533 metres in 3 minutes, at 5 38 per kilometre, 4 seconds faster than target." */
        fun spokenResult(r: StepResult): String = buildString {
            append("That lap was ")
            if (r.metres >= 10) {
                append(spokenDistance(r.metres)).append(" in ").append(spokenDuration(r.sec))
                if (r.pace.isFinite()) append(", at ").append(spokenPace(r.pace)).append(" per kilometre")
                verdict(r.pace, r.fast, r.slow)?.let { append(", ").append(it) }
            } else append(spokenDuration(r.sec))
            append('.')
        }

        /** "on target", "12 seconds faster than target", or null when there is no target. */
        fun verdict(pace: Double, fast: Double, slow: Double): String? {
            if (!fast.isFinite() || !pace.isFinite()) return null
            if (!slow.isFinite()) return if (pace < fast - 3) "${roundHalfUp(fast - pace)} seconds faster than the easy limit" else "on target"
            return when {
                pace < fast - 3 -> "${roundHalfUp(fast - pace)} seconds faster than target"
                pace > slow + 3 -> "${roundHalfUp(pace - slow)} seconds slower than target"
                else -> "on target"
            }
        }

        /** "You're on for 26 58, 7 seconds ahead." */
        fun spokenLive(l: RaceLive): String {
            val off = roundHalfUp(kotlin.math.abs(l.aheadSec))
            val finish = roundHalfUp(l.finishSec).toDouble()
            // hours and minutes are enough for a long race
            val time = if (finish < 3600) spokenPace(finish) else spokenDuration(roundHalfUp(finish / 60) * 60.0)
            return "You're on for $time, " +
                (if (off < RaceLive.ON_PLAN_SEC) "right on plan" else "${spokenDuration(off.toDouble())} ${if (l.aheadSec > 0) "ahead" else "behind"}") + "."
        }

        fun spokenPace(s: Double): String {
            if (!s.isFinite()) return ""
            val r = roundHalfUp(s)
            val sec = r % 60
            return "${r / 60} ${if (sec < 10) "oh $sec" else "$sec"}".replace(" oh 0", " flat")
        }

        fun spokenDuration(sec: Double): String {
            val s = roundHalfUp(sec)
            val h = s / 3600
            val m = (s % 3600) / 60
            val ss = s % 60
            val parts = ArrayList<String>()
            if (h > 0) parts += "$h ${if (h == 1L) "hour" else "hours"}"
            if (m > 0) parts += "$m ${if (m == 1L) "minute" else "minutes"}"
            if (ss > 0 && h == 0L) parts += "$ss ${if (ss == 1L) "second" else "seconds"}"
            return parts.joinToString(" ").ifEmpty { "0 seconds" }
        }

        fun spokenDistance(m: Double): String = when {
            m < 1000 -> "${roundHalfUp(m)} metres"
            m % 1000 == 0.0 -> "${(m / 1000).toLong()} kilometres".replace("^1 kilometres".toRegex(), "1 kilometre")
            else -> "${fixed(m / 1000, 1)} kilometres"
        }
    }
}

/** Snapshot sent to the UI and the watch once a second. */
data class RunState(
    val title: String,
    val stepLabel: String,
    val stepIndex: Int,
    val stepCount: Int,
    val zoneCode: String,
    val fast: Double,
    val slow: Double,
    val pace: Double,
    val avgPace: Double,
    val status: PaceStatus,
    val stepRemaining: Double,        // seconds or metres, NaN for open steps
    val remainingIsDistance: Boolean,
    val stepProgress: Double,         // 0..1, NaN for open steps
    val elapsedSec: Double,
    val distanceM: Double,
    val paused: Boolean,
    val finished: Boolean,
    val nextLabel: String,
    val gpsOk: Boolean,
    val lapPace: Double = Double.NaN,  // average pace so far in this step
    val raceFinishSec: Double = Double.NaN,  // in a race: the finish time the runner is on for
    val raceAheadSec: Double = Double.NaN,   // and how far ahead of the race plan (negative = behind)
) {
    val race: RaceLive? get() = if (raceFinishSec.isFinite() && raceAheadSec.isFinite()) RaceLive(raceFinishSec, raceAheadSec) else null

    /** Compact wire format for the watch (no JSON dependency in core). */
    fun encode(): ByteArray = listOf(
        title, stepLabel, stepIndex, stepCount, zoneCode, fast, slow, pace, avgPace, status.name,
        stepRemaining, remainingIsDistance, stepProgress, elapsedSec, distanceM, paused, finished, nextLabel, gpsOk, lapPace,
        raceFinishSec, raceAheadSec,
    ).joinToString(SEP) { it.toString().replace(SEP, " ") }.encodeToByteArray()

    companion object {
        private const val SEP = "\u001F"

        fun decode(bytes: ByteArray): RunState? = runCatching {
            val f = bytes.decodeToString().split(SEP)
            RunState(
                f[0], f[1], f[2].toInt(), f[3].toInt(), f[4], f[5].toDouble(), f[6].toDouble(),
                f[7].toDouble(), f[8].toDouble(), PaceStatus.valueOf(f[9]), f[10].toDouble(), f[11].toBoolean(),
                f[12].toDouble(), f[13].toDouble(), f[14].toDouble(), f[15].toBoolean(), f[16].toBoolean(), f[17], f[18].toBoolean(),
                // older phones don't send these
                f.getOrNull(19)?.toDoubleOrNull() ?: Double.NaN,
                f.getOrNull(20)?.toDoubleOrNull() ?: Double.NaN,
                f.getOrNull(21)?.toDoubleOrNull() ?: Double.NaN,
            )
        }.getOrNull()

        val IDLE = RunState("", "Waiting for run", 0, 0, "", Double.NaN, Double.NaN, Double.NaN, Double.NaN,
            PaceStatus.NONE, Double.NaN, false, Double.NaN, 0.0, 0.0, false, false, "", false)
    }
}

data class StepResult(
    val label: String,
    val zoneCode: String,
    val fast: Double,
    val slow: Double,
    val sec: Double,
    val metres: Double,
) {
    val pace: Double get() = if (metres > 10) sec / (metres / 1000) else Double.NaN
    /** Ceiling only (easy): slow is +Inf in memory and NaN once stored, so test "not finite". */
    val capOnly: Boolean get() = fast.isFinite() && !slow.isFinite()
    /** Inside the target band, with [GRACE] either side; for a ceiling, no faster than it. */
    val hit: Boolean? get() = when {
        !fast.isFinite() || !pace.isFinite() -> null
        capOnly -> pace >= fast - GRACE
        else -> pace in (fast - GRACE)..(slow + GRACE)
    }
    /** At target pace or faster; for a ceiling, kept under it. */
    val onOrAhead: Boolean? get() = when {
        !fast.isFinite() || !pace.isFinite() -> null
        capOnly -> hit
        else -> pace <= slow + GRACE
    }

    companion object {
        /** Seconds per km a result can miss its target by and still count. */
        const val GRACE = 3.0
    }
}

/**
 * Pure step/cue logic. The phone's service feeds it active (non-paused) time and
 * cumulative distance; it advances steps and emits [Cue]s. No Android dependencies.
 */
class RunEngine(val title: String, val steps: List<RunStep>) {
    init { require(steps.isNotEmpty()) }

    var index = 0; private set
    var finished = false; private set
    private var stepStartMs = 0L
    private var stepStartM = 0.0
    /** Active time and distance at the last update; frozen once [finished], so they match the spoken summary. */
    var elapsedMs = 0L; private set
    var distanceM = 0.0; private set
    private var pace = Double.NaN
    private var outSinceMs = -1L
    private var lastAlertMs = -1_000_000L
    private var alertsThisStep = 0
    private val said = HashSet<String>()
    /** (elapsed ms, distance) each time the distance moved, for the last 50 s. */
    private val recent = ArrayDeque<Pair<Long, Double>>()
    private var nextSplitKm = 1
    private var lastSplitMs = 0L
    private var stepSplitKm = 1
    private var stepSplitMs = 0L
    val results = ArrayList<StepResult>()
    val splits = ArrayList<Double>()

    val current: RunStep get() = steps[index]
    /** Race day (it waits for Continue before the race): km updates count from the start of each step. */
    private val isRace = steps.any { it.kind == StepKind.READY && it.isOpen }
    private val raceStep: Int? = RacePlan.raceStep(steps)
    /** How the race should be paced; null when this isn't race day. */
    val racePlan: RacePlan? = raceStep?.let { RacePlan.of(steps[it]) }

    /** While racing: the finish time the runner is on for. Null before the race and in its first moments. */
    fun raceLive(): RaceLive? = if (!finished && index == raceStep) racePlan?.live(stepM(), stepSec()) else null

    fun start(): List<Cue> = listOf(Cue.StepStart(current, 0, steps.size, steps.getOrNull(1), null))

    private fun stepSec() = (elapsedMs - stepStartMs) / 1000.0
    private fun stepM() = distanceM - stepStartM

    /** Seconds or metres left in the current step (NaN if open). */
    private fun remaining(): Double = when {
        current.metres != null -> current.metres!! - stepM()
        current.secs != null -> current.secs!! - stepSec()
        else -> Double.NaN
    }

    /** Average pace since the step started (NaN for the first 10 s / 20 m). */
    fun lapPace(): Double = if (stepSec() >= 10 && stepM() >= 20) stepSec() / (stepM() / 1000) else Double.NaN

    /**
     * Pace used for on/off-target display: distance over the last 20 s (or since the step
     * started), which is far steadier than the second-by-second display.
     */
    private fun steadyPace(): Double = paceOver(20_000, 12.0, 15.0).takeIf(Double::isFinite) ?: pace

    /** Pace for spoken alerts: over a longer window, so GPS wobble and corners don't trigger them. NaN until there is enough. */
    private fun alertPace(): Double = paceOver(ALERT_WINDOW_MS, ALERT_WINDOW_MS / 2000.0, 40.0)

    /**
     * Distance over the last [windowMs] (or since the step started); NaN with less than [minSec] or [minM].
     * Measured from one GPS fix to another: between them the clock runs on but the distance doesn't, which
     * made a steady runner look slow for a moment ("Speed up" on and off early in an interval).
     */
    private fun paceOver(windowMs: Long, minSec: Double, minM: Double): Double {
        val end = recent.lastOrNull() ?: return Double.NaN
        val since = maxOf(stepStartMs, end.first - windowMs)
        val start = recent.firstOrNull { it.first >= since } ?: return Double.NaN
        val sec = (end.first - start.first) / 1000.0
        val m = end.second - start.second
        return if (sec >= minSec && m >= minM) sec / (m / 1000) else Double.NaN
    }

    /** Off target by enough to say so: [ALERT_MARGIN] s/km past the band (or the easy limit), on [alertPace]. */
    private fun alertStatus(): PaceStatus {
        val st = current
        val p = alertPace()
        if (!st.hasTarget || !p.isFinite()) return PaceStatus.NONE
        return when {
            st.slow.isFinite() && p > st.slow + ALERT_MARGIN -> PaceStatus.SLOW
            p < st.fast - ALERT_MARGIN -> PaceStatus.FAST
            else -> PaceStatus.IN_BAND
        }
    }

    fun status(): PaceStatus {
        val st = current
        val p = steadyPace()
        if (!st.hasTarget || !p.isFinite()) return PaceStatus.NONE
        return when {
            p > st.slow + 3 -> PaceStatus.SLOW
            p < st.fast - 3 -> PaceStatus.FAST
            else -> PaceStatus.IN_BAND
        }
    }

    /**
     * @param elapsedMs active time since start (excludes pauses)
     * @param distanceM cumulative distance
     * @param pace smoothed current pace s/km (NaN if unknown)
     */
    fun update(elapsedMs: Long, distanceM: Double, pace: Double): List<Cue> {
        if (finished) return emptyList()
        this.elapsedMs = elapsedMs
        this.distanceM = distanceM
        this.pace = pace
        // standing still counts too: no movement for a few seconds is a reading in itself
        if (recent.lastOrNull().let { it == null || distanceM != it.second || elapsedMs - it.first >= STILL_MS }) recent.addLast(elapsedMs to distanceM)
        while (recent.size > 2 && elapsedMs - recent.first().first > ALERT_WINDOW_MS + 5_000) recent.removeFirst()
        val cues = ArrayList<Cue>()

        // Spoken km updates only on longer continuous steps, so reps aren't cluttered, and not
        // while waiting for the race to start.
        val st0 = current
        val longStep = (st0.metres ?: 0.0) >= 2000 || (st0.secs ?: 0.0) >= 480 || (st0.isOpen && !st0.hill && st0.kind != StepKind.READY)
        // whole-run km splits, kept for the run's splits chart and spoken in every workout but a race
        while (distanceM >= nextSplitKm * 1000.0) {
            val sec = (elapsedMs - lastSplitMs) / 1000.0
            splits += sec
            lastSplitMs = elapsedMs
            if (longStep && !isRace) cues += Cue.Split(nextSplitKm, sec)
            nextSplitKm++
        }
        // race day: spoken km updates count from the start of the step, so the race says
        // "Kilometre 1" one kilometre into the race, not into the warm-up
        while (stepM() >= stepSplitKm * 1000.0) {
            val sec = (elapsedMs - stepSplitMs) / 1000.0
            stepSplitMs = elapsedMs
            // at the finish line the summary follows, so the last kilometre doesn't say it too
            val left = (current.metres ?: 0.0) - stepM()
            if (longStep && isRace) cues += Cue.Split(stepSplitKm, sec, if (left > 100) raceLive() else null)
            stepSplitKm++
        }

        val rem = remaining()
        // countdown to a tap-started rep, as one utterance so every word is heard (separate one-word
        // utterances were dropped after the first). Timed so "Go!" lands as the rep starts.
        if (current.kind == StepKind.READY && rem <= COUNT_IN_SEC && rem > 0 && said.add("go")) cues += Cue.Remaining(COUNT_IN)
        if (rem.isFinite() && rem <= 0) {
            cues += advance()
            return cues
        }

        // halfway, countdowns
        val st = current
        val next = steps.getOrNull(index + 1)
        val half = when {
            st.secs != null && st.secs >= 120 -> stepSec() >= st.secs / 2
            st.metres != null && st.metres >= 1000 -> stepM() >= st.metres / 2
            else -> false
        }
        if (half && !st.walk && st.kind != StepKind.RECOVERY && said.add("half")) {
            val sofar = if (stepM() >= 20) stepSec() / (stepM() / 1000) else Double.NaN
            if (sofar.isFinite()) cues += Cue.Halfway(sofar, st)
        }
        // Near the end of the workout the last step's cue says so. Steps too short for it to fit
        // without clashing with the step's own start or halfway cues get none.
        val last = next == null
        if (st.secs != null && st.secs >= 180 && rem <= 60 && rem > 15 && said.add("60"))
            cues += Cue.Remaining(if (last) "One minute left in the workout." else "One minute left.")
        if (st.secs != null && st.secs >= 30 && rem <= 10 && said.add("10")) cues += Cue.Countdown("10 seconds left", next)
        if (st.metres != null && st.metres >= (if (last) 500.0 else 1000.0) && rem <= 200 && said.add("200"))
            cues += if (last) Cue.Remaining("200 metres left in the workout.") else Cue.Countdown("200 metres to go", next)

        // pace alerts, only when well off target for a while: settle into the step, then
        // [ALERT_SUSTAIN_MS] continuously off target, then at most every [ALERT_GAP_MS].
        // Easy-limit alerts back off (1, 2, then 3 minutes apart) so they don't nag.
        val s = alertStatus()
        val alertable = st.hasTarget && st.kind == StepKind.INTERVAL &&
            stepSec() * 1000 >= ALERT_SETTLE_MS && (st.zone != Zone.E || s == PaceStatus.FAST) &&
            // not in the last moments of a step: it would hold up the next step's cue
            !(rem <= (if (st.metres != null) 50.0 else 15.0))
        if (alertable && (s == PaceStatus.SLOW || s == PaceStatus.FAST)) {
            if (outSinceMs < 0) outSinceMs = elapsedMs
            val gap = if (st.capOnly) 60_000L * alertsThisStep.coerceIn(1, 3) else ALERT_GAP_MS
            if (elapsedMs - outSinceMs >= ALERT_SUSTAIN_MS && elapsedMs - lastAlertMs >= gap) {
                cues += Cue.PaceAlert(s == PaceStatus.SLOW, alertPace(), st)
                lastAlertMs = elapsedMs
                alertsThisStep++
            }
        } else {
            outSinceMs = -1
        }
        return cues
    }

    /** Close the current step and move on (also used for "skip"). */
    fun advance(): List<Cue> {
        if (finished) return emptyList()
        val done = StepResult(current.label, current.zoneCode, current.fast, current.slow, stepSec(), stepM())
        results += done
        val countedIn = "go" in said
        stepStartMs = elapsedMs
        stepStartM = distanceM
        stepSplitKm = 1
        stepSplitMs = elapsedMs
        said.clear()
        outSinceMs = -1
        lastAlertMs = -1_000_000L
        alertsThisStep = 0
        return if (index + 1 >= steps.size) {
            finished = true
            listOf(finishedCue(done))
        } else {
            index++
            val before = steps[index - 1]
            listOf(Cue.StepStart(
                current, index, steps.size, steps.getOrNull(index + 1), done,
                afterCountdown = before.kind == StepKind.READY,
                prevRecovery = before.kind == StepKind.RECOVERY,
                countedIn = before.kind == StepKind.READY && countedIn,
            ))
        }
    }

    companion object {
        /** Spoken pace alerts: how far past the target (s/km), over what window, for how long, how often. */
        const val ALERT_MARGIN = 15.0
        const val ALERT_WINDOW_MS = 45_000L
        private const val STILL_MS = 3_000L
        const val ALERT_SETTLE_MS = 45_000L
        const val ALERT_SUSTAIN_MS = 20_000L
        const val ALERT_GAP_MS = 90_000L
        /** The spoken count-in at the end of a get-ready step, and how many seconds before the end it starts. */
        const val COUNT_IN = "Three. Two. One. Go!"
        const val COUNT_IN_SEC = 3.0
    }

    /** Step results so far, including the step in progress, without ending it (for saving progress mid-run). */
    fun resultsSoFar(): List<StepResult> =
        if (finished) results.toList()
        else results + StepResult(current.label, current.zoneCode, current.fast, current.slow, stepSec(), stepM())

    /** End early: record the partial step. */
    fun finish(): List<Cue> {
        if (finished) return emptyList()
        val done = StepResult(current.label, current.zoneCode, current.fast, current.slow, stepSec(), stepM())
        results += done
        finished = true
        return listOf(finishedCue(done))
    }

    private fun finishedCue(last: StepResult): Cue.Finished {
        val paced = results.mapNotNull { it.onOrAhead }
        return Cue.Finished(
            distanceM, elapsedMs / 1000.0,
            // beginners get a plain summary, without the cool-down walk read out as a lap
            lastLap = if (steps.size > 1 && !steps.first().runWalk) last else null,
            onTarget = paced.count { it }, targeted = paced.size,
        )
    }

    /**
     * What comes at step [i], for the screen. A countdown also names the step it leads into, so it's
     * clear that tapping Next starts the countdown, not the effort itself.
     */
    fun nextLabel(i: Int): String {
        val st = steps.getOrNull(i) ?: return ""
        val after = steps.getOrNull(i + 1)
        return if (st.kind == StepKind.READY && !st.isOpen && after != null) "${st.describe()}, then ${after.label} (${after.describe()})"
        else "${st.label}, ${st.describe()}"
    }

    fun state(paused: Boolean, gpsOk: Boolean): RunState {
        val st = current
        val live = raceLive()
        val rem = if (finished) 0.0 else remaining()
        val total = st.metres ?: st.secs
        val progress = if (total != null && total > 0) min(1.0, max(0.0, 1 - rem / total)) else Double.NaN
        return RunState(
            title = title,
            stepLabel = if (finished) "Done" else st.label,
            stepIndex = index,
            stepCount = steps.size,
            zoneCode = st.zoneCode,
            fast = st.fast,
            slow = st.slow,
            pace = pace,
            avgPace = if (distanceM > 50) elapsedMs / 1000.0 / (distanceM / 1000) else Double.NaN,
            status = if (finished) PaceStatus.NONE else status(),
            stepRemaining = rem,
            remainingIsDistance = st.metres != null,
            stepProgress = if (finished) 1.0 else progress,
            elapsedSec = elapsedMs / 1000.0,
            distanceM = distanceM,
            paused = paused,
            finished = finished,
            nextLabel = if (finished) "" else nextLabel(index + 1),
            gpsOk = gpsOk,
            lapPace = if (finished) Double.NaN else lapPace(),
            raceFinishSec = live?.finishSec ?: Double.NaN,
            raceAheadSec = live?.aheadSec ?: Double.NaN,
        )
    }
}
