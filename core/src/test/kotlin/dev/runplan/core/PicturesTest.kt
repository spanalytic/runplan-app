package dev.runplan.core

import java.time.LocalDate
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Race plan, pace dial, after-run, how-it-felt and the Plan page and widget numbers. */
class PicturesTest {
    private fun day(s: String) = LocalDate.parse(s).toEpochDay()

    /** Four weeks to a 5K on Sunday 3 January 2027, running Tue, Wed, Fri and Sun. */
    private val profile = Profile(
        recentDistance = Distance.K5, recentSec = 27 * 60 + 32.0, goal = Goal.K5,
        startEpochDay = day("2026-12-08"), raceEpochDay = day("2027-01-03"),
        days = listOf(1, 2, 4, 6), currentKm = 22.0, hills = true,
    )
    private val plan = PlanBuilder.build(profile)
    private val beginner = PlanBuilder.build(
        profile.copy(level = Level.BEGINNER, days = listOf(0, 2, 5), startEpochDay = day("2026-12-21"), recentSec = 2400.0),
    )

    // ---- race day ---------------------------------------------------------------------------

    @Test fun racePlanStartsSteadyFinishesFastAndAddsUp() {
        val r = RacePlan.of(5000.0, 27 * 60 + 5.0)
        assertEquals(listOf("5:30", "5:26", "5:26", "5:24", "5:19"), r.splits.map { Fmt.pace(it.pace) })
        assertEquals(listOf("5:30", "10:56", "16:22", "21:46", "27:05"), r.splits.map { Fmt.duration(it.clock) })
        for (g in Goal.entries) {
            val target = g.distance.metres / 1000 * 331.7
            val p = RacePlan.of(g.distance.metres, target)
            assertEquals(target, p.splits.sumOf { it.sec }, 1e-6)
            assertEquals(g.distance.metres, p.splits.sumOf { it.metres }, 1e-6)
            assertEquals(target, p.splits.last().clock, 1e-6)
            // the first kilometre is the slowest, the last the quickest, and nothing is far off the average
            assertTrue(p.splits.first().pace >= p.splits.maxOf { it.pace } - 1, "$g")
            assertTrue(p.splits.last().pace <= p.splits.minOf { it.pace } + 1, "$g")
            assertTrue(p.splits.all { abs(it.pace / (target / g.distance.metres * 1000) - 1) < 0.022 }, "$g")
            assertTrue(p.blocks().size <= 10, "$g ${p.blocks().size}")
            assertEquals(target, p.blocks().last().clock, 1e-6)
            assertEquals(target, p.blocks().sumOf { it.sec }, 1e-6)
        }
        assertEquals(21, RacePlan.of(21097.5, 7200.0).splits.size)
    }

    @Test fun racePlanUsesThePlansTarget() {
        assertEquals(plan.raceTargetSec, RacePlan.of(plan)!!.targetSec, 1e-6)
        val steps = RunStep.flatten(plan.workouts.last(), plan.paces)
        assertEquals(2, RacePlan.raceStep(steps))
        assertEquals(plan.raceTargetSec, RacePlan.of(steps[2]).targetSec, 1e-6)
        assertNull(RacePlan.of(beginner))
        // only race day has one
        plan.workouts.dropLast(1).forEach { assertNull(RacePlan.raceStep(RunStep.flatten(it, plan.paces))) }
    }

