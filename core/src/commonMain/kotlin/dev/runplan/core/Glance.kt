package dev.runplan.core

/**
 * The run at a glance, for the lock screen: two short lines, with what matters most first because a
 * narrow lock-screen bar cuts off the end.
 */
data class Glance(
    /** What's left of this step: "1:23 left · Rep 2 of 5". */
    val title: String,
    /** Pace and workout time: "5:47/km · 23:41 total". */
    val text: String,
    /** The one number for a tiny status-bar chip (7 characters at most): "1:23". */
    val chip: String,
    /** How far through this step, 0..1. NaN when the step has no set end. */
    val progress: Double,
) {
    companion object {
        /** The time or distance left in this step, null when it has no set end. */
        fun left(s: RunState): String? = when {
            !s.stepRemaining.isFinite() -> null
            !s.remainingIsDistance -> Fmt.duration(s.stepRemaining)
            s.stepRemaining < 1000 -> "${s.stepRemaining.coerceAtLeast(0.0).toInt()} m"
            else -> Fmt.distance(s.stepRemaining)
        }

        fun of(s: RunState): Glance {
            val left = left(s)
            return Glance(
                title = when {
                    s.paused -> "Paused · ${s.stepLabel}"
                    left != null -> "$left left · ${s.stepLabel}"
                    // waiting for a tap on Next or Continue (to the hill, ready to race)
                    s.nextLabel.isNotEmpty() -> s.stepLabel
                    // a free run has nothing to count down: show how far instead
                    else -> "${Fmt.km(s.distanceM)} km · ${s.stepLabel}"
                },
                text = "${Fmt.pace(s.pace)}/km · ${Fmt.duration(s.elapsedSec)} total",
                chip = if (s.paused) "Paused" else left ?: Fmt.duration(s.elapsedSec),
                progress = s.stepProgress,
            )
        }
    }
}
