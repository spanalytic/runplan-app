package dev.runplan.app.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.runplan.app.RunPlanApp
import dev.runplan.app.data.Exports
import dev.runplan.app.data.RunRecord
import dev.runplan.app.ui.components.ColumnChart
import dev.runplan.app.ui.components.LineChart
import dev.runplan.app.ui.components.WorkoutShape
import dev.runplan.app.ui.components.bars
import dev.runplan.app.ui.components.rememberToday
import dev.runplan.app.ui.theme.Palette
import dev.runplan.core.Analytics
import dev.runplan.core.Distance
import dev.runplan.core.Effort
import dev.runplan.core.Fmt
import dev.runplan.core.PaceVerdict
import dev.runplan.core.Phase
import dev.runplan.core.Plan
import dev.runplan.core.Progress
import dev.runplan.core.RunStat
import dev.runplan.core.RunSummary
import dev.runplan.core.Vdot
import dev.runplan.core.WeekChip
import dev.runplan.core.Workout
import dev.runplan.core.Zone
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.UK)
private val shortDay = DateTimeFormatter.ofPattern("d/M", Locale.UK)
private val monthName = DateTimeFormatter.ofPattern("MMM", Locale.UK)
private val weekDay = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)

/** Colours of the dark plan card. */
private val HeroInk = Palette.Ink
private val HeroPanel = Color(0xFF222F42)
private val HeroTrack = Color(0xFF2C3A4E)
private val HeroMuted = Color(0xFFAEB8C6)
private val HeroRing = Color(0xFF6E93FF)

/** Light fills behind chips and empty blocks. */
private val Soft = Color(0xFFE6EAEF)
private val GoodSoft = Color(0xFFE3F3EC)
private val GoodText = Color(0xFF1F6B4E)
private val WarnSoft = Color(0xFFFBEBD0)
private val WarnText = Color(0xFF8A5A00)
private val BlueSoft = Color(0xFFE8EEFF)
private val BlueText = Color(0xFF1A3FB8)

/** Effort label -> the Distance used for plan paces. 1 km is too short to predict race times from. */
private val effortDistance = mapOf(
    "1 mile" to Distance.MILE, "5K" to Distance.K5, "10K" to Distance.K10,
    "Half" to Distance.HALF, "Marathon" to Distance.MARATHON,
)

private data class Dated(val effort: Effort, val run: RunRecord)

@Composable
fun ProgressTab(modifier: Modifier, openRun: (String) -> Unit, newPlan: () -> Unit) {
    val ctx = LocalContext.current
    val state by RunPlanApp.store.state.collectAsStateWithLifecycle()
    val plan by RunPlanApp.store.plan.collectAsStateWithLifecycle()
    val today = rememberToday()
    val runs = state.runs

    val beginner = plan?.profile?.beginner == true
    val summaries = remember(runs) { runs.map { RunSummary(it.epochDay, it.metres, it.sec, it.workoutId, it.steps) } }

    Column(modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(20.dp))
        Text("Progress", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(horizontal = 4.dp))
        plan?.let { PlanCard(it, state.done, summaries, today, newPlan) }
        if (runs.isEmpty()) {
            Spacer(Modifier.height(24.dp))
            Text(
                if (beginner) "Your weekly time, streak and milestones appear here once you've saved a run."
                else "Your fitness, weekly distance and best efforts appear here once you've saved a run.",
                style = MaterialTheme.typography.bodyLarge, color = Palette.Slate, modifier = Modifier.padding(horizontal = 4.dp),
            )
            return@Column
        }

        if (beginner) BeginnerTotals(summaries, today) else Totals(runs, today)
        WeekCard(plan, state.done, summaries, today)
        Streak(plan, state.done, summaries, today)
        Milestones(plan, state.done, summaries)
        if (beginner) {
            Volume(runs, plan, today, time = true)
        } else {
            Fitness(runs, plan, today)
            plan?.let { PaceCheckSection(it, summaries, today) }
            EasyTrend(summaries, today)
            Volume(runs, plan, today, time = false)
            Records(runs, openRun)
        }

        Spacer(Modifier.height(20.dp))
        Row {
            TextButton(onClick = { Exports.weeklyCsv(ctx, runs, plan) }) { Text("Export weekly CSV") }
            if (!beginner) TextButton(onClick = { Exports.effortsCsv(ctx, runs) }) { Text("Export best efforts CSV") }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Card(background: Color = MaterialTheme.colorScheme.surface, content: @Composable ColumnScope.() -> Unit) {
    Spacer(Modifier.height(14.dp))
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(background).padding(18.dp),
        content = content,
    )
}

/** A card's title, with an optional chip or value on the right. */
@Composable
private fun CardTitle(title: String, right: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
        right()
    }
}