    @Test fun raceClockAndFinishTime() {
        val r = RacePlan.of(5000.0, 1625.0)
        assertEquals(0.0, r.clockAt(0.0), 1e-9)
        assertEquals(165.0, r.clockAt(500.0), 1.0)
        assertEquals(330.0, r.clockAt(1000.0), 1e-9)
        assertEquals(1625.0, r.clockAt(5200.0), 1e-9)
        for (m in listOf(0.0, 640.0, 1000.0, 3333.0, 5000.0)) assertEquals(m, r.distanceAt(r.clockAt(m)), 1e-6)
        assertNull(r.live(150.0, 40.0), "too early")
        val live = r.live(3000.0, r.clockAt(3000.0) - 7)!!
        assertEquals("26:58", Fmt.duration(live.finishSec))
        assertEquals("7 s ahead", live.words)
        assertEquals("You're on for 26 58, 7 seconds ahead.", Cue.spokenLive(live))
        assertEquals("1:10 behind", r.live(3000.0, r.clockAt(3000.0) + 70)!!.words)
        assertEquals("You're on for 28 15, 1 minute 10 seconds behind.", Cue.spokenLive(r.live(3000.0, r.clockAt(3000.0) + 70)!!))
        assertEquals("Right on plan", r.live(1000.0, 331.0)!!.words)
        assertEquals("You're on for 27 oh 6, right on plan.", Cue.spokenLive(r.live(1000.0, 331.0)!!))
        // hours and minutes in a long race
        val half = RacePlan.of(21097.5, 2 * 3600 + 30.0)
        assertEquals("You're on for 1 hour 59 minutes, 1 minute 30 seconds ahead.", Cue.spokenLive(half.live(10000.0, half.clockAt(10000.0) - 90)!!))
    }

    @Test fun raceDaySaysTheFinishTimeEachKilometre() {
        val steps = RunStep.flatten(plan.workouts.last(), plan.paces)
        val eng = RunEngine("Race day", steps)
        val cues = ArrayList<Cue>()
        eng.start()
        var t = 0L
        var d = 0.0
        fun run(sec: Int, pace: Double) = repeat(sec) { t += 1000; d += 1000 / pace; cues += eng.update(t, d, pace) }
        run(600, 420.0)
        run(120, 600.0)
        assertNull(eng.state(false, true).race, "nothing to say while waiting at the start")
        cues.clear()
        eng.advance()
        run(20, 320.0)
        assertNull(eng.raceLive())
        run(980, 320.0)
        val s = eng.state(paused = false, gpsOk = true)
        assertTrue(s.race!!.aheadSec > 5, "${s.race}")
        assertEquals(eng.racePlan!!.targetSec - s.raceAheadSec, s.raceFinishSec, 1e-9)
        // it survives the trip to the watch, and an older phone's message without it still reads
        assertEquals(s, RunState.decode(s.encode()))
        val old = String(s.encode()).split("\u001F").take(20).joinToString("\u001F").toByteArray()
        assertNull(RunState.decode(old)!!.race)
        while (!eng.finished) run(1, 320.0)
        val km = cues.filterIsInstance<Cue.Split>()
        assertEquals(listOf(1, 2, 3, 4, 5), km.map { it.km })
        assertTrue(km[0].speech().startsWith("Kilometre 1 in 5 20. You're on for "), km[0].speech())
        assertTrue(km[0].speech().endsWith(" seconds ahead."), km[0].speech())
        assertNull(km[4].live, "the summary follows at the finish")
        // no other session mentions a finish time
        val long = RunEngine("Long run", RunStep.flatten(plan.workouts.first { it.type == SessionType.LONG }, plan.paces))
        long.start()
        val said = (1..2400).flatMap { long.update(it * 1000L, it / 0.42, 420.0) }
        assertTrue(said.filterIsInstance<Cue.Split>().let { it.isNotEmpty() && it.all { c -> c.live == null } })
    }

    @Test fun kitListSuitsTheRace() {
        for (g in Goal.entries) assertEquals(RaceKit.items(g).size, RaceKit.items(g).map { it.id }.distinct().size)
        assertTrue(RaceKit.items(Goal.K5).none { it.id == "fuel" })
        assertTrue(RaceKit.items(Goal.MARATHON).any { it.id == "fuel" })
    }

    // ---- pace dial --------------------------------------------------------------------------

