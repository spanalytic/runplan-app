package dev.runplan.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.math.abs

class CoreTest {
    private fun day(s: String) = LocalDate.parse(s).toEpochDay()

    private val profile = Profile(
        recentDistance = Distance.K10, recentSec = 55 * 60.0, goal = Goal.HALF,
        startEpochDay = day("2026-10-19"), raceEpochDay = day("2027-01-10"),
        days = listOf(1, 2, 4, 6), currentKm = 25.0,
    )

    @Test fun vdot50MatchesDanielsTable() {
        val p = Paces.fromVdot(50.0, Distance.K10)
        assertEquals("4:15", Fmt.pace(p.threshold))
        assertEquals("3:55", Fmt.pace(p.interval))
        assertEquals("3:40", Fmt.pace(p.rep))
        assertEquals("4:31", Fmt.pace(p.marathon))
        assertEquals(50.0, Vdot.vdot(5000.0, 19 * 60 + 57.0), 0.1)
    }

    @Test fun planShape() {
        val plan = PlanBuilder.build(profile)
        assertEquals(12, plan.weeks)
        assertEquals(SessionType.RACE, plan.workouts.last().type)
        assertEquals(day("2027-01-10"), plan.workouts.last().epochDay)
        // cut-back week drops the second quality session
        assertTrue(plan.byWeek().getValue(4).count { it.type.quality } == 1)
        // nothing hard in the two days before the race
        assertTrue(plan.workouts.none { (profile.raceEpochDay - it.epochDay) in 1..2 && it.type != SessionType.EASY })
    }

    @Test fun everyGoalAndDayCountBuilds() {
        for (g in Goal.entries) for (n in 3..6) {
            val p = PlanBuilder.build(profile.copy(goal = g, days = (1..n).toList(), raceEpochDay = profile.startEpochDay + 7 * 16 + 6))
            assertEquals(SessionType.RACE, p.workouts.last().type, "$g $n")
            assertTrue(p.workouts.all { it.blocks.isNotEmpty() })
        }
    }

    @Test fun tooShortThrows() {
        assertFailsWith<PlanException> { PlanBuilder.build(profile.copy(raceEpochDay = profile.startEpochDay + 14)) }
    }

    @Test fun engineRunsIntervalSession() {
        val plan = PlanBuilder.build(profile)
        val w = plan.workouts.first { it.type == SessionType.INTERVALS && it.week == 5 }
        val eng = RunEngine("t", RunStep.flatten(w, plan.paces))
        eng.start()
        var t = 0L
        var d = 0.0
        val cues = ArrayList<Cue>()
        while (!eng.finished && t < 3_600_000) {
            t += 1000
            val pace = if (eng.current.hasTarget) eng.current.typical else plan.paces.jog
            d += 1000 / pace
            cues += eng.update(t, d, pace)
        }
        assertTrue(eng.finished)
        assertEquals(eng.steps.size, eng.results.size)
        assertTrue(cues.none { it is Cue.PaceAlert })
        assertTrue(eng.results.filter { it.label.startsWith("Rep") }.all { it.hit == true })
    }

    @Test fun stateRoundTrips() {
        val s = RunState.IDLE.copy(title = "Intervals", pace = 301.0, fast = 300.0, slow = 310.0, status = PaceStatus.IN_BAND)
        val r = RunState.decode(s.encode())!!
        assertEquals(s.title, r.title)
        assertEquals(s.pace, r.pace)
        assertEquals(s.status, r.status)
    }

    @Test fun odometerIgnoresMultipathDrift() {
        // steady walk at 1.33 m/s (12:32/km) with GPS noise and a 90 m position wander, like a real recording
        val rnd = java.util.Random(7)
        val o = Odometer()
        val mPerDegLon = 111_195.0 * kotlin.math.cos(Math.toRadians(53.27))
        var x = 0.0
        val paces = ArrayList<Double>()
        for (i in 1..600) {
            x += 1.33
            var north = 2.0 * rnd.nextGaussian()
            if (i in 300..324) north += (i - 300) * 3.75
            val sp = (1.33 + 0.1 * rnd.nextGaussian()).toFloat()
            o.add(TrackPoint(i * 1000L, 53.27 + north / 111_195.0, -1.26 + (x + 2.0 * rnd.nextGaussian()) / mPerDegLon, 0.0, 6f, sp, 0.3f))
            if (i > 30) paces += o.pace(i * 1000L)
        }
        val truth = 1000 / 1.33
        // a 90 m wander in 24 s at walking pace is extreme; keep pace within ~16%
        assertTrue(paces.all { kotlin.math.abs(it - truth) < 120 }, "pace stayed within 120 s of truth")
        assertEquals(1.0, o.distanceM / 798.0, 0.03)
    }

    @Test fun bestEffortsFindFastestStretch() {
        // 1 km at 6:00/km then 5 km at 5:00/km: best 5K should be the 25:00 stretch, not from the start
        val o = Odometer()
        val mLon = 111_195.0 * kotlin.math.cos(Math.toRadians(53.27))
        var x = 0.0
        for (i in 1..1860) {
            val v = if (i <= 360) 1000 / 360.0 else 1000 / 300.0
            x += v
            o.add(TrackPoint(i * 1000L, 53.27, -1.26 + x / mLon, 50.0, 5f, v.toFloat(), 0.2f))
        }
        val e = Analytics.bestEfforts(o.points).associateBy { it.label }
        assertEquals(1500.0, e.getValue("5K").sec, 5.0)
        assertEquals(300.0, e.getValue("1 km").sec, 3.0)
        assertEquals("5K", Analytics.fitness(e.values.toList())?.label)
    }

    @Test fun weeklyBucketsAreMondayBased() {
        val today = LocalDate.parse("2026-10-14").toEpochDay()   // a Wednesday
        val w = Analytics.weekly(listOf(RunStat(today, 5000.0, 1500.0), RunStat(today - 9, 3000.0, 900.0)), today, 2)
        assertEquals(LocalDate.parse("2026-10-12").toEpochDay(), w.last().startEpochDay)
        assertEquals(5000.0, w.last().metres)
        assertEquals(3000.0, w.first().metres)
    }

    @Test fun cuesSpeakNextStepAndLastLap() {
        val plan = PlanBuilder.build(profile)
        val w = plan.workouts.first { it.type == SessionType.STRIDES }
        val eng = RunEngine("t", RunStep.flatten(w, plan.paces))
        val spoken = ArrayList<String>()
        eng.start().forEach { spoken += it.speech() }
        var t = 0L
        var d = 0.0
        while (!eng.finished && t < 3_600_000) {
            t += 1000
            val pace = if (eng.current.hasTarget) eng.current.typical else plan.paces.jog
            d += 1000 / pace
            eng.update(t, d, pace).forEach { spoken += it.speech() }
        }
        val all = spoken.joinToString("\n")
        // short: no "1 of 6", nothing about the recovery jogs; the warning gives the rep's details
        assertTrue(spoken.any { it == "10 seconds left. Next interval is 1 minute at 4 49 per kilometre." }, all)
        assertTrue(spoken.any { it == "10 seconds left, then recover for 2 minutes." }, all)
        assertTrue(spoken.none { it.contains(" of 6") || it.contains("jog") }, all)
        assertTrue(spoken.any { it.startsWith("Go! 1 minute at 4 49 per kilometre.") && it.contains("That lap was ") }, all)   // after the warm-up
        assertTrue(spoken.filter { it.startsWith("Go! ") }.drop(1).none { it.contains("That lap") }, all)
        assertTrue(spoken.any { it.startsWith("Recover for 2 minutes. That lap was ") && it.contains("per kilometre") }, all)
        assertTrue(spoken.single { it.startsWith("Last one. Cool down for") }.let { !it.contains("That lap") }, all)
        assertTrue(spoken.any { it.startsWith("Halfway. You're averaging") })
        // whole sentences: no colons or bare labels that make the voice stop mid-phrase
        assertTrue(spoken.none { ':' in it || it.contains("Next:") || Regex("\\brep\\b", RegexOption.IGNORE_CASE).containsMatchIn(it) }, all)
        assertTrue(spoken.none { it.contains(" to ") && it.contains("per kilometre") && it.startsWith("Go!") }, "targets are spoken as one pace")
    }

