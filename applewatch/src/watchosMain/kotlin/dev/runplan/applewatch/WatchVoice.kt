@file:OptIn(ExperimentalForeignApi::class)

package dev.runplan.applewatch

import dev.runplan.core.LeadIn
import dev.runplan.core.Voice
import dev.runplan.core.steadyClockMs
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionDuckOthers
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionModeVoicePrompt
import platform.AVFAudio.AVAudioSessionPortBluetoothA2DP
import platform.AVFAudio.AVAudioSessionPortBluetoothHFP
import platform.AVFAudio.AVAudioSessionPortBluetoothLE
import platform.AVFAudio.AVAudioSessionPortDescription
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.AVSpeechBoundary
import platform.AVFAudio.AVSpeechSynthesisVoice
import platform.AVFAudio.AVSpeechSynthesizer
import platform.AVFAudio.AVSpeechSynthesizerDelegateProtocol
import platform.AVFAudio.AVSpeechUtterance
import platform.AVFAudio.AVSpeechUtteranceDefaultSpeechRate
import platform.AVFAudio.currentRoute
import platform.AVFAudio.setActive
import platform.darwin.NSObject

/**
 * The watch's text-to-speech into headphones connected to it, turning its music down meanwhile. The
 * rules are the iPhone's (IosVoice): sentences queue, and speech after a quiet spell gets a lead-in.
 */
internal class WatchVoice : Voice {
    private val session = AVAudioSession.sharedInstance()
    private val synth = AVSpeechSynthesizer()
    private val voice = AVSpeechSynthesisVoice.voiceWithLanguage("en-GB")
    private val queue = ArrayList<AVSpeechUtterance>()
    private var held = false
    private var ducking = false
    private var lastDoneMs = 0L
    private var onQuiet: (() -> Unit)? = null
    /** Kept here: the synthesizer only holds it weakly. */
    private val ended = Ended(::done)

    init {
        session.setCategory(AVAudioSessionCategoryPlayback, AVAudioSessionModeVoicePrompt, AVAudioSessionCategoryOptionDuckOthers, null)
        synth.delegate = ended
    }

    /** Headphones are connected to the watch. Nobody wants their wrist talking out loud on a run. */
    val headphones: Boolean
        get() = session.currentRoute.outputs.any { (it as? AVAudioSessionPortDescription)?.portType in HEADPHONES }

    /** Runs [action] once nothing is left to say. */
    fun whenQuiet(action: () -> Unit) { if (queue.isEmpty()) action() else onQuiet = action }

    private fun duck() {
        session.setActive(true, null)
        ducking = true
    }

    private fun quiet() {
        if (queue.isNotEmpty()) return
        if (!held && ducking) {
            ducking = false
            session.setActive(false, AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation, null)
        }
        onQuiet?.let { onQuiet = null; it() }
    }

    override fun speak(text: String, interrupt: Boolean) {
        if (text.isBlank()) return
        if (interrupt) {
            queue.clear()
            held = false
            synth.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
        }
        val lead = LeadIn.ms(focused = ducking, talking = queue.isNotEmpty(), quietMs = steadyClockMs() - lastDoneMs)
        duck()
        val u = AVSpeechUtterance(string = text)
        u.voice = voice
        u.rate = AVSpeechUtteranceDefaultSpeechRate
        u.preUtteranceDelay = lead / 1000.0
        queue += u
        synth.speakUtterance(u)
    }

    /** Say nothing more, and let the music back up. */
    fun hush() {
        queue.clear()
        held = false
        synth.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
        quiet()
    }

    override fun hold() {
        held = true
        duck()
    }

    override fun unhold() {
        held = false
        quiet()
    }

    private fun done(u: AVSpeechUtterance) {
        if (!queue.remove(u)) return
        lastDoneMs = steadyClockMs()
        quiet()
    }

    private class Ended(val done: (AVSpeechUtterance) -> Unit) : NSObject(), AVSpeechSynthesizerDelegateProtocol {
        @ObjCSignatureOverride
        override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didFinishSpeechUtterance: AVSpeechUtterance) = done(didFinishSpeechUtterance)

        @ObjCSignatureOverride
        override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didCancelSpeechUtterance: AVSpeechUtterance) = done(didCancelSpeechUtterance)
    }

    private companion object {
        val HEADPHONES = setOf(AVAudioSessionPortBluetoothA2DP, AVAudioSessionPortBluetoothLE, AVAudioSessionPortBluetoothHFP)
    }
}