    @Test fun dialPointsWhereTheVerdictSays() {
        fun at(pace: Double, st: PaceStatus = PaceStatus.NONE) = PaceDial.position(pace, 314.0, 324.0, st)!!
        assertEquals(0.5, at(319.0), 1e-9)
        assertTrue(at(327.0) >= PaceDial.SLOW_END - 0.02 && at(327.0) < 0.5)
        assertTrue(at(340.0) < PaceDial.SLOW_END)
        assertTrue(at(300.0) > PaceDial.FAST_START)
        // quicker is always further right
        val xs = (420 downTo 240 step 5).map { at(it.toDouble()) }
        assertEquals(xs.sorted(), xs)
        assertTrue(xs.all { it in 0.0..1.0 })
        // the pace on the screen jumps about; the marker stays in the part the words name
        for (p in listOf(250.0, 319.0, 400.0)) {
            assertTrue(at(p, PaceStatus.SLOW) < PaceDial.SLOW_END)
            assertTrue(at(p, PaceStatus.FAST) > PaceDial.FAST_START)
            assertTrue(at(p, PaceStatus.IN_BAND) in PaceDial.SLOW_END..PaceDial.FAST_START)
        }
    }

    @Test fun dialForEasyRunsHasNoTooSlow() {
        val cap = 390.0
        fun at(pace: Double, st: PaceStatus) = PaceDial.position(pace, cap, Double.POSITIVE_INFINITY, st)!!
        assertTrue(at(cap, PaceStatus.IN_BAND) in 0.6..PaceDial.FAST_START)
        assertTrue(at(600.0, PaceStatus.IN_BAND) < 0.1)
        assertTrue(at(370.0, PaceStatus.FAST) > PaceDial.FAST_START)
        assertNull(PaceDial.position(Double.NaN, 314.0, 324.0, PaceStatus.NONE))
        assertNull(PaceDial.position(400.0, Double.NaN, Double.NaN, PaceStatus.NONE))
    }

    // ---- after a run ------------------------------------------------------------------------

    private fun step(label: String, z: String, fast: Double, slow: Double, sec: Double, pace: Double) = StepResult(label, z, fast, slow, sec, sec / pace * 1000)
    private fun intervals(vararg paces: Double) = listOf(step("Warm-up", "E", 390.0, Double.NaN, 900.0, 430.0)) +
        paces.mapIndexed { i, p -> step("Rep ${i + 1} of ${paces.size}", "I", 314.0, 324.0, 300.0, p) } +
        step("Cool-down", "E", 390.0, Double.NaN, 600.0, 430.0)

    @Test fun hardPartsAndVerdict() {
        val s = intervals(318.0, 316.0, 320.0, 340.0)
        assertEquals(4, AfterRun.hardParts(s).size)
        assertEquals("Your 4 intervals", AfterRun.title(AfterRun.hardParts(s)))
        assertEquals(WeekChip("3 of 4 on target", false), AfterRun.verdict(s))
        assertEquals(WeekChip("4 of 4 on target", true), AfterRun.verdict(intervals(318.0, 316.0, 300.0, 325.0)))
        assertEquals(-3.0, AfterRun.offTarget(AfterRun.hardParts(s)[1]), 1e-6)
        val easy = listOf(step("Easy", "E", 390.0, Double.NaN, 1800.0, 430.0))
        assertEquals(WeekChip("Stayed easy", true), AfterRun.verdict(easy))
        assertEquals(WeekChip("A bit quick for easy", false), AfterRun.verdict(listOf(step("Easy", "E", 390.0, Double.NaN, 1800.0, 360.0))))
        assertNull(AfterRun.verdict(listOf(step("Free run", "", Double.NaN, Double.NaN, 1800.0, 360.0))))
    }

