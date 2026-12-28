package dev.runplan.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dev.runplan.app.run.RunPhase
import dev.runplan.app.run.RunService
import dev.runplan.app.run.RunSession
import dev.runplan.app.ui.home.HomeScreen
import dev.runplan.app.ui.onboarding.OnboardingScreen
import dev.runplan.app.ui.plan.BuildScreen
import dev.runplan.app.ui.plan.SessionScreen
import dev.runplan.app.ui.run.MapScreen
import dev.runplan.app.ui.run.RunScreen
import dev.runplan.app.ui.run.SummaryScreen
import dev.runplan.app.ui.theme.RunPlanTheme

class MainActivity : ComponentActivity() {
    private val openRun = mutableStateOf(0)
    /** The session a widget's start button asked for, until it has been started. */
    private val startWorkout = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (intent?.getBooleanExtra(EXTRA_OPEN_RUN, false) == true) openRun.value++
        // not when the app is brought back from the recent apps list, which repeats the old request
        if (savedInstanceState == null && (intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) startWorkout.value = intent?.getStringExtra(EXTRA_START_WORKOUT)
        setContent { RunPlanTheme { AppRoot(openRun.value, startWorkout.value) { startWorkout.value = null } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_RUN, false)) openRun.value++
        intent.getStringExtra(EXTRA_START_WORKOUT)?.let { startWorkout.value = it }
    }

    companion object {
        const val EXTRA_OPEN_RUN = "openRun"
        /** From the "next workout" widget: the id of the session to get ready. */
        const val EXTRA_START_WORKOUT = "startWorkout"
    }
}

object Routes {
    const val ONBOARDING = "onboarding?edit={edit}&next={next}"
    /** [edit] changes the current plan; [next] sets up a new plan to follow it (the old one stays until it's built). */
    fun onboarding(edit: Boolean, next: Boolean = false) = "onboarding?edit=$edit&next=$next"
    const val HOME = "home"
    const val SESSION = "session/{id}"
    fun session(id: String) = "session/$id"
    const val RUN = "run"
    const val BUILD = "build"
    const val SUMMARY = "summary/{id}"
    fun summary(id: String) = "summary/$id"
    const val MAP = "map/{id}"
    fun map(id: String) = "map/$id"
}

