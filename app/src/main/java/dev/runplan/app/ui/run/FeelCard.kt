package dev.runplan.app.ui.run

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.runplan.app.RunPlanApp
import dev.runplan.app.data.AppState
import dev.runplan.app.data.RunRecord
import dev.runplan.app.ui.components.Card
import dev.runplan.app.ui.components.CardTitle
import dev.runplan.app.ui.components.WorkoutShape
import dev.runplan.app.ui.components.bars
import dev.runplan.app.ui.theme.Palette
import dev.runplan.core.AfterRun
import dev.runplan.core.Ease
import dev.runplan.core.EaseOffer
import dev.runplan.core.Feel
import dev.runplan.core.Fmt
import dev.runplan.core.Paces
import dev.runplan.core.Plan
import dev.runplan.core.RunStep
import dev.runplan.core.Sore
import dev.runplan.core.Workout
import dev.runplan.core.Zone
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Days after a run that it still asks how it felt. */
private const val ASK_DAYS = 7
private val dayFmt = DateTimeFormatter.ofPattern("EEE", Locale.UK)

private fun colour(f: Feel) = when (f) {
    Feel.EASY -> Color(0xFF43A86F)
    Feel.STEADY -> Color(0xFF8DB04B)
    Feel.WORKING -> Color(0xFFD99A1C)
    Feel.HARD -> Color(0xFFE57A2C)
    Feel.ALL_OUT -> Color(0xFFD8452A)
}

/** A face for how a run felt, from a wide smile to a flat-out grimace. */
@Composable
private fun Face(f: Feel, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val s = this.size.width
        val ink = Color(0xFF16202E).copy(alpha = 0.85f)
        drawCircle(colour(f))
        val w = s * 0.075f
        // eyes: dots, or screwed shut when it was all out
        for (x in listOf(0.34f, 0.66f)) {
            if (f == Feel.ALL_OUT) {
                val out = if (x < 0.5f) -1 else 1
                drawLine(ink, Offset(s * (x + 0.07f * out), s * 0.33f), Offset(s * (x - 0.05f * out), s * 0.40f), w, StrokeCap.Round)
                drawLine(ink, Offset(s * (x + 0.07f * out), s * 0.47f), Offset(s * (x - 0.05f * out), s * 0.40f), w, StrokeCap.Round)
            } else {
                drawCircle(ink, s * 0.055f, Offset(s * x, s * 0.4f))
            }
        }
        fun mouth(top: Float, height: Float, smile: Boolean, width: Float = 0.38f) = drawArc(
            ink, if (smile) 0f else 180f, 180f, false, Offset(s * (0.5f - width / 2), s * top), Size(s * width, s * height), style = Stroke(w, cap = StrokeCap.Round),
        )
        when (f) {
            Feel.EASY -> mouth(0.42f, 0.36f, true, 0.44f)
            Feel.STEADY -> mouth(0.52f, 0.2f, true)
            Feel.WORKING -> drawLine(ink, Offset(s * 0.33f, s * 0.66f), Offset(s * 0.67f, s * 0.66f), w, StrokeCap.Round)
            Feel.HARD -> mouth(0.6f, 0.2f, false)
            Feel.ALL_OUT -> drawOval(ink, Offset(s * 0.39f, s * 0.58f), Size(s * 0.22f, s * 0.24f))
        }
    }
}

