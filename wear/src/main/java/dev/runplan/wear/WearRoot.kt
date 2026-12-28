package dev.runplan.wear

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.foundation.BasicSwipeToDismissBox
import androidx.wear.compose.foundation.rememberSwipeToDismissBoxState
import androidx.wear.compose.material.MaterialTheme
import dev.runplan.core.RecordPhase
import dev.runplan.core.RunState
import dev.runplan.core.WatchPlan
import kotlinx.coroutines.delay

/** What the screens can ask for. */
class WatchActions(
    /** Get a session ready to record on the watch: its id, or null for a free run. */
    val prepare: (String?) -> Unit = {},
    /** One of [RecordService]'s actions. */
    val record: (String) -> Unit = {},
    /** A command for a run the phone is recording. */
    val phone: (String) -> Unit = {},
    val closeMirror: () -> Unit = {},
    val closeRun: () -> Unit = {},
    /** Android's own question about location, and its settings page if the answer was no. */
    val askLocation: () -> Unit = {},
    val openSettings: () -> Unit = {},
    val closeLocation: () -> Unit = {},
    val leave: () -> Unit = {},
)

/** Before the first run: say what location is for, then ask; after a no, say how to turn it on. */
enum class AskLocation { NO, EXPLAIN, REFUSED }

/** The phone's run counts as here while its once-a-second updates keep coming. */
private const val STALE_MS = 6_000L
/** After this long without the phone, stop waiting for it. */
private const val GONE_MS = 5 * 60_000L

/**
 * One screen at a time: a run being recorded here comes first, then one the phone is recording,
 * then the plan. Swiping right goes back, except during a run.
 */
@Composable
fun WearRoot(
    record: RecordView?, plan: WatchPlan?, waiting: Set<String>, today: Long, ambient: Boolean,
    mirror: RunState, lastMessageMs: Long, location: AskLocation, actions: WatchActions,
) {
    // look again every second even when the phone has gone quiet
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = SystemClock.elapsedRealtime() } }
    val quiet = if (lastMessageMs == 0L) Long.MAX_VALUE else now - lastMessageMs
    val getting = mirror.stepLabel == "Ready" || mirror.stepLabel == "Finding GPS" || mirror.stepLabel.startsWith("Starting in ")
    // a run cancelled on the phone before it began just stops arriving
    val mirroring = lastMessageMs != 0L && (mirror.finished || quiet < (if (getting) STALE_MS else GONE_MS))
    LaunchedEffect(mirroring) { if (!mirroring && lastMessageMs != 0L) actions.closeMirror() }

    var session by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(record != null) { if (record != null) session = null }

    val live = record != null && (record.phase == RecordPhase.RUNNING || record.phase == RecordPhase.PAUSED || record.phase == RecordPhase.COUNTDOWN)
    val back: () -> Unit = {
        when {
            live -> {}
            record?.phase == RecordPhase.DONE -> actions.closeRun()
            record != null -> actions.record(RecordService.DISCARD)
            location != AskLocation.NO -> actions.closeLocation()
            mirroring -> if (mirror.finished || quiet >= STALE_MS) actions.closeMirror()
            session != null -> session = null
            else -> actions.leave()
        }
    }
    BackHandler(onBack = back)

    MaterialTheme {
        val swipe = rememberSwipeToDismissBoxState()
        BasicSwipeToDismissBox(
            onDismissed = back, state = swipe, modifier = Modifier.background(Color.Black),
            // each screen settles back into place after a swipe that led to another
            contentKey = listOf(record?.phase == RecordPhase.DONE, record != null, session, location),
            userSwipeEnabled = !live && !(mirroring && !mirror.finished && quiet < STALE_MS),
        ) { isBackground ->
            if (isBackground) { Box(Modifier.fillMaxSize().background(Color.Black)); return@BasicSwipeToDismissBox }
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                when {
                    record != null && ambient && live -> DimRun(record.state)
                    record != null -> RecordScreen(record, waiting, actions)
                    location == AskLocation.EXPLAIN -> Note(
                        "Your location",
                        "While you record a run, RunPlan uses your location to measure distance and pace and draw your route. It carries on with the screen off until you finish.",
                        "Continue", actions.askLocation,
                    )
                    location == AskLocation.REFUSED -> Note(
                        "Location is off", "RunPlan can't measure a run without it. In Settings, tap Permissions, then Location.",
                        "Settings", actions.openSettings,
                    )
                    mirroring -> PhoneRun(mirror, quiet >= STALE_MS, actions)
                    else -> {
                        val open = session?.let { id -> plan?.sessions?.firstOrNull { it.id == id } }
                        if (open != null) SessionPage(open, today) { actions.prepare(open.id) }
                        else HomePage(plan, waiting.size, today, open = { session = it }, prepare = actions.prepare)
                    }
                }
            }
        }
    }
}
