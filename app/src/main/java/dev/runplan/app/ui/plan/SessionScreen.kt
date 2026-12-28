package dev.runplan.app.ui.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.runplan.app.RunPlanApp
import dev.runplan.app.ui.components.WorkoutShape
import dev.runplan.app.ui.components.bars
import dev.runplan.app.ui.theme.Palette
import dev.runplan.core.Fmt
import dev.runplan.core.Moves
import dev.runplan.core.Paces
import dev.runplan.core.Repeat
import dev.runplan.core.SessionType
import dev.runplan.core.Single
import dev.runplan.core.Step
import dev.runplan.core.StepKind
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val date = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK)

@Composable
fun SessionScreen(id: String, onBack: () -> Unit, startRun: (String?) -> Unit) {
    val plan by RunPlanApp.store.plan.collectAsStateWithLifecycle()
    val state by RunPlanApp.store.state.collectAsStateWithLifecycle()
    val w = plan?.find(id)
    val p = plan?.paces
    var moving by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding()) {
        IconButton(onClick = onBack, modifier = Modifier.padding(4.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        if (w == null || p == null) {
            Text("This session is no longer in your plan.", Modifier.padding(24.dp))
            return@Column
        }
        val done = w.id in state.done
        val (km, min) = w.estimate(p)
        if (w.type == SessionType.RACE) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Column(Modifier.padding(horizontal = 4.dp)) {
                    Text(java.time.LocalDate.ofEpochDay(w.epochDay).format(date), style = MaterialTheme.typography.titleSmall, color = Palette.Slate)
                }
                RaceDay(plan!!, state.raceKit)
                Spacer(Modifier.height(20.dp))
            }
        } else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Text("${java.time.LocalDate.ofEpochDay(w.epochDay).format(date)}, week ${w.week}, ${w.phase.label.lowercase()}", style = MaterialTheme.typography.titleSmall, color = Palette.Slate)
            Text(w.type.label, style = MaterialTheme.typography.displayMedium)
            if (w.moved) Text(movedNote(w), style = MaterialTheme.typography.bodyMedium, color = Palette.Slate)
            if (!done && Moves.choices(plan!!, w).size > 1) {
                TextButton(onClick = { moving = true }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                    Text("Move to another day")
                }
            }
            if (w.note.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(w.note, style = MaterialTheme.typography.bodyMedium, color = Palette.Slate)
            }
            if (!done && w.id in state.eased) {
                TextButton(onClick = { RunPlanApp.store.undoEase(w.id) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                    Text("Put back the planned session")
                }
            }
            Spacer(Modifier.height(24.dp))
            WorkoutShape(bars(w, p), height = 96.dp)
            Spacer(Modifier.height(16.dp))
            Text(if (plan!!.profile.beginner) "Takes about ${Fmt.estimate(min * 60)}" else "Takes about ${Fmt.estimate(min * 60)}, %.1f km".format(km), style = MaterialTheme.typography.bodyMedium, color = Palette.Slate)
            Spacer(Modifier.height(24.dp))
            HorizontalDivider(color = Palette.Line)
            w.blocks.forEach { b ->
                when (b) {
                    is Single -> StepLine(b.step, p, indent = false)
                    is Repeat -> {
                        Text("Repeat ${b.times} times", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 14.dp, bottom = 2.dp))
                        b.steps.filter { it.kind != StepKind.READY }.forEach { StepLine(it, p, indent = true) }
                        HorizontalDivider(color = Palette.Line)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
        Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(
                onClick = { RunPlanApp.store.setDone(w.id, !done) },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.height(52.dp),
            ) { Text(if (done) "Mark not done" else "Mark done") }
            Button(
                onClick = { startRun(w.id) },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).height(52.dp),
            ) { Text("Start this workout") }
        }
    }
    val pl = plan
    if (moving && pl != null && w != null) MoveDialog(pl, w, state.done) { moving = false }
}

@Composable
private fun StepLine(s: Step, p: Paces, indent: Boolean) {
    Column {
        Row(
            Modifier.fillMaxWidth().padding(start = if (indent) 16.dp else 0.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(width = 6.dp, height = 36.dp).clip(RoundedCornerShape(3.dp)).background(Palette.zone(s.shapeZone)))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                val name = when (s.kind) {
                    StepKind.WARMUP -> if (s.walk) "Warm-up walk" else "Warm-up"
                    StepKind.COOLDOWN -> if (s.walk) "Cool-down walk" else "Cool-down"
                    StepKind.RECOVERY -> when {
                        s.walk -> "Walk"
                        !s.hill -> "Recovery jog"
                        s.isOpen && !indent -> "Jog to the hill"
                        s.isOpen -> "Jog back down"
                        else -> "Rest at the top"
                    }
                    StepKind.READY -> if (s.isOpen) "Wait for the start" else "Get ready"
                    StepKind.INTERVAL -> s.zone?.label ?: if (s.hill) "Uphill" else "Run"
                }
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        s.kind == StepKind.READY && s.isOpen -> "Tap Continue when the race starts"
                        s.hill && s.isOpen -> if (indent) "Tap Next at the bottom" else "Tap Next when you're there"
                        else -> Fmt.amount(s)
                    },
                    style = MaterialTheme.typography.bodySmall, color = Palette.Slate,
                )
            }
            val z = s.zone
            if (z != null) {
                val (f, sl) = p.target(z)
                Column(horizontalAlignment = Alignment.End) {
                    Text(Fmt.band(f, sl), style = MaterialTheme.typography.headlineSmall)
                    Text("per km", style = MaterialTheme.typography.labelSmall, color = Palette.Slate)
                }
            } else if (s.hill && s.kind == StepKind.INTERVAL) {
                Column(horizontalAlignment = Alignment.End) {
                    Text("Hard", style = MaterialTheme.typography.headlineSmall)
                    Text("effort", style = MaterialTheme.typography.labelSmall, color = Palette.Slate)
                }
            }
        }
        if (!indent) HorizontalDivider(color = Palette.Line)
    }
}
