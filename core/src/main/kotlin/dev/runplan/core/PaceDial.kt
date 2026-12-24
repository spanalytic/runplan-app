package dev.runplan.core

/**
 * The run screen's dial: too slow on the left, on pace in the middle, too fast on the right.
 * Positions run from 0 (far too slow) to 1 (far too fast).
 */
object PaceDial {
    /** The on-pace part of the dial. An easy run only has a limit, so there it starts at the left end. */
    const val SLOW_END = 0.31
    const val FAST_START = 0.69
    /** This far past the band, in s/km, reaches the end of the dial. */
    private const val FULL_SCALE = 45.0
    /** Below an easy limit there's no "too slow": this much slower reaches the left end. */
    private const val EASY_SCALE = 150.0
    /** The same slack either side of the band as the spoken and written verdict (see [RunEngine.status]). */
    private const val SLACK = 3.0

    /**
     * Where the marker sits, or null with no pace or no target. [status] is judged over the last
     * 20 s, steadier than the pace on the screen, and the marker always stays in the part it names.
     */
    fun position(pace: Double, fast: Double, slow: Double, status: PaceStatus): Double? {
        if (!pace.isFinite() || !fast.isFinite()) return null
        val edge = 0.2
        val raw = if (!slow.isFinite()) {
            val past = (fast - SLACK) - pace          // quicker than the limit
            if (past > 0) 0.5 + edge + 0.3 * past / FULL_SCALE else 0.5 + edge + 0.7 * past / EASY_SCALE
        } else {
            val half = (slow - fast) / 2 + SLACK
            val off = (fast + slow) / 2 - pace        // positive is quicker
            when {
                off > half -> 0.5 + edge + 0.3 * (off - half) / FULL_SCALE
                off < -half -> 0.5 - edge + 0.3 * (off + half) / FULL_SCALE
                else -> 0.5 + edge * off / half
            }
        }
        val margin = 0.03
        val onFrom = if (slow.isFinite()) SLOW_END else 0.0
        return when (status) {
            PaceStatus.SLOW -> raw.coerceIn(margin, SLOW_END - margin)
            PaceStatus.FAST -> raw.coerceIn(FAST_START + margin, 1 - margin)
            PaceStatus.IN_BAND -> raw.coerceIn(onFrom + margin, FAST_START - margin)
            PaceStatus.NONE -> raw.coerceIn(margin, 1 - margin)
        }
    }
}
