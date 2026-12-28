package dev.runplan.wear

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import dev.runplan.core.AfterRun
import dev.runplan.core.Fmt
import dev.runplan.core.PaceStatus
import dev.runplan.core.RaceLive
import dev.runplan.core.RecordPhase
import dev.runplan.core.RunState
import dev.runplan.core.RunStep
import dev.runplan.core.WearPaths

private fun left(s: RunState): String = when {
    !s.remainingIsDistance -> Fmt.duration(s.stepRemaining)
    s.stepRemaining >= 1000 -> "${Fmt.km(s.stepRemaining)} km"
    else -> "${s.stepRemaining.coerceAtLeast(0.0).toInt()} m"
}

/** A run being recorded on the watch, from getting ready to done. */
@Composable
fun RecordScreen(v: RecordView, waiting: Set<String>, actions: WatchActions) {
    when (v.phase) {
        RecordPhase.READY -> Ready(
            v.session.title,
            if (v.locationOff) "Location is off" else if (v.state.gpsOk) "Ready" else "Finding GPS",
            when {
                v.locationOff -> "Turn it on in your watch's settings"
                v.state.gpsOk -> null
                else -> "Stand still outside"
            },
        ) { actions.record(RecordService.START) }
        RecordPhase.COUNTDOWN -> CountIn(v.countdown.toString())
        RecordPhase.RUNNING -> Active(v.state, pause = { actions.record(RecordService.PAUSE) }, next = { actions.record(RecordService.SKIP) })
        RecordPhase.PAUSED -> Paused(v.state, actions)
        RecordPhase.DONE -> Finished(v, onPhone = v.run?.id !in waiting, close = actions.closeRun)
    }
}

/** A run the phone is recording. */
@Composable
fun PhoneRun(s: RunState, lost: Boolean, actions: WatchActions) {
    val countdown = s.stepLabel.takeIf { it.startsWith("Starting in ") }?.removePrefix("Starting in ")
    when {
        s.finished -> DoneNumbers(s.distanceM, s.elapsedSec, null, "Saved on your phone", true, actions.closeMirror)
        lost -> Note("Phone out of reach", "Your phone carries on recording this run. It shows here again when you're back in range.", "Close", actions.closeMirror)
        countdown != null -> CountIn(countdown)
        s.stepLabel == "Ready" || s.stepLabel == "Finding GPS" -> Ready(s.title, s.stepLabel, "Recording on your phone") { actions.phone(WearPaths.CMD_START) }
        else -> Active(
            s, pause = { actions.phone(if (s.paused) WearPaths.CMD_RESUME else WearPaths.CMD_PAUSE) }, next = { actions.phone(WearPaths.CMD_SKIP) },
        )
    }
}

@Composable
private fun Ready(title: String, label: String, hint: String?, start: () -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = style(16), color = Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = style(32, FontWeight.Bold), color = Color.White)
        if (hint != null) Text(hint, style = style(15), color = Soft)
        Spacer(Modifier.height(12.dp))
        Pill("Start", start, Modifier.fillMaxWidth(0.72f), height = 48.dp, size = 21)
    }
}

@Composable
private fun CountIn(n: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Starting in", style = style(18), color = Soft)
        Text(n, style = style(80, FontWeight.Bold), color = Color.White)
    }
}

/** The run itself: pace, target and what's left, with the whole run's numbers a swipe away. */
@Composable
private fun Active(s: RunState, pause: () -> Unit, next: () -> Unit) {
    val status = if (s.paused) PaceStatus.NONE else s.status
    val pager = rememberPagerState { 2 }
    val ink = Color.White
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (s.stepProgress.isFinite()) Ring(s.stepProgress.toFloat(), zoneColor(s.zoneCode))
        HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (page == 0) StepNumbers(s, status, pause, next) else RunNumbers(s)
            }
        }
        // which of the two pages this is, below the buttons
        Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            repeat(2) { i -> Box(Modifier.size(6.dp).clip(CircleShape).background(if (pager.currentPage == i) Color.White else Color.White.copy(alpha = 0.35f))) }
        }
    }
}

/** How far through the step, round the edge: from the top right clockwise, with gaps for the words above and the buttons below. */
@Composable
private fun Ring(progress: Float, color: Color) {
    Canvas(Modifier.fillMaxSize().padding(6.dp)) {
        val stroke = Stroke(6.dp.toPx(), cap = StrokeCap.Round)
        val half = 180f - TOP_GAP / 2 - BOTTOM_GAP / 2
        // degrees clockwise from three o'clock, where each half starts
        val starts = listOf(-90f + TOP_GAP / 2, 90f + BOTTOM_GAP / 2)
        starts.forEach { drawArc(Color.White.copy(alpha = 0.18f), it, half, false, style = stroke) }
        starts.forEachIndexed { i, from ->
            val part = (progress.coerceIn(0f, 1f) * 2 - i).coerceIn(0f, 1f)
            if (part > 0f) drawArc(color, from, half * part, false, style = stroke)
        }
    }
}

private const val TOP_GAP = 76f
private const val BOTTOM_GAP = 80f