/** A rounded bar filled to [fraction]. */
@Composable
private fun Bar(fraction: Float, track: Color = Soft, fill: Color = Palette.Signal, height: Dp = 10.dp) {
    Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(height / 2)).background(track)) {
        if (fraction > 0f) Box(Modifier.fillMaxWidth(fraction.coerceIn(0.03f, 1f)).height(height).clip(RoundedCornerShape(height / 2)).background(fill))
    }
}

/** A short label in a pill: green with a tick when good, amber when it needs a look, blue otherwise. */
@Composable
private fun Chip(text: String, good: Boolean?) {
    val (bg, fg, dot) = when (good) {
        true -> Triple(GoodSoft, GoodText, Palette.Good)
        false -> Triple(WarnSoft, WarnText, Palette.Amber)
        null -> Triple(BlueSoft, BlueText, Palette.Signal)
    }
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(bg).padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (good != null) {
            Box(Modifier.size(16.dp).clip(CircleShape).background(dot), contentAlignment = Alignment.Center) {
                Icon(if (good) Icons.Filled.Check else Icons.Filled.PriorityHigh, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
            }
            Spacer(Modifier.width(6.dp))
        } else {
            Spacer(Modifier.width(4.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = fg)
    }
}

private fun daysWord(n: Long) = if (n == 1L) "day" else "days"

/** The most intense zone in a session, for its colour. */
private fun keyZone(w: Workout): Zone? = w.flatSteps().map { it.shapeZone }.maxByOrNull { Palette.height(it) }

/** A ring filled to [fraction], with words in the middle. */
@Composable
private fun Ring(fraction: Float, big: String, small: String, size: Dp = 112.dp) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 10.dp.toPx()
            val inset = w / 2
            val arc = Size(this.size.width - w, this.size.height - w)
            drawArc(HeroTrack, 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(w))
            if (fraction > 0f) drawArc(HeroRing, -90f, 360f * fraction.coerceIn(0.02f, 1f), false, Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(big, style = MaterialTheme.typography.displaySmall, color = Color.White)
            Text(small, style = MaterialTheme.typography.labelMedium, color = HeroMuted)
        }
    }
}

@Composable
private fun PlanCard(plan: Plan, done: Set<String>, runs: List<RunSummary>, today: Long, newPlan: () -> Unit) {
    val s = remember(plan, done, today) { Progress.planStatus(plan, done, today) }
    val beginner = plan.profile.beginner
    val recovery = s.week == 0 && plan.workouts.firstOrNull()?.phase == Phase.RECOVER
    Card(HeroInk) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            when {
                s.finished -> Ring(1f, "✓", "plan done")
                s.week == 0 -> Ring(0f, "${s.weeks}", "weeks")
                else -> Ring(if (s.total == 0) 0f else s.done.toFloat() / s.total, "${s.week}", "week of ${s.weeks}")
            }
            Spacer(Modifier.width(18.dp))
            Column {
                val left = s.daysLeft
                val (big, label) = when {
                    s.finished -> "Done" to "Plan finished"
                    recovery -> (if (s.startsIn <= 1) "Tomorrow" else "${s.startsIn}") to
                        (if (s.startsIn <= 1) "easy runs start" else "${daysWord(s.startsIn)} of rest, then easy runs")
                    s.week == 0 -> (if (s.startsIn <= 1) "Tomorrow" else "${s.startsIn}") to
                        (if (s.startsIn <= 1) "your plan starts" else "${daysWord(s.startsIn)} until your plan starts")
                    left == 0L -> "Today" to if (beginner) "is your last day" else "is race day"
                    else -> "$left" to if (beginner) "${daysWord(left)} to go" else "${daysWord(left)} to race day"
                }
                Text(big, style = MaterialTheme.typography.displayMedium, color = Color.White)
                Text(label, style = MaterialTheme.typography.bodyMedium, color = HeroMuted)
                if (s.total > 0) {
                    Spacer(Modifier.height(8.dp))
                    Text("${s.done} of ${s.total} sessions done", style = MaterialTheme.typography.bodyMedium, color = HeroMuted)
                }
            }
        }
        if (!s.finished) {
            Spacer(Modifier.height(18.dp))
            WeekDots(plan, done, runs, today)
        }
        if (beginner) {
            val best = remember(runs) { Progress.longestNonStop(runs)?.first ?: 0.0 }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth()) {
                Text("Longest run without stopping", style = MaterialTheme.typography.titleSmall, color = Color.White, modifier = Modifier.weight(1f))
                Text("${(best / 60).roundToInt()} of 30 min", style = MaterialTheme.typography.titleSmall, color = HeroMuted)
            }
            Spacer(Modifier.height(8.dp))
            Bar((best / 1800).toFloat(), track = HeroTrack, fill = HeroRing)
        }
        if (s.finished) {
            Spacer(Modifier.height(18.dp))
            Button(onClick = newPlan, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Text("Start a new plan")
            }
        }
        Progress.nextSession(plan, done, today)?.let { w -> NextSession(plan, w, today) }
    }
}

