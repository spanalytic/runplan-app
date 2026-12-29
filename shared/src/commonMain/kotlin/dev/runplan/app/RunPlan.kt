package dev.runplan.app

import androidx.compose.runtime.Composable
import dev.runplan.app.data.ExportFile
import dev.runplan.app.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** The app's saved data and the phone it runs on. Each app sets these up as it starts, before any screen is drawn. */
object RunPlan {
    lateinit var store: Store
    lateinit var phone: Phone

    /** Outlives screens: for saving and drawing that must finish. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
}

/** The privacy policy (PRIVACY.md in the repository). Both app stores need the app to link to it. */
const val PRIVACY_URL = "https://github.com/spanalytic/runplan-app/blob/main/PRIVACY.md"

/** The buttons on the run screen. */
enum class RunAction { START, PAUSE, RESUME, SKIP, FINISH, DISCARD }

/** What the shared screens ask of the phone they run on. Android's is in the app module, the iPhone's in iosMain. */
interface Phone {
    fun control(action: RunAction)

    /** A short message over whatever is on the screen. */
    fun say(message: String)

    /** Opens the phone's share sheet. */
    fun share(files: List<ExportFile>, title: String)

    /** Gets a run's file ready to upload to Strava. Returns what the person has to do next, or null if the phone shows them. */
    fun sendToStrava(file: ExportFile): String?

    /** How uploading to Strava works on this phone, for the Settings page. */
    val stravaHelp: String
    /** There is a watch app that shows this phone's runs. */
    val hasWatch: Boolean

    /** The home screen widgets on the Settings page; nothing where there are none. */
    @Composable fun WidgetSettings() {}
    /** How a watch fits in, on the Settings page; nothing where there is no watch app yet. */
    @Composable fun WatchSettings() {}
    /** Version, updates and problem reports on the Settings page. */
    @Composable fun AppSettings()
}
