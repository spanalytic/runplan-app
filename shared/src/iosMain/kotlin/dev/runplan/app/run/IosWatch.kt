@file:OptIn(ExperimentalForeignApi::class)

package dev.runplan.app.run

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.runplan.app.RunPlan
import dev.runplan.app.data.Store
import dev.runplan.app.data.toByteArray
import dev.runplan.app.data.toNSData
import dev.runplan.core.AppleLink
import dev.runplan.core.CoachSettings
import dev.runplan.core.Day
import dev.runplan.core.WatchPlan
import dev.runplan.core.WatchRun
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.launch
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSLog
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.dataWithContentsOfURL
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.WatchConnectivity.WCSession
import platform.WatchConnectivity.WCSessionActivationState
import platform.WatchConnectivity.WCSessionActivationStateActivated
import platform.WatchConnectivity.WCSessionDelegateProtocol
import platform.WatchConnectivity.WCSessionFile
import platform.darwin.NSObject

/** What Settings says about the watch. */
enum class WatchStatus { NO_WATCH, NOT_INSTALLED, READY }

/** The Apple Watch that goes with this iPhone, if there is one. */
internal object AppleWatch {
    var status by mutableStateOf(WatchStatus.NO_WATCH)
    /** Kept for as long as the app runs: the system only holds it weakly. */
    private var link: IosWatch? = null

    fun start(store: Store) { if (WCSession.isSupported()) link = IosWatch(store).also { it.start() } }
}

/**
 * Keeps an Apple Watch that records by itself in step with the iPhone, as WatchSync does for a Galaxy
 * Watch: it gets the next two weeks of the plan, and its finished runs are saved here like any other.
 * The iPhone and watch pass both on by themselves whenever they are in reach, starting this app in the
 * background for a run. The watch's side is PhoneLink in :applewatch.
 */
internal class IosWatch(private val store: Store) : NSObject(), WCSessionDelegateProtocol {
    private val session = WCSession.defaultSession
    private var sent: ByteArray? = null

    fun start() {
        session.delegate = this
        session.activateSession()
        RunPlan.scope.launch { store.state.collect { sendPlan() } }
        // it may be a new day
        NSNotificationCenter.defaultCenter.addObserverForName(UIApplicationDidBecomeActiveNotification, null, NSOperationQueue.mainQueue) { sendPlan() }
    }

    /** Send the plan as it stands now, unless the watch has been given just that already. */
    private fun sendPlan(again: Boolean = false) {
        if (session.activationState != WCSessionActivationStateActivated) return
        AppleWatch.status = when {
            !session.paired -> WatchStatus.NO_WATCH
            !session.watchAppInstalled -> WatchStatus.NOT_INSTALLED
            else -> WatchStatus.READY
        }
        // not only when the watch app shows as installed: that can lag behind the truth
        if (!session.paired) return
        val s = store.state.value
        val plan = WatchPlan.of(
            store.plan.value, s.done, Day.today().epochDay,
            CoachSettings(s.settings.voice, s.settings.paceAlerts, s.settings.splits), s.watchRuns.take(SAVED_SENT),
        ).encode()
        if (!again && sent?.contentEquals(plan) == true) return
        if (session.updateApplicationContext(mapOf(AppleLink.PLAN to plan.toNSData()), null)) sent = plan
        NSLog("RunPlan link: plan sent ${sent === plan}, watch app installed ${session.watchAppInstalled}, in reach ${session.reachable}")
    }

    private fun onMain(action: () -> Unit) { RunPlan.scope.launch { action() } }

    override fun session(session: WCSession, activationDidCompleteWithState: WCSessionActivationState, error: NSError?) = onMain { sendPlan() }

    /** The watch app was installed or removed, or another watch was paired. */
    override fun sessionWatchStateDidChange(session: WCSession) = onMain { sendPlan(again = true) }

    override fun session(session: WCSession, didReceiveMessage: Map<Any?, *>) {
        if (AppleLink.HELLO in didReceiveMessage) onMain { sendPlan(again = true) }
    }

    /** A finished run. Not on the main thread, and the file goes as soon as this returns. */
    override fun session(session: WCSession, didReceiveFile: WCSessionFile) = save(NSData.dataWithContentsOfURL(didReceiveFile.fileURL))

    /** A finished run from a simulated watch, which can't send files. */
    override fun session(session: WCSession, didReceiveMessageData: NSData) = save(didReceiveMessageData)

    private fun save(data: NSData?) {
        val run = data?.let { WatchRun.decode(it.toByteArray()) } ?: return
        NSLog("RunPlan link: run ${run.id} arrived")
        store.addWatchRun(run)
        // the plan that goes back lists the runs saved, so the watch can let them go
        onMain { sendPlan(again = true) }
    }

    override fun sessionDidBecomeInactive(session: WCSession) {}

    /** They switched to another Apple Watch. */
    override fun sessionDidDeactivate(session: WCSession) = session.activateSession()
}

/** The watch only has to hear about the runs it may still be holding. */
private const val SAVED_SENT = 50