/** Monday to Sunday of this week: a dot per day, coloured by session, ticked when done. */
@Composable
private fun WeekDots(plan: Plan, done: Set<String>, runs: List<RunSummary>, today: Long) {
    val monday = Analytics.mondayOf(today)
    val runDays = remember(runs) { runs.map { it.epochDay }.toSet() }
    Row(Modifier.fillMaxWidth()) {
        listOf("M", "T", "W", "T", "F", "S", "S").forEachIndexed { i, letter ->
            val day = monday + i
            val w = plan.workouts.firstOrNull { it.epochDay == day }
            val isToday = day == today
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    letter, style = MaterialTheme.typography.labelLarge,
                    color = if (isToday) Color.White else HeroMuted,
                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                )
                Spacer(Modifier.height(6.dp))
                val ran = day in runDays
                val desc = when {
                    w != null && w.id in done -> "${w.type.label}, done"
                    w != null -> w.type.label
                    ran -> "Run"
                    else -> "Rest"
                }
                Box(
                    Modifier.size(34.dp).semantics { contentDescription = desc },
                    contentAlignment = Alignment.Center,
                ) {
                    val c = if (w != null) Palette.zone(keyZone(w)) else Color.Transparent
                    when {
                        w != null && w.id in done -> Box(Modifier.fillMaxSize().clip(CircleShape).background(c), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                        w != null -> Box(Modifier.fillMaxSize().border(3.dp, if (day < today) c.copy(alpha = 0.4f) else c, CircleShape))
                        ran -> Box(Modifier.fillMaxSize().clip(CircleShape).background(Palette.Slate), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                        isToday -> Box(Modifier.fillMaxSize().border(2.dp, Color.White, CircleShape))
                        else -> Box(Modifier.size(6.dp).clip(CircleShape).background(HeroTrack))
                    }
                }
            }
        }
    }
}

@Composable
private fun NextSession(plan: Plan, w: Workout, today: Long) {
    val whenText = if (w.epochDay == today) "Today" else if (w.epochDay == today + 1) "Tomorrow" else w.date.format(weekDay)
    val (km, min) = remember(w, plan) { w.estimate(plan.paces) }
    val shape = remember(w, plan) { bars(w, plan.paces) }
    Spacer(Modifier.height(16.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(HeroPanel).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$whenText, ${w.type.label.lowercase()}", style = MaterialTheme.typography.titleMedium, color = Color.White,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (plan.profile.beginner) "${min.roundToInt()} min" else "%.1f km · %d min".format(km, min.roundToInt()),
                style = MaterialTheme.typography.bodyMedium, color = HeroMuted,
            )
        }
        Spacer(Modifier.height(10.dp))
        WorkoutShape(shape, height = 40.dp)
    }
}

/** Big numbers in white tiles. */
@Composable
private fun Tiles(vararg tiles: Pair<String, String>) {
    Spacer(Modifier.height(14.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        tiles.forEach { (value, label) ->
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 12.dp, vertical = 14.dp),
            ) {
                Text(value, style = MaterialTheme.typography.displaySmall, maxLines = 1)
                Text(label, style = MaterialTheme.typography.labelMedium, color = Palette.Slate)
            }
        }
    }
}

@Composable
private fun Totals(runs: List<RunRecord>, today: Long) {
    val monday = Analytics.mondayOf(today)
    val yearStart = LocalDate.ofEpochDay(today).withDayOfYear(1).toEpochDay()
    Tiles(
        "%.1f".format(runs.filter { it.epochDay >= monday }.sumOf { it.metres } / 1000) to "km this week",
        "%.0f".format(runs.filter { it.epochDay >= yearStart }.sumOf { it.metres } / 1000) to "km this year",
        "${runs.size}" to if (runs.size == 1) "run" else "runs",
    )
}

@Composable
private fun BeginnerTotals(runs: List<RunSummary>, today: Long) {
    val monday = Analytics.mondayOf(today)
    Tiles(
        "${(runs.filter { it.epochDay >= monday }.sumOf { it.sec } / 60).roundToInt()}" to "minutes this week",
        "${runs.size}" to if (runs.size == 1) "run" else "runs",
    )
}

