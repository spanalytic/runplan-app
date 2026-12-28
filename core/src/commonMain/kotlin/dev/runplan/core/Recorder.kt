package dev.runplan.core

enum class RecordPhase { READY, COUNTDOWN, RUNNING, PAUSED, DONE }

/** Something the recorder wants felt or heard. */
sealed interface RecordEvent {
    /** One second of the start countdown: [left] seconds to go. */
    data class Count(val left: Int) : RecordEvent
    data class Say(val cue: Cue) : RecordEvent
}

/**
 * Records one run from start to finish with no platform code: get ready, a 5 s countdown, run, pause,
 * resume, skip, finish. The host feeds it location fixes ([fix]) and calls [tick] a few times a second.
 * It behaves as the phone's own recording does, so a run comes out the same whichever device made it.
 *
 * @param clock milliseconds on the clock the fixes are timed on, which never jumps
 * @param wall the time of day in ms
 */
class Recorder(
    val session: WatchSession,
    private val clock: () -> Long,
    private val wall: () -> Long,
) {
    val engine = RunEngine(session.title, session.steps)
    private val odo = Odometer().apply { pause() }   // listen for a fix, but count nothing until the start
    var phase = RecordPhase.READY; private set
    /** Seconds left in the start countdown, 0 when not counting down. */
    var countdown = 0; private set

    private var countFromMs = 0L
    private var activeAccumMs = 0L
    private var resumedAtMs = 0L
    private var startWallMs = 0L
    private var startClockMs = 0L
    private val stepStarts = ArrayList<Long>()

    val points: List<TrackPoint> get() = odo.points
    val live: Boolean get() = phase == RecordPhase.RUNNING || phase == RecordPhase.PAUSED

    fun fix(p: TrackPoint) { if (phase != RecordPhase.DONE) odo.add(p) }

    fun gpsOk(): Boolean = odo.gpsOk(clock())

    private fun activeMs(): Long = activeAccumMs + if (phase == RecordPhase.RUNNING) clock() - resumedAtMs else 0

    /** Start pressed: count down, then record. */
    fun start(): List<RecordEvent> {
        if (phase != RecordPhase.READY) return emptyList()
        phase = RecordPhase.COUNTDOWN
        countFromMs = clock()
        countdown = COUNTDOWN_SEC
        return listOf(RecordEvent.Count(countdown))
    }

    fun tick(): List<RecordEvent> = when (phase) {
        RecordPhase.COUNTDOWN -> {
            val left = COUNTDOWN_SEC - ((clock() - countFromMs) / 1000).toInt()
            when {
                left <= 0 -> begin()
                left < countdown -> { countdown = left; listOf(RecordEvent.Count(left)) }
                else -> emptyList()
            }
        }
        RecordPhase.RUNNING -> say(engine.update(activeMs(), odo.distanceM, odo.pace(clock())))
        else -> emptyList()
    }

    private fun begin(): List<RecordEvent> {
        countdown = 0
        phase = RecordPhase.RUNNING
        startWallMs = wall()
        startClockMs = clock()
        resumedAtMs = startClockMs
        odo.resume()
        return say(engine.start())
    }

    private fun say(cues: List<Cue>): List<RecordEvent> {
        for (c in cues) {
            if (c is Cue.StepStart) stepStarts += clock()
            if (c is Cue.Finished) stop()
        }
        return cues.map { RecordEvent.Say(it) }
    }

    fun pause() {
        if (phase != RecordPhase.RUNNING) return
        activeAccumMs = activeMs()
        odo.pause()
        phase = RecordPhase.PAUSED
    }

    fun resume() {
        if (phase != RecordPhase.PAUSED) return
        resumedAtMs = clock()
        odo.resume()
        phase = RecordPhase.RUNNING
    }

    /** On to the next step (Next, Continue or Skip). Skipping the last one ends the run. */
    fun skip(): List<RecordEvent> {
        if (!live) return emptyList()
        // bring the step being left up to this moment first; it may end by itself
        if (phase == RecordPhase.RUNNING) {
            val before = engine.index
            val due = tick()
            if (phase == RecordPhase.DONE || engine.index != before) return due
            return due + say(engine.advance())
        }
        return say(engine.advance())
    }

    /** Ends the run where it stands. */
    fun finish(): List<RecordEvent> {
        if (!live) return emptyList()
        val due = if (phase == RecordPhase.RUNNING) tick() else emptyList()
        return if (phase == RecordPhase.DONE) due else due + say(engine.finish())
    }

    private fun stop() {
        activeAccumMs = activeMs()
        odo.pause()
        phase = RecordPhase.DONE
    }

    /** For the screen, in the same words as a run the phone shows on the watch. */
    fun state(): RunState = engine.state(paused = phase == RecordPhase.PAUSED, gpsOk = gpsOk())

    /** The run so far, or as it ended. [withTrack] false leaves the track out, for saving progress. */
    fun run(withTrack: Boolean = true): WatchRun {
        val done = phase == RecordPhase.DONE
        return WatchRun(
            id = startWallMs.toString(),
            // filed under the day it started, even if it ran past midnight
            epochDay = Dates.epochDay(startWallMs),
            workoutId = session.id,
            title = session.title,
            startMs = startWallMs,
            startClockMs = startClockMs,
            sec = if (done) engine.elapsedMs / 1000.0 else activeMs() / 1000.0,
            metres = if (done) engine.distanceM else odo.distanceM,
            steps = engine.resultsSoFar(),
            splits = engine.splits.toList(),
            stepStartsMs = stepStarts.toList(),
            points = if (withTrack) odo.points.toList() else emptyList(),
        )
    }

    companion object {
        const val COUNTDOWN_SEC = 5
    }
}
