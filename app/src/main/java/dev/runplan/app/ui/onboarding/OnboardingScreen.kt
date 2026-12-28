package dev.runplan.app.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.runplan.app.ui.components.rememberBackupRestorer
import dev.runplan.app.ui.theme.Palette
import dev.runplan.core.Distance
import dev.runplan.core.Fmt
import dev.runplan.core.Goal
import dev.runplan.core.Level
import dev.runplan.core.PlanBuilder
import dev.runplan.core.Profile
import dev.runplan.core.Recovery
import dev.runplan.core.StartRunning
import dev.runplan.core.Terrain
import dev.runplan.core.Vdot
import java.time.LocalDate
import kotlin.math.roundToInt

/** The questions, in order. Beginners skip everything about races and fitness. */
private enum class Page { LEVEL, RECOVER, FITNESS, GOAL, HILLS, RACE, DAYS, VOLUME }
private val RACE_PAGES = Page.entries.toList() - Page.RECOVER
/** After finishing a plan: the recovery question comes straight after the level. */
private val NEXT_PAGES = Page.entries.toList()
private val BEGINNER_PAGES = listOf(Page.LEVEL, Page.DAYS)
private const val DAY_MS = 86_400_000L
/** Recovery choice for a plan that starts on the next run day, with no easy weeks. */
private const val START_NOW = -1
private val DAY_LETTERS = listOf("M", "T", "W", "T", "F", "S", "S")
private val INPUT_DISTANCES = listOf(Distance.MILE, Distance.K3, Distance.K5, Distance.K10, Distance.HALF, Distance.MARATHON)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    existing: Profile?, onDone: (Profile) -> Unit, onCancel: (() -> Unit)?, template: Profile? = null, runKm: Double? = null,
    /** On a first set-up: offers to restore a backup instead, and is called once that's done. */
    onRestored: (() -> Unit)? = null,
) {
    val today = remember { LocalDate.now().toEpochDay() }
    var page by rememberSaveable { mutableIntStateOf(0) }

    // answers: from the plan being edited, or the last plan's when setting up the next one
    val source = existing ?: template
    var level by rememberSaveable { mutableStateOf(source?.level ?: Level.INTERMEDIATE) }
    val beginner = level == Level.BEGINNER
    // a beginner plan stores a placeholder fitness, which isn't theirs to see
    val known = source?.takeIf { !it.beginner }
    var distance by rememberSaveable { mutableStateOf(known?.recentDistance ?: Distance.K5) }
    val secs = known?.recentSec?.takeIf { it > 0 }?.roundToInt() ?: 0
    var hh by rememberSaveable { mutableStateOf(if (secs >= 3600) (secs / 3600).toString() else "") }
    var mm by rememberSaveable { mutableStateOf(if (secs > 0) ((secs % 3600) / 60).toString() else "") }
    var ss by rememberSaveable { mutableStateOf(if (secs > 0) (secs % 60).toString().padStart(2, '0') else "") }
    var goal by rememberSaveable { mutableStateOf(source?.goal ?: Goal.HALF) }
    var terrain by rememberSaveable { mutableStateOf(source?.terrain ?: Terrain.FLAT) }
    var hills by rememberSaveable { mutableStateOf(source?.hills ?: false) }
    var race by rememberSaveable { mutableStateOf(known?.raceEpochDay ?: (today + 7 * 12)) }
    var days by rememberSaveable { mutableStateOf(source?.days ?: listOf(1, 2, 4, 6)) }
    // easy weeks before the plan proper: offered when a plan follows another one
    // (START_NOW: no easy weeks, and the first session is on the next run day, not next Monday)
    var recovery by rememberSaveable { mutableIntStateOf(source?.recoveryWeeks ?: 0) }
    val askRecovery = !beginner && (template != null || (existing?.recoveryWeeks ?: 0) > 0)
    val recoveryWeeks = if (askRecovery) recovery.coerceAtLeast(0) else 0
    // a new plan starts from the last 4 weeks of runs when there are that many; an edited plan keeps its answer
    var km by rememberSaveable { mutableFloatStateOf((existing?.currentKm ?: runKm ?: known?.currentKm)?.toFloat() ?: 25f) }
    // switching plan type starts afresh from today; a plan after a finished one starts next Monday
    // unless it begins with recovery weeks or they chose to start right away
    val start = existing?.takeIf { it.beginner == beginner }?.startEpochDay?.let { if (beginner) it else it.coerceAtMost(race) }
        ?: if (template != null && askRecovery && recovery == START_NOW) template.startEpochDay
        else if (template != null) Recovery.nextPlanStart(today, recoveryWeeks) else today
    val pages = if (beginner) BEGINNER_PAGES else if (askRecovery) NEXT_PAGES else RACE_PAGES
    // the training itself starts after any recovery weeks
    val planStart = if (recoveryWeeks > 0) Recovery.planStart(start, recoveryWeeks) else start

    val timeSec = (hh.toIntOrNull() ?: 0) * 3600 + (mm.toIntOrNull() ?: 0) * 60 + (ss.toIntOrNull() ?: 0)
    val vdot = if (timeSec > 0) Vdot.vdot(distance.metres, timeSec.toDouble()) else Double.NaN
    val vdotOk = vdot.isFinite() && vdot in 20.0..85.0
    val weeks = PlanBuilder.weeksBetween(planStart, race)

    val valid = when (pages[page]) {
        Page.FITNESS -> vdotOk
        Page.RACE -> race >= planStart && weeks >= goal.minWeeks
        Page.DAYS -> if (beginner) days.size == StartRunning.PER_WEEK else days.size in 3..6
        else -> true
    }

    fun back() { if (page > 0) page-- else onCancel?.invoke() }
    BackHandler(enabled = page > 0) { back() }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().imePadding(),
    ) {
        // header: back + progress through the questions
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (page > 0 || onCancel != null) {
                IconButton(onClick = ::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            } else {
                Spacer(Modifier.size(48.dp))
            }
            Row(Modifier.weight(1f).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(pages.size) { i ->
                    Box(
                        Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp))
                            .background(if (i <= page) Palette.Ink else Palette.Line),
                    )
                }
            }
            Spacer(Modifier.size(48.dp))
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        ) {
            Spacer(Modifier.height(16.dp))
            when (pages[page]) {
                Page.LEVEL -> {
                    Question("How much running have you done?", "This decides the kind of plan you get.")
                    Level.entries.forEach { lv ->
                        val selected = lv == level
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .background(if (selected) Palette.Ink else Color.Transparent)
                                .clickable {
                                    level = lv
                                    // beginner plans run on exactly 3 days, ideally with rest between
                                    if (lv == Level.BEGINNER && days.size != StartRunning.PER_WEEK) days = listOf(1, 3, 5)
                                }
                                .padding(horizontal = 16.dp, vertical = 16.dp),
                        ) {
                            Text(lv.label, style = MaterialTheme.typography.headlineSmall, color = if (selected) Color.White else Palette.Ink)
                            Text(lv.help, style = MaterialTheme.typography.bodyMedium, color = if (selected) Color.White.copy(alpha = 0.8f) else Palette.Slate)
                        }
                        HorizontalDivider(color = Palette.Line)
                    }
                    if (beginner) {
                        Spacer(Modifier.height(24.dp))
                        Text(
                            "You'll get a 9-week plan of three sessions a week. It starts with short runs and walking breaks, " +
                                "and builds to running for 30 minutes without stopping. No race time needed.",
                            style = MaterialTheme.typography.bodyMedium, color = Palette.Slate,
                        )
                    }
                    if (onRestored != null) {
                        Spacer(Modifier.height(24.dp))
                        TextButton(onClick = rememberBackupRestorer(onRestored)) { Text("Used RunPlan before? Restore a backup") }
                    }
                }

                Page.RECOVER -> {
                    Question(
                        "Ease back in first?",
                        "A week or two of short, easy runs lets your legs recover before the next plan builds up again.",
                    )
                    val firstRun = template?.let { Recovery.firstRunDay(it.startEpochDay, days) }
                    listOfNotNull(
                        firstRun?.let { Triple(START_NOW, "Start right away", "First run on ${dayMonth(it)}") },
                        Triple(0, if (template != null) "Start next Monday" else "No easy weeks", if (template != null) "No easy weeks" else "Training starts next Monday"),
                        Triple(1, "One easy week", "Good after a 5K or 10K"),
                        Triple(2, "Two easy weeks", "Good after a half or full marathon"),
                    ).forEach { (n, title, help) ->
                        val selected = n == recovery
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .background(if (selected) Palette.Ink else Color.Transparent)
                                .clickable { recovery = n }
                                .padding(horizontal = 16.dp, vertical = 16.dp),
                        ) {
                            Text(title, style = MaterialTheme.typography.headlineSmall, color = if (selected) Color.White else Palette.Ink)
                            Text(help, style = MaterialTheme.typography.bodyMedium, color = if (selected) Color.White.copy(alpha = 0.8f) else Palette.Slate)
                        }
                        HorizontalDivider(color = Palette.Line)
                    }
                    Spacer(Modifier.height(24.dp))
                    Text(
                        if (recovery == START_NOW && firstRun != null) "The new plan starts this week, on your next run day: ${dayMonth(firstRun)}."
                        else (if (recovery > 0) "Rest for a couple of days, then easy runs on your usual days. " else "") +
                            "The new plan starts on Monday ${dayMonthYear(planStart)}.",
                        style = MaterialTheme.typography.bodyMedium, color = Palette.Slate,
                    )
                }

                Page.FITNESS -> {
                    Question("What's a recent race or all-out effort?", "Your training paces come from this. A parkrun or time trial from the last couple of months works best.")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        INPUT_DISTANCES.forEach { d ->
                            FilterChip(selected = d == distance, onClick = { distance = d }, label = { Text(d.label) })
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        TimeBox(hh, { hh = it.filter(Char::isDigit).take(2) }, "hours", Modifier.weight(1f))
                        TimeBox(mm, { mm = it.filter(Char::isDigit).take(2) }, "min", Modifier.weight(1f))
                        TimeBox(ss, { ss = it.filter(Char::isDigit).take(2) }, "sec", Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(28.dp))
                    if (vdotOk) {
                        Text("That predicts", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            listOf(Distance.K5, Distance.K10, Distance.HALF, Distance.MARATHON).forEach { d ->
                                Column {
                                    Text(Fmt.duration(Vdot.predictTime(vdot, d.metres)), style = MaterialTheme.typography.headlineSmall)
                                    Text(d.label, style = MaterialTheme.typography.labelSmall, color = Palette.Slate)
                                }
                            }
                        }
                    } else if (timeSec > 0) {
                        Text("That time looks off for a ${distance.label}. Check the hours, minutes and seconds.", color = MaterialTheme.colorScheme.error)
                    }
                }

                Page.GOAL -> {
                    Question("What are you training for?", "Predicted times are for your current fitness. The plan aims to improve on them.")
                    Goal.entries.forEach { g ->
                        val selected = g == goal
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .background(if (selected) Palette.Ink else Color.Transparent)
                                .clickable { goal = g }
                                .padding(horizontal = 16.dp, vertical = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(g.label, style = MaterialTheme.typography.headlineSmall, color = if (selected) Color.White else Palette.Ink, modifier = Modifier.weight(1f))
                            if (vdotOk) Text(
                                Fmt.duration(Vdot.predictTime(vdot, g.distance.metres)),
                                style = MaterialTheme.typography.titleMedium,
                                color = if (selected) Color.White.copy(alpha = 0.8f) else Palette.Slate,
                            )
                        }
                        HorizontalDivider(color = Palette.Line)
                    }
                }

                Page.HILLS -> {
                    Question("Is your race hilly?", "Hill sessions build strength for climbs, and help on any course.")
                    Terrain.entries.forEach { tr ->
                        val selected = tr == terrain
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .background(if (selected) Palette.Ink else Color.Transparent)
                                .clickable { terrain = tr; hills = tr != Terrain.FLAT }
                                .padding(horizontal = 16.dp, vertical = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(tr.label, style = MaterialTheme.typography.headlineSmall, color = if (selected) Color.White else Palette.Ink, modifier = Modifier.weight(1f))
                            Text(tr.help, style = MaterialTheme.typography.titleMedium, color = if (selected) Color.White.copy(alpha = 0.8f) else Palette.Slate)
                        }
                        HorizontalDivider(color = Palette.Line)
                    }
                    Spacer(Modifier.height(24.dp))
                    Row(Modifier.fillMaxWidth().clickable { hills = !hills }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Add hill sessions", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Hill sprints in place of some strides early on, then hill repeats in place of " +
                                    when (terrain) { Terrain.FLAT -> "one in four"; Terrain.ROLLING -> "one in three"; Terrain.HILLY -> "every other" } +
                                    " interval session" + if (terrain == Terrain.HILLY) "." else "s.",
                                style = MaterialTheme.typography.bodyMedium, color = Palette.Slate,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(checked = hills, onCheckedChange = { hills = it })
                    }
                }

                Page.RACE -> {
                    Question(
                        "When's race day?",
                        "A ${goal.label.lowercase()} plan needs at least ${goal.minWeeks} weeks" +
                            if (recoveryWeeks > 0) ", after your easy ${if (recoveryWeeks == 1) "week" else "weeks"}." else ".",
                    )
                    val minDay = planStart + (goal.minWeeks - 1) * 7L
                    val state = rememberDatePickerState(
                        initialSelectedDateMillis = race * DAY_MS,
                        selectableDates = object : SelectableDates {
                            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis / DAY_MS >= minDay
                            override fun isSelectableYear(year: Int) = year >= LocalDate.now().year
                        },
                    )
                    LaunchedEffect(state.selectedDateMillis) { state.selectedDateMillis?.let { race = it / DAY_MS } }
                    Text(
                        if (weeks >= goal.minWeeks) "$weeks weeks of training, race on ${dayMonthYear(race)}"
                        else "Pick a later date",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (weeks >= goal.minWeeks) Palette.Ink else MaterialTheme.colorScheme.error,
                    )
                    DatePicker(
                        state = state,
                        title = null,
                        headline = null,
                        showModeToggle = false,
                        colors = DatePickerDefaults.colors(containerColor = Color.Transparent),
                    )
                }

                Page.DAYS -> {
                    if (beginner) Question("Which days can you run?", "Pick 3. A rest day between runs helps your body adapt.")
                    else Question("Which days can you run?", "Pick 3 to 6. Your first day is intervals and your last is the long run.")
                    val roles = PlanBuilder.roleLabels(days, beginner)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DAY_LETTERS.forEachIndexed { i, letter ->
                            val on = i in days
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    Modifier.fillMaxWidth().aspectRatio(0.8f).clip(RoundedCornerShape(8.dp))
                                        .background(if (on) Palette.Ink else Color.Transparent)
                                        .border(1.dp, if (on) Palette.Ink else Palette.Line, RoundedCornerShape(8.dp))
                                        .clickable { days = if (on) days - i else (days + i).sorted() },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(letter, style = MaterialTheme.typography.headlineSmall, color = if (on) Color.White else Palette.Ink)
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(roles[i] ?: "", style = MaterialTheme.typography.labelSmall, color = Palette.Slate, textAlign = TextAlign.Center, maxLines = 1)
                            }
                        }
                    }
                    if (beginner && days.size != StartRunning.PER_WEEK) {
                        Spacer(Modifier.height(16.dp))
                        Text(if (days.size < 3) "Pick 3 days." else "Pick just 3 days. Rest days matter while you're starting out.", color = MaterialTheme.colorScheme.error)
                    } else if (beginner) {
                        Spacer(Modifier.height(16.dp))
                        val end = LocalDate.ofEpochDay(StartRunning.dates(start, days).last())
                        Text(
                            "Your last session is on ${end.dayOfMonth} ${end.month.name.lowercase().replaceFirstChar(Char::uppercase)}.",
                            style = MaterialTheme.typography.bodyMedium, color = Palette.Slate,
                        )
                    } else if (days.size !in 3..6) {
                        Spacer(Modifier.height(16.dp))
                        Text(if (days.size < 3) "Pick at least 3 days." else "6 days is the maximum; keep one rest day.", color = MaterialTheme.colorScheme.error)
                    }
                }

                Page.VOLUME -> {
                    Question("How much are you running now?", "Your average over the last month. The plan builds from here by no more than 10% a week.")
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("${km.roundToInt()}", style = MaterialTheme.typography.displayLarge)
                        Spacer(Modifier.width(8.dp))
                        Text("km a week", style = MaterialTheme.typography.titleMedium, color = Palette.Slate, modifier = Modifier.padding(bottom = 14.dp))
                    }
                    Slider(value = km, onValueChange = { km = it }, valueRange = 5f..100f, steps = 94)
                    if (existing == null && runKm != null && km.roundToInt() == runKm.roundToInt()) {
                        Text("Worked out from your runs over the last 4 weeks. Slide to change it.", style = MaterialTheme.typography.bodyMedium, color = Palette.Slate)
                    }
                    val peak = maxOf(goal.peakKmAt5Days * days.size / 5.0, km.toDouble())
                    Spacer(Modifier.height(8.dp))
                    Text("Builds towards about ${peak.roundToInt()} km a week before the taper.", style = MaterialTheme.typography.bodyMedium, color = Palette.Slate)
                }
            }
            Spacer(Modifier.height(24.dp))
        }

        Button(
            onClick = {
                if (page < pages.size - 1) page++
                else if (beginner) onDone(
                    Profile(
                        StartRunning.NOMINAL_DISTANCE, StartRunning.NOMINAL_SEC, Goal.K5, start,
                        StartRunning.endDay(start, days), days.sorted(), 0.0, level = level,
                    ),
                )
                else onDone(
                    Profile(
                        distance, timeSec.toDouble(), goal, start, race, days.sorted(), km.roundToInt().toDouble(), known?.peakKm, terrain, hills, level,
                        recoveryWeeks = recoveryWeeks,
                    ),
                )
            },
            enabled = valid,
            modifier = Modifier.fillMaxWidth().padding(24.dp).height(56.dp),
            shape = RoundedCornerShape(12.dp),
        ) {
            Text(if (page < pages.size - 1) "Continue" else if (existing != null) "Update my plan" else "Build my plan")
        }
    }
}

/** "Tuesday 8 December" */
private fun dayMonth(epochDay: Long): String =
    LocalDate.ofEpochDay(epochDay).let {
        "${it.dayOfWeek.name.lowercase().replaceFirstChar(Char::uppercase)} ${it.dayOfMonth} ${it.month.name.lowercase().replaceFirstChar(Char::uppercase)}"
    }

private fun dayMonthYear(epochDay: Long): String =
    LocalDate.ofEpochDay(epochDay).let { "${it.dayOfMonth} ${it.month.name.lowercase().replaceFirstChar(Char::uppercase)} ${it.year}" }

@Composable
private fun Question(title: String, help: String) {
    Text(title, style = MaterialTheme.typography.headlineMedium)
    Spacer(Modifier.height(8.dp))
    Text(help, style = MaterialTheme.typography.bodyMedium, color = Palette.Slate)
    Spacer(Modifier.height(24.dp))
}

@Composable
private fun TimeBox(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        singleLine = true,
        textStyle = MaterialTheme.typography.displaySmall.copy(textAlign = TextAlign.Center),
        label = { Text(label) },
        placeholder = { Text("0", style = MaterialTheme.typography.displaySmall, color = Palette.Line, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        shape = RoundedCornerShape(10.dp),
    )
}
