package dev.runplan.core

import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.max

/** How a run felt, from the five faces on the summary page. */
enum class Feel(val label: String) { EASY("Easy"), STEADY("Steady"), WORKING("Working"), HARD("Hard"), ALL_OUT("All out") }

enum class Sore(val label: String) { CALF("Calf"), SHIN("Shin"), KNEE("Knee"), FOOT("Foot"), OTHER("Other") }

/** A gentler version of the next session, offered after a hard or sore run. [day] is "tomorrow", "today" or "on Sunday". */
data class EaseOffer(val workout: Workout, val easier: Workout, val percent: Int, val day: String)

/**
 * Sessions made easier because a run felt hard or left something sore. Stored as workout id to the
 * share of the session kept (percent) and laid on the built plan, like moves, so the plan's own
 * version comes back when it is undone.
 */
object Ease {
    const val EASIER = 75
    /** Sore after going all out: half the session. */
    const val MUCH_EASIER = 50

    fun canEase(w: Workout): Boolean =
        w.type != SessionType.RACE && w.type != SessionType.RUN_WALK && w.type != SessionType.NON_STOP &&
            w.type != SessionType.FREE && w.type != SessionType.CUSTOM

    /** [w] as an easy run of about [percent] of its distance: hard sessions lose their hard parts, easy ones get shorter. */
    fun easier(w: Workout, percent: Int, paces: Paces): Workout {
        if (!canEase(w)) return w
        val km = w.estimate(paces).first
        // to the nearest half km, never longer than half a km less than planned, never under 2 km
        val less = max(2.0, minOf(Math.round(km * percent / 100 * 2) / 2.0, Math.floor((km - 0.5) * 2) / 2))
        if (less >= km) return w
        val type = if (w.type == SessionType.LONG || w.type == SessionType.LONG_FAST_FINISH) SessionType.LONG else SessionType.EASY
        return w.copy(
            type = type,
            blocks = listOf(Single(Step(StepKind.INTERVAL, metres = less * 1000, zone = Zone.E))),
            note = "Made easier, so you can recover",
        )
    }

    /** [plan] with the sessions in [eased] (workout id to percent) made easier. */
    fun apply(plan: Plan, eased: Map<String, Int>): Plan {
        if (eased.isEmpty()) return plan
        return plan.copy(workouts = plan.workouts.map { w -> eased[w.id]?.let { easier(w, it, plan.paces) } ?: w })
    }

    /**
     * Whether a run that felt like [feel] calls for an easier day. Something sore always does, and so
     * does going all out in training, an easy run that felt hard, or the third hard run in a row.
     * [before] is how the runs before it felt, latest first.
     */
    fun needsEasing(feel: Feel?, sore: Set<Sore>, race: Boolean, hardSession: Boolean, before: List<Feel?>): Boolean = when {
        sore.isNotEmpty() -> true
        feel == null -> false
        feel == Feel.ALL_OUT -> !race
        feel == Feel.HARD -> !race && (!hardSession || (before.size >= 2 && before.take(2).all { it != null && it >= Feel.HARD }))
        else -> false
    }

    /**
     * The next session, if it's soon enough after a run on [runDay] to need easing (within 2 days)
     * and can be eased. [eased] sessions aren't offered again.
     */
    fun offer(plan: Plan, done: Set<String>, eased: Set<String>, runDay: Long, today: Long, feel: Feel?, sore: Set<Sore>): EaseOffer? {
        val w = next(plan, done, runDay, today) ?: return null
        if (w.epochDay > runDay + 2 || w.id in eased || !canEase(w)) return null
        val percent = if (sore.isNotEmpty() && feel == Feel.ALL_OUT) MUCH_EASIER else EASIER
        val e = easier(w, percent, plan.paces)
        return if (e == w) null else EaseOffer(w, e, percent, dayWord(w.epochDay, today))
    }

    /** The first session after [runDay] not yet done, from [today] on. */
    fun next(plan: Plan, done: Set<String>, runDay: Long, today: Long): Workout? =
        plan.workouts.filter { it.epochDay > runDay && it.epochDay >= today && it.id !in done }.minByOrNull { it.epochDay }

    /** "today", "tomorrow", "on Sunday", or with the date from a week on. */
    fun dayWord(day: Long, today: Long): String {
        val d = LocalDate.ofEpochDay(day)
        return when (day - today) {
            0L -> "today"
            1L -> "tomorrow"
            in 2L..6L -> "on ${d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.UK)}"
            else -> "on ${d.dayOfMonth} ${d.month.getDisplayName(TextStyle.FULL, Locale.UK)}"
        }
    }
}