    // ---- easy ceiling, end-of-workout and finish cues ------------------------------------

    /** Paces whose easy band is 7:20-8:13 (marathon pace 6:43). */
    private val easyPaces = Paces.fromVdot(30.8156, Distance.HALF)

    private fun easyRun(metres: Double = 4500.0) = Workout(0, 1, Phase.BASE, SessionType.EASY, listOf(Single(Step(StepKind.INTERVAL, metres = metres, zone = Zone.E))))

    /** Run the engine at a constant pace; returns (elapsed ms, cue) pairs. */
    private fun simulate(eng: RunEngine, pace: (RunEngine) -> Double): List<Pair<Long, Cue>> {
        val out = ArrayList<Pair<Long, Cue>>()
        eng.start().forEach { out += 0L to it }
        var t = 0L
        var d = 0.0
        while (!eng.finished && t < 4 * 3_600_000) {
            t += 1000
            val p = pace(eng)
            d += 1000 / p
            eng.update(t, d, p).forEach { out += t to it }
        }
        return out
    }

    @Test fun easyIsACeilingOnly() {
        val st = RunStep.flatten(easyRun(), easyPaces).single()
        assertTrue(st.capOnly)
        assertEquals("6:43", Fmt.pace(st.fast))
        assertEquals("4.5 km @ 6:43 or slower", st.describe())
        assertEquals("7:47", Fmt.pace(st.typical))   // still used to estimate duration
        // 7:11/km (today's run) and much slower are both fine: no nagging, step counts as on target
        for (pace in listOf(431.0, 560.0)) {
            val eng = RunEngine("Easy run", listOf(st))
            val cues = simulate(eng) { pace }
            assertTrue(cues.none { it.second is Cue.PaceAlert }, "no alerts at $pace")
            assertEquals(true, eng.results.single().hit)
            assertEquals(true, eng.results.single().onOrAhead)
        }
    }

    @Test fun easyAlertsOnlyWhenWellPastTheLimitAndBackOff() {
        val st = RunStep.flatten(easyRun(8000.0), easyPaces).single()
        val eng = RunEngine("Easy run", listOf(st))
        val alerts = simulate(eng) { 380.0 }.filter { it.second is Cue.PaceAlert }.map { it.first / 1000 }
        assertTrue(alerts.size >= 4, alerts.toString())
        val gaps = alerts.zipWithNext { a, b -> b - a }
        assertEquals(listOf(60L, 120L, 180L), gaps.take(3))
        assertEquals(false, eng.results.single().hit)
        assertTrue(simulate(RunEngine("x", listOf(st))) { 380.0 }.first { it.second is Cue.PaceAlert }.second.speech().startsWith("Ease off, you're at "))
    }

    @Test fun paceAlertsOnlyWhenWellOffTargetForAWhile() {
        val rep = RunStep("Rep 1 of 3", StepKind.INTERVAL, 600.0, null, Zone.T, 371.0, 381.0, 376.0)
        // a little off (10 s/km fast), or swinging either side of the band every 20 s: nothing said
        assertTrue(simulate(RunEngine("t", listOf(rep))) { 361.0 }.none { it.second is Cue.PaceAlert })
        var i = 0
        assertTrue(simulate(RunEngine("t", listOf(rep))) { if (i++ / 20 % 2 == 0) 340.0 else 420.0 }.none { it.second is Cue.PaceAlert })
        // well off: said after settling in, then at most every 90 s
        val alerts = simulate(RunEngine("t", listOf(rep))) { 345.0 }.filter { it.second is Cue.PaceAlert }
        assertTrue(alerts.first().first >= RunEngine.ALERT_SETTLE_MS, alerts.toString())
        assertEquals(listOf(90_000L), alerts.zipWithNext { a, b -> b.first - a.first }.distinct())
        // none just before the step ends, where it would hold up the next cue
        val late = RunStep("Rep 1 of 3", StepKind.INTERVAL, 300.0, null, Zone.T, 371.0, 381.0, 376.0)
        val lateAlerts = simulate(RunEngine("t", listOf(late))) { if (it.elapsedMs < 240_000) 376.0 else 330.0 }.filter { it.second is Cue.PaceAlert }
        assertTrue(lateAlerts.none { it.first > 285_000 }, lateAlerts.toString())
        assertEquals("Slow down, you're at 5 45 and the target is 6 16.", alerts.first().second.speech())
        val slow = simulate(RunEngine("t", listOf(rep))) { 420.0 }.first { it.second is Cue.PaceAlert }.second.speech()
        assertEquals("Speed up, you're at 7 flat and the target is 6 16.", slow)
    }

    @Test fun resultsSoFarIncludeTheStepInProgressWithoutEndingIt() {
        val a = RunStep("Warm-up", StepKind.WARMUP, 600.0, null, null, Double.NaN, Double.NaN)
        val b = RunStep("Run", StepKind.INTERVAL, null, 1000.0, null, Double.NaN, Double.NaN)
        val eng = RunEngine("t", listOf(a, b))
        eng.start()
        eng.update(300_000, 900.0, 333.0)
        assertEquals(listOf(300.0), eng.resultsSoFar().map { it.sec })
        assertTrue(eng.results.isEmpty())
        eng.update(600_000, 1800.0, 333.0)   // warm-up done, rep under way
        eng.update(660_000, 2000.0, 300.0)
        val soFar = eng.resultsSoFar()
        assertEquals(listOf("Warm-up", "Run"), soFar.map { it.label })
        assertEquals(200.0, soFar[1].metres, 0.01)
        assertEquals(1, eng.results.size)
        assertTrue(!eng.finished)
        eng.finish()
        assertEquals(eng.results.toList(), eng.resultsSoFar())
    }

    @Test fun storedEasyResultKeepsItsCeiling() {
        // slow is +Inf in memory but read back from storage as NaN
        val r = StepResult("Easy", "E", 403.0, Double.NaN, 1938.0, 4500.0)
        assertTrue(r.capOnly)
        assertEquals(true, r.hit)
        assertEquals(false, r.copy(sec = 1600.0).hit)
        assertEquals("6:43 or slower", Fmt.band(r.fast, r.slow))
    }

    @Test fun lastStepAnnouncesEndOfWorkout() {
        val eng = RunEngine("Easy run", RunStep.flatten(easyRun(), easyPaces))
        val spoken = simulate(eng) { 431.0 }.map { it.second.speech() }
        assertTrue(spoken.first().startsWith("Let's go. Easy running for 4.5 kilometres, no faster than 6 43 per kilometre."), spoken.first())
        assertTrue("200 metres left in the workout." in spoken, spoken.joinToString("\n"))
        assertTrue(spoken.none { it.startsWith("200 metres to go") })

        // a workout ending in a timed cool-down: one minute warning names the workout
        val plan = PlanBuilder.build(profile)
        val w = plan.workouts.first { it.type == SessionType.INTERVALS }
        val e2 = RunEngine("t", RunStep.flatten(w, plan.paces))
        val s2 = simulate(e2) { if (it.current.hasTarget) it.current.typical else plan.paces.jog }.map { it.second.speech() }
        assertEquals(1, s2.count { it == "One minute left in the workout." }, s2.joinToString("\n"))
    }

