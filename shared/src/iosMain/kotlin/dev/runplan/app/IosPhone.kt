@file:OptIn(ExperimentalForeignApi::class)

package dev.runplan.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import dev.runplan.app.data.ExportFile
import dev.runplan.app.data.FolderFiles
import dev.runplan.app.data.Strava
import dev.runplan.app.run.AppleWatch
import dev.runplan.app.run.IosRun
import dev.runplan.app.run.WatchStatus
import dev.runplan.app.ui.Alerts
import dev.runplan.app.ui.home.Action
import dev.runplan.app.ui.home.Section
import dev.runplan.app.ui.theme.Palette
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSBundle
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSURLComponents
import platform.Foundation.NSURLQueryItem
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIDevice

/** The iPhone's side of the shared screens. */
internal class IosPhone : Phone {
    override fun control(action: RunAction) = IosRun.control(action)

    override fun say(message: String) = Alerts.show("RunPlan", message)

    override fun share(files: List<ExportFile>, title: String) {
        val dir = NSTemporaryDirectory().trimEnd('/') + "/exports"
        val folder = FolderFiles(dir)
        files.forEach { folder.write(it.name, it.text) }
        val sheet = UIActivityViewController(activityItems = files.map { NSURL.fileURLWithPath("$dir/${it.name}") }, applicationActivities = null)
        Alerts.top()?.presentViewController(sheet, animated = true, completion = null)
    }

    /** Saves the file where the Files app shows it, then opens Strava's uploader (the Strava app can't import files). */
    override fun sendToStrava(file: ExportFile): String? {
        val documents = NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true).first() as String
        FolderFiles(documents).write(file.name, file.text)
        Alerts.show(
            "Saved for Strava",
            "On the Strava page, tap Choose files, then Choose File, and pick ${file.name} from On My iPhone, RunPlan.",
            "Open Strava",
        ) { Alerts.web(Strava.UPLOAD_URL) }
        return null
    }

    override val stravaHelp = "Open a run and tap Upload to Strava. RunPlan saves it on your iPhone as a TCX, with each step as a lap, " +
        "and opens Strava's uploader: choose the file there. No Strava subscription needed."

    override val hasWatch = false

    /** Only for people with an Apple Watch. */
    @Composable override fun WatchSettings() {
        val status = AppleWatch.status
        if (status == WatchStatus.NO_WATCH) return
        Section("Watch")
        if (status == WatchStatus.READY) Text("Your watch has RunPlan and your plan.", style = MaterialTheme.typography.titleMedium, color = Palette.GoodText)
        else Text("RunPlan isn't on your watch yet.", style = MaterialTheme.typography.titleMedium)
        Text(
            if (status == WatchStatus.READY) "Press Start wherever you like. Start on your Apple Watch and you can leave your iPhone at home: the run comes over when " +
                "they're next together."
            else "To add it, open the Watch app on your iPhone, scroll down to RunPlan and tap Install. Then you can run without your iPhone.",
            style = MaterialTheme.typography.bodyMedium, color = Palette.Slate,
        )
    }

    @Composable override fun AppSettings() {
        Text("Version $version", style = MaterialTheme.typography.bodyMedium, color = Palette.Slate)
        Action("Report a problem", "Opens a GitHub issue with your version and iPhone filled in") { report() }
        Action("Privacy policy", "What stays on your phone, and what doesn't") { Alerts.web(PRIVACY_URL) }
    }

    private val version get() = NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String ?: "?"

    private fun report() {
        val body = "**What happened**\n\n\n\n**What I expected**\n\n\n\n**Steps to reproduce** (if you know them)\n\n1. \n\n---\n" +
            "- App version: $version\n- Phone: ${UIDevice.currentDevice.model}, ${UIDevice.currentDevice.systemName} ${UIDevice.currentDevice.systemVersion}\n"
        val url = NSURLComponents(string = "https://github.com/spanalytic/runplan-app/issues/new")
        url.queryItems = listOf(NSURLQueryItem("body", body), NSURLQueryItem("labels", "bug"))
        url.URL?.absoluteString?.let(Alerts::web)
    }
}
