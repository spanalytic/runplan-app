package dev.runplan.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.runplan.app.RunPlanApp
import dev.runplan.app.data.Exports
import dev.runplan.app.data.RunRecord
import dev.runplan.app.ui.components.Card
import dev.runplan.app.ui.components.MapPicture
import dev.runplan.app.ui.components.MapPictures
import dev.runplan.app.ui.components.rememberToday
import dev.runplan.app.ui.theme.Palette
import dev.runplan.core.AfterRun
import dev.runplan.core.Fmt
import dev.runplan.core.PlanView
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val dateFmt = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
private val monthFmt = DateTimeFormatter.ofPattern("LLLL", Locale.UK)
private val monthYearFmt = DateTimeFormatter.ofPattern("LLLL yyyy", Locale.UK)

/** Every run as a picture of its route, month by month, newest first. */
@Composable
fun RunsTab(modifier: Modifier, openRun: (String) -> Unit) {
    val ctx = LocalContext.current
    val state by RunPlanApp.store.state.collectAsStateWithLifecycle()
    val runs = remember(state.runs) { state.runs.sortedByDescending { it.startMs } }
    val months = remember(runs) { runs.groupBy { YearMonth.from(LocalDate.ofEpochDay(it.epochDay)) }.toList() }
    val records = remember(runs) { AfterRun.records(runs.map { it.facts }) }
    val today = rememberToday()

    LazyColumn(modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Runs", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                if (runs.isNotEmpty()) TextButton(onClick = { Exports.runsCsv(ctx, runs) }) { Text("Export") }
            }
        }
        if (runs.isEmpty()) {
            item {
                Card { Text("Finished runs show up here with a map of where you went.", style = MaterialTheme.typography.bodyLarge, color = Palette.Slate) }
            }
            return@LazyColumn
        }
        months.forEachIndexed { m, (month, inMonth) ->
            item(key = "m$month") { MonthCard(month, inMonth, today) }
            // the latest run gets a big picture, the rest go two to a row
            val big = inMonth.first().takeIf { m == 0 }
            if (big != null) item(key = big.id) { BigRun(big, records[big.startMs]) { openRun(big.id) } }
            items(inMonth.drop(if (big != null) 1 else 0).chunked(2), key = { it.first().id }) { pair ->
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { r -> RunTile(r, records[r.startMs], Modifier.weight(1f)) { openRun(r.id) } }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        item {
            Text(
                "Maps ${MapPictures.CREDIT}", style = MaterialTheme.typography.labelSmall, color = Palette.Slate,
                modifier = Modifier.padding(start = 4.dp, top = 16.dp),
            )
        }
    }
}

/** A month's distance beside its calendar: a dot for every day, coloured by the run. */
@Composable
private fun MonthCard(month: YearMonth, runs: List<RunRecord>, today: Long) {
    val thisYear = LocalDate.ofEpochDay(today).year
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(month.format(if (month.year == thisYear) monthFmt else monthYearFmt), style = MaterialTheme.typography.headlineSmall)
                Row {
                    Text("${(runs.sumOf { it.metres } / 1000).roundToInt()}", style = MaterialTheme.typography.displayMedium, modifier = Modifier.alignByBaseline())
                    Spacer(Modifier.width(6.dp))
                    Text("km", style = MaterialTheme.typography.titleMedium, color = Palette.Slate, modifier = Modifier.alignByBaseline())
                }
                Text("${runs.size} ${if (runs.size == 1) "run" else "runs"}", style = MaterialTheme.typography.titleSmall, color = Palette.Slate)
            }
            val byDay = remember(runs) { runs.groupBy { it.epochDay } }
            Column(
                Modifier.clearAndSetSemantics { contentDescription = "You ran on ${byDay.size} ${if (byDay.size == 1) "day" else "days"}" },
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                val first = month.atDay(1)
                val lead = first.dayOfWeek.value - 1
                for (week in 0..(lead + month.lengthOfMonth() - 1) / 7) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        for (dow in 0 until 7) {
                            val day = week * 7 + dow - lead
                            val date = first.toEpochDay() + day
                            val colour = when {
                                day !in 0 until month.lengthOfMonth() -> Color.Transparent
                                date in byDay -> Palette.zone(PlanView.keyZone(byDay.getValue(date).flatMap { it.steps }))
                                date > today -> Palette.Soft.copy(alpha = 0.5f)
                                else -> Palette.Soft
                            }
                            Box(Modifier.size(17.dp).clip(CircleShape).background(colour))
                        }
                    }
                }
            }
        }
    }
}

private fun date(r: RunRecord) = LocalDate.ofEpochDay(r.epochDay).format(dateFmt)

@Composable
private fun BigRun(r: RunRecord, best: String?, open: () -> Unit) {
    Spacer(Modifier.height(12.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surface).clickable(onClick = open)) {
        Box {
            MapPicture(r, Modifier.fillMaxWidth().height(176.dp), line = 5.dp)
            if (best != null) BestBadge(best, Modifier.align(Alignment.TopStart).padding(12.dp))
        }
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(date(r), style = MaterialTheme.typography.titleSmall, color = Palette.Slate)
            }
            Spacer(Modifier.height(6.dp))
            RunNumbers(r)
        }
    }
}

/** Distance, time and pace, big, in a row. */
@Composable
fun RunNumbers(r: RunRecord) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        for ((value, unit) in listOf(Fmt.km(r.metres) to "km", Fmt.duration(r.sec) to "time", Fmt.pace(r.pace) to "/km")) Row {
            Text(value, style = MaterialTheme.typography.displaySmall, fontSize = 34.sp, modifier = Modifier.alignByBaseline())
            Spacer(Modifier.width(4.dp))
            Text(unit, style = MaterialTheme.typography.titleSmall, color = Palette.Slate, modifier = Modifier.alignByBaseline())
        }
    }
}

@Composable
private fun RunTile(r: RunRecord, best: String?, modifier: Modifier, open: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface).clickable(onClick = open)) {
        Box {
            MapPicture(r, Modifier.fillMaxWidth().height(96.dp), line = 3.5.dp)
            if (best != null) BestBadge(best, Modifier.align(Alignment.TopStart).padding(8.dp))
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(r.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row {
                Text(date(r), style = MaterialTheme.typography.bodySmall, color = Palette.Slate, maxLines = 1, modifier = Modifier.weight(1f).alignByBaseline())
                Text(Fmt.km(r.metres), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.alignByBaseline())
                Spacer(Modifier.width(3.dp))
                Text("km", style = MaterialTheme.typography.bodySmall, color = Palette.Slate, modifier = Modifier.alignByBaseline())
            }
        }
    }
}

@Composable
private fun BestBadge(label: String, modifier: Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(Palette.Signal).padding(start = 8.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.EmojiEvents, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text("Best $label", style = MaterialTheme.typography.labelMedium, color = Color.White)
    }
}
