@file:OptIn(ExperimentalForeignApi::class)

package dev.runplan.applewatch

import dev.runplan.core.AppleLink
import dev.runplan.core.WatchPlan
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSLog
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSURL
import platform.Foundation.dataWithContentsOfFile
import platform.WatchConnectivity.WCSession
import platform.WatchConnectivity.WCSessionActivationState
import platform.WatchConnectivity.WCSessionActivationStateActivated
import platform.WatchConnectivity.WCSessionDelegateProtocol
import platform.WatchConnectivity.WCSessionFileTransfer
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * Keeps the watch and iPhone in step. The plan arrives as the "application context", of which only the
 * newest counts, and finished runs leave as files. The watch passes both on by itself whenever the two
 * are next in reach, even if neither app is open. The iPhone's side is IosWatch in :shared.
 */
internal class PhoneLink(private val store: WatchStore, private val changed: () -> Unit) : NSObject(), WCSessionDelegateProtocol {
    private val session = WCSession.defaultSession
    private val simulated = "SIMULATOR_UDID" in NSProcessInfo.processInfo.environment

    fun start() {
        session.delegate = this
        session.activateSession()
    }

    /** Hand over finished runs, and ask for the latest plan if the iPhone is about. */
    fun sync() {
        if (session.activationState != WCSessionActivationStateActivated) return session.activateSession()
        val going = session.outstandingFileTransfers.mapNotNull { (it as? WCSessionFileTransfer)?.file?.metadata?.get(AppleLink.ID) as? String }.toSet()
        for (id in store.waiting - going) session.transferFile(NSURL.fileURLWithPath(store.runFile(id)), mapOf(AppleLink.ID to id))
        // a simulator doesn't pass files on, so there a run goes as a message, which only has room for a short one
        if (simulated && session.reachable) for (id in store.waiting) {
            NSData.dataWithContentsOfFile(store.runFile(id))?.let { session.sendMessageData(it, replyHandler = null, errorHandler = null) }
        }
        if (session.reachable) session.sendMessage(mapOf(AppleLink.HELLO to true), replyHandler = null, errorHandler = null)
    }

    private fun take(context: Map<Any?, *>) {
        val plan = (context[AppleLink.PLAN] as? NSData)?.let { WatchPlan.decode(it.toByteArray()) } ?: return
        NSLog("RunPlan link: plan arrived, ${plan.sessions.size} sessions")
        onMain {
            if (plan == store.plan) return@onMain
            store.savePlan(plan)
            changed()
        }
    }

    private fun onMain(action: () -> Unit) = dispatch_async(dispatch_get_main_queue()) { action() }

    override fun session(session: WCSession, activationDidCompleteWithState: WCSessionActivationState, error: NSError?) {
        NSLog("RunPlan link: opened $activationDidCompleteWithState, in reach ${session.reachable}, error ${error?.code}")
        take(session.receivedApplicationContext)
        onMain { sync() }
    }

    override fun session(session: WCSession, didReceiveApplicationContext: Map<Any?, *>) = take(didReceiveApplicationContext)

    override fun sessionReachabilityDidChange(session: WCSession) = onMain { sync() }
}
