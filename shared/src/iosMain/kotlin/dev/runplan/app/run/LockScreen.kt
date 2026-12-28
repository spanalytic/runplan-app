package dev.runplan.app.run

import dev.runplan.core.Fmt
import dev.runplan.core.Glance
import dev.runplan.core.RunState
import dev.runplan.core.RunStep
import dev.runplan.core.wallClockMs

/**
 * The run on the lock screen and in the Dynamic Island. Drawn in Swift (ios/), as Apple only allows
 * that; the words are the same as on Android's lock screen ([Glance]).
 */
interface LockScreen {
    fun show(run: LockScreenRun)
    fun end()
}

/**
 * Times that count are given as the moment they reach nought, so the iPhone can tick them by itself
 * between updates. All in seconds since 1970.
 */
data class LockScreenRun(
    /** "Interval 2 of 5". */
    val step: String,
    /** "350 m left", or null when the step is timed, open or waiting. */
    val left: String?,
    /** When a timed step ends; 0 when it isn't timed or the run is paused. */
    val endsAt: Double,
    /** "5:47/km". */
    val pace: String,
    /** When the run started, less any pauses, so a clock from here shows the workout time; 0 while paused. */
    val startedAt: Double,
    /** The workout time as it is now, "23:41". */
    val total: String,
    /** How far through the step, 0 to 1; -1 when it has no set end. */
    val progress: Double,
    val paused: Boolean,
) {
    companion object {
        /** Put up as soon as Start is pressed: the iPhone only allows it while the app is open, and people pocket the phone during the countdown. */
        val STARTING = LockScreenRun("Get ready", null, 0.0, "--:--/km", 0.0, "0:00", -1.0, paused = false)

        fun of(s: RunState): LockScreenRun {
            val now = wallClockMs() / 1000.0
            val step = RunStep.shown(s.stepLabel)
            val timed = s.stepRemaining.isFinite() && !s.remainingIsDistance
            return LockScreenRun(
                step = if (s.paused) "Paused · $step" else step,
                left = when {
                    s.stepRemaining.isFinite() && (s.remainingIsDistance || s.paused) -> "${Glance.left(s)} left"
                    // a free run has nothing to count down: show how far instead
                    !s.stepRemaining.isFinite() && s.nextLabel.isEmpty() -> "${Fmt.km(s.distanceM)} km"
                    else -> null
                },
                endsAt = if (timed && !s.paused) now + s.stepRemaining else 0.0,
                pace = "${Fmt.pace(s.pace)}/km",
                startedAt = if (s.paused) 0.0 else now - s.elapsedSec,
                total = Fmt.duration(s.elapsedSec),
                progress = s.stepProgress.takeIf { it.isFinite() } ?: -1.0,
                paused = s.paused,
            )
        }
    }
}