@Composable
private fun StepNumbers(s: RunState, status: PaceStatus, pause: () -> Unit, next: () -> Unit) {
    // off pace: the words and the pace itself turn amber (speed up) or blue (ease off)
    val (words, tint) = when {
        s.paused -> "Paused" to null
        status == PaceStatus.SLOW -> "Speed up" to Amber
        status == PaceStatus.FAST -> "Ease off" to Blue
        s.race != null -> s.race!!.let { it.words to if (it.aheadSec > -RaceLive.ON_PLAN_SEC) Good else Amber }
        else -> RunStep.shown(s.stepLabel) to null
    }
    val pace by animateColorAsState(if (status == PaceStatus.SLOW || status == PaceStatus.FAST) tint!! else Color.White, label = "pace")
    // an open step (to the hill, ready to race) ends when you tap Next
    val waits = !s.stepRemaining.isFinite() && s.nextLabel.isNotEmpty()
    val race = s.race
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            words, style = style(if (tint != null) 18 else 16, if (tint != null) FontWeight.Bold else FontWeight.SemiBold),
            color = tint ?: Soft, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(104.dp),
        )
        Text(Fmt.pace(s.pace), style = style(48, FontWeight.Bold).copy(lineHeight = 46.sp), color = pace)
        Text(
            when {
                race != null -> "On for ${Fmt.duration(race.finishSec)}"
                s.fast.isFinite() -> "Target ${Fmt.band(s.fast, s.slow)}"
                else -> "${Fmt.km(s.distanceM)} km"
            },
            style = style(15), color = if (race != null) Color.White else Soft, maxLines = 1,
        )
        if (!waits) Text(
            if (s.stepRemaining.isFinite()) "${left(s)} left" else Fmt.duration(s.elapsedSec),
            style = style(24, FontWeight.Bold), color = Color.White,
        )
        Spacer(Modifier.height(if (waits) 8.dp else 2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(if (s.paused) R.drawable.ic_play else R.drawable.ic_pause, if (s.paused) "Resume" else "Pause", pause)
            if (s.nextLabel.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                if (waits) Pill(if (s.stepLabel == RunStep.READY_TO_RACE) "Go" else "Next", next)
                else RoundIcon(R.drawable.ic_next, "Skip to the next step", next)
            }
        }
    }
}

/** The whole run so far, and what comes next. */
@Composable
private fun RunNumbers(s: RunState) {
    Column(Modifier.padding(horizontal = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("${Fmt.km(s.distanceM)} km", style = style(38, FontWeight.Bold), color = Color.White)
        Text(Fmt.duration(s.elapsedSec), style = style(28, FontWeight.Bold), color = Color.White)
        Text("Average ${Fmt.pace(s.avgPace)}", style = style(16), color = Soft)
        if (s.nextLabel.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text("Next: ${RunStep.shown(s.nextLabel)}", style = style(15), color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Paused: carry on or finish. Finishing asks first, since it can't be undone. */
@Composable
private fun Paused(s: RunState, actions: WatchActions) {
    var finishing by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(if (finishing) "Finish this run?" else "Paused", style = style(if (finishing) 18 else 24, FontWeight.Bold), color = Color.White)
        Text("${Fmt.km(s.distanceM)} km in ${Fmt.duration(s.elapsedSec)}", style = style(16), color = Soft)
        if (finishing) {
            Pill("Save run", { actions.record(RecordService.FINISH) }, Modifier.fillMaxWidth(0.8f))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill("Discard", { actions.record(RecordService.DISCARD) }, Modifier.width(72.dp), color = Panel, ink = Red, size = 16, pad = 4.dp)
                Pill("Back", { finishing = false }, Modifier.width(60.dp), color = Panel, size = 16, pad = 4.dp)
            }
        } else {
            Pill("Resume", { actions.record(RecordService.RESUME) }, Modifier.fillMaxWidth(0.84f))
            Pill("Finish", { finishing = true }, Modifier.fillMaxWidth(0.7f), color = Panel)
        }
    }
}

@Composable
private fun Finished(v: RecordView, onPhone: Boolean, close: () -> Unit) {
    val run = v.run ?: return
    DoneNumbers(
        run.metres, run.sec, AfterRun.verdict(run.steps)?.let { it.text to (it.good != false) },
        if (onPhone) "On your phone" else "Waiting for your phone", onPhone, close,
    )
}

@Composable
private fun DoneNumbers(metres: Double, sec: Double, verdict: Pair<String, Boolean>?, where: String, there: Boolean, close: () -> Unit) {
    Column(Modifier.padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Done", style = style(16), color = Soft)
        Text("${Fmt.km(metres)} km", style = style(36, FontWeight.Bold).copy(lineHeight = 36.sp), color = Color.White)
        Text(Fmt.duration(sec), style = style(23, FontWeight.Bold), color = Color.White)
        if (verdict != null) Text(verdict.first, style = style(16), color = if (verdict.second) Good else Amber)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (there) { Icon(painterResource(R.drawable.ic_done), null, tint = Good, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(3.dp)) }
            Text(where, style = style(14), color = if (there) Soft else Amber, maxLines = 1)
        }
        Spacer(Modifier.height(5.dp))
        Pill("OK", close, Modifier.width(76.dp), color = Panel, size = 17)
    }
}

/** The run on the dimmed always-on screen: few lit pixels, and nothing that goes out of date in seconds. */
@Composable
fun DimRun(s: RunState) {
    Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (s.paused) "Paused" else RunStep.shown(s.stepLabel), style = style(16), color = Color.Gray, maxLines = 1)
        Text("${Fmt.km(s.distanceM)} km", style = style(40), color = Color.LightGray)
        Text("${(s.elapsedSec / 60).toInt()} min", style = style(24), color = Color.LightGray)
    }
}
