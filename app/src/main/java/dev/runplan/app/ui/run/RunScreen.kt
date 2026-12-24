package dev.runplan.app.ui.run

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.runplan.app.RunPlanApp
import dev.runplan.app.run.RunPhase
import dev.runplan.app.run.RunService
import dev.runplan.app.run.RunSession
import dev.runplan.app.ui.components.FillBar
import dev.runplan.app.ui.components.WorkoutShape
import dev.runplan.app.ui.components.bars
import dev.runplan.app.ui.components.progressOf
import dev.runplan.app.ui.theme.Condensed
import dev.runplan.app.ui.theme.Palette
import dev.runplan.core.Fmt
import dev.runplan.core.PaceDial
import dev.runplan.core.PaceStatus
import dev.runplan.core.RaceLive
import dev.runplan.core.RacePlan
import dev.runplan.core.RunState
import dev.runplan.core.RunStep
import dev.runplan.core.StepKind
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.delay

private val Huge = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 132.sp, lineHeight = 124.sp, fontFeatureSettings = "tnum")
private val Big = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 64.sp, lineHeight = 64.sp, fontFeatureSettings = "tnum")

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun RunScreen(onSaved: (String) -> Unit, onDiscarded: () -> Unit) {
    val ctx = LocalContext.current
    val view by RunSession.view.collectAsStateWithLifecycle()
    val plan by RunPlanApp.store.plan.collectAsStateWithLifecycle()
    val s = view.state
    var confirmFinish by remember { mutableStateOf(false) }
    var startTimedOut by remember { mutableStateOf(false) }

    // keep the screen awake while this screen is showing
    val hostView = LocalView.current
    DisposableEffect(Unit) {
        hostView.keepScreenOn = true
        // the background is dark, so the clock and battery at the top turn white
        val bars = ctx.findActivity()?.window?.let { WindowCompat.getInsetsController(it, hostView) }
        bars?.isAppearanceLightStatusBars = false
        bars?.isAppearanceLightNavigationBars = false
        onDispose {
            hostView.keepScreenOn = false
            bars?.isAppearanceLightStatusBars = true
            bars?.isAppearanceLightNavigationBars = true
        }
    }
    LaunchedEffect(view.phase, view.savedRunId) {
        if (view.phase == RunPhase.SAVED) view.savedRunId?.let(onSaved)
    }
    LaunchedEffect(Unit) { delay(4000); startTimedOut = true }

    val active = view.phase == RunPhase.RUNNING || view.phase == RunPhase.PAUSED
    val status = if (view.phase == RunPhase.RUNNING) s.status else PaceStatus.NONE
    val field by animateColorAsState(Palette.field(status), tween(400), label = "field")
    val ink = Color.White
    val sub = ink.copy(alpha = 0.75f)
    val shapeBars = remember(view.steps) { bars(view.steps, plan?.paces) }

    Box(Modifier.fillMaxSize().background(field)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp, vertical = 12.dp)) {
            when (view.phase) {
                RunPhase.IDLE -> {
                    Spacer(Modifier.weight(1f))
                    Text(if (startTimedOut) "The run didn't start. Check location permission and try again." else "Starting…", style = MaterialTheme.typography.titleLarge, color = ink)
                    Spacer(Modifier.height(24.dp))
                    if (startTimedOut) TextButton(onClick = onDiscarded) { Text("Back", color = ink) }
                    Spacer(Modifier.weight(1f))
                }

                RunPhase.READY -> if (view.countdown > 0) {
                    Spacer(Modifier.weight(1f))
                    Text("Starting in", style = MaterialTheme.typography.headlineSmall, color = sub, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Text("${view.countdown}", style = Huge, color = ink, modifier = Modifier.align(Alignment.CenterHorizontally))
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { RunService.send(ctx, RunService.ACTION_DISCARD); onDiscarded() }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text("Cancel", color = ink)
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(s.title, style = MaterialTheme.typography.headlineMedium, color = ink, modifier = Modifier.weight(1f))
                        GpsBadge(s.gpsOk, ink)
                    }
                    Spacer(Modifier.weight(1f))
                    Text(if (s.gpsOk) "Ready" else "Finding GPS", style = Big, color = ink)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (s.gpsOk) "Start when you're moving off. Open RunPlan on your watch to follow along."
                        else "Stand still outside with a clear view of the sky. You can start now, but distance will be missing until GPS locks.",
                        style = MaterialTheme.typography.bodyLarge, color = sub,
                    )
                    Spacer(Modifier.height(28.dp))
                    WorkoutShape(shapeBars, height = 56.dp, progress = 0f, marker = ink)
                    Spacer(Modifier.height(8.dp))
                    Text("First: ${view.steps.firstOrNull()?.let { "${RunStep.shown(it.label)}, ${it.describe()}" } ?: ""}", style = MaterialTheme.typography.bodyMedium, color = sub)
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = { RunService.send(ctx, RunService.ACTION_START) },
                        modifier = Modifier.fillMaxWidth().height(64.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Palette.Signal, contentColor = Color.White),
                    ) { Text("Start", style = MaterialTheme.typography.headlineSmall) }
                    TextButton(onClick = { RunService.send(ctx, RunService.ACTION_DISCARD); onDiscarded() }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text("Cancel", color = ink)
                    }
                }

                else -> ActiveRun(s, view.phase, ink, sub, field, shapeBars, view.steps, onFinish = { confirmFinish = true })
            }
        }
    }

    if (confirmFinish && active) {
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text("Finish this run?") },
            text = { Text("${Fmt.km(s.distanceM)} km in ${Fmt.duration(s.elapsedSec)}.") },
            confirmButton = {
                TextButton(onClick = { confirmFinish = false; RunService.send(ctx, RunService.ACTION_FINISH) }) { Text("Save run") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmFinish = false; RunService.send(ctx, RunService.ACTION_DISCARD); onDiscarded() }) {
                        Text("Discard", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { confirmFinish = false }) { Text("Keep going") }
                }
            },
        )
    }
}

