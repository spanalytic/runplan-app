package dev.runplan.core

/**
 * What a watch shows during a run, ready to draw, so a Galaxy Watch and an Apple Watch say the same
 * things. Only the drawing is each watch's own.
 */
data class WatchFace(
    /** The step, or what to do about the pace: "Interval 2 of 4", "Speed up", "7 s ahead". */
    val words: String,
    val tone: Tone,
    /** The step alone, or "Paused": for the dimmed always-on screen, where advice would be out of date. */
    val step: String,
    /** "5:19", or dashes until there is one. */
    val pace: String,
    /** "Target 5:14-5:24", "On for 26:58", or the distance when there is nothing to aim at. */
    val aim: String,
    /** A race: [aim] is the number to watch, so it stands out. */
    val racing: Boolean,
    /** "1:25 left", or the workout time in a run with no steps. Null for a step that ends when they tap [next]. */
    val left: String?,
    /** How far through the step, 0 to 1; negative when it has no set end. */
    val progress: Double,
    val zoneCode: String,
    /** What the button that moves on says, or null when there is nothing after this step. */
    val next: String?,
    val distance: String,
    val time: String,
    val average: String,
    /** "Next: Recovery 2 of 4, 1 min jog", or null. */
    val after: String?,
    /** Also for the dimmed screen, so it changes once a minute: "20 min". */
    val minutes: String,
    val paused: Boolean,
) {
    enum class Tone { PLAIN, GOOD, SPEED_UP, EASE_OFF }

    /** The step waits for a tap: to the hill, or ready to race. */
    val waits: Boolean get() = left == null
    /** The pace is off target, so the pace itself takes the colour too. */
    val offPace: Boolean get() = !paused && (words == SPEED_UP || words == EASE_OFF)

    companion object {
        private const val SPEED_UP = "Speed up"
        private const val EASE_OFF = "Ease off"

        fun of(s: RunState): WatchFace {
            val race = s.race
            val step = if (s.paused) "Paused" else RunStep.shown(s.stepLabel)
            val (words, tone) = when {
                s.paused -> step to Tone.PLAIN
                s.status == PaceStatus.SLOW -> SPEED_UP to Tone.SPEED_UP
                s.status == PaceStatus.FAST -> EASE_OFF to Tone.EASE_OFF
                race != null -> race.words to if (race.aheadSec > -RaceLive.ON_PLAN_SEC) Tone.GOOD else Tone.SPEED_UP
                else -> step to Tone.PLAIN
            }
            val more = s.nextLabel.isNotEmpty()
            val timed = s.stepRemaining.isFinite()
            return WatchFace(
                words = words,
                tone = tone,
                step = step,
                pace = Fmt.pace(s.pace),
                aim = when {
                    race != null -> "On for ${Fmt.duration(race.finishSec)}"
                    s.fast.isFinite() -> "Target ${Fmt.band(s.fast, s.slow)}"
                    else -> "${Fmt.km(s.distanceM)} km"
                },
                racing = race != null,
                left = if (timed) "${left(s)} left" else if (more) null else Fmt.duration(s.elapsedSec),
                progress = if (s.stepProgress.isFinite()) s.stepProgress.coerceIn(0.0, 1.0) else -1.0,
                zoneCode = s.zoneCode,
                next = if (!more) null else if (s.stepLabel == RunStep.READY_TO_RACE) "Go" else "Next",
                distance = "${Fmt.km(s.distanceM)} km",
                time = Fmt.duration(s.elapsedSec),
                average = "Average ${Fmt.pace(s.avgPace)}",
                after = if (more) "Next: ${RunStep.shown(s.nextLabel)}" else null,
                minutes = "${(s.elapsedSec / 60).toInt()} min",
                paused = s.paused,
            )
        }

        private fun left(s: RunState): String = when {
            !s.remainingIsDistance -> Fmt.duration(s.stepRemaining)
            s.stepRemaining >= 1000 -> "${Fmt.km(s.stepRemaining)} km"
            else -> "${s.stepRemaining.coerceAtLeast(0.0).toInt()} m"
        }

        /** "Today", "Tomorrow" or the day's name. */
        fun day(epochDay: Long, today: Long): String = when (epochDay) {
            today -> "Today"
            today + 1 -> "Tomorrow"
            else -> Day(epochDay).format("EEEE")
        }

        /** The line under a session in the list. */
        fun listed(s: WatchSession, today: Long): String = day(s.epochDay, today) + if (s.epochDay < today) ", not done" else ""

        /** The zone a session is coloured by: its hardest, "E" for an easy or beginner one. */
        fun zone(s: WatchSession): String =
            (s.steps.firstOrNull { it.zoneCode.isNotEmpty() && it.zoneCode != "E" && it.zoneCode != "W" } ?: s.steps.firstOrNull { it.zoneCode == "E" })
                ?.zoneCode ?: if (s.steps.any { it.runWalk }) "E" else ""
    }
}