    @Test fun raceWaitsForContinueAndCountsKilometresFromTheRaceStart() {
        val plan = PlanBuilder.build(profile.copy(goal = Goal.K5, raceEpochDay = day("2026-11-29")))
        val race = plan.workouts.last()
        assertEquals(SessionType.RACE, race.type)
        assertEquals("10 min easy, 5 km race pace", Fmt.summary(race))
        val steps = RunStep.flatten(race, plan.paces)
        assertEquals(listOf("Warm-up", RunStep.READY_TO_RACE, "Race pace"), steps.map { it.label })
        assertEquals("tap Continue", steps[1].describe())

        val eng = RunEngine("Race day", steps)
        val cues = ArrayList<Pair<Long, Cue>>()
        eng.start().forEach { cues += 0L to it }
        var t = 0L
        var d = 0.0
        fun run(sec: Int, pace: Double) = repeat(sec) {
            t += 1000; d += 1000 / pace
            eng.update(t, d, pace).forEach { cues += t to it }
        }
        run(600, 420.0)            // warm-up: 10 min at 7:00/km, 1.43 km
        run(300, 600.0)            // waiting at the start: it doesn't move on by itself
        assertEquals(1, eng.index)
        val wait = cues.map { it.second }.filterIsInstance<Cue.StepStart>().last()
        assertEquals("Warm-up done. Tap Continue when the race starts. Your target is ${Cue.spokenPace((steps[2].fast + steps[2].slow) / 2)} per kilometre.", wait.speech())
        assertTrue(cues.any { it.second.speech() == "10 seconds left, then get ready to race." }, cues.joinToString("\n") { it.second.speech() })
        // no km updates while waiting
        assertTrue(cues.none { it.first > 600_000 && it.second is Cue.Split })

        val raceStartMs = t
        val raceStartM = d
        cues += t to eng.advance().single()          // tap Continue
        assertEquals("Go!", cues.last().second.speech())
        run(5 * 330 + 2, 330.0)   // the race at 5:30/km
        assertTrue(eng.finished)

        // km updates count from the start of the race: kilometre 1 comes 1 km into the race, at race pace
        val raceSplits = cues.filter { it.first > raceStartMs }.map { it.second }.filterIsInstance<Cue.Split>()
        assertEquals(listOf(1, 2, 3, 4, 5), raceSplits.map { it.km })
        raceSplits.forEach { assertTrue(abs(it.secPerKm - 330) <= 2, "${it.secPerKm}") }
        val first = cues.first { it.first > raceStartMs && it.second is Cue.Split }
        assertTrue(abs((first.first - raceStartMs) / 1000.0 - 330) <= 1)
        assertTrue(raceStartM > 1000)
        // the run's splits chart still covers the whole run
        assertEquals(eng.distanceM.toInt() / 1000, eng.splits.size)
        // the finish gives the race as the last lap
        val fin = cues.last().second.speech()
        assertTrue(fin.startsWith("Workout complete, good job. That lap was 5"), fin)
        assertTrue(cues.none { Regex("\\brep\\b", RegexOption.IGNORE_CASE).containsMatchIn(it.second.speech()) })
    }

    @Test fun shortLastStepGetsNoEndWarning() {
        val w = Workout(0, 1, Phase.BASE, SessionType.STRIDES, listOf(
            Single(Step(StepKind.WARMUP, secs = 600.0, zone = Zone.E)),
            Repeat(2, listOf(Step(StepKind.INTERVAL, secs = 90.0, zone = Zone.R))),
        ))
        val spoken = simulate(RunEngine("t", RunStep.flatten(w, easyPaces))) { if (it.current.hasTarget) it.current.typical else easyPaces.jog }.map { it.second.speech() }
        assertTrue(spoken.none { it.contains("left in the workout") }, spoken.joinToString("\n"))
    }

    @Test fun finishSaysCompleteThenLastLapThenSummary() {
        // single step: no separate last lap, it would repeat the summary
        val one = simulate(RunEngine("Easy run", RunStep.flatten(easyRun(), easyPaces))) { 431.0 }.last().second
        val s1 = one.speech()
        assertTrue(one is Cue.Finished)
        assertTrue(s1.startsWith("Workout complete, good job. You ran 4.5 kilometres in 32 minutes 20 seconds, averaging 7 11 per kilometre."), s1)
        assertTrue(s1.endsWith("1 of 1 paced step was on target."), s1)
        assertTrue("That lap" !in s1)

        // several steps: complete, then last lap, then summary
        val plan = PlanBuilder.build(profile)
        val w = plan.workouts.first { it.type == SessionType.STRIDES }
        val many = simulate(RunEngine("t", RunStep.flatten(w, plan.paces))) { if (it.current.hasTarget) it.current.typical else plan.paces.jog }.last().second.speech()
        val a = many.indexOf("Workout complete, good job.")
        val b = many.indexOf("That lap was")
        val c = many.indexOf("You ran")
        assertTrue(a == 0 && b > a && c > b, many)

        // ending early with Finish also gets the wrap-up
        val eng = RunEngine("Easy run", RunStep.flatten(easyRun(), easyPaces))
        eng.start(); eng.update(600_000, 1400.0, 430.0)
        assertTrue(eng.finish().single().speech().startsWith("Workout complete, good job. You ran 1.4 kilometres in 10 minutes"))
    }

    @Test fun climbIgnoresGpsAltitudeJitter() {
        // 5 km at 7:00/km: a 20 m hill up and down in the middle, otherwise flat; GPS altitude
        // reported in whole metres with ±1.5 m jitter and slow drift, like a phone recording
        val rnd = java.util.Random(3)
        val mLon = 111_195.0 * kotlin.math.cos(Math.toRadians(53.3))
        val v = 1000 / 420.0
        val pts = ArrayList<TrackPoint>()
        var x = 0.0
        for (i in 0..2100) {
            val hill = when {
                x in 2000.0..2500.0 -> (x - 2000) / 500 * 20
                x in 2500.0..3000.0 -> (3000 - x) / 500 * 20
                else -> 0.0
            }
            val drift = 2.0 * kotlin.math.sin(i / 300.0)
            val alt = Math.round(100 + hill + drift + 1.5 * rnd.nextGaussian()).toDouble()
            pts += TrackPoint(i * 1000L, 53.3, -1.14 + x / mLon, alt, 4f, v.toFloat(), 0.3f, dist = x)
            x += v
        }
        val up = Analytics.ascent(pts)
        assertTrue(up in 18.0..28.0, "climb $up m")
        // and no hill at all: next to nothing
        val flat = pts.map { it.copy(alt = Math.round(100 + 2.0 * kotlin.math.sin(it.tMs / 300_000.0) + 1.5 * rnd.nextGaussian()).toDouble()) }
        assertTrue(Analytics.ascent(flat) < 6.0, "flat climb ${Analytics.ascent(flat)} m")
    }

    @Test fun climbUsesBarometerWhenRecorded() {
        // same 20 m hill; barometer altitude is steady but offset 40 m by the weather, GPS is noisy
        val rnd = java.util.Random(5)
        val v = 1000 / 420.0
        val pts = (0..2100).map { i ->
            val x = i * v
            val hill = when { x in 2000.0..2500.0 -> (x - 2000) / 500 * 20; x in 2500.0..3000.0 -> (3000 - x) / 500 * 20; else -> 0.0 }
            TrackPoint(i * 1000L, 53.3, -1.14, Math.round(100 + hill + 4 * rnd.nextGaussian()).toDouble(), 4f, dist = x,
                baroAlt = 60 + hill + 0.25 * rnd.nextGaussian())
        }
        assertTrue(Analytics.hasBarometer(pts))
        assertEquals(20.0, Analytics.ascent(pts), 2.0)
        // chart sits on the GPS altitude, not the weather-shifted barometer
        val sm = Analytics.smoothedAltitude(pts)
        assertEquals(100.0, sm[100], 2.0)
        assertTrue(!Analytics.hasBarometer(pts.map { it.copy(baroAlt = Double.NaN) }))
    }

    // ---- hill sessions -------------------------------------------------------------------

    @Test fun hillsOnlyWhenSwitchedOn() {
        val hillTypes = setOf(SessionType.HILL_SPRINTS, SessionType.HILL_REPEATS)
        assertTrue(PlanBuilder.build(profile.copy(terrain = Terrain.HILLY)).workouts.none { it.type in hillTypes })
    }

    @Test fun hillyPlanMatchesPythonRules() {
        // same as: runplan.py --goal half --race-date 2027-01-10 --start 2026-10-19 --days Tue,Wed,Fri,Sun --terrain hilly --hills
        val plan = PlanBuilder.build(profile.copy(terrain = Terrain.HILLY, hills = true))
        val q1 = plan.workouts.filter { PlanBuilder.weekday(it.epochDay) == 1 }.map { it.type }
        val S = SessionType.HILL_SPRINTS; val H = SessionType.HILL_REPEATS; val I = SessionType.INTERVALS
        assertEquals(listOf(S, SessionType.STRIDES, S, I, H, I, H, I, I, H, I, I), q1)
        val sprints = plan.workouts.first { it.type == S }
        assertTrue(sprints.note.startsWith("Find a short, steep hill"))
        assertTrue(plan.workouts.filter { it.phase == Phase.TAPER }.none { it.type == S || it.type == H })
        assertTrue(plan.workouts.any { it.type == SessionType.LONG && it.note.contains("hilly route") })
        // rolling: fewer hill repeats than hilly
        val rolling = PlanBuilder.build(profile.copy(terrain = Terrain.ROLLING, hills = true)).workouts.count { it.type == H }
        assertTrue(rolling < plan.workouts.count { it.type == H }, "rolling $rolling")
    }