/** This week (or last week) as a bar per day, with short chips in place of sentences. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeekCard(plan: Plan?, done: Set<String>, runs: List<RunSummary>, today: Long) {
    val s = remember(plan, done, runs, today) { Progress.weekSummary(plan, done, runs, today) } ?: return
    val beginner = plan?.profile?.beginner == true
    // sessions still to come this week show as dashed outlines at their planned size
    val planned = remember(plan, done, s, today) {
        (0 until 7).map { d ->
            val day = s.startEpochDay + d
            plan?.let { pl ->
                if (!s.current || day < today || s.days[d] > 0.0) null
                else pl.workouts.firstOrNull { it.epochDay == day && it.id !in done }
                    ?.estimate(pl.paces)?.let { if (beginner) it.second else it.first }
            }
        }
    }
    val top = (s.days + planned.map { it ?: 0.0 }).max().coerceAtLeast(1.0)
    Card {
        CardTitle(if (s.current) "This week" else "Last week") {
            Text(
                if (beginner) "${s.total.roundToInt()} min" else "%.1f km".format(s.total),
                style = MaterialTheme.typography.headlineSmall,
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth().height(110.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (d in 0 until 7) {
                val v = s.days[d]
                val p = planned[d]
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                    if (v > 0) Text(
                        if (beginner) "${v.roundToInt()}" else "%.1f".format(v),
                        style = MaterialTheme.typography.labelMedium, maxLines = 1,
                    )
                    Spacer(Modifier.height(4.dp))
                    val frac = ((if (v > 0) v else p ?: 0.0) / top).toFloat()
                    val h = (80 * frac).coerceAtLeast(4f).dp
                    when {
                        v > 0 -> Box(Modifier.fillMaxWidth().height(h).clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 2.dp, bottomEnd = 2.dp)).background(Palette.Signal))
                        p != null -> Canvas(Modifier.fillMaxWidth().height(h)) {
                            val sw = 2.dp.toPx()
                            drawRoundRect(
                                Color(0xFFAEB8C6), Offset(sw / 2, sw / 2), Size(size.width - sw, size.height - sw), CornerRadius(6.dp.toPx()),
                                style = Stroke(sw, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
                            )
                        }
                        else -> Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Soft))
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("M", "T", "W", "T", "F", "S", "S").forEachIndexed { d, l ->
                val isToday = s.current && s.startEpochDay + d == today
                Text(
                    l, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
                    color = if (isToday) Palette.Ink else Palette.Slate, fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
        if (s.chips.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                s.chips.forEach { c: WeekChip -> Chip(c.text, c.good) }
            }
        }
    }
}

@Composable
private fun Streak(plan: Plan?, done: Set<String>, runs: List<RunSummary>, today: Long) {
    val runDays = remember(runs) { runs.map { it.epochDay } }
    val weeks = remember(plan, done, runDays, today) { Progress.streak(plan, done, runDays, today) }
    val pic = remember(plan, done, runDays, today) { Progress.streakWeeks(plan, done, runDays, today, 12) }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.LocalFireDepartment, contentDescription = null,
                tint = if (weeks > 0) Palette.Amber else Soft, modifier = Modifier.size(52.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column {
                Text(if (weeks == 1) "1 week" else "$weeks weeks", style = MaterialTheme.typography.displaySmall)
                Text(
                    when {
                        weeks == 0 && plan != null -> "Finish this week's sessions to start a streak"
                        weeks == 0 -> "Run this week to start a streak"
                        plan != null -> "in a row with every session done"
                        else -> "in a row with a run"
                    },
                    style = MaterialTheme.typography.bodyMedium, color = Palette.Slate,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.fillMaxWidth().semantics { contentDescription = "Last 12 weeks: ${pic.count { it == true }} counted" },
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            pic.forEach { ok ->
                val m = Modifier.weight(1f).height(22.dp)
                when (ok) {
                    true -> Box(m.clip(RoundedCornerShape(5.dp)).background(Palette.Amber))
                    false -> Box(m.clip(RoundedCornerShape(5.dp)).background(Soft))
                    null -> Canvas(m) {
                        val sw = 2.dp.toPx()
                        drawRoundRect(
                            Palette.Amber, Offset(sw / 2, sw / 2), Size(size.width - sw, size.height - sw), CornerRadius(5.dp.toPx()),
                            style = Stroke(sw, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            Text("12 weeks ago", style = MaterialTheme.typography.labelMedium, color = Palette.Slate, modifier = Modifier.weight(1f))
            Text("This week", style = MaterialTheme.typography.labelMedium, color = Palette.Slate)
        }
    }
}

private val medalColours = listOf(Palette.Signal, Palette.Good, Palette.zone(Zone.T), Palette.zone(Zone.R))

@Composable
private fun Milestones(plan: Plan?, done: Set<String>, runs: List<RunSummary>) {
    val past = RunPlanApp.store.state.collectAsStateWithLifecycle().value.pastMilestones
    val reached = remember(plan, done, runs, past) { Progress.milestones(runs, plan, done, past) }
    val next = remember(plan, runs) { Progress.nextMilestoneProgress(runs, plan) }
    if (reached.isEmpty() && next == null) return
    Card {
        CardTitle("Milestones")
        if (reached.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val latest = reached.takeLast(4).reversed()
                latest.forEachIndexed { i, m ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        val badge = Progress.badge(m)
                        Box(Modifier.size(60.dp).clip(CircleShape).background(medalColours[i % medalColours.size]), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(50.dp).border(2.dp, Color.White.copy(alpha = 0.35f), CircleShape))
                            Text(
                                badge, color = Color.White, style = MaterialTheme.typography.headlineSmall,
                                fontSize = if (badge.length >= 3) 20.sp else 24.sp,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(m.title, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 3)
                        Text(LocalDate.ofEpochDay(m.epochDay).format(dayMonth), style = MaterialTheme.typography.labelSmall, color = Palette.Slate)
                    }
                }
                repeat(4 - latest.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (next != null) {
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth()) {
                Text("Next: ${next.title}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(next.have, style = MaterialTheme.typography.titleSmall, color = Palette.Slate)
            }
            Spacer(Modifier.height(8.dp))
            Bar(next.fraction.toFloat())
        }
    }
}

/** Slower, on target or quicker than the plan, with a marker where the runner is. */
@Composable
private fun PaceGauge(ratio: Double) {
    // ratio is achieved pace over target: below 1 is quicker, drawn to the right
    val pos = (0.5 + (1 - ratio) / 0.05 * 0.5).toFloat().coerceIn(0.04f, 0.96f)
    val ink = Palette.Ink
    Canvas(Modifier.fillMaxWidth().height(34.dp)) {
        val gap = 3.dp.toPx()
        val h = 14.dp.toPx()
        val y = size.height - h
        val third = (size.width - 2 * gap) / 3.4f
        val mid = third * 1.4f
        val r = CornerRadius(h / 2)
        drawRoundRect(Color(0xFFF3DDB0), Offset(0f, y), Size(third, h), r)
        drawRect(Palette.Good, Offset(third + gap, y), Size(mid, h))
        drawRoundRect(Color(0xFFC9D6FF), Offset(third + mid + 2 * gap, y), Size(third, h), r)
        val x = size.width * pos
        val t = Path().apply {
            moveTo(x - 9.dp.toPx(), 0f); lineTo(x + 9.dp.toPx(), 0f); lineTo(x, y - 2.dp.toPx()); close()
        }
        drawPath(t, ink)
    }
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth()) {
        Text("Slower", style = MaterialTheme.typography.labelMedium, color = Palette.Slate, modifier = Modifier.weight(1f))
        Text("On target", style = MaterialTheme.typography.labelMedium, color = Palette.Slate, modifier = Modifier.weight(1.4f), textAlign = TextAlign.Center)
        Text("Quicker", style = MaterialTheme.typography.labelMedium, color = Palette.Slate, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
    }
}

