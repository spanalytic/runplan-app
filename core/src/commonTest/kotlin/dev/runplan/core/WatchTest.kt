package dev.runplan.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A watch recording on its own: the plan it's sent, the recorder, and the run it sends back. */
class WatchTest {
    private fun day(s: String) = Day.parse(s).epochDay

    private val profile = Profile(
        recentDistance = Distance.K5, recentSec = 1712.0, goal = Goal.K10,
        startEpochDay = day("2026-10-19"), raceEpochDay = day("2027-01-10"),
        days = listOf(1, 2, 4, 6), currentKm = 25.0, hills = true, terrain = Terrain.HILLY,
    )
    private val plan = PlanBuilder.build(profile)

    private fun send(p: Plan, today: Long, done: Set<String> = emptySet()) =
        WatchPlan.of(p, done, today, CoachSettings(voice = true, paceAlerts = false, splits = true), listOf("1798000000000", "1797000000000"))

    @Test fun planArrivesOnTheWatchUnchanged() {
        val beginner = PlanBuilder.build(profile.copy(level = Level.BEGINNER, days = listOf(1, 3, 5), hills = false))
        for (p in listOf(plan, beginner)) {
            var day = p.workouts.first().epochDay
            while (day <= p.workouts.last().epochDay) {
                val sent = send(p, day, setOf(p.workouts.first().id))
                assertEquals(sent, WatchPlan.decode(sent.encode()))
                day += 7
            }
        }
    }

    @Test fun planIsSmallEnoughToSync() {
        // a watch data item holds at most 100 KB
        for (g in Goal.entries) {
            val p = PlanBuilder.build(profile.copy(goal = g, days = (0..5).toList(), raceEpochDay = profile.startEpochDay + 7 * 16 + 6))
            for (w in 0..16) assertTrue(send(p, p.workouts.first().epochDay + 7 * w).encode().size < 40_000)
        }
    }

    @Test fun watchShowsTodayAndWhatIsLeft() {
        val w = plan.workouts.first { it.week == 3 }
        val sent = send(plan, w.epochDay, setOf(plan.workouts.first { it.week == 3 && it != w }.id))
        val today = assertNotNull(sent.on(w.epochDay))
        assertEquals(w.id, today.id)
        assertEquals(RunStep.flatten(w, plan.paces), today.steps)
        assertTrue(sent.others(w.epochDay).none { it.done || it.epochDay == w.epochDay })
        assertTrue(sent.sessions.first().epochDay >= Analytics.mondayOf(w.epochDay))
        assertTrue(sent.sessions.last().epochDay <= w.epochDay + WatchPlan.DAYS)
    }

    @Test fun damagedOrNewerPlansDontBreakTheWatch() {
        assertNull(WatchPlan.decode("nonsense".encodeToByteArray()))
        assertNull(WatchPlan.decode(ByteArray(0)))
        val none = WatchPlan.of(null, emptySet(), 20_000, CoachSettings())     // no plan on the phone yet
        assertEquals(none, WatchPlan.decode(none.encode()))
        val sent = send(plan, plan.workouts.first().epochDay)
        val text = sent.encode().decodeToString()
        // a line and a field a newer phone might add
        assertEquals(sent, WatchPlan.decode((text.replaceFirst("\n", "\u001Fextra\n") + "X\u001Fnew\n").encodeToByteArray()))
        // a kind of step this version doesn't know: that session is left out, not run wrongly
        val odd = WatchPlan.decode(text.replaceFirst("\u001FWARMUP\u001F", "\u001FSWIM\u001F").encodeToByteArray())
        assertEquals(sent.sessions.size - 1, odd!!.sessions.size)
    }

    @Test fun oneMinuteLeftIsSaidEvenJustAfterAPause() {
        val today = day("2026-12-29")
        val hard = CustomWorkout(warmup = Amount.minutes(10), reps = 2, work = Amount.minutes(3)).toWorkout(today)
        val s = Sim(WatchSession(null, today, "Hard", "", RunStep.flatten(hard, plan.paces)))
        s.events += s.rec.start(); s.go(35)
        s.events += s.rec.skip(); s.go(115)
        s.rec.pause(); s.go(5); s.rec.resume(); s.go(9)
        s.events += s.rec.skip()
        assertEquals(1, s.cues.count { it.speech() == "One minute left." })
    }