    @Test fun hillStepsAreCoachedByEffort() {
        val plan = PlanBuilder.build(profile.copy(terrain = Terrain.HILLY, hills = true))
        for (type in listOf(SessionType.HILL_SPRINTS, SessionType.HILL_REPEATS)) {
            val w = plan.workouts.first { it.type == type }
            val sprints = type == SessionType.HILL_SPRINTS
            val reps = (w.blocks.single { it is Repeat } as Repeat).times
            val eng = RunEngine("t", RunStep.flatten(w, plan.paces))
            val word = if (sprints) "Hill sprint" else "Hill rep"
            assertEquals(listOf("Warm-up", RunStep.TO_HILL, "Get ready", "$word 1 of $reps", "Rest", "Back down", "Get ready"), eng.steps.take(7).map { it.label })
            assertTrue(eng.steps[1].isOpen && eng.steps[5].isOpen)

            // run it, tapping Next 40 s into each open step; hill steps far slower than any pace zone
            val spoken = ArrayList<String>()
            val cues = ArrayList<Cue>()
            eng.start().forEach { cues += it }
            var t = 0L; var d = 0.0; var openSince = -1L
            while (!eng.finished && t < 3_600_000) {
                t += 1000
                val p = if (eng.current.hill) 600.0 else eng.current.typical.takeIf(Double::isFinite) ?: plan.paces.jog
                d += 1000 / p
                cues += eng.update(t, d, p)
                if (eng.current.isOpen) { if (openSince < 0) openSince = t; if (t - openSince >= 40_000) { cues += eng.advance(); openSince = -1 } }
            }
            cues.forEach { spoken += it.speech() }
            val all = spoken.joinToString("\n")
            assertTrue(eng.finished, all)
            assertTrue(cues.none { it is Cue.PaceAlert })
            assertTrue(spoken.any { it.startsWith("Jog to the bottom of your hill and tap Next when you're there. That lap was") }, all)
            val ready = spoken.indexOfFirst { it.startsWith("Get ready to ") && it.contains("hard uphill for") }
            assertTrue(ready >= 0, all)
            // the count-in is one utterance (separate words were dropped), and the effort then starts silently
            assertEquals(listOf(RunEngine.COUNT_IN, ""), spoken.subList(ready + 1, ready + 3), all)
            val rest = spoken.indexOfFirst { it.startsWith("Stop and rest for 10 seconds. That lap was") }
            assertTrue(rest > ready + 2 && spoken.subList(ready + 3, rest).all { it == "10 seconds left." }, all)
            assertEquals("Jog back down and tap Next at the bottom to start the countdown.", spoken[rest + 1])
            assertTrue(spoken.any { it == "10 seconds left, then jog to the bottom of your hill." }, all)
            assertTrue(spoken.single { it.startsWith("Last one. Cool down for") }.let { !it.contains("That lap") }, all)
            assertTrue(spoken.none { it.contains("then rest") || it.contains("run as you like") }, all)
            assertEquals(1, spoken.count { it.startsWith("That was the last one.") }, all)
            assertEquals("H", eng.results.first { it.label.startsWith(word) }.zoneCode)
            // kilometres are still spoken on the warm-up and cool-down
            assertTrue(cues.filterIsInstance<Cue.Split>().isNotEmpty(), all)
            assertTrue(eng.results.filter { it.zoneCode == "H" }.all { it.hit == null })
        }
        // reads as a short summary, without the countdowns
        val sp = plan.workouts.first { it.type == SessionType.HILL_SPRINTS }
        assertTrue(Fmt.summary(sp).startsWith("10 min easy, jog to the hill, 6 × (30 s uphill + 10 s rest + jog down), 10 min easy"), Fmt.summary(sp))
    }

    @Test fun movingSessionsWithinTheWeek() {
        val plan = PlanBuilder.build(profile)
        val week = plan.byWeek().getValue(2)
        val tue = week.first { PlanBuilder.weekday(it.epochDay) == 1 }
        val wed = week.first { PlanBuilder.weekday(it.epochDay) == 2 }
        val monday = PlanBuilder.mondayOf(tue.epochDay)

        // onto a rest day: the id stays the same so done flags and runs still match
        var moves = Moves.move(plan, emptyMap(), tue, monday)
        var moved = Moves.apply(plan, moves)
        assertEquals(tue.id, moved.on(monday)?.id)
        assertTrue(moved.on(monday)!!.moved)
        assertEquals(null, moved.on(tue.epochDay))
        assertEquals(moved.workouts.sortedBy { it.epochDay }, moved.workouts)
        assertEquals(plan.workouts.size, moved.workouts.size)

        // onto a day with a session: the two swap
        moves = Moves.move(moved, moves, moved.find(tue.id)!!, wed.epochDay)
        moved = Moves.apply(plan, moves)
        assertEquals(tue.id, moved.on(wed.epochDay)?.id)
        assertEquals(wed.id, moved.on(monday)?.id)

        // back to where the plan put them: no moves left
        moves = Moves.move(moved, moves, moved.find(tue.id)!!, tue.epochDay)
        moves = Moves.move(Moves.apply(plan, moves), moves, Moves.apply(plan, moves).find(wed.id)!!, wed.epochDay)
        assertEquals(emptyMap<String, Long>(), moves)
        assertEquals(plan, Moves.apply(plan, moves))

        // only the same week, never the race day, and the race itself stays put
        assertEquals((monday until monday + 7).toList(), Moves.choices(plan, tue))
        assertEquals(moves, Moves.move(plan, moves, tue, monday + 7))
        val race = plan.workouts.last()
        assertTrue(Moves.choices(plan, race).isEmpty())
        assertTrue(Moves.choices(plan, plan.byWeek().getValue(plan.weeks).first()).all { it < profile.raceEpochDay })

        // stale or clashing moves are ignored rather than doubling up a day
        assertEquals(plan, Moves.apply(plan, mapOf(tue.id to wed.epochDay)))
        assertEquals(plan, Moves.apply(plan, mapOf(tue.id to monday + 14, "d0" to monday)))
    }

    @Test fun finishedEngineFreezesTimeAndDistance() {
        // the service keeps ticking for a moment after "Workout complete"; nothing it sends may count
        val eng = RunEngine("Easy run", RunStep.flatten(easyRun(1000.0), easyPaces))
        val fin = simulate(eng) { 431.0 }.last().second as Cue.Finished
        val (ms, m) = eng.elapsedMs to eng.distanceM
        assertEquals(fin.sec, ms / 1000.0)
        assertEquals(fin.distanceM, m)
        assertTrue(eng.update(ms + 4000, m + 10, 431.0).isEmpty())
        assertEquals(ms, eng.elapsedMs)
        assertEquals(m, eng.distanceM)
        assertEquals(fin.sec, eng.state(paused = false, gpsOk = true).elapsedSec)
    }

    @Test fun runCrossingMidnightIsFiledUnderItsStartDay() {
        val london = java.time.ZoneId.of("Europe/London")
        val start = java.time.ZonedDateTime.of(2026, 10, 14, 23, 50, 0, 0, london).toInstant().toEpochMilli()
        assertEquals(day("2026-10-14"), Dates.epochDay(start, london))
        assertEquals(day("2026-10-15"), Dates.epochDay(start + 20 * 60_000, london))
    }

