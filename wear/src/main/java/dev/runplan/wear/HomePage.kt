package dev.runplan.wear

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
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.AutoCenteringParams
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Text
import dev.runplan.core.Day
import dev.runplan.core.WatchPlan
import dev.runplan.core.WatchSession

/** The session's hardest zone, as its colour. */
private fun edge(s: WatchSession): Color {
    val hard = s.steps.firstOrNull { it.zoneCode.isNotEmpty() && it.zoneCode != "E" && it.zoneCode != "W" } ?: s.steps.firstOrNull { it.zoneCode == "E" }
    return zoneColor(hard?.zoneCode ?: if (s.steps.any { it.runWalk }) "E" else "")
}

private fun dayWord(day: Long, today: Long) = when (day) {
    today -> "Today"
    today + 1 -> "Tomorrow"
    else -> Day(day).format("EEEE")
}

/** Today's session with one button to start it; a free run and the sessions still to come are a scroll away. */
@Composable
fun HomePage(plan: WatchPlan?, waiting: Int, today: Long, open: (String) -> Unit, prepare: (String?) -> Unit) {
    val list = rememberScalingLazyListState(initialCenterItemIndex = 0)
    val s = plan?.on(today)
    val none = plan == null || plan.sessions.isEmpty()
    Box(Modifier.fillMaxSize()) {
        ScalingLazyColumn(
            state = list, modifier = Modifier.fillMaxSize(), autoCentering = AutoCenteringParams(itemIndex = 0),
            contentPadding = PaddingValues(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    when {
                        none -> {
                            Text("RunPlan", style = style(24, FontWeight.Bold), color = Color.White)
                            Text("To see your plan here, open RunPlan on your phone.", style = style(15), color = Soft, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
                            Spacer(Modifier.height(4.dp))
                            Pill("Free run", { prepare(null) }, Modifier.fillMaxWidth(0.72f))
                        }
                        s == null || s.done -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (s != null) { Icon(painterResource(R.drawable.ic_done), null, tint = Good, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(5.dp)) }
                                Text(if (s == null) "Rest day" else "Done today", style = style(26, FontWeight.Bold), color = Color.White)
                            }
                            plan.nextAfter(today)?.let {
                                Text("Next: ${it.title}", style = style(17), color = Color.White, modifier = Modifier.padding(horizontal = 16.dp))
                                Text(dayWord(it.epochDay, today), style = style(15), color = Soft)
                            }
                            Spacer(Modifier.height(10.dp))
                            Pill("Free run", { prepare(null) }, Modifier.fillMaxWidth(0.72f), color = Panel)
                        }
                        else -> {
                            Text("Today", style = style(15), color = Soft)
                            Text(s.title, style = style(26, FontWeight.Bold), color = Color.White, maxLines = 2)
                            Text(s.about, style = style(15), color = Soft)
                            Spacer(Modifier.height(10.dp))
                            Pill("Start", { prepare(s.id) }, Modifier.fillMaxWidth(0.72f))
                        }
                    }
                }
            }
            if (waiting > 0) item {
                Text(
                    "${if (waiting == 1) "1 run is" else "$waiting runs are"} waiting for your phone", style = style(14), color = Amber,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }
            if (s != null && !s.done) item { ListButton("Free run", "Run as you like", zoneColor("")) { prepare(null) } }
            val rest = plan?.others(today).orEmpty()
            if (rest.isNotEmpty()) item { Text("Other sessions", style = style(15), color = Soft, modifier = Modifier.padding(top = 4.dp)) }
            rest.forEach { o ->
                item { ListButton(o.title, dayWord(o.epochDay, today) + if (o.epochDay < today) ", not done" else "", edge(o)) { open(o.id!!) } }
            }
        }
        PositionIndicator(list)
    }
}

/** A session from the list: what it is, and Start. */
@Composable
fun SessionPage(s: WatchSession, today: Long, start: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(dayWord(s.epochDay, today), style = style(15), color = Soft)
        Text(s.title, style = style(26, FontWeight.Bold), color = Color.White, maxLines = 2)
        Text(s.about, style = style(15), color = Soft)
        Spacer(Modifier.height(10.dp))
        Pill(if (s.epochDay == today) "Start" else "Start now", start, Modifier.fillMaxWidth(0.8f))
    }
}

/** Something to say, and a button to move on. It scrolls, so larger text is never cut off. */
@Composable
fun Note(title: String, text: String, button: String, onClick: () -> Unit) {
    val list = rememberScalingLazyListState(initialCenterItemIndex = 0)
    Box(Modifier.fillMaxSize()) {
        ScalingLazyColumn(
            state = list, modifier = Modifier.fillMaxSize(), autoCentering = null,
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 26.dp, bottom = 34.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item { Text(title, style = style(20, FontWeight.Bold), color = Color.White) }
            item { Text(text, style = style(16), color = Soft) }
            item { Pill(button, onClick, Modifier.padding(top = 4.dp)) }
        }
        PositionIndicator(list)
    }
}
