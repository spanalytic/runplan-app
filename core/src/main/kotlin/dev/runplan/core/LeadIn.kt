package dev.runplan.core

/**
 * How much silence the speaker plays before a sentence. Bluetooth headphones drop the first
 * word or so after the voice has been quiet a while, and a podcast needs a moment to duck.
 *
 * Audio focus can already be held when the voice has been quiet for a long time: through a
 * 30 s hill sprint the podcast is kept ducked, and its "10 seconds left." lost "10" without a
 * lead-in (Thomas, Dec 2026). So the lead-in depends on how long the voice has been quiet, not
 * only on whether focus was just requested.
 */
object LeadIn {
    const val LONG_MS = 700L
    const val SHORT_MS = 250L

    /**
     * @param focused audio focus is already held (a hold, or speech still queued)
     * @param talking a sentence is still queued or playing, so this one follows straight on
     * @param quietMs time since the voice last finished a sentence
     */
    fun ms(focused: Boolean, talking: Boolean, quietMs: Long): Long = when {
        talking -> 0
        // focus is requested now: the podcast has to duck as well
        !focused -> if (quietMs < 3_000) SHORT_MS else LONG_MS
        quietMs < 3_000 -> 0
        quietMs < 10_000 -> SHORT_MS
        else -> LONG_MS
    }
}
