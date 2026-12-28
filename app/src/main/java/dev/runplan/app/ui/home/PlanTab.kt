package dev.runplan.app.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.runplan.app.RunPlanApp
import dev.runplan.app.data.RunRecord
import dev.runplan.app.run.RunPhase
import dev.runplan.app.run.RunSession
import dev.runplan.app.ui.components.Card
import dev.runplan.app.ui.components.Chip
import dev.runplan.app.ui.components.LabelledShape
import dev.runplan.app.ui.components.WeekStrip
import dev.runplan.app.ui.components.WorkoutShape
import dev.runplan.app.ui.components.bars
import dev.runplan.app.ui.components.rememberToday
import dev.runplan.app.ui.plan.MoveDialog
import dev.runplan.app.ui.plan.RaceFlag
import dev.runplan.app.ui.plan.movedNote
import dev.runplan.app.ui.theme.Palette
import dev.runplan.core.Ease
import dev.runplan.core.Fmt
import dev.runplan.core.Moves
import dev.runplan.core.Plan
import dev.runplan.core.PlanView
import dev.runplan.core.Progress
import dev.runplan.core.SessionType
import dev.runplan.core.Workout
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val dateForms = listOf("EEEE d MMMM", "EEE d MMMM", "EEE d MMM").map { DateTimeFormatter.ofPattern(it, Locale.UK) }
private val shortDate = DateTimeFormatter.ofPattern("EEEE d MMM", Locale.UK)
private val dow = DateTimeFormatter.ofPattern("EEE", Locale.UK)

@Composable
fun PlanTab(
    modifier: Modifier, openSession: (String) -> Unit, openRun: (String) -> Unit, startRun: (String?) -> Unit,
    buildWorkout: () -> Unit, resumeRun: () -> Unit, newPlan: () -> Unit,
) {
    val session by RunSession.view.collectAsStateWithLifecycle()
    val runActive = session.phase in setOf(RunPhase.READY, RunPhase.RUNNING, RunPhase.PAUSED)
    val plan by RunPlanApp.store.plan.collectAsStateWithLifecycle()
    val state by RunPlanApp.store.state.collectAsStateWithLifecycle()
    val today = rememberToday()
    val p = plan
    if (p == null) {
        Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text("This plan can't be built with its current dates. Edit it in Settings.", style = MaterialTheme.typography.bodyLarge)
        }
        return
    }
    // a completed workout opens its recorded run; otherwise the workout details
    val runFor = remember(state.runs) {
        state.runs.filter { it.workoutId != null }.groupBy { it.workoutId!! }.mapValues { (_, rs) -> rs.maxBy { it.startMs } }
    }
    val open: (String) -> Unit = { id -> runFor[id]?.let { openRun(it.id) } ?: openSession(id) }
    // a done session with a recorded run shows what was actually run
    val ran: (Workout) -> RunRecord? = { w -> runFor[w.id]?.takeIf { w.id in state.done } }
    // every session done, or race day gone: time for the next plan
    val status = remember(p, state.done, today) { Progress.planStatus(p, state.done, today) }
    val finished = status.finished
    val race = remember(p) { p.workouts.firstOrNull { it.type == SessionType.RACE } }
    val currentWeek = remember(p, today) { PlanView.currentWeek(p, today) }
    // the week shown at the bottom: this one until another is picked
    var picked by remember(p.profile, currentWeek) { mutableStateOf<Int?>(null) }
    val week = picked ?: currentWeek
    // long-press a session to move it to another day of its week
    var moving by remember { mutableStateOf<String?>(null) }

    Column(modifier.fillMaxSize().statusBarsPadding()) {
        if (runActive) {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = resumeRun).background(Palette.Signal).padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Run in progress", style = MaterialTheme.typography.titleMedium, color = Color.White, modifier = Modifier.weight(1f))
                Text("Return", style = MaterialTheme.typography.labelLarge, color = Color.White)
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 20.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                    // the date in full if it fits, otherwise shorter
                    var form by remember(today) { mutableStateOf(0) }
                    Text(
                        LocalDate.ofEpochDay(today).format(dateForms[form]), style = MaterialTheme.typography.headlineMedium,
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        onTextLayout = { if (it.hasVisualOverflow && form < dateForms.lastIndex) form++ },
                    )
                    if (!finished) Chip(
                        when (status.daysLeft) { 0L -> "Today"; 1L -> "1 day"; else -> "${status.daysLeft} days" }, good = null, icon = Icons.Filled.Flag,
                        modifier = if (race != null) Modifier.clip(RoundedCornerShape(50)).clickable(onClickLabel = "Race day plan") { open(race.id) } else Modifier,
                    )
                }
            }
            item {
                val byDay = remember(state.runs) { state.runs.groupBy { it.epochDay } }
                Card(padding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) {
                    WeekStrip(remember(p, state.done, byDay, today) { PlanView.strip(p, state.done, byDay.keys, today) }, highlight = true) { d ->
                        val w = d.workout
                        val r = byDay[d.epochDay]?.maxByOrNull { it.startMs }
                        when {
                            w != null -> Modifier.clickable { open(w.id) }
                            r != null -> Modifier.clickable { openRun(r.id) }
                            else -> Modifier
                        }
                    }
                }
            }
            if (finished) item { NextPlanCard(p.profile.beginner, newPlan) }
            item { TodayCard(p, today, state.done, p.on(today)?.let(ran), open, startRun, buildWorkout) }
            if (race != null && !finished && race.epochDay != today) item { RaceCard(p, race) { open(race.id) } }
            item {
                WeeksCard(p, state.done, currentWeek, week, pick = { picked = it }) {
                    p.workouts.filter { it.week == week }.sortedBy { it.epochDay }.forEach { w ->
                        val movable = w.id !in state.done && w.week >= currentWeek && Moves.choices(p, w).size > 1
                        SessionRow(p, w, w.id in state.done, ran(w), w.epochDay == today, onLongClick = { moving = w.id }.takeIf { movable }) { open(w.id) }
                    }
                }
            }
        }
    }
    moving?.let { id -> p.find(id)?.let { w -> MoveDialog(p, w, state.done) { moving = null } } }
}