@Composable
private fun AppRoot(openRunSignal: Int, startWorkout: String?, started: () -> Unit) {
    val nav = rememberNavController()
    val state by RunPlanApp.store.state.collectAsStateWithLifecycle()
    val session by RunSession.view.collectAsStateWithLifecycle()
    val runActive = session.phase in setOf(RunPhase.READY, RunPhase.RUNNING, RunPhase.PAUSED)
    // Fixed for the life of the graph; changing NavHost's start destination rebuilds the graph.
    val start = remember {
        when {
            runActive -> Routes.RUN
            state.profile == null -> Routes.onboarding(false)
            else -> Routes.HOME
        }
    }
    val startRun = rememberRunStarter(nav)

    LaunchedEffect(openRunSignal) {
        if (openRunSignal > 0 && runActive && nav.currentDestination?.route != Routes.RUN) nav.navigate(Routes.RUN)
    }

    LaunchedEffect(startWorkout) {
        val id = startWorkout ?: return@LaunchedEffect
        started()
        // a widget can be behind the times: only today's session, and never over a run under way
        val w = RunPlanApp.store.plan.value?.find(id)
        when {
            runActive -> if (nav.currentDestination?.route != Routes.RUN) nav.navigate(Routes.RUN)
            w != null && w.epochDay == java.time.LocalDate.now().toEpochDay() && id !in state.done -> startRun(id)
        }
    }

    NavHost(nav, startDestination = start) {
        composable(
            Routes.ONBOARDING,
            arguments = listOf(
                navArgument("edit") { type = NavType.BoolType; defaultValue = false },
                navArgument("next") { type = NavType.BoolType; defaultValue = false },
            ),
        ) { entry ->
            val edit = entry.arguments?.getBoolean("edit") ?: false
            val next = !edit && entry.arguments?.getBoolean("next") == true && state.profile != null
            val template = remember(next) { if (next) RunPlanApp.store.nextPlanTemplate(java.time.LocalDate.now().toEpochDay()) else null }
            // a new plan's weekly distance comes from the last 4 weeks of runs, when there are that many
            val runKm = remember(edit) { if (edit) null else RunPlanApp.store.recentWeeklyKm(java.time.LocalDate.now().toEpochDay()) }
            OnboardingScreen(
                existing = if (edit) state.profile else null,
                template = template,
                runKm = runKm,
                onDone = { profile ->
                    if (next) RunPlanApp.store.startNewPlan(profile) else RunPlanApp.store.setProfile(profile)
                    nav.navigate(Routes.HOME) { popUpTo(0) { inclusive = true } }
                },
                onCancel = if (edit || next) ({ nav.popBackStack(); Unit }) else null,
                onRestored = if (edit || next) null else ({
                    // a backup saved before a plan was set up has runs but no plan: stay on the questions
                    if (RunPlanApp.store.state.value.profile != null) nav.navigate(Routes.HOME) { popUpTo(0) { inclusive = true } }
                }),
            )
        }
        composable(Routes.HOME) {
            HomeScreen(
                openSession = { nav.navigate(Routes.session(it)) },
                openRun = { nav.navigate(Routes.summary(it)) },
                startRun = startRun,
                buildWorkout = { nav.navigate(Routes.BUILD) },
                resumeRun = { nav.navigate(Routes.RUN) },
                editPlan = { nav.navigate(Routes.onboarding(true)) },
                newPlan = { nav.navigate(Routes.onboarding(edit = false, next = true)) },
            )
        }
        composable(Routes.SESSION) { entry ->
            SessionScreen(
                id = entry.arguments?.getString("id") ?: "",
                onBack = { nav.popBackStack() },
                startRun = startRun,
            )
        }
        composable(Routes.BUILD) {
            BuildScreen(onBack = { nav.popBackStack() }, startRun = startRun)
        }
        composable(Routes.RUN) {
            RunScreen(
                onSaved = { id ->
                    nav.navigate(Routes.summary(id)) { popUpTo(Routes.HOME) }
                    RunSession.clear()
                },
                onDiscarded = {
                    if (!nav.popBackStack(Routes.HOME, inclusive = false)) nav.navigate(Routes.HOME) { popUpTo(0) { inclusive = true } }
                },
            )
        }
        composable(Routes.SUMMARY) { entry ->
            SummaryScreen(
                id = entry.arguments?.getString("id") ?: "",
                onBack = {
                    if (!nav.popBackStack()) nav.navigate(Routes.HOME) { popUpTo(0) { inclusive = true } }
                },
                openMap = { nav.navigate(Routes.map(it)) },
            )
        }
        composable(Routes.MAP) { entry ->
            MapScreen(id = entry.arguments?.getString("id") ?: "", onBack = { nav.popBackStack() })
        }
    }
}

/** Asks for location (and notification) permission, then starts the service and opens the run screen. */
@Composable
private fun rememberRunStarter(nav: NavHostController): (String?) -> Unit {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<String?>(null) }

    fun granted(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

    fun go(id: String?) {
        RunService.send(ctx, RunService.ACTION_PREPARE, id)
        nav.navigate(Routes.RUN)
    }

    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val location = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            go(pending)
        } else {
            Toast.makeText(ctx, "RunPlan needs precise location to measure pace and distance.", Toast.LENGTH_LONG).show()
        }
    }

    // Google Play's rule: say in the app what location is for, before Android's own question
    var explain by remember { mutableStateOf(false) }
    if (explain) AlertDialog(
        onDismissRequest = { explain = false },
        title = { Text("RunPlan needs your location") },
        text = {
            Text(
                "While you record a run, RunPlan uses your location to measure your distance and pace and to draw your route. " +
                    "This carries on in the background, with the screen off or another app open, and stops when you finish the run.\n\n" +
                    "Your runs are saved on your phone.",
            )
        },
        confirmButton = {
            TextButton(onClick = {
                explain = false
                location.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }) { Text("Continue") }
        },
        dismissButton = { TextButton(onClick = { explain = false }) { Text("Not now") } },
    )

    return { id ->
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            go(id)
        } else {
            pending = id
            explain = true
        }
    }
}