@Composable
private fun PaceCheckSection(plan: Plan, runs: List<RunSummary>, today: Long) {
    val profile = plan.profile
    val check = remember(runs, plan, today) { Progress.paceCheck(runs, profile, plan.paces, today) }
    val n = check.sessions
    Card {
        CardTitle("Pace check") {
            when (check.verdict) {
                PaceVerdict.NOT_ENOUGH -> {}
                PaceVerdict.ON_TARGET -> Chip("On target", true)
                PaceVerdict.AHEAD -> Chip("Quicker than planned", null)
                PaceVerdict.BEHIND -> Chip("Slower than planned", false)
            }
        }
        Spacer(Modifier.height(12.dp))
        if (check.verdict == PaceVerdict.NOT_ENOUGH) {
            Text(
                "After a couple of tempo or interval sessions, you'll see here whether your paces suit you.",
                style = MaterialTheme.typography.bodyMedium, color = Palette.Slate,
            )
            return@Card
        }
        PaceGauge(check.ratio)
        Spacer(Modifier.height(10.dp))
        Text("Your last $n tempo and interval sessions", style = MaterialTheme.typography.bodySmall, color = Palette.Slate)
        if (check.verdict == PaceVerdict.AHEAD || check.verdict == PaceVerdict.BEHIND) {
            val ahead = check.verdict == PaceVerdict.AHEAD
            val newSec = check.suggestedSec ?: return@Card
            val newPaces = remember(newSec, profile) { profile.copy(recentSec = newSec).paces }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Tempo now", style = MaterialTheme.typography.labelMedium, color = Palette.Slate)
                    Text(Fmt.pace(plan.paces.threshold), style = MaterialTheme.typography.headlineSmall)
                }
                Text("→", style = MaterialTheme.typography.headlineSmall, color = Palette.Slate)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Text("Would be", style = MaterialTheme.typography.labelMedium, color = Palette.Slate)
                    Text("${Fmt.pace(newPaces.threshold)}/km", style = MaterialTheme.typography.headlineSmall, color = Palette.Signal)
                }
            }
            if (!ahead) {
                Spacer(Modifier.height(6.dp))
                Text("Easing off a little makes these sessions work better, and they'll still build fitness.", style = MaterialTheme.typography.bodySmall, color = Palette.Slate)
            }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { RunPlanApp.store.setProfile(profile.copy(recentSec = newSec)) },
                shape = RoundedCornerShape(12.dp),
            ) { Text(if (ahead) "Make my paces quicker" else "Ease my paces") }
        }
    }
}

