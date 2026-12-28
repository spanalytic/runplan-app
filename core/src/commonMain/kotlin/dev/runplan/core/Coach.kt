package dev.runplan.core

/** Whatever speaks on this device. */
interface Voice {
    /** Queued after anything already being said, unless [interrupt] (only for pause and resume). */
    fun speak(text: String, interrupt: Boolean = false)
    /** Keep music and podcasts turned down until [unhold], however long the voice is quiet. */
    fun hold()
    fun unhold()
}

/** What to feel. Each device picks its own patterns, and leaves out what it doesn't need. */
enum class Buzz { COUNT, STEP, NEARLY, SPEED_UP, EASE_OFF, DONE }

data class CoachSettings(val voice: Boolean = true, val paceAlerts: Boolean = true, val splits: Boolean = true)

/** Turns what a [Recorder] reports into speech and buzzes. The rules are the phone's own (see CLAUDE.md, "Voice"). */
class Coach(
    private val settings: () -> CoachSettings,
    /** Null when there is nothing to speak through. Asked each time: headphones come and go. */
    private val voice: () -> Voice?,
    private val buzz: (Buzz) -> Unit,
) {
    /** The voice keeping the podcast down, so it is let go even if the headphones have gone since. */
    private var holding: Voice? = null

    private fun spoken(): Voice? = if (settings().voice) voice() else null
    private fun hold() { spoken()?.let { it.hold(); holding = it } }
    private fun unhold() { holding?.unhold(); holding = null }

    fun handle(events: List<RecordEvent>) = events.forEach { e ->
        when (e) {
            is RecordEvent.Count -> {
                if (e.left == Recorder.COUNTDOWN_SEC) {
                    hold()
                    // one utterance: spoken as separate one-word utterances, only the first was heard
                    spoken()?.speak(COUNTDOWN_WORDS)
                }
                buzz(Buzz.COUNT)
            }
            is RecordEvent.Say -> cue(e.cue)
        }
    }

    private fun cue(c: Cue) {
        val s = settings()
        val wanted = when (c) {
            is Cue.PaceAlert -> s.paceAlerts
            is Cue.Split -> s.splits
            else -> true
        }
        if (wanted) c.speech().takeIf { it.isNotBlank() }?.let { spoken()?.speak(it) }
        // Keep the podcast down from the 10 s warning until the next step's cue has been spoken:
        // turning it down again at the step change clipped the start of that cue.
        if (c is Cue.Countdown) hold()
        if (c is Cue.StepStart || c is Cue.Finished) unhold()
        // A get-ready step ends in a short "Go!", and a short step is over before the podcast could
        // come back up: keep it down through them, so the next cue starts straight away.
        if (c is Cue.StepStart && (c.step.kind == StepKind.READY || (c.step.secs ?: Double.MAX_VALUE) <= 30)) hold()
        when (c) {
            is Cue.StepStart -> buzz(Buzz.STEP)
            is Cue.Countdown -> buzz(Buzz.NEARLY)
            is Cue.PaceAlert -> if (wanted) buzz(if (c.tooSlow) Buzz.SPEED_UP else Buzz.EASE_OFF)
            is Cue.Finished -> buzz(Buzz.DONE)
            else -> {}
        }
    }

    fun paused() { spoken()?.speak("Paused.", interrupt = true) }
    fun resumed() { spoken()?.speak("Resumed.", interrupt = true) }

    companion object {
        const val COUNTDOWN_WORDS = "Five. Four. Three. Two. One."
    }
}
