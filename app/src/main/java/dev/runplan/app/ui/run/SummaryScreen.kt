package dev.runplan.app.ui.run

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.runplan.app.RunPlanApp
import dev.runplan.app.data.AppState
import dev.runplan.app.data.Exports
import dev.runplan.app.data.RunRecord
import dev.runplan.app.data.Strava
import dev.runplan.app.ui.components.Card
import dev.runplan.app.ui.components.CardTitle
import dev.runplan.app.ui.components.Chip
import dev.runplan.app.ui.components.LineChart
import dev.runplan.app.ui.components.MapPicture
import dev.runplan.app.ui.components.SplitBars
import dev.runplan.app.ui.components.WorkoutShape
import dev.runplan.app.ui.components.bars
import dev.runplan.app.ui.components.rememberToday
import dev.runplan.app.ui.home.RunNumbers
import dev.runplan.app.ui.theme.Palette
import dev.runplan.core.AfterRun
import dev.runplan.core.Analytics
import dev.runplan.core.Effort
import dev.runplan.core.Fmt
import dev.runplan.core.Highlight
import dev.runplan.core.HighlightKind
import dev.runplan.core.PaceZones
import dev.runplan.core.Plan
import dev.runplan.core.PlanView
import dev.runplan.core.RunStep
import dev.runplan.core.TrackPoint
import dev.runplan.core.Zone
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val date = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK)

private val MapHeight = 320.dp
/** How far the page's rounded top comes up over the map. */
private val Overlap = 28.dp

@Composable
fun SummaryScreen(id: String, onBack: () -> Unit, openMap: (String) -> Unit) {
    val ctx = LocalContext.current
    val state by RunPlanApp.store.state.collectAsStateWithLifecycle()
    val r = state.runs.firstOrNull { it.id == id }
    var confirmDelete by remember { mutableStateOf(false) }
    val plan by RunPlanApp.store.plan.collectAsStateWithLifecycle()
    // null until it has been read
    val loaded by produceState<List<TrackPoint>?>(null, id) {
        value = withContext(Dispatchers.IO) { RunPlanApp.store.readTrack(id) }
    }
    val track = loaded.orEmpty()
    val mapped = loaded?.let { it.size >= 2 } ?: true
    var stravaMessage by remember { mutableStateOf<String?>(null) }
    val today = rememberToday()
    val scroll = rememberScrollState()
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (r != null) Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            if (mapped) {
                Box(Modifier.fillMaxWidth().height(MapHeight)) {
                    MapPicture(r, Modifier.fillMaxSize(), line = 5.dp, insetTop = statusBar + 12.dp, insetBottom = Overlap, credit = true)
                    Box(Modifier.matchParentSize().clickable(onClickLabel = "Open the map") { openMap(r.id) })
                }
            } else {
                Spacer(Modifier.height(statusBar + 56.dp))
            }
            Column(
                Modifier.fillMaxWidth().then(if (mapped) Modifier.overlapUp(Overlap) else Modifier)
                    .clip(RoundedCornerShape(topStart = Overlap, topEnd = Overlap)).background(MaterialTheme.colorScheme.background)
                    .navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = if (mapped) 22.dp else 8.dp, bottom = 24.dp),
            ) { RunPage(r, state, plan, track, today) }
        } else {
            Text("This run was deleted.", Modifier.padding(top = statusBar + 72.dp, start = 24.dp))
        }

        // the buttons float over the map, and get a plain bar once the page has scrolled over it
        val solid = !mapped || scroll.value > with(LocalDensity.current) { (MapHeight - Overlap - statusBar - 64.dp).toPx() }
        Column(Modifier.background(if (solid) MaterialTheme.colorScheme.background else Color.Transparent)) {
            Row(Modifier.fillMaxWidth().padding(top = statusBar).padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Floating(solid) { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Palette.Ink) } }
                if (r != null) Floating(solid) {
                    RunMenu(r, track, onDelete = { confirmDelete = true }, onStrava = {
                        stravaMessage = runCatching { Strava.sendViaWeb(ctx, r, track) }.fold(
                            { name -> "Saved $name to Downloads. On the Strava page, choose it as the file to upload. If you see Strava's mobile page instead, switch your browser to Desktop site." },
                            { e -> e.message ?: "Couldn't save the file." },
                        )
                    })
                }
            }
        }
    }

    stravaMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { stravaMessage = null },
            title = { Text("Upload to Strava") },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { stravaMessage = null }) { Text("OK") } },
        )
    }

    if (confirmDelete && r != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this run?") },
            text = { Text("Its GPS track and step results will be removed.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; RunPlanApp.store.deleteRun(r.id); onBack() }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep") } },
        )
    }
}

/** Draws this [by] further up, over what's above it, and takes up that much less room. */
private fun Modifier.overlapUp(by: Dp) = layout { m, c ->
    val p = m.measure(c)
    val up = by.roundToPx()
    layout(p.width, p.height - up) { p.place(0, -up) }
}