@Composable
private fun EasyTrend(runs: List<RunSummary>, today: Long) {
    val trend = remember(runs, today) { Progress.easyTrend(runs, today) }
    Card {
        CardTitle("Easy runs") {
            if (trend.size >= 3) {
                val diff = (trend.first().second - trend.last().second).roundToInt()
                when {
                    diff >= 3 -> Chip("$diff s/km quicker", true)
                    diff <= -3 -> Chip("${-diff} s/km slower", false)
                    else -> Chip("Steady", null)
                }
            }
        }
        if (trend.size < 2) {
            Spacer(Modifier.height(8.dp))
            Text("After a few weeks of easy runs from your plan, you'll see here whether your easy pace is getting quicker.", style = MaterialTheme.typography.bodyMedium, color = Palette.Slate)
            return@Card
        }
        Text("Average easy pace, week by week", style = MaterialTheme.typography.bodySmall, color = Palette.Slate)
        Spacer(Modifier.height(10.dp))
        val series = trend.map { (d, p) -> d.toDouble() to p }
        LineChart(
            data = series,
            height = 130.dp,
            colorAt = { Palette.Good },
            dots = true,
            invertY = true,
            minSpan = 60.0,   // at least 1 min/km top to bottom, so small changes look small
            yFormat = { Fmt.pace(it) },
            xFormat = { LocalDate.ofEpochDay(it.toLong()).format(dayMonth) },
            inspect = { i -> "Week of ${LocalDate.ofEpochDay(series[i].first.toLong()).format(dayMonth)}: ${Fmt.pace(series[i].second)}/km" },
        )
    }
}

/** Right now on the left, race day on the right, and how much quicker in between. */
@Composable
private fun NowToRaceDay(nowSec: Double, raceSec: Double) {
    val gain = nowSec - raceSec
    Spacer(Modifier.height(12.dp))
    if (gain >= 1) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Chip("${Fmt.duration(gain)} quicker", null) }
        Spacer(Modifier.height(6.dp))
    }
    Canvas(Modifier.fillMaxWidth().height(24.dp)) {
        val r = 12.dp.toPx()
        val cy = size.height / 2
        drawLine(
            Brush.horizontalGradient(listOf(Color(0xFFAEB8C6), Palette.Signal)),
            Offset(r, cy), Offset(size.width - r, cy), strokeWidth = 6.dp.toPx(), cap = StrokeCap.Round,
        )
        drawCircle(Color.White, r, Offset(r, cy))
        drawCircle(Color(0xFFAEB8C6), r - 2.dp.toPx(), Offset(r, cy), style = Stroke(4.dp.toPx()))
        drawCircle(Palette.Signal, r, Offset(size.width - r, cy))
    }
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(Fmt.duration(nowSec), style = MaterialTheme.typography.headlineSmall)
            Text("Right now", style = MaterialTheme.typography.labelMedium, color = Palette.Slate)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(Fmt.duration(raceSec), style = MaterialTheme.typography.headlineSmall, color = Palette.Signal)
            Text("Race day", style = MaterialTheme.typography.labelMedium, color = Palette.Slate)
        }
    }
}