    @Test fun doneSessionsKeepTheirWorkoutWhenThePlanIsEdited() {
        val before = PlanBuilder.build(profile)
        val after = PlanBuilder.build(profile.copy(hills = true))
        // a week where adding hills changes the first session (and with it the easy runs)
        val week = (1..after.weeks).first { wk ->
            before.byWeek().getValue(wk).first().type != after.byWeek().getValue(wk).first().type
        }
        val q1 = before.byWeek().getValue(week).first()
        val easy = before.byWeek().getValue(week).first { it.type == SessionType.EASY }
        assertTrue(after.find(easy.id) != easy)

        val kept = Kept.apply(after, listOf(q1, easy))
        assertEquals(q1, kept.find(q1.id))
        assertEquals(easy, kept.find(easy.id))
        assertEquals(after.workouts.size, kept.workouts.size)
        assertEquals(kept.workouts.sortedBy { it.epochDay }, kept.workouts)
        // sessions not done follow the edited plan
        val rest = kept.workouts.filter { it.id != q1.id && it.id != easy.id }
        assertEquals(after.workouts.filter { it.id != q1.id && it.id != easy.id }, rest)

        // a session moved before it was done stays on the day it was done
        val thu = PlanBuilder.mondayOf(easy.epochDay) + 3
        val moves = Moves.move(before, emptyMap(), easy, thu)
        val movedEasy = Moves.apply(before, moves).find(easy.id)!!
        val shown = Moves.apply(Kept.apply(after, listOf(movedEasy)), moves)
        assertEquals(movedEasy, shown.on(thu))
        assertEquals(null, shown.on(easy.planDay))

        // sessions outside the edited plan's dates are left out
        assertEquals(after, Kept.apply(after, listOf(q1.copy(epochDay = profile.startEpochDay - 7, planDay = profile.startEpochDay - 7))))
    }

    @Test fun savesFromBeforeKeepingFindThePlanTheRunsWereDoneFrom() {
        val before = PlanBuilder.build(profile)
        val edited = profile.copy(hills = true)
        val week = (1..before.weeks).first { wk ->
            before.byWeek().getValue(wk).first().type != PlanBuilder.build(edited).byWeek().getValue(wk).first().type
        }
        val q1 = before.byWeek().getValue(week).first()
        val easy = before.byWeek().getValue(week).first { it.type == SessionType.EASY }
        val runs = mapOf(
            q1.id to (q1.type.label to q1.estimate(before.paces).first * 1000),
            easy.id to (easy.type.label to easy.estimate(before.paces).first * 1000),
        )
        val found = Kept.recover(edited, emptyMap(), setOf(q1.id, easy.id), runs)
        assertEquals(q1, found[q1.id])
        assertEquals(easy, found[easy.id])

        // runs that match the current plan keep it
        val now = PlanBuilder.build(edited)
        val nowEasy = now.find(easy.id)!!
        val same = Kept.recover(edited, emptyMap(), setOf(easy.id), mapOf(easy.id to (nowEasy.type.label to nowEasy.estimate(now.paces).first * 1000)))
        assertEquals(nowEasy, same[easy.id])
        // done without a run: taken from the current plan
        assertEquals(now.find(q1.id), Kept.recover(edited, emptyMap(), setOf(q1.id), emptyMap())[q1.id])
    }

    @Test fun builtWorkoutRoundTripsAndCoaches() {
        val c = CustomWorkout(
            warmup = Amount.minutes(10), reps = 6, work = Amount.metres(400), zone = Zone.R,
            recovery = Amount(90.0, false), cooldown = null,
        )
        assertEquals(c, CustomWorkout.fromId(c.id))
        assertEquals("6 × 400 m fast", c.title)
        val w = c.toWorkout(day("2026-10-14"))
        assertEquals(SessionType.CUSTOM, w.type)
        assertEquals("10 min easy, 6 × (400 m fast + 90 s jog)", Fmt.summary(w))
        val steps = RunStep.flatten(w, easyPaces)
        assertEquals(13, steps.size)
        assertEquals("Rep 6 of 6", steps[11].label)
        assertEquals(easyPaces.target(Zone.R).first, steps[1].fast)

        // one rep is a continuous run; no pace target and no warm-up or cool-down is allowed
        val plain = CustomWorkout(warmup = null, reps = 1, work = Amount.metres(5000), zone = null, cooldown = null)
        assertEquals(plain, CustomWorkout.fromId(plain.id))
        assertEquals("5 km run", plain.title)
        assertEquals(listOf("Run"), RunStep.flatten(plain.toWorkout(0), easyPaces).map { it.label })

        // plan ids and damaged ids aren't custom workouts
        assertEquals(null, CustomWorkout.fromId("d20000"))
        assertEquals(null, CustomWorkout.fromId("custom:r=x"))
        assertEquals(null, CustomWorkout.fromId(null))
    }

    @Test fun builderSteppersMoveThroughTheChoices() {
        assertEquals(Amount.metres(800), Amount.metres(600).nudge(1))
        assertEquals(Amount.metres(500), Amount.metres(600).nudge(-1))
        assertEquals(Amount.metres(100), Amount.metres(100).nudge(-1))
        assertEquals(Amount(10.0, false), Amount(10.0, false).nudge(-1))
        // a value between choices moves to the neighbour in that direction
        assertEquals(Amount.metres(800), Amount.metres(700).nudge(1))
        assertEquals(Amount.metres(600), Amount.metres(700).nudge(-1))
        // a hard rep is never shorter than 30 s or 200 m
        assertEquals(Amount(30.0, false), Amount(10.0, false).asRep())
        assertEquals(Amount.metres(200), Amount.metres(100).asRep())
        assertEquals(Amount.metres(400), Amount.metres(400).asRep())
        val short = CustomWorkout(reps = 8, work = Amount(15.0, false))
        assertEquals("8 × 30 s hard", short.title)
        assertEquals(Amount(30.0, false), CustomWorkout.fromId(short.id)!!.work)
        assertTrue(RunStep.flatten(short.toWorkout(0), easyPaces).filter { it.label.startsWith("Rep") }.all { it.secs == 30.0 })
        // switching 10 min at 6:00/km gives about the same distance, and back
        assertEquals(Amount.metres(1600), Amount.minutes(10).toggle(360.0))
        assertEquals(Amount.minutes(10), Amount.metres(1600).toggle(360.0))
    }

    private val beginner = Profile(
        recentDistance = StartRunning.NOMINAL_DISTANCE, recentSec = StartRunning.NOMINAL_SEC, goal = Goal.K5,
        startEpochDay = day("2026-10-21"), raceEpochDay = 0, days = listOf(0, 2, 5), currentKm = 0.0,
        level = Level.BEGINNER,
    )

    @Test fun beginnerPlanBuildsToThirtyMinutes() {
        // same dates as: runplan.py --beginner --start 2026-10-21 --days mon,wed,sat
        val plan = PlanBuilder.build(beginner)
        val ws = plan.workouts
        assertEquals(27, ws.size)
        // starts on the start day (a Wednesday) and keeps to the chosen days, no session skipped
        assertEquals(day("2026-10-21"), ws.first().epochDay)
        assertTrue(ws.all { PlanBuilder.weekday(it.epochDay) in listOf(0, 2, 5) })
        assertEquals(day("2026-12-21"), ws.last().epochDay)
        // ends on the Sunday of the last week, stored as its race day; weeks are calendar weeks
        assertEquals(day("2026-12-27"), plan.profile.raceEpochDay)
        assertEquals(10, plan.weeks)
        assertEquals(10, ws.last().week)
        assertTrue(ws.all { it.phase == Phase.START && it.type != SessionType.RACE })
        // first session: walk, 8 x (1 min run, 90 s walk), walk
        assertEquals("5 min walk, 8 × (1 min run + 90 s walk), 5 min walk", Fmt.summary(ws[0]))
        assertEquals(SessionType.RUN_WALK, ws[0].type)
        // continuous running from week 5, run 3; the last session is 30 minutes non-stop
        assertEquals(SessionType.NON_STOP, ws[14].type)
        assertEquals("5 min walk, 20 min run, 5 min walk", Fmt.summary(ws[14]))
        assertEquals("5 min walk, 30 min run, 5 min walk", Fmt.summary(ws.last()))
        // running time never goes down by much from one week to the next
        val runMin = ws.map { w -> w.flatSteps().filter { !it.walk && it.kind == StepKind.INTERVAL }.sumOf { it.secs!! } / 60 }
        val weekly = runMin.chunked(3).map { it.sum() }
        assertTrue(weekly.zipWithNext().all { (a, b) -> b >= a }, weekly.toString())
        // no pace targets anywhere, walks counted at walking pace
        assertTrue(ws.all { w -> w.flatSteps().all { it.zone == null } })
        val (km, min) = ws[0].estimate(plan.paces)
        assertEquals(30.0, min, 0.01)
        assertTrue(km in 2.5..4.0, "$km")
    }