@Composable
private fun ActiveRun(
    s: RunState,
    phase: RunPhase,
    ink: Color,
    sub: Color,
    field: Color,
    shapeBars: List<dev.runplan.app.ui.components.Bar>,
    steps: List<RunStep>,
    onFinish: () -> Unit,
) {
    val ctx = LocalContext.current
    val paused = phase == RunPhase.PAUSED
    // the race itself: the finish time you're on for takes the place of the workout's shape
    val raceStep = remember(steps) { RacePlan.raceStep(steps) }
    val race = remember(steps) { raceStep?.let { RacePlan.of(steps[it]) } }.takeIf { s.stepIndex == raceStep }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // everything scales a little with the screen's height, so nothing is squeezed off a short one
        val k = (maxHeight / 740.dp).coerceIn(0.72f, 1.08f)
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (paused) "Paused" else RunStep.shown(s.stepLabel), style = MaterialTheme.typography.headlineMedium, color = ink,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                GpsBadge(s.gpsOk, ink)
            }
            Spacer(Modifier.weight(1f))
            Dial(s, if (paused) PaceStatus.NONE else s.status, ink, sub, field, (340 * k).dp)
            Spacer(Modifier.weight(1f))

            // time / distance left in this step
            // an open step in a workout (jog to / back down the hill) ends when you tap Next
            val tapToContinue = !s.stepRemaining.isFinite() && s.nextLabel.isNotEmpty()
            // race day: the race starts when you tap Continue after the warm-up
            val raceWait = s.stepLabel == RunStep.READY_TO_RACE
            // say plainly what tapping Next starts: a countdown first, not the effort itself
            val countdownNext = steps.getOrNull(s.stepIndex + 1)?.let { it.kind == StepKind.READY && !it.isOpen } == true
            if (tapToContinue) {
                Text(
                    when {
                        raceWait -> "Tap Continue when the race starts"
                        countdownNext -> "Tap Next to start the countdown"
                        else -> "Tap Next when you're ready"
                    },
                    style = MaterialTheme.typography.headlineMedium, color = ink, textAlign = TextAlign.Center,
                )
            }
            if (s.stepRemaining.isFinite()) {
                val km = s.remainingIsDistance && s.stepRemaining >= 1000
                val left = with(LocalDensity.current) { ((if (race != null) 64 else 84) * k).dp.toSp() }
                Row {
                    Text(
                        when {
                            km -> Fmt.km(s.stepRemaining)
                            s.remainingIsDistance -> "${s.stepRemaining.coerceAtLeast(0.0).toInt()}"
                            else -> Fmt.duration(s.stepRemaining)
                        },
                        style = Big, fontSize = left, lineHeight = left, color = ink,
                        modifier = Modifier.alignByBaseline(),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(if (km) "km left" else if (s.remainingIsDistance) "m left" else "left", style = MaterialTheme.typography.titleLarge, color = sub, modifier = Modifier.alignByBaseline())
                }
                Spacer(Modifier.height((8 * k).dp))
                if (race == null && s.stepProgress.isFinite()) {
                    FillBar(
                        s.stepProgress.toFloat(), track = ink.copy(alpha = 0.18f), height = 14.dp,
                        fill = Palette.zone(steps.getOrNull(s.stepIndex)?.shapeZone),
                    )
                }
            }
            if (race != null) {
                Spacer(Modifier.height((6 * k).dp))
                RaceProgress(race, s, ink, sub)
            }
            Spacer(Modifier.height((16 * k).dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                Total(Fmt.duration(s.elapsedSec), "time", ink, sub)
                Total(Fmt.km(s.distanceM), "km", ink, sub)
                // this step's own average says more than the whole run's in a workout
                if (s.stepCount > 1 && s.lapPace.isFinite()) Total(Fmt.pace(s.lapPace), "this step /km", ink, sub)
                else Total(Fmt.pace(s.avgPace), "average /km", ink, sub)
            }
            Spacer(Modifier.weight(1f))

            if (race == null && shapeBars.size > 1) {
                WorkoutShape(shapeBars, height = (44 * k).dp, progress = progressOf(shapeBars, s.stepIndex, s.stepProgress), marker = ink)
                Spacer(Modifier.height(8.dp))
            }
            if (s.nextLabel.isNotEmpty()) {
                Text(
                    "Next: ${RunStep.shown(s.nextLabel)}", style = MaterialTheme.typography.titleMedium, color = ink, maxLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height((16 * k).dp))

            // controls
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Icons.Filled.Stop, "Finish", ink, small = true, onClick = onFinish)
                RoundButton(
                    if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    if (paused) "Resume" else "Pause",
                    ink,
                    onClick = { RunService.send(ctx, if (paused) RunService.ACTION_RESUME else RunService.ACTION_PAUSE) },
                )
                RoundButton(Icons.Filled.SkipNext, if (raceWait) "Continue" else if (tapToContinue) "Next" else "Skip step", ink, small = !tapToContinue) { RunService.send(ctx, RunService.ACTION_SKIP) }
            }
        }
    }
}