@Composable
private fun Fitness(runs: List<RunRecord>, plan: Plan?, today: Long) {
    // fitness is tracked internally as VDOT but always shown as a predicted race time
    val goal = plan?.profile?.goal?.distance ?: Distance.K5
    val goalName = plan?.profile?.goal?.label?.lowercase()?.replace("5k", "5K")?.replace("10k", "10K") ?: "5K"
    fun predicted(v: Double) = Vdot.predictTime(v, goal.metres)

    val points = remember(runs) {
        runs.mapNotNull { r -> Analytics.fitness(r.efforts.orEmpty())?.let { Dated(it, r) } }.sortedBy { it.run.epochDay }
    }
    // training runs aren't all-out, so an early prediction reads slower than the runner really is
    val early = today - runs.minOf { it.epochDay } < 42
    val recent = if (early) null else points.filter { it.run.epochDay > today - 42 }.maxByOrNull { it.effort.vdot }
    // a beginner plan's paces are a placeholder, not something to compare with
    val planScore = plan?.takeIf { !it.profile.beginner }?.paces?.vdot
    // while a plan is under way, the headline is the time it should bring by race day
    val endSec = plan?.let { Progress.endOfPlanSec(it, recent?.effort?.vdot, today) }
    Card {
        if (plan != null && endSec != null) {
            val raceDay = LocalDate.ofEpochDay(plan.profile.raceEpochDay).format(weekDay)
            CardTitle("Your $goalName on race day")
            Row(verticalAlignment = Alignment.Bottom) {
                Text(Fmt.duration(endSec), style = MaterialTheme.typography.displayLarge, color = Palette.Signal)
                Spacer(Modifier.width(10.dp))
                Text(raceDay, style = MaterialTheme.typography.bodyMedium, color = Palette.Slate, modifier = Modifier.padding(bottom = 10.dp))
            }
            Text("If you keep following your plan", style = MaterialTheme.typography.bodySmall, color = Palette.Slate)
            if (recent != null) {
                NowToRaceDay(predicted(recent.effort.vdot), endSec)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Right now is from your ${recent.effort.label} in ${Fmt.duration(recent.effort.sec)} on ${LocalDate.ofEpochDay(recent.run.epochDay).format(dayMonth)}.",
                    style = MaterialTheme.typography.bodySmall, color = Palette.Slate,
                )
            } else {
                Spacer(Modifier.height(10.dp))
                Text(
                    if (early) "After 6 weeks of runs, your time right now from your own runs shows here too."
                    else "Run something hard over a mile or more, like a race, time trial or parkrun, and your time right now shows here too.",
                    style = MaterialTheme.typography.bodyMedium, color = Palette.Slate,
                )
            }
            if (endSec < plan.raceTargetSec - 1) {
                Spacer(Modifier.height(6.dp))
                Text("Race day is still paced for ${Fmt.duration(plan.raceTargetSec)}.", style = MaterialTheme.typography.bodySmall, color = Palette.Slate)
            }
        } else {
            CardTitle("Fitness")
            if (!early) Text("Your predicted $goalName time, from your best effort of a mile or more in the last 6 weeks", style = MaterialTheme.typography.bodySmall, color = Palette.Slate)
            Spacer(Modifier.height(8.dp))
            if (early) {
                planScore?.let { Text(Fmt.duration(predicted(it)), style = MaterialTheme.typography.displayLarge, color = Palette.Signal) }
                Text(
                    (if (planScore != null) "Your plan's training paces are set for this $goalName time. " else "") +
                        "After 6 weeks of runs, your predicted time from your own runs shows here.",
                    style = MaterialTheme.typography.bodyMedium, color = Palette.Slate,
                )
                return@Card
            }
            if (recent == null) {
                Text(
                    "Run something hard over a mile or more, like a race, time trial or parkrun, and your predicted race time shows here.",
                    style = MaterialTheme.typography.bodyMedium, color = Palette.Slate,
                )
            } else {
                Text(Fmt.duration(predicted(recent.effort.vdot)), style = MaterialTheme.typography.displayLarge, color = Palette.Signal)
                Text(
                    "From your ${recent.effort.label} in ${Fmt.duration(recent.effort.sec)} on ${LocalDate.ofEpochDay(recent.run.epochDay).format(dayMonth)}.",
                    style = MaterialTheme.typography.bodySmall, color = Palette.Slate,
                )
            }
        }
        if (recent != null) {
            val dist = effortDistance[recent.effort.label]
            val profile = plan?.profile
            if (planScore != null && profile != null && dist != null && recent.effort.vdot > planScore + 0.5) {
                Spacer(Modifier.height(14.dp))
                Text("You're running faster than your plan expects.", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { RunPlanApp.store.setProfile(profile.copy(recentDistance = dist, recentSec = recent.effort.sec)) },
                    shape = RoundedCornerShape(12.dp),
                ) { Text("Update my paces") }
            }
        }
        if (early) return@Card

        // rolling best, sampled weekly since the first estimate
        if (points.size >= 2) {
            val first = Analytics.mondayOf(points.first().run.epochDay)
            val days = generateSequence(first + 6) { it + 7 }.takeWhile { it <= today + 6 }.toList()
            val series = remember(points, today, goal) {
                Analytics.rollingBest(points.map { it.run.epochDay to it.effort.vdot }, days)
                    .map { (d, v) -> d.toDouble() to predicted(v) }
            }
            if (series.size >= 2) {
                Spacer(Modifier.height(18.dp))
                if (endSec != null) Text("Your time right now, week by week", style = MaterialTheme.typography.titleSmall)
                LineChart(
                    data = series,
                    height = 130.dp,
                    colorAt = { Palette.Signal },
                    dots = series.size <= 26,
                    invertY = true,
                    yTicks = listOf(10.0, 15.0, 30.0, 60.0, 120.0, 300.0, 600.0, 900.0, 1800.0),
                    yFormat = { Fmt.duration(it) },
                    xFormat = { LocalDate.ofEpochDay(it.toLong()).format(dayMonth) },
                    inspect = { i -> "Week to ${LocalDate.ofEpochDay(series[i].first.toLong()).format(dayMonth)}: ${Fmt.duration(series[i].second)}" },
                )
            }
        }
    }
}

/** Two pills to switch between weekly and monthly. */
@Composable
private fun Toggle(monthly: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.background).padding(3.dp)) {
        listOf(false to "Weekly", true to "Monthly").forEach { (m, label) ->
            val on = m == monthly
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(if (on) Palette.Ink else Color.Transparent)
                    .clickable { set(m) }.padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) Color.White else Palette.Slate)
            }
        }
    }
}

