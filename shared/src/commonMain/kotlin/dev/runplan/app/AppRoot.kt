package dev.runplan.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.savedstate.read
import dev.runplan.app.run.RunPhase
import dev.runplan.app.run.RunSession
import dev.runplan.app.ui.home.HomeScreen
import dev.runplan.app.ui.onboarding.OnboardingScreen
import dev.runplan.app.ui.plan.BuildScreen
import dev.runplan.app.ui.plan.SessionScreen
import dev.runplan.app.ui.rememberRunStarter
import dev.runplan.app.ui.run.MapScreen
import dev.runplan.app.ui.run.RunScreen
import dev.runplan.app.ui.run.SummaryScreen
import dev.runplan.core.Day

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

/**
 * The whole app: every screen and how you get between them.
 * @param openRunSignal goes up each time something outside the app (a notification) asks for the run under way
 * @param startWorkout the session something outside the app (a widget) asked to start; [started] is told once it has been
 * @param openSummary the run something outside the app (a notification) asked to see; [opened] is told once it has been
 */
@Composable
fun AppRoot(openRunSignal: Int = 0, startWorkout: String? = null, started: () -> Unit = {}, openSummary: String? = null, opened: () -> Unit = {}) {
    val nav = rememberNavController()
    val state by RunPlan.store.state.collectAsStateWithLifecycle()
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
    val startRun = rememberRunStarter { nav.navigate(Routes.RUN) }

    LaunchedEffect(openRunSignal) {
        if (openRunSignal > 0 && runActive && nav.currentDestination?.route != Routes.RUN) nav.navigate(Routes.RUN)
    }

    LaunchedEffect(openSummary) {
        val id = openSummary ?: return@LaunchedEffect
        opened()
        // not over a run under way, or one deleted since
        if (!runActive && state.runs.any { it.id == id }) nav.navigate(Routes.summary(id))
    }

    LaunchedEffect(startWorkout) {
        val id = startWorkout ?: return@LaunchedEffect
        started()
        // a widget can be behind the times: only today's session, and never over a run under way
        val w = RunPlan.store.plan.value?.find(id)
        when {
            runActive -> if (nav.currentDestination?.route != Routes.RUN) nav.navigate(Routes.RUN)
            w != null && w.epochDay == Day.today().epochDay && id !in state.done -> startRun(id)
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
            val edit = entry.arguments?.read { getBooleanOrNull("edit") } ?: false
            val next = !edit && entry.arguments?.read { getBooleanOrNull("next") } == true && state.profile != null
            val template = remember(next) { if (next) RunPlan.store.nextPlanTemplate(Day.today().epochDay) else null }
            // a new plan's weekly distance comes from the last 4 weeks of runs, when there are that many
            val runKm = remember(edit) { if (edit) null else RunPlan.store.recentWeeklyKm(Day.today().epochDay) }
            OnboardingScreen(
                existing = if (edit) state.profile else null,
                template = template,
                runKm = runKm,
                onDone = { profile ->
                    if (next) RunPlan.store.startNewPlan(profile) else RunPlan.store.setProfile(profile)
                    nav.navigate(Routes.HOME) { popUpTo(0) { inclusive = true } }
                },
                onCancel = if (edit || next) ({ nav.popBackStack(); Unit }) else null,
                onRestored = if (edit || next) null else ({
                    // a backup saved before a plan was set up has runs but no plan: stay on the questions
                    if (RunPlan.store.state.value.profile != null) nav.navigate(Routes.HOME) { popUpTo(0) { inclusive = true } }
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
                id = entry.arguments?.read { getStringOrNull("id") } ?: "",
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
                id = entry.arguments?.read { getStringOrNull("id") } ?: "",
                onBack = {
                    if (!nav.popBackStack()) nav.navigate(Routes.HOME) { popUpTo(0) { inclusive = true } }
                },
                openMap = { nav.navigate(Routes.map(it)) },
            )
        }
        composable(Routes.MAP) { entry ->
            MapScreen(id = entry.arguments?.read { getStringOrNull("id") } ?: "", onBack = { nav.popBackStack() })
        }
    }
}
