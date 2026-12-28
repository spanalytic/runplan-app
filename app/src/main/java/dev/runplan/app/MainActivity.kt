package dev.runplan.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import dev.runplan.app.ui.theme.RunPlanTheme

class MainActivity : ComponentActivity() {
    private val openRun = mutableStateOf(0)
    /** The session a widget's start button asked for, until it has been started. */
    private val startWorkout = mutableStateOf<String?>(null)
    /** The run a notification asked for, until it has been opened. */
    private val openSummary = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent?.getBooleanExtra(EXTRA_OPEN_RUN, false) == true) openRun.value++
        // not when the app is brought back from the recent apps list, which repeats the old request
        if (savedInstanceState == null && (intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) startWorkout.value = intent?.getStringExtra(EXTRA_START_WORKOUT)
        if (savedInstanceState == null) openSummary.value = intent?.getStringExtra(EXTRA_OPEN_SUMMARY)
        setContent { RunPlanTheme { AppRoot(openRun.value, startWorkout.value, { startWorkout.value = null }, openSummary.value) { openSummary.value = null } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_RUN, false)) openRun.value++
        intent.getStringExtra(EXTRA_START_WORKOUT)?.let { startWorkout.value = it }
        intent.getStringExtra(EXTRA_OPEN_SUMMARY)?.let { openSummary.value = it }
    }

    companion object {
        const val EXTRA_OPEN_RUN = "openRun"
        /** From the "next workout" widget: the id of the session to get ready. */
        const val EXTRA_START_WORKOUT = "startWorkout"
        /** From the notification about a run recorded on the watch: the run's id. */
        const val EXTRA_OPEN_SUMMARY = "openSummary"
    }
}