/** Today: what to run and how it's built up, with one button to start. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TodayCard(p: Plan, today: Long, done: Set<String>, run: RunRecord?, openSession: (String) -> Unit, startRun: (String?) -> Unit, buildWorkout: () -> Unit) {
    val w = p.on(today)
    // on a planned day, starting asks: today's session, or one you build yourself?
    var choosing by remember { mutableStateOf(false) }
    if (choosing && w != null) {
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text("Start a workout") },
            text = {
                Text(
                    "Your plan has a ${w.type.label.lowercase()} today: ${Fmt.summary(w)}. Do that, or build your own?",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = { TextButton(onClick = { choosing = false; startRun(w.id) }) { Text("Planned workout") } },
            dismissButton = { TextButton(onClick = { choosing = false; buildWorkout() }) { Text("Build my own") } },
        )
    }
    Card {
        if (w == null) {
            Text("Rest day", style = MaterialTheme.typography.displaySmall)
            val next = p.workouts.filter { it.epochDay > today && it.id !in done }.minByOrNull { it.epochDay }
            if (next == null) {
                Text("No more sessions in this plan.", style = MaterialTheme.typography.bodyMedium, color = Palette.Slate)
            } else {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.Paper).clickable { openSession(next.id) }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Next, ${Ease.dayWord(next.epochDay, today).removePrefix("on ")}", style = MaterialTheme.typography.labelMedium, color = Palette.Slate)
                        Text(next.type.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(12.dp))
                    WorkoutShape(bars(next, p.paces), Modifier.width(120.dp), height = 36.dp)
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = buildWorkout, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f).height(52.dp)) {
                    Text("Build a workout", style = MaterialTheme.typography.labelLarge)
                }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { startRun(null) }) { Text("Free run") }
            }
            return@Card
        }
        val isDone = w.id in done
        val (km, min) = w.estimate(p.paces)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isDone) {
                    Box(Modifier.size(28.dp).clip(CircleShape).background(Palette.Good), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Check, contentDescription = "Done", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                }
                Text(run?.title ?: w.type.label, style = MaterialTheme.typography.displaySmall)
            }
            Row(Modifier.align(Alignment.CenterVertically), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                // beginner distances are guesses (no fitness to go on), so only the time shows
                if (run != null) Stat(Fmt.km(run.metres), "km") else if (!p.profile.beginner) Stat("%.1f".format(km), "km")
                if (run != null) Stat(Fmt.duration(run.sec), "")
                else if (min < 90) Stat("${min.roundToInt()}", "min")
                else Stat("${min.roundToInt() / 60}:${(min.roundToInt() % 60).toString().padStart(2, '0')}", "h")
            }
        }
        Spacer(Modifier.height(16.dp))
        if (run != null) WorkoutShape(bars(run.steps), height = 72.dp, corner = 4.dp) else LabelledShape(w, p.paces, height = 116.dp)
        val note = if (w.moved) movedNote(w) else w.note
        if (note.isNotEmpty() && run == null) {
            Spacer(Modifier.height(10.dp))
            Text(note, style = MaterialTheme.typography.bodySmall, color = Palette.Slate)
        }
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (isDone) {
                Button(onClick = { openSession(w.id) }, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f).height(52.dp)) {
                    Text(if (run != null) "View run" else "View session", style = MaterialTheme.typography.labelLarge)
                }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = buildWorkout) { Text("Run again") }
            } else {
                Button(onClick = { choosing = true }, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f).height(56.dp)) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Start workout", style = MaterialTheme.typography.labelLarge)
                }
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(Palette.Paper).clickable { openSession(w.id) },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Details", tint = Palette.Ink) }
            }
        }
    }
}

/** The race and the time to aim for; opens the race day plan. */
@Composable
private fun RaceCard(p: Plan, race: Workout, open: () -> Unit) {
    Spacer(Modifier.height(14.dp))
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surface).clickable(onClick = open)
            .padding(start = 18.dp, end = 10.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RaceFlag(Modifier.size(width = 34.dp, height = 42.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(p.profile.goal.label.let { if (it.endsWith("K")) "$it race" else it }, style = MaterialTheme.typography.titleMedium)
            Text(java.time.LocalDate.ofEpochDay(race.epochDay).format(shortDate), style = MaterialTheme.typography.bodySmall, color = Palette.Slate)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(Fmt.duration(p.raceTargetSec), style = MaterialTheme.typography.headlineMedium, color = Palette.Signal)
            Text("target", style = MaterialTheme.typography.labelMedium, color = Palette.Slate)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Race day plan", tint = Palette.Slate)
    }
}

/**
 * The whole plan as a stack per week: a block per session, coloured by the kind of running and
 * faded until it's done. Tapping a week shows its sessions underneath.
 */
@Composable
private fun WeeksCard(p: Plan, done: Set<String>, current: Int, week: Int, pick: (Int) -> Unit, sessions: @Composable () -> Unit) {
    val weeks = remember(p, done) { PlanView.weeks(p, done) }
    val shown = weeks.firstOrNull { it.week == week } ?: return
    val phase = p.workouts.first { it.week == week }.phase
    Card(padding = PaddingValues(top = 14.dp, bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Week $week of ${p.weeks}", style = MaterialTheme.typography.headlineSmall)
                val total = if (p.profile.beginner) Fmt.estimate(shown.total * 60) else "${shown.total.roundToInt()} km"
                Text("$total, ${phase.label.lowercase()}", style = MaterialTheme.typography.titleSmall, color = Palette.Slate)
            }
            IconButton(onClick = { pick(week - 1) }, enabled = weeks.any { it.week == week - 1 }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Week before")
            }
            IconButton(onClick = { pick(week + 1) }, enabled = weeks.any { it.week == week + 1 }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Week after")
            }
        }
        Spacer(Modifier.height(10.dp))
        val most = weeks.maxOf { it.total }.coerceAtLeast(1.0)
        val roomy = weeks.size <= 5
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.Bottom) {
            weeks.forEach { c ->
                val on = c.week == week
                val desc = "Week ${c.week}, ${c.blocks.count { it.done }} of ${c.blocks.size} sessions done"
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(if (roomy) 14.dp else 8.dp)).background(if (on) Palette.BlueSoft else Color.Transparent)
                        .clickable { pick(c.week) }.padding(horizontal = if (roomy) 6.dp else 2.dp, vertical = 6.dp)
                        .semantics(mergeDescendants = true) { contentDescription = desc; selected = on },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.fillMaxWidth().height(if (c.race) 24.dp else 0.dp), contentAlignment = Alignment.Center) {
                        if (c.race) Icon(Icons.Filled.Flag, contentDescription = null, tint = Palette.Signal, modifier = Modifier.size(if (roomy) 20.dp else 16.dp))
                    }
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(if (roomy) 8.dp else 5.dp)),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        // the week's first session at the bottom
                        c.blocks.reversed().forEach { b ->
                            val colour = Palette.zone(b.zone)
                            Box(Modifier.fillMaxWidth().height((100 * b.amount / most).dp.coerceAtLeast(3.dp)).background(if (b.done) colour else colour.copy(alpha = 0.35f).compositeOver(Color.White)))
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when {
                            !roomy -> "${c.week}"
                            c.week == current -> "This week"
                            c.race -> "Race"
                            else -> "Week ${c.week}"
                        },
                        style = MaterialTheme.typography.labelMedium, color = if (c.week == current) Palette.Ink else Palette.Slate,
                        fontWeight = if (c.week == current) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false,
                        fontSize = with(LocalDensity.current) { 13.dp.toSp() },   // the columns don't get wider with bigger text
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        sessions()
    }
}