@Composable
private fun Volume(runs: List<RunRecord>, plan: Plan?, today: Long, time: Boolean) {
    var monthly by rememberSaveable { mutableStateOf(false) }
    // beginners see time, not km
    fun amount(p: dev.runplan.core.Period) = if (time) p.sec / 60 else p.metres / 1000
    fun amountText(p: dev.runplan.core.Period) = if (time) "${(p.sec / 60).roundToInt()} min" else "%.1f km".format(p.metres / 1000)
    val stats = remember(runs) { runs.map { RunStat(it.epochDay, it.metres, it.sec) } }
    Card {
        CardTitle(if (time) "Time" else "Distance") { Toggle(monthly) { monthly = it } }
        if (time) Text("Minutes of running and walking", style = MaterialTheme.typography.bodySmall, color = Palette.Slate)
        Spacer(Modifier.height(12.dp))
        if (!monthly) {
            val periods = remember(stats, today) { Analytics.weekly(stats, today, 12) }
            val planned = remember(plan, periods) {
                periods.map { p ->
                    plan?.let { pl ->
                        pl.workouts.filter { it.epochDay in p.startEpochDay until p.startEpochDay + 7 }
                            .takeIf { it.isNotEmpty() }?.sumOf { w -> w.estimate(pl.paces).let { if (time) it.second else it.first } }
                    }
                }
            }
            ColumnChart(
                values = periods.map { amount(it) },
                labels = periods.map { LocalDate.ofEpochDay(it.startEpochDay).format(shortDay) },
                planned = planned,
                yFormat = { "%.0f".format(it) },
                inspect = { i ->
                    val p = periods[i]
                    "Week of ${LocalDate.ofEpochDay(p.startEpochDay).format(dayMonth)}: ${amountText(p)}" +
                        (planned[i]?.let { " of %.0f${if (time) " min" else ""} planned".format(it) } ?: "") +
                        ", ${p.runs} ${if (p.runs == 1) "run" else "runs"}" + if (time) "" else ", ${Fmt.duration(p.sec)}"
                },
            )
        } else {
            val periods = remember(stats, today) { Analytics.monthly(stats, today, 12) }
            ColumnChart(
                values = periods.map { amount(it) },
                labels = periods.map { LocalDate.ofEpochDay(it.startEpochDay).format(monthName) },
                yFormat = { "%.0f".format(it) },
                inspect = { i ->
                    val p = periods[i]
                    "${LocalDate.ofEpochDay(p.startEpochDay).let { "${it.month.name.lowercase().replaceFirstChar(Char::uppercase)} ${it.year}" }}: " +
                        "${amountText(p)}, ${p.runs} ${if (p.runs == 1) "run" else "runs"}" + if (time) "" else ", ${Fmt.duration(p.sec)}"
                },
            )
        }
    }
}

/** Best efforts as tiles, two to a row; the most recent best stands out. */
@Composable
private fun Records(runs: List<RunRecord>, openRun: (String) -> Unit) {
    val bests = remember(runs) {
        runs.flatMap { r -> r.efforts.orEmpty().map { Dated(it, r) } }
            .groupBy { it.effort.label }
            .mapValues { (_, xs) -> xs.minWith(compareBy<Dated> { it.effort.sec }.thenBy { it.run.startMs }) }
    }
    if (bests.isEmpty()) return
    val list = Analytics.EFFORTS.mapNotNull { (label, _) -> bests[label] }
    val newest = list.maxByOrNull { it.run.startMs }
    Spacer(Modifier.height(22.dp))
    Text("Best efforts", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 4.dp))
    Text("Fastest stretch of each distance inside any run", style = MaterialTheme.typography.bodySmall, color = Palette.Slate, modifier = Modifier.padding(horizontal = 4.dp))
    list.chunked(2).forEach { pair ->
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            pair.forEach { d ->
                val hot = d === newest && list.size > 1
                val fg = if (hot) Color.White else Palette.Ink
                val sub = if (hot) Color.White.copy(alpha = 0.8f) else Palette.Slate
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                        .background(if (hot) Palette.Signal else MaterialTheme.colorScheme.surface)
                        .clickable { openRun(d.run.id) }.padding(14.dp),
                ) {
                    Text(d.effort.label, style = MaterialTheme.typography.titleSmall, color = sub)
                    Text(Fmt.duration(d.effort.sec), style = MaterialTheme.typography.displaySmall, color = fg, maxLines = 1)
                    Text(
                        "${Fmt.pace(d.effort.pace)}/km · ${LocalDate.ofEpochDay(d.run.epochDay).format(dayMonth)}",
                        style = MaterialTheme.typography.labelMedium, color = sub, maxLines = 1,
                    )
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}