/** A white circle behind a button that sits on the map. */
@Composable
private fun Floating(plain: Boolean, content: @Composable () -> Unit) {
    Surface(shape = CircleShape, color = if (plain) Color.Transparent else Color.White, shadowElevation = if (plain) 0.dp else 3.dp) { content() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RunPage(r: RunRecord, state: AppState, plan: Plan?, track: List<TrackPoint>, today: Long) {
    val race = r.steps.firstOrNull { it.zoneCode == Zone.G.code }
    val verdict = remember(r) { AfterRun.verdict(r.steps) }
    Column(Modifier.padding(horizontal = 4.dp)) {
        Text(LocalDate.ofEpochDay(r.epochDay).format(date) + if (r.id in state.watchRuns) ", from your watch" else "", style = MaterialTheme.typography.titleSmall, color = Palette.Slate)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(r.title, style = MaterialTheme.typography.displaySmall)
            if (verdict != null) Chip(verdict.text, verdict.good, Modifier.align(Alignment.CenterVertically))
        }
        Spacer(Modifier.height(10.dp))
        RunNumbers(r)
    }

    // the parts run at a target pace; a race kilometre by kilometre
    val parts = remember(r, track) {
        val i = r.steps.indexOf(race)
        val km = if (race != null && r.stepStartsMs.size == r.steps.size) AfterRun.raceSplits(race, r.stepStartsMs[i], track) else emptyList()
        km.ifEmpty { AfterRun.hardParts(r.steps) }
    }
    if (parts.isNotEmpty()) HitsCard(parts, isRace = race != null && parts.size > 1)

    val highlights = remember(state.runs, r) { AfterRun.highlights(r.facts, state.runs.filter { it.id != r.id }.map { it.facts }) }
    if (highlights.isNotEmpty()) {
        Spacer(Modifier.height(14.dp))
        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            highlights.forEach { HighlightTile(it, Modifier.weight(1f).fillMaxHeight()) }
        }
    }

    FeelCard(r, state, plan, today)

    val paceData = remember(track) { Analytics.paceSeries(track) }
    val hasPace = paceData.count { it.second.isFinite() } > 10
    val shape = remember(r) { bars(r.steps) }
    if (hasPace || shape.size > 1) Card {
        CardTitle("Pace")
        if (shape.size > 1) {
            Spacer(Modifier.height(10.dp))
            WorkoutShape(shape, height = 44.dp, corner = 3.dp)
        }
        if (hasPace) {
            Spacer(Modifier.height(8.dp))
            LineChart(
                data = paceData,
                colorAt = { i -> Palette.zone(plan?.paces?.let { PaceZones.of(paceData[i].second, it) } ?: Zone.E) },
                invertY = true,
                robust = true,
                minSpan = 240.0,   // at least 4 min/km top to bottom, so small changes look small
                yTicks = listOf(15.0, 30.0, 60.0, 120.0, 300.0),
                yFormat = { Fmt.pace(it) },
                xFormat = { "${(it / 60).toInt()} min" },
                inspect = { i -> "${Fmt.duration(paceData[i].first)}, ${Fmt.pace(paceData[i].second)}/km" },
            )
        }
    }

    if (r.splits.isNotEmpty()) Card {
        CardTitle("Kilometres")
        Text("Shorter bar is faster; the dot marks your fastest.", style = MaterialTheme.typography.bodySmall, color = Palette.Slate)
        Spacer(Modifier.height(10.dp))
        SplitBars(r.splits) { sec -> Palette.zone(plan?.paces?.let { PaceZones.of(sec, it) } ?: Zone.E) }
    }

    val elev = remember(track) { Analytics.elevationSeries(track) }
    val baro = remember(track) { Analytics.hasBarometer(track) }
    val elevRange = elev.maxOfOrNull { it.second }?.minus(elev.minOf { it.second }) ?: 0.0
    if (elev.size > 10 && elevRange > 1) {
        fun signed(m: Double) = when {
            m >= 0.5 -> "+${Math.round(m)} m"
            m <= -0.5 -> "−${Math.round(-m)} m"
            else -> "0 m"
        }
        Card {
            CardTitle("Elevation") {
                if (r.ascentM.isFinite()) Text("${Math.round(r.ascentM)} m climb", style = MaterialTheme.typography.titleSmall, color = Palette.Slate)
            }
            Text("Height compared with your start" + if (baro) " (barometer)" else " (GPS)", style = MaterialTheme.typography.bodySmall, color = Palette.Slate)
            Spacer(Modifier.height(4.dp))
            LineChart(
                data = elev,
                height = 120.dp,
                colorAt = { Palette.Slate },
                area = true,
                minSpan = 10.0,
                yFormat = { signed(it) },
                xFormat = { "%.1f km".format(it) },
                inspect = { i -> "%.2f km, ${signed(elev[i].second)}".format(elev[i].first) },
            )
        }
    }

    val efforts = r.efforts.orEmpty()
    if (efforts.isNotEmpty()) {
        val bests = remember(state.runs) {
            state.runs.flatMap { run -> run.efforts.orEmpty().map { it to run } }
                .groupBy { it.first.label }
                .mapValues { (_, xs) -> xs.minWith(compareBy<Pair<Effort, RunRecord>> { it.first.sec }.thenBy { it.second.startMs }).second.id }
        }
        Card {
            CardTitle("Best efforts")
            Spacer(Modifier.height(6.dp))
            efforts.forEachIndexed { i, e ->
                if (i > 0) HorizontalDivider(color = Palette.Soft)
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(e.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.width(80.dp))
                    Text(Fmt.duration(e.sec), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                    if (bests[e.label] == r.id) {
                        Icon(Icons.Filled.EmojiEvents, contentDescription = "Your best ever", tint = Palette.Signal, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("${Fmt.pace(e.pace)}/km", style = MaterialTheme.typography.bodySmall, color = Palette.Slate)
                }
            }
        }
    }

    AllSteps(r)
}

/** Every step in numbers, for those who want them: closed until tapped. */
@Composable
private fun AllSteps(r: RunRecord) {
    val steps = remember(r) { r.steps.filter { it.label != "Get ready" } }   // countdowns before tap-started efforts
    if (steps.size < 2) return   // one step is the whole run, already at the top
    var open by rememberSaveable { mutableStateOf(false) }
    Card(padding = PaddingValues(0.dp)) {
        Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("All ${steps.size} steps", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = if (open) "Hide" else "Show", tint = Palette.Slate)
        }
        if (open) steps.forEach { s ->
            HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = Palette.Soft)
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(width = 6.dp, height = 32.dp).clip(RoundedCornerShape(3.dp)).background(Palette.zone(PlanView.zoneOf(s))))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(RunStep.shown(s.label), style = MaterialTheme.typography.titleSmall)
                    Text(
                        "${Fmt.duration(s.sec)}, ${Fmt.km(s.metres)} km" + if (s.fast.isFinite()) ", target ${Fmt.band(s.fast, s.slow)}" else "",
                        style = MaterialTheme.typography.bodySmall, color = Palette.Slate,
                    )
                }
                Text(Fmt.pace(s.pace), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier.size(10.dp).clip(CircleShape).background(
                        when (s.onOrAhead) { true -> Palette.Good; false -> Palette.Amber; null -> Color.Transparent }
                    ),
                )
            }
        }
    }
}