    /** A made-up run: a steady 3 m/s north, on a clock that starts anywhere. */
    private inner class Sim(session: WatchSession, var speed: Double = 3.0) {
        var now = 5_000_000L
        val wall = 1_798_000_000_000L
        val t0 = now
        val rec = Recorder(session, { now }, { wall + (now - t0) })
        val events = ArrayList<RecordEvent>()
        var north = 0.0
        val cues get() = events.filterIsInstance<RecordEvent.Say>().map { it.cue }

        fun go(sec: Int, until: () -> Boolean = { false }) {
            repeat(sec) {
                repeat(4) {
                    if (until()) return
                    now += 250
                    events += rec.tick()
                }
                north += speed
                rec.fix(TrackPoint(now, 51.5 + north / 111_195.0, -0.1, 20.0, 4f, speed.toFloat(), 0.3f))
            }
        }
    }

    @Test fun recordsAPlannedSessionByItself() {
        val w = plan.workouts.first { it.type == SessionType.INTERVALS }
        val s = send(plan, w.epochDay).on(w.epochDay)!!
        val sim = Sim(s)
        sim.go(10)
        assertTrue(sim.rec.gpsOk())
        assertEquals(0.0, sim.rec.state().distanceM)          // nothing counts before the start
        sim.events += sim.rec.start()
        sim.go(5)
        assertEquals(listOf(5, 4, 3, 2, 1), sim.events.filterIsInstance<RecordEvent.Count>().map { it.left })
        assertEquals(RecordPhase.RUNNING, sim.rec.phase)
        sim.go(7200) { sim.rec.phase == RecordPhase.DONE }
        assertEquals(RecordPhase.DONE, sim.rec.phase)
        assertEquals(s.steps.size, sim.cues.count { it is Cue.StepStart })
        assertEquals(1, sim.cues.count { it is Cue.Finished })

        val r = sim.rec.run()
        assertEquals(w.id, r.workoutId)
        assertEquals(s.steps.map { it.label }, r.steps.map { it.label })
        assertEquals(s.steps.size, r.stepStartsMs.size)
        assertEquals(r.sec * 3, r.metres, r.metres * 0.02)
        assertEquals(r.steps.sumOf { it.metres }, r.metres, 0.01)
        assertEquals(r.startMs.toString(), r.id)
    }

    @Test fun pausedTimeAndDistanceDontCount() {
        val sim = Sim(WatchSession.free(plan.workouts.first().epochDay))
        sim.go(3); sim.rec.start(); sim.go(5); sim.go(100)
        val before = sim.rec.run()
        sim.rec.pause()
        assertTrue(sim.rec.state().paused)
        sim.go(60)
        val during = sim.rec.run()
        assertEquals(before.sec, during.sec, 0.3)
        assertEquals(before.metres, during.metres, 3.5)
        sim.rec.resume(); sim.go(100)
        sim.events += sim.rec.finish()
        val r = sim.rec.run()
        assertEquals(200.0, r.sec, 0.6)
        assertEquals(600.0, r.metres, 18.0)
        assertNull(r.workoutId)                               // a free run ticks nothing off
        // over means over
        assertTrue(sim.rec.finish().isEmpty() && sim.rec.skip().isEmpty() && sim.rec.tick().isEmpty())
        sim.go(20)
        assertEquals(r, sim.rec.run())
    }

    @Test fun skippingMovesOneStepAndTheLastOneEndsTheRun() {
        val w = plan.workouts.first { it.type == SessionType.HILL_REPEATS || it.type == SessionType.HILL_SPRINTS }
        val s = send(plan, w.epochDay).on(w.epochDay)!!
        val sim = Sim(s)
        sim.rec.start(); sim.go(5)
        for (i in s.steps.indices) {
            assertEquals(i, sim.rec.engine.index)
            sim.go(2)
            sim.events += sim.rec.skip()
        }
        assertEquals(RecordPhase.DONE, sim.rec.phase)
        assertEquals(s.steps.size, sim.rec.run().steps.size)
    }

    @Test fun runArrivesOnThePhoneUnchanged() {
        val w = plan.workouts.first { it.type == SessionType.TEMPO || it.type == SessionType.THRESHOLD }
        val sim = Sim(send(plan, w.epochDay).on(w.epochDay)!!)
        sim.go(5); sim.rec.start(); sim.go(900); sim.rec.finish()
        val r = sim.rec.run()
        assertTrue(r.points.size > 850)
        assertEquals(r, WatchRun.decode(r.encode()))
        // saved as it goes: the small part first, then the track line by line
        assertEquals(r, WatchRun.decode((r.head() + r.points.joinToString("") { TrackCsv.line(it) + "\n" }).encodeToByteArray()))
        assertNull(WatchRun.decode("nonsense".encodeToByteArray()))
    }