    @Test fun targetLinePutsQuickerToTheRight() {
        val parts = AfterRun.hardParts(intervals(319.0, 313.0, 325.0, 324.0))
        val line = AfterRun.TargetLine(parts)
        val band = line.band(parts[0])
        assertEquals("5:14–5:24", line.target?.let { Fmt.band(it.fast, it.slow) })
        assertEquals(0.5, line.at(parts[0]), 1e-6)
        assertTrue(line.at(parts[1]) > band.endInclusive, "a second quicker than the target is just past its quick end")
        assertTrue(line.at(parts[2]) < band.start, "a second slower is just short of its slow end")
        assertEquals(band.start, line.at(parts[3]), 1e-6)
        // the dots just off the target sit in the allowance, exactly where the result says they still hit it
        for (pace in listOf(309.0, 310.9, 311.1, 313.0, 319.0, 325.0, 326.9, 327.1, 329.0)) {
            val p = AfterRun.hardParts(intervals(pace))[0]
            assertEquals(p.hit, line.at(p) in line.allowed(p), "at $pace")
        }
        // one very slow part goes to the end instead of squashing the target
        val far = AfterRun.hardParts(intervals(319.0, 420.0))
        val wide = AfterRun.TargetLine(far)
        assertEquals(0.0, wide.at(far[1]))
        assertTrue(wide.band(far[0]).let { it.endInclusive - it.start } >= 0.19)
        // targets that differ line up on their middles, with no one target to name
        val mixed = AfterRun.TargetLine(listOf(step("1", "I", 314.0, 324.0, 300.0, 319.0), step("2", "T", 342.0, 352.0, 300.0, 347.0)))
        assertNull(mixed.target)
        assertEquals(0.5, mixed.at(step("2", "T", 342.0, 352.0, 300.0, 347.0)), 1e-6)
    }

    @Test fun highlightsCompareWithEarlierRuns() {
        fun facts(t: Long, km: Double, steps: List<StepResult>, vararg e: Pair<String, Double>) = RunFacts("Intervals", t, km * 1000, steps,
            e.map { (l, s) -> Effort(l, Analytics.EFFORTS.first { it.first == l }.second, s) })
        val first = facts(1, 8.0, intervals(326.0, 326.0), "1 km" to 320.0, "5K" to 1700.0)
        val now = facts(9, 8.2, intervals(318.0, 318.0), "1 km" to 313.0, "5K" to 1720.0)
        assertEquals(
            listOf(Highlight(HighlightKind.BEST, "5:13", "fastest kilometre yet"), Highlight(HighlightKind.QUICKER, "8 s/km", "quicker than last time")),
            AfterRun.highlights(now, listOf(first)),
        )
        assertEquals(emptyList(), AfterRun.highlights(first, listOf(first, now)), "nothing before the first run")
        // slower than last time isn't rubbed in, and a first go at a distance isn't a record
        val slow = facts(10, 8.0, intervals(330.0, 330.0), "10K" to 3900.0)
        assertEquals(emptyList(), AfterRun.highlights(slow, listOf(now, first)))
        val long = facts(11, 12.0, listOf(step("Easy", "E", 390.0, Double.NaN, 5000.0, 430.0)))
        assertEquals(listOf(Highlight(HighlightKind.LONGEST, "12.0 km", "longest run yet")), AfterRun.highlights(long, listOf(first, now, slow)))
    }

    @Test fun raceIsJudgedKilometreByKilometre() {
        val race = StepResult("Race pace", "G", 320.0, 330.0, 1642.0, 5004.0)
        val ks = AfterRun.raceSplits(race) { m -> 1642.0 * m / 5004.0 }
        assertEquals(5, ks.size)
        assertEquals("Kilometre 1", ks[0].label)
        assertEquals(1642.0, ks.sumOf { it.sec }, 1e-6)
        assertEquals(330.0, (ks[0].fast + ks[0].slow) / 2, 0.6)
        assertTrue(ks[0].onOrAhead!! && ks.last().onOrAhead == false, "even running is ahead early and behind the quick finish")
        assertEquals(emptyList(), AfterRun.raceSplits(race.copy(metres = 3000.0, sec = 980.0)) { 1.0 }, "stopped early")
        assertEquals(emptyList(), AfterRun.raceSplits(race) { null })
    }

