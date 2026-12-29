package dev.runplan.applewatch

import dev.runplan.core.AfterRun
import dev.runplan.core.Buzz
import dev.runplan.core.Coach
import dev.runplan.core.CoachSettings
import dev.runplan.core.Cue
import dev.runplan.core.Day
import dev.runplan.core.RecordEvent
import dev.runplan.core.RecordPhase
import dev.runplan.core.Recorder
import dev.runplan.core.WatchFace
import dev.runplan.core.WatchPlan
import dev.runplan.core.WatchRun
import dev.runplan.core.WatchSession
import dev.runplan.core.steadyClockMs
import dev.runplan.core.wallClockMs
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSRunLoop
import platform.Foundation.NSRunLoopCommonModes
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSTimer
import platform.Foundation.NSUserDomainMask
import platform.WatchKit.WKHapticType
import platform.WatchKit.WKInterfaceDevice

/** A run being recorded on the watch, or just finished, as the screens show it. */
data class RunView(
    val phase: RecordPhase,
    val title: String,
    val gpsOk: Boolean,
    /** Seconds left in the start countdown. */
    val countdown: Int,
    val face: WatchFace,
    /** "4 of 4 on target" once it is done, or null when there is nothing to judge. */
    val verdict: String?,
    val good: Boolean,
    /** The finished run is safely on the iPhone. */
    val onPhone: Boolean,
)

/**
 * The Apple Watch app, as its Swift screens see it (ios/Watch): what to show, and what the buttons do.
 * It records runs with core's [Recorder] and [Coach], as the Galaxy Watch does. Main thread only.
 */
object WatchApp {
    private const val SAVE_MS = 15_000L

    /** Something on the screen has changed. */
    var onChange: () -> Unit = {}

    private lateinit var store: WatchStore
    private lateinit var link: PhoneLink
    private val location = WatchLocation { recorder?.fix(it) }
    private val workout = WatchWorkout()
    private val voice by lazy { WatchVoice() }
    private val coach by lazy { Coach({ settings }, { voice.takeIf { it.headphones } }, ::buzz) }

    private var settings = CoachSettings()
    private var recorder: Recorder? = null
    private var done: WatchRun? = null
    private var timer: NSTimer? = null
    private var shownMs = 0L
    private var savedMs = 0L
    private var savedPoints = -1

    /** Location isn't allowed, so a run can't be measured. */
    var locationOff = false
        private set
    val plan: WatchPlan? get() = if (::store.isInitialized) store.plan else null
    /** How many finished runs the iPhone hasn't got yet. */
    val waiting: Int get() = store.waiting.size
    val today: Long get() = Day.today().epochDay

    val run: RunView?
        get() {
            val r = recorder ?: return null
            val v = done?.let { AfterRun.verdict(it.steps) }
            return RunView(
                r.phase, r.session.title, r.gpsOk(), r.countdown, WatchFace.of(r.state()),
                v?.text, v?.good != false, onPhone = done?.let { it.id !in store.waiting } ?: false,
            )
        }

    /** Call once as the app starts. */
    fun start() {
        val folder = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String
        store = WatchStore(folder)
        link = PhoneLink(store) { onChange() }
        link.start()
    }

    /** The app is on the screen again: it may be a new day, and the iPhone may be back. */
    fun shown() {
        link.sync()
        onChange()
    }

    /** Gets a session ready to record: its id, or null for a free run. Asks for location the first time. */
    fun prepare(id: String?) {
        if (recorder != null) return
        location.ask { ok ->
            locationOff = !ok
            if (ok) workout.ask { begin(id) }
            onChange()
        }
    }

    private fun begin(id: String?) {
        if (recorder != null) return
        settings = plan?.coach ?: CoachSettings()
        val session = id?.let { i -> plan?.sessions?.firstOrNull { it.id == i } } ?: WatchSession.free(today)
        recorder = Recorder(session, ::steadyClockMs, ::wallClockMs)
        done = null
        savedPoints = -1
        location.start()
        val t = NSTimer.timerWithTimeInterval(0.25, repeats = true) { tick() }
        // also while a finger is on the screen
        NSRunLoop.mainRunLoop.addTimer(t, NSRunLoopCommonModes)
        timer = t
        show()
    }

    private fun tick() {
        val r = recorder ?: return
        val before = r.phase
        val events = r.tick()
        if (events.isNotEmpty() || r.phase != before) after(events) else if (steadyClockMs() - shownMs >= 1000) show()
        if (r.live && (before == RecordPhase.COUNTDOWN || steadyClockMs() - savedMs >= SAVE_MS)) save()
    }

    /** Start pressed. The workout begins here, so the app is kept going if the wrist drops during the countdown. */
    fun go() {
        val r = recorder?.takeIf { it.phase == RecordPhase.READY } ?: return
        workout.start()
        after(r.start())
    }

    fun pause() {
        val r = recorder?.takeIf { it.phase == RecordPhase.RUNNING } ?: return
        r.pause()
        workout.pause()
        coach.paused()
        save()
        show()
    }

    fun resume() {
        val r = recorder?.takeIf { it.phase == RecordPhase.PAUSED } ?: return
        r.resume()
        workout.resume()
        coach.resumed()
        show()
    }

    fun next() { recorder?.let { after(it.skip()) } }
    fun finish() { recorder?.let { after(it.finish()) } }

    /** Throws the run away, or steps back from one that was never started. */
    fun discard() {
        val r = recorder ?: return
        if (r.phase == RecordPhase.DONE) return
        stop()
        voice.hush()
        workout.stop(save = false)
        workout.end()
        recorder = null
        store.discard()
        onChange()
    }

    /** The finished run, or the note about location, has been seen. */
    fun close() {
        locationOff = false
        if (recorder?.phase == RecordPhase.DONE) { recorder = null; done = null }
        onChange()
    }

    /** Speak and buzz what just happened, show it, and wrap up if the run is over. */
    private fun after(events: List<RecordEvent>) {
        coach.handle(events)
        if (events.any { it is RecordEvent.Say && it.cue is Cue.Finished }) finished()
        show()
    }

    private fun finished() {
        val r = recorder ?: return
        stop()
        val w = r.run()
        done = w
        store.finish(w)
        link.sync()
        workout.stop(save = true)
        voice.whenQuiet { workout.end() }
    }

    private fun stop() {
        timer?.invalidate()
        timer = null
        location.stop()
    }

    /** Save the run so far, so a flat battery or a crash loses at most a few seconds. */
    private fun save() {
        val r = recorder?.takeIf { it.live } ?: return
        savedMs = steadyClockMs()
        val added = r.points.drop(savedPoints.coerceAtLeast(0))
        store.saveProgress(r.run(withTrack = false), added, first = savedPoints < 0)
        savedPoints = r.points.size
    }

    private fun show() {
        shownMs = steadyClockMs()
        onChange()
    }

    private fun buzz(b: Buzz) = WKInterfaceDevice.currentDevice().playHaptic(
        when (b) {
            Buzz.COUNT, Buzz.NEARLY -> WKHapticType.WKHapticTypeClick
            Buzz.STEP -> WKHapticType.WKHapticTypeStart
            Buzz.SPEED_UP -> WKHapticType.WKHapticTypeDirectionUp
            Buzz.EASE_OFF -> WKHapticType.WKHapticTypeDirectionDown
            Buzz.DONE -> WKHapticType.WKHapticTypeSuccess
        },
    )
}