@Composable
private fun HighlightTile(h: Highlight, modifier: Modifier) {
    val (icon, tint, soft) = when (h.kind) {
        HighlightKind.BEST -> Triple(Icons.Filled.EmojiEvents, Palette.Signal, Palette.BlueSoft)
        HighlightKind.QUICKER -> Triple(Icons.Filled.ArrowUpward, Palette.Good, Palette.GoodSoft)
        HighlightKind.LONGEST -> Triple(Icons.Filled.Straighten, Palette.Signal, Palette.BlueSoft)
    }
    Row(modifier.clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surface).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(soft), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(h.value, style = MaterialTheme.typography.headlineSmall)
            Text(h.text, style = MaterialTheme.typography.bodySmall, color = Palette.Slate)
        }
    }
}

/** Overflow menu: Export (then a format) and Delete. */
@Composable
private fun RunMenu(r: RunRecord, track: List<TrackPoint>, onDelete: () -> Unit, onStrava: () -> Unit) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var exports by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More options", tint = Palette.Ink) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(if (r.sentToStrava) "Upload to Strava again" else "Upload to Strava") },
                leadingIcon = { Icon(Icons.Outlined.CloudUpload, contentDescription = null) },
                enabled = track.size >= 2,
                onClick = { menu = false; onStrava() },
            )
            DropdownMenuItem(
                text = { Text("Export") },
                leadingIcon = { Icon(Icons.Outlined.FileDownload, contentDescription = null) },
                onClick = { menu = false; exports = true },
            )
            DropdownMenuItem(
                text = { Text("Delete run", color = MaterialTheme.colorScheme.error) },
                leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                onClick = { menu = false; onDelete() },
            )
        }
        DropdownMenu(expanded = exports, onDismissRequest = { exports = false }) {
            val hasTrack = track.size >= 2
            ExportItem("Export all", "All four files below in one share", true) {
                exports = false
                Exports.all(ctx, r, track, RunPlanApp.store.trackFile(r.id))
            }
            HorizontalDivider(color = Palette.Line)
            ExportItem("GPX", "Route for any map or fitness app", hasTrack) { exports = false; Exports.gpx(ctx, r, track) }
            ExportItem("TCX", "Route with each step as a lap", hasTrack) { exports = false; Exports.tcx(ctx, r, track) }
            ExportItem("Steps CSV", "Pace and target for every step", true) { exports = false; Exports.stepsCsv(ctx, r) }
            ExportItem("GPS CSV", "Every raw GPS reading", hasTrack) { exports = false; Exports.trackCsv(ctx, r, RunPlanApp.store.trackFile(r.id)) }
        }
    }
}

@Composable
private fun ExportItem(title: String, help: String, enabled: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        enabled = enabled,
        text = {
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(help, style = MaterialTheme.typography.bodySmall, color = Palette.Slate)
            }
        },
        onClick = onClick,
    )
}