    @Test fun raceSplitsComeFromTheTrack() {
        // a 10 min warm-up at 7:00/km, then a race at 5:20/km, a reading every 2 s
        val warm = 600.0
        val speed = 1000 / 320.0
        fun dist(t: Double) = if (t < warm) t * 1000 / 420 else warm * 1000 / 420 + (t - warm) * speed
        val track = (0..1300).map { TrackPoint(50_000 + it * 2000L, 0.0, 0.0, 0.0, 5f, dist = dist(it * 2.0)) }
        val race = StepResult("Race pace", "G", 315.0, 325.0, 1600.0, 5000.0)
        val ks = AfterRun.raceSplits(race, 50_000 + 601_000, track)
        assertEquals(5, ks.size)
        ks.forEach { assertEquals(320.0, it.pace, 1.5) }
        assertEquals(emptyList(), AfterRun.raceSplits(race.copy(sec = 1500.0), 651_000, track), "the clock was paused")
        assertEquals(emptyList(), AfterRun.raceSplits(race, 651_000, track.take(900)), "the track stops early")
        assertEquals(emptyList(), AfterRun.raceSplits(race, 651_000, emptyList()))
    }

    @Test fun bestRunsAreMarked() {
        fun run(start: Long, vararg e: Pair<String, Double>) = RunFacts("Run", start, 5000.0, emptyList(), e.map { (l, s) -> Effort(l, if (l == "5K") 5000.0 else 1000.0, s) })
        val runs = listOf(run(1, "1 km" to 330.0, "5K" to 1800.0), run(2, "1 km" to 320.0, "5K" to 1700.0), run(3, "1 km" to 310.0, "10K" to 4000.0))
        assertEquals(mapOf(2L to "5K", 3L to "1 km"), AfterRun.records(runs), "the longest best, and a first 10K isn't one")
    }

    // ---- how it felt ------------------------------------------------------------------------

    @Test fun whenToOfferAnEasierDay() {
        fun needs(f: Feel?, sore: Set<Sore> = emptySet(), race: Boolean = false, hard: Boolean = true, before: List<Feel?> = emptyList()) =
            Ease.needsEasing(f, sore, race, hard, before)
        assertTrue(needs(Feel.HARD, setOf(Sore.CALF)))
        assertTrue(needs(Feel.EASY, setOf(Sore.KNEE)))
        assertTrue(needs(Feel.ALL_OUT))
        assertTrue(needs(Feel.HARD, hard = false), "an easy run shouldn't feel hard")
        assertTrue(needs(Feel.HARD, before = listOf(Feel.HARD, Feel.ALL_OUT, null)))
        assertTrue(!needs(Feel.HARD), "intervals are meant to feel hard")
        assertTrue(!needs(Feel.HARD, before = listOf(Feel.HARD, null)))
        assertTrue(!needs(Feel.ALL_OUT, race = true))
        assertTrue(!needs(Feel.WORKING, hard = false))
        assertTrue(!needs(null))
    }

    @Test fun easierSessionsAreShorterAndUndoable() {
        val tue = plan.workouts.first { it.type == SessionType.INTERVALS }
        val offer = Ease.offer(plan, setOf(tue.id), emptySet(), tue.epochDay, tue.epochDay, Feel.HARD, setOf(Sore.CALF))
        assertNotNull(offer)
        assertEquals("tomorrow", offer.day)
        val km = { w: Workout -> w.estimate(plan.paces).first }
        assertTrue(km(offer.easier) < km(offer.workout) - 0.4)
        assertEquals(offer.workout.id, offer.easier.id)
        val eased = mapOf(offer.workout.id to offer.percent)
        val shown = Ease.apply(plan, eased)
        assertEquals(offer.easier, shown.find(offer.workout.id))
        assertEquals(plan.workouts - offer.workout, shown.workouts - offer.easier, "nothing else changes")
        assertEquals(plan, Ease.apply(plan, emptyMap()))
        // not offered twice, nor for a session more than 2 days off
        assertNull(Ease.offer(shown, setOf(tue.id), eased.keys, tue.epochDay, tue.epochDay, Feel.HARD, setOf(Sore.CALF)))
        assertNull(Ease.offer(plan, emptySet(), emptySet(), tue.epochDay - 5, tue.epochDay - 5, Feel.ALL_OUT, emptySet())
            ?.takeIf { it.workout.epochDay > tue.epochDay - 3 })
        // all out and sore: a bigger cut
        assertEquals(Ease.MUCH_EASIER, Ease.offer(plan, setOf(tue.id), emptySet(), tue.epochDay, tue.epochDay, Feel.ALL_OUT, setOf(Sore.SHIN))!!.percent)
    }

