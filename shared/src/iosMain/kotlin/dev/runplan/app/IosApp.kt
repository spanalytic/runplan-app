package dev.runplan.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.window.ComposeUIViewController
import dev.runplan.app.data.FolderFiles
import dev.runplan.app.data.Store
import dev.runplan.app.run.AppleWatch
import dev.runplan.app.run.IosRun
import dev.runplan.app.run.LockScreen
import dev.runplan.app.ui.Alerts
import dev.runplan.app.ui.components.MapPictures
import dev.runplan.app.ui.theme.RunPlanTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIViewController

/** The iPhone app, as Swift sees it (ios/RunPlan). Everything here is called on the main thread. */
object IosApp {
    private val openRun = mutableStateOf(0)

    /** The page shown is dark, so the clock and battery at the top should be white. [onDarkPage] is told when that changes. */
    var darkPage = false
        internal set(dark) { field = dark; onDarkPage() }
    var onDarkPage: () -> Unit = {}

    /** Call once as the app starts, before [screen]. The app can be started in the background too, with no screen. */
    fun start(lockScreen: LockScreen) {
        val folder = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String
        val store = Store(FolderFiles(folder)).also { it.onRunDeleted = MapPictures::forget }
        RunPlan.store = store
        RunPlan.phone = IosPhone()
        IosRun.lockScreen = lockScreen
        // left over if the app was closed in the middle of a run
        lockScreen.end()
        AppleWatch.start(store)
        RunPlan.scope.launch(Dispatchers.IO) { runCatching { store.backfillAnalytics() } }
    }

    fun screen(): UIViewController = ComposeUIViewController { RunPlanTheme { AppRoot(openRunSignal = openRun.value) } }

    /** The first page is up: say what happened to saved data while loading, if anything. */
    fun shown() {
        val said = RunPlan.store.notices.joinToString("\n\n")
        RunPlan.store.notices.clear()
        if (said.isNotEmpty()) Alerts.show("RunPlan", said)
    }

    /** The run on the lock screen was tapped. */
    fun openRun() { openRun.value++ }
}