    @Test fun beginnerPlanNeedsThreeDays() {
        assertFailsWith<PlanException> { PlanBuilder.build(beginner.copy(days = listOf(0, 2, 4, 6))) }
        assertEquals(day("2026-12-27"), StartRunning.endDay(beginner.startEpochDay, beginner.days))
    }

    @Test fun beginnerSessionsMoveWithinTheirWeekIncludingTheLastSunday() {
        val plan = PlanBuilder.build(beginner.copy(days = listOf(1, 3, 5)))
        val last = plan.workouts.last()
        assertTrue(plan.profile.raceEpochDay in Moves.choices(plan, last))
        val moved = Moves.apply(plan, Moves.move(plan, emptyMap(), last, plan.profile.raceEpochDay))
        assertEquals(plan.profile.raceEpochDay, moved.workouts.last().epochDay)
        // a done session on that Sunday is kept
        val kept = Kept.apply(plan, listOf(last.copy(epochDay = plan.profile.raceEpochDay, planDay = plan.profile.raceEpochDay)))
        assertTrue(kept.workouts.any { it.epochDay == plan.profile.raceEpochDay })
    }

    @Test fun beginnerCoachingIsPlainRunAndWalk() {
        val plan = PlanBuilder.build(beginner)
        val steps = RunStep.flatten(plan.workouts[0], plan.paces)
        assertEquals(listOf("Warm-up walk", "Run 1 of 8", "Walk", "Run 2 of 8"), steps.take(4).map { it.label })
        assertEquals("Cool-down walk", steps.last().label)
        assertTrue(steps.none { it.hasTarget })
        assertEquals("W", steps[0].zoneCode)
        assertEquals("", steps[1].zoneCode)
        assertEquals("90 s walk", steps[2].describe())
        val cues = simulate(RunEngine("Run and walk", steps)) { if (it.current.walk) 600.0 else 450.0 }
        val spoken = cues.map { it.second.speech() }
        val all = spoken.joinToString("\n")
        assertEquals("Let's go. Start by walking briskly for 5 minutes.", spoken.first())
        assertTrue("Run for 1 minute, nice and easy." in spoken, all)
        assertTrue("Walk for 1 minute 30 seconds." in spoken, all)
        assertTrue("Run for 1 minute, nice and easy. Last one!" in spoken, all)
        assertTrue("That's all the running done. Walk for 1 minute 30 seconds." in spoken, all)
        assertTrue("Cool down by walking for 5 minutes." in spoken, all)
        assertTrue("10 seconds left, then run for 1 minute." in spoken, all)
        assertTrue("10 seconds left, then walk." in spoken, all)
        // no paces, lap results or pace alerts for beginners
        assertTrue(spoken.none { it.contains("per kilometre") && !it.startsWith("Workout complete") }, all)
        assertTrue(spoken.none { it.contains("That lap") }, all)
        assertTrue(cues.none { it.second is Cue.PaceAlert })
        val fin = spoken.last()
        assertTrue(fin.startsWith("Workout complete, good job. You ran"), fin)
        assertTrue(!fin.contains("on target"), fin)

        // a non-stop run says when it's halfway, without a pace
        val long = RunStep.flatten(plan.workouts[14], plan.paces)
        assertEquals(listOf("Warm-up walk", "Run", "Cool-down walk"), long.map { it.label })
        val ls = simulate(RunEngine("Non-stop run", long)) { if (it.current.walk) 600.0 else 450.0 }.map { it.second.speech() }
        assertTrue("Halfway. Keep it steady and easy." in ls, ls.joinToString("\n"))
        assertTrue("That's all the running done. Cool down by walking for 5 minutes." in ls, ls.joinToString("\n"))
        assertTrue(ls.none { it.contains("Last one") })
    }

    @Test fun paceChartIsSmoothedOverAMinute() {
        // 3 m/s, with a 4 s burst at 5 m/s every 20 s; then a 60 s pause; then 2 m/s
        val pts = ArrayList<TrackPoint>()
        var x = 0.0
        for (i in 0 until 300) {
            x += if (i % 20 < 4) 5.0 else 3.0
            pts += TrackPoint(i * 1000L, 53.3, -1.14, 0.0, 4f, dist = x)
        }
        for (i in 360 until 600) {
            x += 2.0
            pts += TrackPoint(i * 1000L, 53.3, -1.14, 0.0, 4f, dist = x)
        }
        val s = Analytics.paceSeries(pts, maxPoints = 10_000)
        val steady = s.filter { it.first in 30.0..270.0 }.map { it.second }
        // the bursts average out to 283-306 s/km instead of swinging to 200 s/km
        assertTrue(steady.all { it in 275.0..310.0 }, steady.toString())
        // the pause doesn't drag the pace down on either side of it
        assertTrue(s.first { it.first == 299.0 }.second < 340, s.first { it.first == 299.0 }.toString())
        assertTrue(abs(s.first { it.first == 360.0 }.second - 500.0) < 1, s.first { it.first == 360.0 }.toString())
    }

    @Test fun outAndBackIsDrawnSideBySideWithArrows() {
        // east along y = 100 for 200 px, a small turn, then back west along the same line, with jitter
        val rnd = java.util.Random(3)
        val xs = ArrayList<Float>(); val ys = ArrayList<Float>()
        for (i in 0..100) { xs += 2f * i; ys += 100f + rnd.nextGaussian().toFloat() * 0.3f }
        for (i in 100 downTo 0) { xs += 2f * i; ys += 100f + rnd.nextGaussian().toFloat() * 0.3f }
        val (ox, oy) = RouteLine.offset(xs.toFloatArray(), ys.toFloatArray(), 2f, 12f)
        // going east the line sits below the road (to the runner's right), coming back west it sits above
        for (i in 10..90) assertTrue(abs(oy[i] - ys[i] - 2f) < 0.6f, "out $i: ${oy[i] - ys[i]}")
        for (i in 111..191) assertTrue(abs(oy[i] - ys[i] + 2f) < 0.6f, "back $i: ${oy[i] - ys[i]}")
        val arrows = RouteLine.arrows(xs.toFloatArray(), ys.toFloatArray(), 100f, 12f)
        assertEquals(4, arrows.size)
        assertTrue(arrows[0].dx > 0.9f && arrows[3].dx < -0.9f, arrows.toString())
        assertTrue(abs(arrows[0].x - 50f) < 1f, arrows.toString())
        // a stop at the start doesn't leave those points without a direction
        val (dx, _) = RouteLine.directions(floatArrayOf(0f, 0f, 0f, 10f, 20f, 30f), FloatArray(6), 5f)
        assertTrue(dx.all { it > 0.9f }, dx.toList().toString())
    }

    // ---- race day and the next plan ---------------------------------------------------------

    @Test fun raceDayAimsAtTheTimeThePlanShouldBring() {
        // same as: runplan.py --recent 5k=28:32 --goal 10k --start 2026-11-16 --race-date 2027-02-14 --days tue,thu,sat,sun --current-km 22
        val next = Profile(
            Distance.K5, 28 * 60 + 32.0, Goal.K10, day("2026-11-16"), day("2027-02-14"),
            listOf(1, 3, 5, 6), 22.0,
        )
        val plan = PlanBuilder.build(next)
        val race = plan.workouts.single { it.type == SessionType.RACE }
        assertEquals(55 * 60 + 45.0, plan.raceTargetSec, 0.01)
        assertEquals("Target 55:45", race.note)
        // quicker than today's fitness, but training paces stay at today's fitness
        assertTrue(plan.raceTargetSec < Vdot.predictTime(next.paces.vdot, 10000.0) - 120)
        assertEquals(next.paces.copy(goal = plan.paces.goal), plan.paces)
        val step = RunStep.flatten(race, plan.paces).last()
        assertEquals(plan.raceTargetSec / 10, step.typical, 0.5)
        // fixed for the whole plan, and the same after easy recovery weeks
        val rec = PlanBuilder.build(next.copy(startEpochDay = day("2026-11-02"), recoveryWeeks = 2))
        assertEquals(plan.raceTargetSec, rec.raceTargetSec, 0.01)
    }