    @Test fun everySessionEasesToAnEasyRunExceptTheRace() {
        val hilly = PlanBuilder.build(profile.copy(goal = Goal.MARATHON, raceEpochDay = day("2027-05-02"), terrain = Terrain.HILLY))
        for (w in hilly.workouts + plan.workouts) {
            val p = if (w in plan.workouts) plan.paces else hilly.paces
            val e = Ease.easier(w, 75, p)
            if (w.type == SessionType.RACE) { assertEquals(w, e); continue }
            assertTrue(e.flatSteps().all { it.zone == Zone.E }, "${w.type}")
            assertTrue(e.type == SessionType.EASY || e.type == SessionType.LONG)
            assertTrue(e.estimate(p).first <= w.estimate(p).first - 0.45, "${w.type} ${w.estimate(p).first} -> ${e.estimate(p).first}")
            assertEquals(w.id, e.id)
        }
        beginner.workouts.forEach { assertEquals(it, Ease.easier(it, 75, beginner.paces)) }
    }

    @Test fun aDoneEasierSessionIsNotEasedAgain() {
        // done sessions are kept as shown, so easing goes on first, then kept sessions
        val w = plan.workouts.first { it.type == SessionType.EASY }
        val eased = mapOf(w.id to 75)
        val shown = Ease.apply(plan, eased).find(w.id)!!
        assertEquals(shown, Kept.apply(Ease.apply(plan, eased), listOf(shown)).find(w.id))
    }

    @Test fun dayWords() {
        val fri = day("2026-12-25")
        assertEquals("today", Ease.dayWord(fri, fri))
        assertEquals("tomorrow", Ease.dayWord(fri + 1, fri))
        assertEquals("on Sunday", Ease.dayWord(fri + 2, fri))
        assertEquals("on 3 January", Ease.dayWord(day("2027-01-03"), fri))
    }

    // ---- plan page and widgets ----------------------------------------------------------------

    @Test fun blockLabelsMatchTheSession() {
        val w = plan.workouts.first { it.type == SessionType.INTERVALS }
        val l = PlanView.labels(w, plan.paces)
        assertEquals(listOf("15 min", "10 min"), listOf(l.first().top, l.last().top))
        assertEquals("Easy", l.first().sub)
        assertTrue(Regex("\\d × \\d min").matches(l[1].top), l[1].top)
        assertTrue(l[1].sub.endsWith(" /km"), l[1].sub)
        assertEquals(1.0, l.sumOf { it.share }, 1e-9)
        // every session of every kind has one label per block, and none for slivers
        for (p in listOf(plan, beginner)) for (x in p.workouts) {
            val ls = PlanView.labels(x, p.paces)
            assertEquals(x.blocks.size, ls.size)
            assertTrue(ls.any { it.top.isNotEmpty() }, "${x.type}")
            assertTrue(ls.all { it.top.isEmpty() || it.share >= 0.13 })
            assertTrue(ls.none { it.top.contains("Open") })
        }
        assertTrue(PlanView.labels(beginner.workouts.first(), beginner.paces).any { it.top == "8 × 1 min" && it.sub == "Run" })
    }

