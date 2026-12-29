@file:OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)

package dev.runplan.app.run

import dev.runplan.app.data.toNSData
import dev.runplan.core.LeadIn
import dev.runplan.core.Voice
import dev.runplan.core.steadyClockMs
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.useContents
import platform.AVFAudio.AVAudioPlayer
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryOptionDuckOthers
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionInterruptionNotification
import platform.AVFAudio.AVAudioSessionInterruptionTypeBegan
import platform.AVFAudio.AVAudioSessionInterruptionTypeKey
import platform.AVFAudio.AVAudioSessionModeVoicePrompt
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.AVSpeechBoundary
import platform.AVFAudio.AVSpeechSynthesisVoice
import platform.AVFAudio.AVSpeechSynthesizer
import platform.AVFAudio.AVSpeechSynthesizerDelegateProtocol
import platform.AVFAudio.AVSpeechUtterance
import platform.AVFAudio.AVSpeechUtteranceDefaultSpeechRate
import platform.AVFAudio.setActive
import platform.Foundation.NSLog
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSRange
import platform.darwin.NSObject
import kotlin.experimental.ExperimentalNativeApi

/**
 * The iPhone's text-to-speech, turning music and podcasts down while it talks. As on Android, each
 * burst of speech starts with a short lead-in ([LeadIn]) and sentences queue rather than cut in.
 * A silent sound plays the whole time the music is down, so Bluetooth headphones stay awake and
 * don't lose the first word.
 */
internal class IosVoice : Voice {
    private val session = AVAudioSession.sharedInstance()
    private val synth = AVSpeechSynthesizer()
    private val voice: AVSpeechSynthesisVoice? = bestVoice()
    private val silence = AVAudioPlayer(data = silentWav().toNSData(), error = null).apply { numberOfLoops = -1 }

    /** Sentences queued or being said. */
    private val queue = ArrayList<AVSpeechUtterance>()
    private var held = false
    private var ducking = false
    private var lastDoneMs = 0L
    /** Kept here: the synthesizer only holds it weakly. */
    private val ended = Ended(::done) { u, at -> if (u.speechString.length < 40) note("Word $at of ${u.speechString}") }

    init {
        session.setCategory(AVAudioSessionCategoryPlayback, AVAudioSessionModeVoicePrompt, AVAudioSessionCategoryOptionDuckOthers, null)
        synth.delegate = ended
        // a phone call or alarm takes the sound away: forget what was being said, and start afresh with the next cue
        NSNotificationCenter.defaultCenter.addObserverForName(AVAudioSessionInterruptionNotification, session, NSOperationQueue.mainQueue) { n ->
            val type = (n?.userInfo?.get(AVAudioSessionInterruptionTypeKey) as? NSNumber)?.unsignedLongValue
            note("Interrupted, type $type")
            if (type == AVAudioSessionInterruptionTypeBegan) hush()
        }
    }

    private fun duck() {
        // asked every time: a phone call in between switches it off without telling
        if (!session.setActive(true, null)) note("Refused the sound")
        if (!silence.playing) silence.play()
        ducking = true
    }

    private fun unduckIfDone() {
        if (held || queue.isNotEmpty() || !ducking) return
        ducking = false
        silence.stop()
        session.setActive(false, AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation, null)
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
        note("Saying: $text")
        synth.speakUtterance(u)
    }

    /** Say nothing more, and let the music back up. */
    fun hush() {
        queue.clear()
        held = false
        synth.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
        unduckIfDone()
    }

    override fun hold() {
        held = true
        duck()
    }

    override fun unhold() {
        held = false
        unduckIfDone()
    }

    private fun done(u: AVSpeechUtterance) {
        if (!queue.remove(u)) return
        note("Said: ${u.speechString}")
        lastDoneMs = steadyClockMs()
        unduckIfDone()
    }

    /** For checking a build: what was asked for, and that the iPhone said it to the end. */
    private fun note(what: String) { if (Platform.isDebugBinary) NSLog("Voice. " + what.replace("%", "%%")) }

    /** Told by the iPhone when each sentence ends. */
    private class Ended(val done: (AVSpeechUtterance) -> Unit, val word: (AVSpeechUtterance, Int) -> Unit) : NSObject(), AVSpeechSynthesizerDelegateProtocol {
        @ObjCSignatureOverride
        override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didFinishSpeechUtterance: AVSpeechUtterance) = done(didFinishSpeechUtterance)

        @ObjCSignatureOverride
        override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didCancelSpeechUtterance: AVSpeechUtterance) = done(didCancelSpeechUtterance)

        override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, willSpeakRangeOfSpeechString: CValue<NSRange>, utterance: AVSpeechUtterance) =
            word(utterance, willSpeakRangeOfSpeechString.useContents { location.toInt() })
    }

    private companion object {
        /** The clearest British voice on the phone: people can download better ones in Settings. */
        fun bestVoice(): AVSpeechSynthesisVoice? =
            AVSpeechSynthesisVoice.speechVoices().filterIsInstance<AVSpeechSynthesisVoice>()
                .filter { it.language == "en-GB" && "eloquence" !in it.identifier }
                .maxByOrNull { it.quality.toLong() } ?: AVSpeechSynthesisVoice.voiceWithLanguage("en-GB")

        /** Half a second of silence as a WAV file. */
        fun silentWav(): ByteArray {
            val rate = 8000
            val data = rate / 2 * 2
            fun le(n: Int, bytes: Int) = ByteArray(bytes) { (n shr (8 * it)).toByte() }
            return "RIFF".encodeToByteArray() + le(36 + data, 4) + "WAVEfmt ".encodeToByteArray() + le(16, 4) + le(1, 2) + le(1, 2) +
                le(rate, 4) + le(rate * 2, 4) + le(2, 2) + le(16, 2) + "data".encodeToByteArray() + le(data, 4) + ByteArray(data)
        }
    }
}