    @Test fun fitnessShowsThePredictedTimeAtTheEndOfThePlan() {
        val next = Profile(
            Distance.K5, 28 * 60 + 32.0, Goal.K10, day("2026-11-16"), day("2027-02-14"),
            listOf(1, 3, 5, 6), 22.0,
        )
        val plan = PlanBuilder.build(next)
        val start = day("2026-11-16")
        // no hard run lately, or one no better than the plan's start: the race-day target
        assertEquals(plan.raceTargetSec, Progress.endOfPlanSec(plan, null, start)!!, 0.01)
        assertEquals(plan.raceTargetSec, Progress.endOfPlanSec(plan, next.paces.vdot, start)!!, 0.01)
        // at the start, today's fitness projected over the whole plan is that same target
        assertEquals(plan.raceTargetSec, Progress.endOfPlanSec(plan, next.paces.vdot, start - 1)!!, 0.01)
        // a quicker recent effort moves it on, gaining less with fewer weeks left
        val quick = Vdot.vdot(5000.0, 27 * 60 + 0.0)
        val early = Progress.endOfPlanSec(plan, quick, start)!!
        val late = Progress.endOfPlanSec(plan, quick, day("2027-02-01"))!!
        assertTrue(early < plan.raceTargetSec, "$early")
        assertTrue(late in early..Vdot.predictTime(quick, 10000.0), "$late")
        // nothing to predict after race day or for a beginner plan
        assertEquals(null, Progress.endOfPlanSec(plan, quick, day("2027-02-15")))
        assertEquals(null, Progress.endOfPlanSec(PlanBuilder.build(next.copy(level = Level.BEGINNER, days = listOf(1, 3, 5))), quick, start))
    }

    @Test fun recoveryWeeksComeBeforeTheNextPlan() {
        // same as: runplan.py --recent 5k=28:33 --goal 10k --start 2026-11-08 --race-date 2027-02-14 --days tue,thu,sat,sun --current-km 22 --recovery-weeks 2
        val next = Profile(
            Distance.K5, 28 * 60 + 33.0, Goal.K10, day("2026-11-08"), day("2027-02-14"),
            listOf(1, 3, 5, 6), 22.0, recoveryWeeks = 2,
        )
        val plan = PlanBuilder.build(next)
        assertEquals(14, plan.weeks)
        val rec = plan.workouts.filter { it.phase == Phase.RECOVER }
        assertEquals(listOf("2026-11-12", "2026-11-14", "2026-11-15", "2026-11-17", "2026-11-19", "2026-11-21", "2026-11-22"),
            rec.map { it.date.toString() })
        assertTrue(rec.all { it.type == SessionType.EASY && it.note == Recovery.NOTE })
        assertEquals(listOf(3.0, 3.0, 3.0, 4.0, 4.0, 4.0, 4.0), rec.map { it.estimate(plan.paces).first })
        assertEquals(listOf(1, 1, 1, 2, 2, 2, 2), rec.map { it.week })
        val first = plan.workouts.first { it.phase != Phase.RECOVER }
        assertEquals("2026-11-24", first.date.toString())
        assertEquals(3, first.week)
        assertEquals(SessionType.STRIDES, first.type)
        // the plan proper is the plan that would start on that Monday, weeks numbered on
        val plain = PlanBuilder.build(next.copy(startEpochDay = day("2026-11-23"), recoveryWeeks = 0))
        assertEquals(plain.workouts.map { it.epochDay to it.type }, plan.workouts.drop(rec.size).map { it.epochDay to it.type })
        assertEquals(plain.weeks + 2, plan.weeks)
        assertEquals(day("2027-02-14"), plan.profile.raceEpochDay)
        // week 1 is the first recovery week
        assertEquals(0, Progress.planStatus(plan, emptySet(), day("2026-11-08")).week)
        assertEquals(4L, Progress.planStatus(plan, emptySet(), day("2026-11-08")).startsIn)
        assertEquals(1, Progress.planStatus(plan, emptySet(), day("2026-11-12")).week)
        assertEquals(3, Progress.planStatus(plan, emptySet(), day("2026-11-24")).week)
        // one recovery week: the plan starts the Monday after next
        val one = PlanBuilder.build(next.copy(recoveryWeeks = 1))
        assertEquals("2026-11-17", one.workouts.first { it.phase != Phase.RECOVER }.date.toString())
        assertEquals(listOf(3.5, 3.5, 3.5), one.workouts.filter { it.phase == Phase.RECOVER }.map { it.estimate(one.paces).first })
        // straight into the next plan: it starts next Monday, not on race day
        assertEquals(day("2026-11-09"), Recovery.nextPlanStart(day("2026-11-08"), 0))
        assertEquals(day("2026-11-16"), Recovery.nextPlanStart(day("2026-11-09"), 0))
        assertEquals(day("2026-11-08"), Recovery.nextPlanStart(day("2026-11-08"), 1))
        val now = PlanBuilder.build(next.copy(startEpochDay = Recovery.nextPlanStart(day("2026-11-08"), 0), recoveryWeeks = 0))
        assertEquals("2026-11-10", now.workouts.first().date.toString())
        assertEquals(1, now.workouts.first().week)
        // or straight away: finished Sunday 6 Dec, set up on Monday, runs Tue/Wed/Fri/Sun
        val tws = listOf(1, 2, 4, 6)
        assertEquals(day("2026-12-07"), Recovery.startNow(day("2026-12-07"), day("2026-12-06")))
        assertEquals(day("2026-12-07"), Recovery.startNow(day("2026-12-07"), null))
        // never on a day that already had a session or a run
        assertEquals(day("2026-12-07"), Recovery.startNow(day("2026-12-06"), day("2026-12-06")))
        assertEquals(day("2026-12-08"), Recovery.firstRunDay(day("2026-12-07"), tws))
        assertEquals(day("2026-12-07"), Recovery.firstRunDay(day("2026-12-07"), listOf(0, 3, 5)))
        val soon = PlanBuilder.build(
            next.copy(days = tws, startEpochDay = day("2026-12-07"), raceEpochDay = day("2027-03-07"), recoveryWeeks = 0),
        )
        // week 1 is the rest of this week, from Tuesday; week 2 starts on Monday
        assertEquals(
            listOf("2026-12-08", "2026-12-09", "2026-12-11", "2026-12-13"),
            soon.workouts.filter { it.week == 1 }.map { it.date.toString() },
        )
        assertEquals("2026-12-15", soon.workouts.first { it.week == 2 }.date.toString())
        // a short first week counts as one of the 4 weeks a 5K needs: Tue 8 Dec to Sun 3 Jan works
        val k5 = next.copy(goal = Goal.K5, days = tws, startEpochDay = day("2026-12-08"), raceEpochDay = day("2027-01-03"), recoveryWeeks = 0)
        assertEquals(Goal.K5.minWeeks, PlanBuilder.weeksBetween(k5.startEpochDay, k5.raceEpochDay))
        val short = PlanBuilder.build(k5)
        assertEquals("2026-12-08", short.workouts.first().date.toString())
        assertEquals(SessionType.RACE, short.workouts.last().type)
        assertEquals(4, short.weeks)
        // too close to race day for the plan after the recovery weeks
        assertFailsWith<PlanException> { PlanBuilder.build(next.copy(raceEpochDay = day("2026-12-13"))) }
    }

    @Test fun finishedPlansStayAsMilestones() {
        val plan = PlanBuilder.build(profile)
        val runs = listOf(RunSummary(day("2026-10-20"), 5000.0, 1800.0))
        val past = listOf(Milestone(Progress.finishedTitle(PlanBuilder.build(profile.copy(goal = Goal.K10))), day("2026-10-21")))
        assertEquals("Finished your 10K plan", past[0].title)
        assertTrue(Progress.milestones(runs, plan, emptySet(), past).any { it.title == "Finished your 10K plan" })
        assertEquals("Finished your half marathon plan", Progress.finishedTitle(plan))
    }