    @Test fun aRunCutShortIsKeptAsFarAsItGot() {
        val sim = Sim(WatchSession.free(plan.workouts.first().epochDay))
        sim.go(3); sim.rec.start(); sim.go(300)
        val r = sim.rec.run()
        val whole = r.encode()
        val cut = assertNotNull(WatchRun.decode(whole.copyOf(whole.size - 40)))
        assertEquals(r.metres, cut.metres)
        assertTrue(abs(r.points.size - cut.points.size) <= 1)
        assertEquals(1, cut.steps.size)                       // the step under way counts so far
    }

    @Test fun tracksStoredByOlderVersionsStillRead() {
        assertNull(TrackCsv.parse(TrackCsv.HEADER))
        val old = TrackCsv.parse("1000,51.5,-0.1,20.0,4.0")!!
        assertTrue(old.speed.isNaN() && old.dist.isNaN() && old.baroAlt.isNaN())
        val p = TrackPoint(1, 2.0, 3.0, 4.0, 5f, 6f, 7f, 8.0, 9.0, 10.0, 11.0, 12.0)
        assertEquals(p, TrackCsv.parse(TrackCsv.line(p)))
    }

    private class Heard : Voice {
        val said = ArrayList<String>()
        var held = false
        override fun speak(text: String, interrupt: Boolean) { said += (if (held) "(held) " else "") + text }
        override fun hold() { held = true }
        override fun unhold() { held = false }
    }

    @Test fun coachSpeaksAndHoldsThePodcastLikeThePhone() {
        val w = plan.workouts.first { it.type == SessionType.INTERVALS }
        val s = send(plan, w.epochDay).on(w.epochDay)!!
        val sim = Sim(s)
        val voice = Heard()
        val buzzes = ArrayList<Buzz>()
        val coach = Coach({ CoachSettings() }, { voice }, { buzzes += it })
        coach.handle(sim.rec.start())
        sim.go(7200) { coach.handle(sim.events); sim.events.clear(); sim.rec.phase == RecordPhase.DONE }
        coach.handle(sim.events)
        assertEquals("(held) Five. Four. Three. Two. One.", voice.said.first())
        assertTrue(voice.said[1].startsWith("(held) Let's go."))
        // every step change follows its 10 s warning with the podcast still down
        val warned = voice.said.indices.filter { voice.said[it].contains("10 seconds left") && it < voice.said.lastIndex }
        assertTrue(warned.isNotEmpty())
        warned.forEach { assertTrue(voice.said[it + 1].startsWith("(held) "), voice.said[it + 1]) }
        assertTrue(voice.said.last().contains("Workout complete, good job."))
        assertTrue(!voice.held)
        assertEquals(5, buzzes.count { it == Buzz.COUNT })
        assertEquals(s.steps.size, buzzes.count { it == Buzz.STEP })
        assertEquals(Buzz.DONE, buzzes.last())
    }

    @Test fun coachOnlyBuzzesWithNothingToSpeakThrough() {
        val sim = Sim(WatchSession.free(plan.workouts.first().epochDay))
        val buzzes = ArrayList<Buzz>()
        val coach = Coach({ CoachSettings() }, { null }, { buzzes += it })
        coach.handle(sim.rec.start())
        sim.go(20)
        coach.handle(sim.events)
        coach.paused(); coach.resumed()
        assertEquals(List(5) { Buzz.COUNT } + Buzz.STEP, buzzes)
        val quiet = Heard()
        Coach({ CoachSettings(voice = false) }, { quiet }, {}).handle(sim.events)
        assertTrue(quiet.said.isEmpty())
    }

    // ---- what the screen says ----

    private val running = RunState(
        "Intervals", "Rep 2 of 4", 3, 9, "I", 314.0, 324.0, 319.0, 391.0, PaceStatus.IN_BAND, 85.0, false, 0.66, 1235.0, 3160.0,
        paused = false, finished = false, nextLabel = "Recovery 2 of 4, 1 min jog", gpsOk = true,
    )

