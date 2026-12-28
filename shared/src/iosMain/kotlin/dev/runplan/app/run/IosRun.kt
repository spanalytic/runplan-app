package dev.runplan.app.run

import dev.runplan.app.RunAction
import dev.runplan.app.RunPlan
import dev.runplan.app.data.RunRecord
import dev.runplan.core.Buzz
import dev.runplan.core.Coach
import dev.runplan.core.CoachSettings
import dev.runplan.core.CustomWorkout
import dev.runplan.core.Day
import dev.runplan.core.RecordEvent
import dev.runplan.core.RecordPhase
import dev.runplan.core.Recorder
import dev.runplan.core.RunStep
import dev.runplan.core.SessionType
import dev.runplan.core.WatchRun
import dev.runplan.core.WatchSession
import dev.runplan.core.Workout
import dev.runplan.core.steadyClockMs
import dev.runplan.core.wallClockMs
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import platform.AudioToolbox.AudioServicesPlaySystemSound
import platform.AudioToolbox.kSystemSoundID_Vibrate
import platform.UIKit.UIImpactFeedbackGenerator
import platform.UIKit.UIImpactFeedbackStyle

/**
 * Records a run on the iPhone: GPS -> [Recorder] -> [Coach] (speech and buzzes), the screens and the
 * lock screen. The iPhone keeps the app going in the background for as long as the GPS is on.
 * Progress is saved every [CHECKPOINT_MS], so a crash keeps the run (see Store.saveCheckpoint).
 * Everything but that saving happens on the main thread.
 */
internal object IosRun {
    private const val CHECKPOINT_MS = 15_000L
    /** The lock screen's clocks tick by themselves; its pace and distance are renewed this often. */
    private const val LOCK_SCREEN_MS = 5_000L

    lateinit var lockScreen: LockScreen
    val location = IosLocation { recorder?.fix(it) }
    private val voice by lazy { IosVoice() }
    private val coach by lazy {
        Coach(
            settings = { RunPlan.store.state.value.settings.let { CoachSettings(it.voice, it.paceAlerts, it.splits) } },
            voice = { voice },
            buzz = ::buzz,
        )
    }

    private var recorder: Recorder? = null
    private var ticker: Job? = null
    private var checkpointJob: Job? = null
    private var lastCheckpointMs = 0L
    private var lastLockScreenMs = 0L
    /** What the lock screen showed last, less the numbers that change all the time. */
    private var lockScreenStep = ""
    /** Guards [checkpointsOn] so a save in flight can't bring back a run that was just saved or discarded. */
    private val checkpointLock = SynchronizedObject()
    private var checkpointsOn = false

    /** Gets a run ready: [id] is a session's, a workout they built, or null for a free run. The GPS starts looking. */
    fun prepare(id: String?) {
        if (recorder != null) return
        val r = Recorder(session(id), ::steadyClockMs, ::wallClockMs)
        recorder = r
        location.start()
        RunSession.set(SessionView(RunPhase.READY, r.session.id, r.session.steps, r.state()))
        ticker = RunPlan.scope.launch {
            var lastPublish = 0L
            while (isActive) {
                val events = r.tick()
                handle(events)
                val now = steadyClockMs()
                if (events.isNotEmpty() || now - lastPublish >= 1000) { publish(); lastPublish = now }
                if (now - lastCheckpointMs >= CHECKPOINT_MS) checkpoint()
                delay(250)
            }
        }
    }

    private fun session(id: String?): WatchSession {
        val store = RunPlan.store
        val plan = store.plan.value
        val today = Day.today().epochDay
        val custom = CustomWorkout.fromId(id)
        val workout: Workout = custom?.toWorkout(today) ?: id?.let { plan?.find(it) } ?: Workout.free(today)
        val paces = plan?.paces ?: store.state.value.profile?.paces ?: return WatchSession.free(today)
        return WatchSession(
            // a free run or a workout you built yourself doesn't tick off a planned session
            id = workout.id.takeIf { workout.type != SessionType.FREE && workout.type != SessionType.CUSTOM },
            epochDay = today,
            title = custom?.title?.replaceFirstChar { it.uppercase() } ?: workout.type.label,
            about = "",
            steps = RunStep.flatten(workout, paces),
        )
    }