/**
 * "How did it feel?" on a recent run: five faces, anything sore, and an easier next session when
 * the answer calls for it. Nothing in the plan changes until they say so.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FeelCard(r: RunRecord, state: AppState, plan: Plan?, today: Long) {
    if (r.feel == null && today - r.epochDay > ASK_DAYS) return
    val store = RunPlanApp.store
    Card {
        CardTitle("How did it feel?")
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth()) {
            Feel.entries.forEach { f ->
                val on = r.feel == f
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (on) colour(f).copy(alpha = 0.18f) else Color.Transparent)
                        .selectable(on, role = Role.RadioButton) { store.setFeel(r.id, f) }.padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Face(f, 44.dp, Modifier.alpha(if (on || r.feel == null) 1f else 0.4f))
                    Spacer(Modifier.height(6.dp))
                    Text(
                        f.label, style = MaterialTheme.typography.labelMedium, color = if (on) Palette.Ink else Palette.Slate,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false,
                    )
                }
            }
        }
        if (r.feel != null) {
            Spacer(Modifier.height(16.dp))
            Text("Anything sore?", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Pick("Nothing", r.sore.isEmpty()) { store.setSore(r.id, emptySet()) }
                Sore.entries.forEach { s -> Pick(s.label, s in r.sore) { on -> store.setSore(r.id, if (on) r.sore + s else r.sore - s) } }
            }
            if (r.sore.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text("If it hurts when you run, skip it and rest.", style = MaterialTheme.typography.bodySmall, color = Palette.Slate)
            }
        }
        // the last few runs' faces, once there are some to compare
        val felt = remember(state.runs, r) { state.runs.filter { it.feel != null && it.startMs <= r.startMs }.sortedByDescending { it.startMs }.take(6).reversed() }
        if (r.feel != null && felt.size >= 3) {
            Spacer(Modifier.height(18.dp))
            Text("Your last ${felt.size} runs", style = MaterialTheme.typography.labelMedium, color = Palette.Slate)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = felt.joinToString { it.feel!!.label } }, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                felt.forEach {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Face(it.feel!!, 28.dp)
                        Spacer(Modifier.height(4.dp))
                        Text(LocalDate.ofEpochDay(it.epochDay).format(dayFmt), style = MaterialTheme.typography.labelSmall, color = Palette.Slate)
                    }
                }
            }
        }
    }
    if (plan != null && r.feel != null) EaseCard(r, state, plan, today)
}

@Composable
private fun Pick(text: String, on: Boolean, set: (Boolean) -> Unit) {
    Text(
        text, style = MaterialTheme.typography.titleSmall, color = if (on) Color.White else Palette.Ink,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Palette.Ink else Color.White)
            .border(1.5.dp, if (on) Palette.Ink else Palette.Line, RoundedCornerShape(50))
            .toggleable(on, role = Role.Checkbox, onValueChange = set).padding(horizontal = 16.dp, vertical = 9.dp),
    )
}

/** Offers an easier next session after a hard or sore run, and shows what it was changed to. */
@Composable
private fun EaseCard(r: RunRecord, state: AppState, plan: Plan, today: Long) {
    // only the latest run says how you are now
    if (plan.profile.beginner || state.runs.any { it.startMs > r.startMs }) return
    val next = remember(plan, state.done, r.epochDay, today) { Ease.next(plan, state.done, r.epochDay, today) } ?: return
    if (r.easeAnswered) {
        if (next.id in state.eased) Card(background = Palette.GoodSoft) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Changed", style = MaterialTheme.typography.titleMedium, color = Palette.GoodText)
                    Text(
                        "${Ease.dayWord(next.epochDay, today).replaceFirstChar { it.uppercase() }} is now an easy ${Fmt.km(next.estimate(plan.paces).first * 1000, 1)} km.",
                        style = MaterialTheme.typography.bodyMedium, color = Palette.GoodText,
                    )
                }
                TextButton(onClick = { RunPlanApp.store.undoEase(next.id) }) { Text("Undo") }
            }
        }
        return
    }
    val before = remember(state.runs, r) { state.runs.filter { it.startMs < r.startMs }.sortedByDescending { it.startMs }.map { it.feel } }
    val race = r.steps.any { it.zoneCode == Zone.G.code }
    val hard = AfterRun.hardParts(r.steps).isNotEmpty() || r.steps.any { it.zoneCode == RunStep.HILL_CODE }
    if (!Ease.needsEasing(r.feel, r.sore, race, hard, before)) return
    val offer = Ease.offer(plan, state.done, state.eased.keys, r.epochDay, today, r.feel, r.sore)
    if (offer != null) {
        Card {
            CardTitle("Go easier ${offer.day}?")
            Spacer(Modifier.height(14.dp))
            BeforeAndAfter(offer, plan.paces)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { RunPlanApp.store.declineEase(r.id) }, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f).height(52.dp)) {
                    Text("Keep my plan")
                }
                Button(onClick = { RunPlanApp.store.ease(r.id, offer.workout.id, offer.percent) }, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f).height(52.dp)) {
                    Text("Change it")
                }
            }
        }
    } else if (next.epochDay > r.epochDay + 2) {
        Card {
            Text("Your next run is ${Ease.dayWord(next.epochDay, today)}, so you have time to recover.", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun BeforeAndAfter(offer: EaseOffer, paces: Paces) {
    // both drawn to the same scale, so the easier one looks shorter
    val was = offer.workout.estimate(paces).second
    val share = (offer.easier.estimate(paces).second / was).toFloat().coerceIn(0.2f, 1f)
    @Composable
    fun Side(w: Workout, faded: Boolean, modifier: Modifier) {
        Column(modifier) {
            WorkoutShape(bars(w, paces), Modifier.fillMaxWidth(if (faded) 1f else share).alpha(if (faded) 0.45f else 1f), height = 52.dp, corner = 4.dp)
            Spacer(Modifier.height(8.dp))
            Text(w.type.label, style = MaterialTheme.typography.titleSmall, color = if (faded) Palette.Slate else Palette.Ink, maxLines = 2)
            Text("${Fmt.km(w.estimate(paces).first * 1000, 1)} km", style = MaterialTheme.typography.headlineSmall, color = if (faded) Palette.Slate else Palette.Ink)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Side(offer.workout, true, Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "becomes", tint = Palette.Slate, modifier = Modifier.padding(horizontal = 12.dp).size(22.dp))
        Side(offer.easier, false, Modifier.weight(1f))
    }
}