    @Test fun hillCountInIsTimedToEndOnGo() {
        val plan = PlanBuilder.build(profile.copy(terrain = Terrain.HILLY, hills = true))
        val w = plan.workouts.first { it.type == SessionType.HILL_SPRINTS }
        val eng = RunEngine("t", RunStep.flatten(w, plan.paces))
        var t = 0L
        var d = 0.0
        eng.start()
        while (eng.current.kind != StepKind.READY) { t += 250; d += 0.6; eng.update(t, d, 400.0); if (eng.current.isOpen) eng.advance() }
        val readyAt = t
        // what the screen shows while jogging to the hill: the countdown, then the sprint
        val counted = ArrayList<Pair<Long, Cue>>()
        while (eng.current.kind == StepKind.READY) { t += 250; eng.update(t, d, Double.NaN).forEach { counted += t to it } }
        val countIn = counted.single { it.second is Cue.Remaining }
        assertEquals(RunEngine.COUNT_IN, countIn.second.speech())
        assertEquals(7_000L, countIn.first - readyAt)
        val start = counted.last().second as Cue.StepStart
        assertTrue(start.countedIn && start.speech().isEmpty())
        // skipping the countdown still says "Go!"
        while (eng.current.kind != StepKind.READY) { t += 250; d += 0.6; eng.update(t, d, 400.0); if (eng.current.isOpen) eng.advance() }
        t += 2000; eng.update(t, d, Double.NaN)
        assertEquals("Go!", (eng.advance().single() as Cue.StepStart).speech())
    }

    @Test fun everyHardRepIsAtLeast30Seconds() {
        for (goal in Goal.entries) for (terrain in Terrain.entries) {
            val p = profile.copy(goal = goal, terrain = terrain, hills = true,
                raceEpochDay = profile.startEpochDay + 7L * (goal.minWeeks + 8))
            val plan = PlanBuilder.build(p)
            for (w in plan.workouts) for (st in RunStep.flatten(w, plan.paces)) {
                if (st.kind != StepKind.INTERVAL) continue
                if (st.secs != null) assertTrue(st.secs >= 30.0, "${w.type} ${st.label} ${st.secs}")
                if (st.metres != null) assertTrue(st.metres >= 200.0, "${w.type} ${st.label} ${st.metres}")
            }
            plan.workouts.filter { it.type == SessionType.HILL_SPRINTS }.forEach { w ->
                assertEquals(30.0, RunStep.flatten(w, plan.paces).first { it.kind == StepKind.INTERVAL }.secs)
            }
        }
    }

    @Test fun speechAfterAQuietSpellGetsALeadInEvenWithFocusHeld() {
        // a new burst of speech: the podcast ducks and Bluetooth wakes first
        assertEquals(LeadIn.LONG_MS, LeadIn.ms(focused = false, talking = false, quietMs = 60_000))
        assertEquals(LeadIn.SHORT_MS, LeadIn.ms(focused = false, talking = false, quietMs = 1_000))
        // "10 seconds left." 20 s into a held hill sprint lost its "10" with no lead-in
        assertEquals(LeadIn.LONG_MS, LeadIn.ms(focused = true, talking = false, quietMs = 20_000))
        assertEquals(LeadIn.SHORT_MS, LeadIn.ms(focused = true, talking = false, quietMs = 8_000))
        // straight after another sentence, or queued behind one: no gap
        assertEquals(0L, LeadIn.ms(focused = true, talking = false, quietMs = 500))
        assertEquals(0L, LeadIn.ms(focused = true, talking = true, quietMs = 20_000))
    }

    @Test fun nextLabelNamesTheCountdownAndWhatFollows() {
        val plan = PlanBuilder.build(profile.copy(terrain = Terrain.HILLY, hills = true))
        val w = plan.workouts.first { it.type == SessionType.HILL_SPRINTS }
        val eng = RunEngine("t", RunStep.flatten(w, plan.paces))
        val reps = (w.blocks.single { it is Repeat } as Repeat).times
        assertEquals("10 s countdown, then Hill sprint 1 of $reps (30 s hard uphill)", eng.nextLabel(2))
        assertEquals("Hill sprint 1 of $reps, 30 s hard uphill", eng.nextLabel(3))
    }

    @Test fun everyWorkoutButARaceSaysKilometresFromTheStart() {
        val plan = PlanBuilder.build(profile)
        // an easy-tempo-easy style session: kilometres count across steps, not from each step's start
        val w = plan.workouts.first { wk -> wk.flatSteps().count { (it.secs ?: 0.0) >= 480 || (it.metres ?: 0.0) >= 2000 } >= 2 && wk.type != SessionType.RACE }
        val steps = RunStep.flatten(w, plan.paces)
        val eng = RunEngine("t", steps)
        val cues = ArrayList<Cue>()
        var t = 0L
        var d = 0.0
        while (!eng.finished && t < 4 * 3_600_000L) {
            t += 1000
            val p = eng.current.typical.takeIf(Double::isFinite) ?: plan.paces.jog
            d += 1000 / p
            cues += eng.update(t, d, p)
            if (eng.current.isOpen) cues += eng.advance()
        }
        val km = cues.filterIsInstance<Cue.Split>().map { it.km }
        assertTrue(km.isNotEmpty())
        assertEquals(km.sorted().distinct(), km, "kilometres never restart: $km")
        assertTrue(km.last() >= (d / 1000).toInt() - 3, "$km over ${d / 1000} km")
    }

    @Test fun lockScreenShowsTimeLeftPaceAndWorkoutTime() {
        val steps = listOf(
            RunStep("Warm-up", StepKind.WARMUP, 600.0, null, Zone.E, 400.0, Double.NaN),
            RunStep("Rep 1 of 2", StepKind.INTERVAL, 180.0, null, Zone.T, 340.0, 350.0),
            RunStep("Rep 2 of 2", StepKind.INTERVAL, null, 1200.0, Zone.T, 340.0, 350.0),
            RunStep(RunStep.TO_HILL, StepKind.RECOVERY, null, null, null, Double.NaN, Double.NaN, hill = true),
            RunStep("Cool-down", StepKind.COOLDOWN, 300.0, null, Zone.E, 400.0, Double.NaN),
        )
        val eng = RunEngine("t", steps)
        fun glance(paused: Boolean = false) = Glance.of(eng.state(paused, gpsOk = true))
        eng.start()
        eng.update(600_000, 1500.0, 400.0)
        eng.update(697_000, 1780.0, 347.0)
        assertEquals(Glance("1:23 left · Rep 1 of 2", "5:47/km · 11:37 total", "1:23", 97.0 / 180), glance())
        assertEquals("Paused · Rep 1 of 2", glance(paused = true).title)
        assertEquals("Paused", glance(paused = true).chip)
        // a step set by distance counts down in km, then metres
        eng.update(780_000, 2000.0, 347.0)
        assertEquals("1.2 km left · Rep 2 of 2", glance().title)
        eng.update(1_000_000, 2880.0, Double.NaN)
        assertEquals("320 m left · Rep 2 of 2", glance().title)
        assertEquals("--:--/km · 16:40 total", glance().text)
        // waiting for a tap on Next: nothing to count down
        eng.advance()
        assertEquals("To the hill", glance().title)
        assertEquals("16:40", glance().chip)
        assertTrue(glance().progress.isNaN())
    }

    @Test fun lockScreenShowsDistanceOnAFreeRun() {
        val eng = RunEngine("Free run", listOf(RunStep("Free run", StepKind.INTERVAL, null, null, null, Double.NaN, Double.NaN)))
        eng.start()
        eng.update(1_421_000, 4320.0, 329.0)
        assertEquals(Glance("4.32 km · Free run", "5:29/km · 23:41 total", "23:41", Double.NaN), Glance.of(eng.state(paused = false, gpsOk = true)))
    }

    @Test fun lockScreenChipFitsEveryWorkout() {
        // the status-bar chip only shows text of up to 7 characters
        val plan = PlanBuilder.build(profile.copy(terrain = Terrain.HILLY, hills = true))
        for (w in plan.workouts) for (st in RunStep.flatten(w, plan.paces)) {
            val eng = RunEngine("t", listOf(st)).also { it.start() }
            val chip = Glance.of(eng.state(paused = false, gpsOk = true)).chip
            assertTrue(chip.length <= 7, "${w.type} ${st.label}: $chip")
        }
    }
}