    fun control(action: RunAction) {
        val r = recorder ?: return
        when (action) {
            RunAction.START -> { handle(r.start()); lockScreen.show(LockScreenRun.STARTING) }
            RunAction.PAUSE -> if (r.phase == RecordPhase.RUNNING) { r.pause(); coach.paused(); publish(); checkpoint() }
            RunAction.RESUME -> if (r.phase == RecordPhase.PAUSED) { r.resume(); coach.resumed() }
            RunAction.SKIP -> handle(r.skip())
            RunAction.FINISH -> handle(r.finish())
            RunAction.DISCARD -> { discard(); return }
        }
        publish()
    }

    private fun handle(events: List<RecordEvent>) {
        if (events.isEmpty()) return
        val r = recorder ?: return
        coach.handle(events)
        if (r.live) synchronized(checkpointLock) { checkpointsOn = true }
        if (r.phase == RecordPhase.DONE) save(r)
    }

    private fun publish() {
        val r = recorder ?: return
        val phase = when (r.phase) {
            RecordPhase.READY, RecordPhase.COUNTDOWN -> RunPhase.READY
            RecordPhase.RUNNING -> RunPhase.RUNNING
            RecordPhase.PAUSED -> RunPhase.PAUSED
            RecordPhase.DONE -> return
        }
        val s = r.state()
        RunSession.update { it.copy(phase = phase, state = s, countdown = r.countdown) }
        if (!r.live) return
        val step = "${s.stepIndex} ${s.paused}"
        val now = steadyClockMs()
        if (step == lockScreenStep && now - lastLockScreenMs < LOCK_SCREEN_MS) return
        lockScreenStep = step
        lastLockScreenMs = now
        lockScreen.show(LockScreenRun.of(s))
    }

    private fun record(w: WatchRun) = RunRecord(
        id = w.id, epochDay = w.epochDay, workoutId = w.workoutId, title = w.title, startMs = w.startMs, sec = w.sec, metres = w.metres,
        steps = w.steps, splits = w.splits, startClockMs = w.startClockMs, stepStartsMs = w.stepStartsMs,
    )

    /** Save progress in the background; skipped if the last save is still being written. */
    private fun checkpoint() {
        val r = recorder?.takeIf { it.live } ?: return
        if (checkpointJob?.isActive == true) return
        lastCheckpointMs = steadyClockMs()
        val w = r.run()
        checkpointJob = RunPlan.scope.launch(Dispatchers.IO) {
            synchronized(checkpointLock) {
                if (checkpointsOn) runCatching { RunPlan.store.saveCheckpoint(record(w), w.points) }
            }
        }
    }

    private fun save(r: Recorder) {
        stop()
        val w = r.run()
        val (efforts, ascent) = RunPlan.store.analyse(w.points)
        RunPlan.store.addRun(record(w).copy(efforts = efforts, ascentM = ascent), w.points)
        RunPlan.store.clearCheckpoint()
        RunSession.update { it.copy(phase = RunPhase.SAVED, state = r.state(), savedRunId = w.id, countdown = 0) }
    }

    private fun discard() {
        val r = recorder ?: return
        val recording = r.live
        stop()
        voice.hush()
        if (recording) RunPlan.store.clearCheckpoint(discardTrackOf = r.run(withTrack = false).id)
        RunSession.update { it.copy(phase = RunPhase.IDLE) }
        RunSession.clear()
    }

    private fun stop() {
        synchronized(checkpointLock) { checkpointsOn = false }
        ticker?.cancel()
        ticker = null
        recorder = null
        lockScreenStep = ""
        location.stop()
        lockScreen.end()
    }

    /** The same moments as on Android. A vibration works with the phone locked; the lighter tap for the countdown only when it's in hand. */
    private fun buzz(b: Buzz) = when (b) {
        Buzz.COUNT -> UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleMedium).impactOccurred()
        Buzz.STEP, Buzz.DONE -> AudioServicesPlaySystemSound(kSystemSoundID_Vibrate)
        Buzz.NEARLY, Buzz.SPEED_UP, Buzz.EASE_OFF -> Unit
    }
}
