package dev.runplan.core

import kotlin.math.abs

/** One stretch of the race plan, usually a kilometre: run it in [sec], with the race clock at [clock] when it ends. */
data class RaceSplit(val fromM: Double, val toM: Double, val sec: Double, val clock: Double) {
    val metres: Double get() = toM - fromM
    val pace: Double get() = sec / (metres / 1000)
}

/** The finish time the runner is on for, and how far [aheadSec] of the race plan they are (negative = behind). */
data class RaceLive(val finishSec: Double, val aheadSec: Double) {
    /** "7 s ahead", "1:05 behind" or "Right on plan". */
    val words: String get() {
        val s = roundHalfUp(abs(aheadSec))
        val amount = if (s < 60) "$s s" else Fmt.duration(s.toDouble())
        return if (s < ON_PLAN_SEC) "Right on plan" else "$amount ${if (aheadSec > 0) "ahead" else "behind"}"
    }

    companion object {
        /** Closer than this to the plan's clock counts as on plan. */
        const val ON_PLAN_SEC = 2
    }
}

/**
 * How to pace a race: a steady start and a quick finish that add up to the target time. The first
 * kilometre is a little slower than the average and the last one quicker, by less over longer races.
 */
class RacePlan private constructor(val distanceM: Double, val targetSec: Double, val splits: List<RaceSplit>) {

    /** What the race clock should say [metres] into the race. */
    fun clockAt(metres: Double): Double {
        val m = metres.coerceIn(0.0, distanceM)
        val s = splits.firstOrNull { m <= it.toM } ?: splits.last()
        return s.clock - s.sec * (s.toM - m) / s.metres
    }

    /** How far into the race the plan is when the clock says [sec]: the other way round from [clockAt]. */
    fun distanceAt(sec: Double): Double {
        val t = sec.coerceIn(0.0, targetSec)
        val s = splits.firstOrNull { t <= it.clock } ?: splits.last()
        return s.toM - s.metres * (s.clock - t) / s.sec
    }

    /** Where the runner stands [metres] and [sec] into the race, or null too early to say anything useful. */
    fun live(metres: Double, sec: Double): RaceLive? {
        if (metres < LIVE_FROM_M || sec <= 0) return null
        val ahead = clockAt(metres) - sec
        return RaceLive(targetSec - ahead, ahead)
    }

    /** The splits for drawing: every kilometre up to 10 km, then every 5 km with the rest at the end. */
    fun blocks(): List<RaceSplit> {
        if (splits.size <= 10) return splits
        return splits.chunked(5).map { RaceSplit(it.first().fromM, it.last().toM, it.sumOf { s -> s.sec }, it.last().clock) }
    }

    companion object {
        /** GPS needs a couple of hundred metres before a finish time means anything. */
        const val LIVE_FROM_M = 200.0

        /** Pace against the average at the middle of each fifth of a 5K, as a fraction: positive is slower. */
        private val SHAPE = listOf(0.1 to 0.015, 0.3 to 0.003, 0.5 to 0.002, 0.7 to -0.002, 0.9 to -0.018)

        private fun shape(f: Double): Double {
            if (f <= SHAPE.first().first) return SHAPE.first().second
            if (f >= SHAPE.last().first) return SHAPE.last().second
            val i = SHAPE.indexOfLast { it.first <= f }
            val (a, va) = SHAPE[i]
            val (b, vb) = SHAPE[i + 1]
            return va + (vb - va) * (f - a) / (b - a)
        }

        /** Longer races are run more evenly. */
        private fun strength(distanceM: Double) = when {
            distanceM <= 5000 -> 1.0
            distanceM <= 10000 -> 0.8
            distanceM <= 21100 -> 0.6
            else -> 0.4
        }

        fun of(distanceM: Double, targetSec: Double): RacePlan {
            require(distanceM > 0 && targetSec > 0)
            // whole kilometres, with what's left over (97.5 m of a half) added to the last one
            val n = (distanceM / 1000).toInt().coerceAtLeast(1)
            val ends = (1..n).map { if (it == n) distanceM else it * 1000.0 }
            val k = strength(distanceM)
            val raw = ends.mapIndexed { i, to ->
                val from = if (i == 0) 0.0 else ends[i - 1]
                (to - from) * (1 + k * shape((from + to) / 2 / distanceM))
            }
            val scale = targetSec / raw.sum()
            // round the clock to whole seconds, so the kilometres shown add up to it
            var acc = 0.0
            var last = 0.0
            val splits = ends.mapIndexed { i, to ->
                acc += raw[i] * scale
                val clock = if (i == n - 1) targetSec else roundHalfUp(acc).toDouble()
                RaceSplit(if (i == 0) 0.0 else ends[i - 1], to, clock - last, clock).also { last = clock }
            }
            return RacePlan(distanceM, targetSec, splits)
        }

        /** The race plan for [plan]'s race day, or null when it has none (a beginner plan). */
        fun of(plan: Plan): RacePlan? =
            if (plan.profile.beginner) null else of(plan.profile.goal.distance.metres, roundHalfUp(plan.raceTargetSec).toDouble())

        /** The race step of a race-day session: the one after the open wait at the start line. */
        fun raceStep(steps: List<RunStep>): Int? {
            val wait = steps.indexOfFirst { it.kind == StepKind.READY && it.isOpen }
            return (wait + 1).takeIf { wait >= 0 && steps.getOrNull(it)?.let { s -> s.metres != null && s.typical.isFinite() } == true }
        }

        fun of(raceStep: RunStep): RacePlan = of(raceStep.metres!!, roundHalfUp(raceStep.typical * raceStep.metres / 1000).toDouble())
    }
}

/** What to tick off before race day. [id] is stored, [text] is shown. */
data class KitItem(val id: String, val text: String)

object RaceKit {
    fun items(goal: Goal): List<KitItem> = listOfNotNull(
        KitItem("charge", "Phone, watch and headphones charged"),
        KitItem("kit", "Kit and race number ready"),
        KitItem("fuel", "Gels and drink packed").takeIf { goal == Goal.HALF || goal == Goal.MARATHON },
        KitItem("breakfast", if (goal == Goal.MARATHON) "Breakfast, about 3 hours before" else "Light breakfast, 2 to 3 hours before"),
    )
}