/** Degrees either side of the top that the dial covers. */
private const val DIAL_SPAN = 115f

/**
 * The pace dial: amber on the left (speed up), green on top (on pace), blue on the right (ease off),
 * with a marker for the pace now and the pace itself in the middle. An easy run has no amber part.
 * With no target it is a plain ring around the pace.
 */
@Composable
private fun Dial(s: RunState, status: PaceStatus, ink: Color, sub: Color, field: Color, width: Dp) {
    val target = s.fast.isFinite()
    val easy = target && !s.slow.isFinite()
    val pos = PaceDial.position(s.pace, s.fast, s.slow, status)
    val shown by animateFloatAsState((pos ?: 0.5).toFloat(), tween(600), label = "dial")
    fun angle(p: Double) = (-DIAL_SPAN + 2 * DIAL_SPAN * p).toFloat()
    val verdict = when (status) {
        PaceStatus.SLOW -> "Speed up"
        PaceStatus.FAST -> "Ease off"
        PaceStatus.IN_BAND -> "On pace"
        PaceStatus.NONE -> ""
    }
    val lit = when (status) {
        PaceStatus.SLOW -> Palette.DialSlow
        PaceStatus.FAST -> Palette.DialFast
        else -> Palette.DialOn
    }
    Box(Modifier.width(width).height(width * 0.76f), contentAlignment = Alignment.TopCenter) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = size.width * 0.066f
            val r = size.width / 2 - stroke / 2
            val c = Offset(size.width / 2, size.width / 2)
            val box = Size(r * 2, r * 2)
            fun part(from: Double, to: Double, colour: Color, on: Boolean) = drawArc(
                colour.copy(alpha = if (on) 1f else 0.42f), angle(from) - 90f, angle(to) - angle(from), false,
                Offset(c.x - r, c.y - r), box, style = Stroke(stroke),
            )
            if (!target) {
                part(0.0, 1.0, ink.copy(alpha = 0.4f), false)
            } else {
                val gap = 0.012
                if (!easy) part(0.0, PaceDial.SLOW_END - gap / 2, Palette.DialSlow, status == PaceStatus.SLOW)
                part(if (easy) 0.0 else PaceDial.SLOW_END + gap / 2, PaceDial.FAST_START - gap / 2, Palette.DialOn, status == PaceStatus.IN_BAND)
                part(PaceDial.FAST_START + gap / 2, 1.0, Palette.DialFast, status == PaceStatus.FAST)
                if (pos != null) rotate(angle(shown.toDouble()), c) {
                    // a knob on the ring, clear of the pace in the middle
                    val at = Offset(c.x, stroke / 2)
                    drawCircle(field, stroke * 0.86f, at)
                    drawCircle(ink, stroke * 0.68f, at)
                }
            }
        }
        Column(Modifier.padding(top = width * 0.225f), horizontalAlignment = Alignment.CenterHorizontally) {
            // sized to the dial, whatever text size the phone is set to
            val pace = Fmt.pace(s.pace)
            val size = with(LocalDensity.current) { (width * if (pace.length > 4) 0.265f else 0.325f).toSp() }
            val words = with(LocalDensity.current) { (width / 17).toSp() }
            Text(pace, style = Huge, fontSize = size, lineHeight = with(LocalDensity.current) { (width * 0.325f).toSp() }, color = ink)
            Text(
                verdict.ifEmpty { if (s.zoneCode == RunStep.WALK_CODE) "Brisk walk" else "Pace per km" },
                style = MaterialTheme.typography.titleLarge, fontSize = words, lineHeight = words * 1.25f, color = if (verdict.isEmpty()) sub else lit,
            )
            if (target) Text("Target ${Fmt.band(s.fast, s.slow)}", style = MaterialTheme.typography.titleMedium, fontSize = words * 0.85f, lineHeight = words * 1.1f, color = ink)
        }
    }
    if (target) {
        Row(Modifier.width(width)) {
            Text(if (easy) "" else "Speed up", style = MaterialTheme.typography.labelMedium, color = Palette.DialSlow, modifier = Modifier.weight(1f))
            Text("Ease off", style = MaterialTheme.typography.labelMedium, color = Palette.DialFast)
        }
    }
}