    @Test fun faceShowsTheStepItsTargetAndWhatIsLeft() {
        val f = WatchFace.of(running)
        assertEquals(listOf("Interval 2 of 4", "5:19", "1:25 left", "Next"), listOf(f.words, f.pace, f.left, f.next))
        assertEquals("Target ${Fmt.band(314.0, 324.0)}", f.aim)
        assertEquals(listOf("3.16 km", "20:35", "Average 6:31", "Next: Recovery 2 of 4, 1 min jog", "20 min"), listOf(f.distance, f.time, f.average, f.after, f.minutes))
        assertTrue(!f.waits && !f.offPace && f.tone == WatchFace.Tone.PLAIN)
        assertEquals("350 m left", WatchFace.of(running.copy(remainingIsDistance = true, stepRemaining = 350.9)).left)
        assertEquals("2.38 km left", WatchFace.of(running.copy(remainingIsDistance = true, stepRemaining = 2380.0)).left)
    }

    @Test fun faceTurnsAmberOrBlueOffPaceButNotWhilePaused() {
        val slow = WatchFace.of(running.copy(status = PaceStatus.SLOW))
        assertEquals("Speed up" to WatchFace.Tone.SPEED_UP, slow.words to slow.tone)
        assertTrue(slow.offPace)
        assertEquals("Interval 2 of 4", slow.step)
        val fast = WatchFace.of(running.copy(status = PaceStatus.FAST))
        assertEquals("Ease off" to WatchFace.Tone.EASE_OFF, fast.words to fast.tone)
        val paused = WatchFace.of(running.copy(status = PaceStatus.SLOW, paused = true))
        assertEquals("Paused" to WatchFace.Tone.PLAIN, paused.words to paused.tone)
        assertTrue(!paused.offPace)
    }

    @Test fun faceForARaceAnOpenStepAndAFreeRun() {
        val race = WatchFace.of(running.copy(raceFinishSec = 1618.0, raceAheadSec = -9.0))
        assertEquals(listOf("9 s behind", "On for 26:58"), listOf(race.words, race.aim))
        // behind the race plan is amber, but the pace itself is only coloured when it is off target
        assertTrue(race.racing && race.tone == WatchFace.Tone.SPEED_UP && !race.offPace)
        val open = WatchFace.of(running.copy(stepLabel = RunStep.READY_TO_RACE, stepRemaining = Double.NaN, stepProgress = Double.NaN, fast = Double.NaN, slow = Double.NaN))
        assertTrue(open.waits)
        assertEquals(listOf("Go", "3.16 km", null), listOf(open.next, open.aim, open.left))
        assertTrue(open.progress < 0)
        val free = WatchFace.of(running.copy(stepLabel = "Free run", stepRemaining = Double.NaN, stepProgress = Double.NaN, nextLabel = "", fast = Double.NaN))
        assertEquals(listOf("20:35", null, null), listOf(free.left, free.next, free.after))
        assertTrue(!free.waits)
    }

    @Test fun sessionsAreNamedByDayAndColouredByTheirHardestPart() {
        val w = plan.workouts.first { it.type == SessionType.INTERVALS }
        val s = send(plan, w.epochDay).on(w.epochDay)!!
        assertEquals("Today", WatchFace.listed(s, w.epochDay))
        assertEquals("Tomorrow", WatchFace.listed(s, w.epochDay - 1))
        assertEquals("${Day(w.epochDay).format("EEEE")}, not done", WatchFace.listed(s, w.epochDay + 1))
        assertEquals("I", WatchFace.zone(s))
        assertEquals("", WatchFace.zone(WatchSession.free(w.epochDay)))
    }

    /** The clock ticks several times between two GPS fixes; that alone must not look like slowing down. */
    @Test fun steadyPaceIsNeverCalledSlow() {
        var now = 1000L
        val speed = 1000.0 / 324
        val session = WatchSession.free(0).copy(steps = listOf(
            RunStep("Warm-up", StepKind.WARMUP, 40.0, null, null, Double.NaN, Double.NaN),
            RunStep("Rep 1 of 1", StepKind.INTERVAL, 60.0, null, Zone.I, 318.0, 330.0),
            RunStep("Cool-down", StepKind.COOLDOWN, 60.0, null, null, Double.NaN, Double.NaN),
        ))
        val r = Recorder(session, { now }, { now })
        r.start()
        val seen = HashSet<PaceStatus>()
        while (now < 100_000) {
            now += 250
            if (now % 1000 == 0L) r.fix(TrackPoint(now, speed * now / 1000 / 111_320, 0.0, 0.0, 5f, speed.toFloat(), 0.3f))
            r.tick()
            r.state().let { if (it.stepIndex == 1) seen += it.status }
        }
        assertEquals(setOf(PaceStatus.IN_BAND), seen)
    }
}
