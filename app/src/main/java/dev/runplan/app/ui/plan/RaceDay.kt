package dev.runplan.app.ui.plan

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.runplan.app.RunPlanApp
import dev.runplan.app.ui.components.Card
import dev.runplan.app.ui.components.CardTitle
import dev.runplan.app.ui.theme.Palette
import dev.runplan.core.Fmt
import dev.runplan.core.Plan
import dev.runplan.core.RacePlan
import dev.runplan.core.RaceKit
import dev.runplan.core.RaceSplit
import dev.runplan.core.Zone

/** Race day's own page: the target, how to pace each kilometre, how the app helps, and a kit list to tick off. */
@Composable
fun RaceDay(plan: Plan, kit: Set<String>) {
    val race = remember(plan) { RacePlan.of(plan) } ?: return
    val goal = plan.profile.goal
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text("Race day, ${goal.label.let { if (it.endsWith("K")) it else it.lowercase() }}", style = MaterialTheme.typography.displaySmall)
            Spacer(Modifier.height(6.dp))
            Text("Target", style = MaterialTheme.typography.titleSmall, color = Palette.Slate)
            Text(Fmt.duration(race.targetSec), style = MaterialTheme.typography.displayLarge, color = Palette.Signal, maxLines = 1)
        }
        RaceFlag(Modifier.padding(bottom = 6.dp).size(width = 92.dp, height = 112.dp))
    }
    Card {
        CardTitle("Start steady, finish fast")
        Spacer(Modifier.height(14.dp))
        PaceBars(race)
        Spacer(Modifier.height(10.dp))
        Text(
            if (race.blocks().size == race.splits.size) "Pace for each kilometre, and the clock as you finish it"
            else "Pace for every 5 km, and the clock as you finish them",
            style = MaterialTheme.typography.labelMedium, color = Palette.Slate,
        )
    }
    Card {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stage(Icons.AutoMirrored.Filled.DirectionsRun, Palette.zone(Zone.E), "Warm up for 10 minutes")
            Stage(Icons.Filled.TouchApp, Palette.Ink, "Tap Continue as the race starts")
            Stage(Icons.AutoMirrored.Filled.VolumeUp, Palette.Signal, "Hear your finish time every kilometre")
        }
    }
    Card(padding = PaddingValues(horizontal = 18.dp, vertical = 6.dp)) {
        val items = remember(goal) { RaceKit.items(goal) }
        items.forEachIndexed { i, item ->
            val on = item.id in kit
            Row(
                Modifier.fillMaxWidth()
                    .toggleable(on, role = Role.Checkbox) { RunPlanApp.store.tickKit(item.id, it) }
                    .padding(vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(26.dp).clip(CircleShape)
                        .then(if (on) Modifier.background(Palette.Good) else Modifier.border(2.dp, Color(0xFFAEB8C6), CircleShape)),
                    contentAlignment = Alignment.Center,
                ) { if (on) Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp)) }
                Spacer(Modifier.width(12.dp))
                Text(item.text, style = MaterialTheme.typography.titleSmall, color = if (on) Palette.Slate else Palette.Ink)
            }
            if (i < items.lastIndex) HorizontalDivider(color = Palette.Soft)
        }
    }
}

/** One thing that happens on the day, as an icon with a few words. */
@Composable
private fun RowScope.Stage(icon: ImageVector, colour: Color, text: String) {
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(colour), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
    }
}

/** A bar for each kilometre (or 5 km), taller for quicker, with the race clock underneath. */
@Composable
private fun PaceBars(race: RacePlan) {
    val blocks = remember(race) { race.blocks() }
    val quick = blocks.minOf { it.pace }
    val slow = blocks.maxOf { it.pace }
    val roomy = blocks.size <= 6
    val gap = if (roomy) 6.dp else 4.dp
    fun f(b: RaceSplit) = if (slow - quick < 1) 0.5f else ((slow - b.pace) / (slow - quick)).toFloat()
    Row(Modifier.fillMaxWidth().height(112.dp), horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.Bottom) {
        blocks.forEach { b ->
            // paler for the steadier kilometres, solid for the quick finish
            val colour = Palette.Signal.copy(alpha = 0.66f + 0.34f * f(b)).compositeOver(Color.White)
            Box(
                Modifier.weight(1f).height((58 + 54 * f(b)).dp)
                    .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp, bottomStart = 4.dp, bottomEnd = 4.dp))
                    .background(colour).padding(bottom = 6.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Text(Fmt.pace(b.pace), style = MaterialTheme.typography.headlineSmall, fontSize = if (roomy) 24.sp else 15.sp, color = Color.White, maxLines = 1, softWrap = false)
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
        blocks.forEach { b ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                if (blocks.size != race.splits.size) {
                    Text(
                        "${Fmt.km(b.toM, if (b.toM % 1000 == 0.0) 0 else 1)} km", style = MaterialTheme.typography.labelSmall,
                        fontSize = if (roomy) 12.sp else 10.sp, color = Palette.Slate, maxLines = 1, softWrap = false,
                    )
                }
                Text(
                    Fmt.duration(b.clock), style = MaterialTheme.typography.headlineSmall,
                    fontSize = if (roomy) 17.sp else 11.5.sp, lineHeight = 20.sp, maxLines = 1, softWrap = false,
                )
            }
        }
    }
}

/** A blue and white chequered flag. */
@Composable
fun RaceFlag(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val pole = w * 0.06f
        drawLine(Palette.Ink, Offset(pole / 2, pole / 2), Offset(pole / 2, h - pole / 2), pole, StrokeCap.Round)
        val left = pole
        val top = h * 0.04f
        val fh = h * 0.56f
        val wave = h * 0.08f
        val cloth = Path().apply {
            moveTo(left, top)
            cubicTo(w * 0.35f, top - wave, w * 0.6f, top + 2 * wave, w, top + wave * 0.4f)
            lineTo(w, top + fh + wave * 0.4f)
            cubicTo(w * 0.6f, top + fh + 2 * wave, w * 0.35f, top + fh - wave, left, top + fh)
            close()
        }
        clipPath(cloth) {
            drawRect(Palette.Signal, Offset(left, 0f), Size(w - left, h))
            val cw = (w - left) / 4
            val ch = fh / 3
            for (i in 0 until 4) for (j in -1..4) if ((i + j) % 2 != 0) {
                // each column follows the wave of the cloth
                val dy = listOf(-0.3f, 0.25f, 0.85f, 0.75f)[i] * wave
                drawRect(Color.White, Offset(left + i * cw, top + j * ch + dy), Size(cw, ch))
            }
        }
        drawPath(cloth, Palette.Signal, style = Stroke(w * 0.022f))
    }
}