    @Test fun weekColumnsCoverThePlan() {
        val done = plan.workouts.take(5).map { it.id }.toSet()
        val cols = PlanView.weeks(plan, done)
        assertEquals((1..plan.weeks).toList(), cols.map { it.week })
        assertEquals(plan.workouts.size, cols.sumOf { it.blocks.size })
        assertEquals(5, cols.sumOf { c -> c.blocks.count { it.done } })
        assertEquals(listOf(plan.weeks), cols.filter { it.race }.map { it.week })
        assertEquals(plan.workouts.sumOf { it.estimate(plan.paces).first }, cols.sumOf { it.total }, 1e-6)
        assertEquals(Zone.G, cols.last().blocks.last().zone)
        assertTrue(PlanView.weeks(beginner, emptySet()).first().total > 60, "beginners in minutes")
        assertEquals(1, PlanView.currentWeek(plan, plan.workouts.first().epochDay))
        assertEquals(plan.weeks, PlanView.currentWeek(plan, plan.profile.raceEpochDay + 3))
    }

    @Test fun runColourComesFromItsHardestPart() {
        assertEquals(Zone.I, PlanView.keyZone(intervals(318.0)))
        assertEquals(Zone.E, PlanView.keyZone(listOf(step("Free run", "", Double.NaN, Double.NaN, 1800.0, 360.0))))
        assertEquals(Zone.I, PlanView.keyZone(listOf(step("Hill sprint 1 of 6", "H", Double.NaN, Double.NaN, 30.0, 300.0))))
    }

    @Test fun widgetsFollowThePlan() {
        val tue = plan.workouts.first { it.type == SessionType.INTERVALS }
        val today = Widgets.next(plan, emptySet(), tue.epochDay)
        assertEquals("Today" to "Intervals", today.label to today.title)
        assertEquals(tue.id, today.startId)
        assertEquals(tue.estimate(plan.paces).first, today.km!!, 1e-9)
        // done: look ahead, with nothing to start
        val after = Widgets.next(plan, setOf(tue.id), tue.epochDay)
        assertEquals("Done today. Next, tomorrow", after.label)
        assertNull(after.startId)
        val rest = (plan.profile.startEpochDay..plan.profile.raceEpochDay).first { plan.on(it) == null }
        assertTrue(Widgets.next(plan, emptySet(), rest).label.startsWith("Rest day. Next, "))
        assertEquals("Set up your plan", Widgets.next(null, emptySet(), 0).title)
        val all = plan.workouts.map { it.id }.toSet()
        assertEquals("Start a new plan", Widgets.next(plan, all, tue.epochDay).title)

        val race = plan.profile.raceEpochDay
        assertEquals("9" to "days to race day", Widgets.countdown(plan, emptySet(), race - 9).let { it.big to it.small })
        assertEquals("1" to "day to race day", Widgets.countdown(plan, emptySet(), race - 1).let { it.big to it.small })
        assertEquals("Race day" to "today", Widgets.countdown(plan, emptySet(), race).let { it.big to it.small })
        assertEquals(1.0, Widgets.countdown(plan, all, race).done)
        assertEquals("days to go", Widgets.countdown(beginner, emptySet(), day("2026-12-24")).small)

        val monday = PlanBuilder.mondayOf(tue.epochDay)
        val wk = Widgets.week(plan, setOf(tue.id), listOf(RunStat(tue.epochDay, 8210.0, 3168.0), RunStat(monday - 1, 9000.0, 3600.0)), tue.epochDay + 1)
        assertEquals(8.21, wk.ran, 1e-9)
        assertEquals(plan.workouts.filter { it.epochDay in monday until monday + 7 }.sumOf { it.estimate(plan.paces).first }, wk.planned, 1e-9)
        assertEquals(7, wk.days.size)
        assertTrue(wk.days[1].done && wk.days[1].ran && wk.days[2].today)
        assertEquals("min", Widgets.week(beginner, emptySet(), emptyList(), day("2026-12-24")).unit)
    }
}