/** Shown once the plan is finished: on to the next one, with easy weeks first if wanted. */
@Composable
private fun NextPlanCard(beginner: Boolean, newPlan: () -> Unit) {
    Card {
        Text("Plan complete, well done", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(4.dp))
        Text(
            if (beginner) "Ready for what's next? Set up a new plan, such as training for a 5K race."
            else "Ready for what's next? Set up a new plan. You can start it with an easy week or two to recover.",
            style = MaterialTheme.typography.bodyMedium, color = Palette.Slate,
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = newPlan, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text("Start a new plan")
        }
    }
}

/** "Ran 4.51 km in 32:22". */
private fun ranNote(r: RunRecord) = "Ran ${Fmt.km(r.metres)} km in ${Fmt.duration(r.sec)}"

@Composable
private fun Stat(value: String, unit: String) {
    Row {
        Text(value, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.alignByBaseline())
        if (unit.isNotEmpty()) {
            Spacer(Modifier.width(4.dp))
            Text(unit, style = MaterialTheme.typography.titleSmall, color = Palette.Slate, modifier = Modifier.alignByBaseline())
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionRow(p: Plan, w: Workout, done: Boolean, run: RunRecord?, isToday: Boolean, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = Palette.Soft)
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(onLongClickLabel = "Move to another day", onLongClick = onLongClick, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(34.dp)) {
            Text(java.time.LocalDate.ofEpochDay(w.epochDay).format(dow), style = MaterialTheme.typography.labelSmall, color = if (isToday) Palette.Signal else Palette.Slate)
            Text("${w.date.dayOfMonth}", style = MaterialTheme.typography.headlineSmall, color = if (isToday) Palette.Signal else Palette.Ink)
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(run?.title ?: w.type.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(run?.let { ranNote(it) } ?: Fmt.summary(w), style = MaterialTheme.typography.bodySmall, color = Palette.Slate, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (w.moved) Text(movedNote(w), style = MaterialTheme.typography.labelSmall, color = Palette.Slate, maxLines = 1)
        }
        if (done) {
            Box(Modifier.size(24.dp).clip(CircleShape).background(Palette.Good), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Check, contentDescription = "Done", tint = Color.White, modifier = Modifier.size(16.dp))
            }
        } else {
            Column(Modifier.width(72.dp), horizontalAlignment = Alignment.End) {
                WorkoutShape(bars(w, p.paces), height = 22.dp, gap = 1.dp)
                Spacer(Modifier.height(4.dp))
                Text(Fmt.estimate(w.estimate(p.paces).second * 60), style = MaterialTheme.typography.labelMedium, color = Palette.Slate)
            }
        }
    }
}