/** The race so far: the finish time you're on for, and you against the race plan on the way to the line. */
@Composable
private fun RaceProgress(race: RacePlan, s: RunState, ink: Color, sub: Color) {
    val live = s.race
    val metres = race.distanceM * (s.stepProgress.takeIf { it.isFinite() } ?: 0.0)
    Row(Modifier.fillMaxWidth()) {
        Text(if (live != null) "On for " else "Target ", style = MaterialTheme.typography.headlineSmall, color = sub, modifier = Modifier.alignByBaseline())
        Text(Fmt.duration(live?.finishSec ?: race.targetSec), style = MaterialTheme.typography.displaySmall, color = ink, modifier = Modifier.alignByBaseline().weight(1f))
        if (live != null) Text(
            live.words, style = MaterialTheme.typography.titleMedium, modifier = Modifier.alignByBaseline(),
            color = if (live.aheadSec > -RaceLive.ON_PLAN_SEC) Palette.DialOn else Palette.DialSlow,
        )
    }
    Spacer(Modifier.height(6.dp))
    val colour = if (live != null && live.aheadSec <= -RaceLive.ON_PLAN_SEC) Palette.DialSlow else Palette.DialOn
    Canvas(Modifier.fillMaxWidth().height(26.dp)) {
        val cy = size.height / 2
        val h = 8.dp.toPx()
        val pad = 12.dp.toPx()
        val w = size.width - 2 * pad
        fun x(m: Double) = pad + (m / race.distanceM).toFloat().coerceIn(0f, 1f) * w
        drawLine(ink.copy(alpha = 0.2f), Offset(pad, cy), Offset(pad + w, cy), h, StrokeCap.Round)
        if (metres > 0) drawLine(colour, Offset(pad, cy), Offset(x(metres), cy), h, StrokeCap.Round)
        race.blocks().dropLast(1).forEach { b -> drawLine(Palette.Ink, Offset(x(b.toM), cy - h / 2), Offset(x(b.toM), cy + h / 2), 2.dp.toPx()) }
        // where the race plan is now
        if (live != null) {
            val plan = race.distanceAt(race.clockAt(metres) - live.aheadSec)
            drawCircle(Palette.Ink, 8.dp.toPx(), Offset(x(plan), cy))
            drawCircle(ink.copy(alpha = 0.6f), 7.dp.toPx(), Offset(x(plan), cy), style = Stroke(2.5.dp.toPx()))
        }
        drawCircle(colour, 11.dp.toPx(), Offset(x(metres), cy))
        drawCircle(ink, 6.dp.toPx(), Offset(x(metres), cy))
    }
}

@Composable
private fun RoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, ink: Color, small: Boolean = false, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledIconButton(
            onClick = onClick,
            modifier = Modifier.size(if (small) 56.dp else 84.dp),
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = ink, contentColor = Palette.Ink),
        ) { Icon(icon, contentDescription = label, modifier = Modifier.size(if (small) 26.dp else 40.dp)) }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = ink.copy(alpha = 0.7f))
    }
}

@Composable
private fun Total(value: String, label: String, ink: Color, sub: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"), color = ink)
        Text(label, style = MaterialTheme.typography.labelSmall, color = sub)
    }
}

@Composable
private fun GpsBadge(ok: Boolean, ink: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (ok) Palette.Good else Palette.Amber))
        Spacer(Modifier.width(6.dp))
        Text(if (ok) "GPS" else "No GPS", style = MaterialTheme.typography.labelMedium, color = ink)
    }
}
