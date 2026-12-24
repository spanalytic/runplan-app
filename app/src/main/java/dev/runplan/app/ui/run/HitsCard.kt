package dev.runplan.app.ui.run

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.runplan.app.ui.components.Card
import dev.runplan.app.ui.components.CardTitle
import dev.runplan.app.ui.theme.Palette
import dev.runplan.core.AfterRun
import dev.runplan.core.Fmt
import dev.runplan.core.RunStep
import dev.runplan.core.StepResult
import kotlin.math.abs

/** Room on the left for "quicker" and "slower". */
private val Gutter = 46.dp

/**
 * Each part run at a target pace as a dot against its target band: higher is quicker, a tick when
 * it was on target or ahead, amber when it was slower. Tap a dot for the numbers.
 */
@Composable
fun HitsCard(parts: List<StepResult>, isRace: Boolean) {
    var picked by remember(parts) { mutableStateOf<Int?>(null) }
    // results allow a little either side of the target, so the band drawn does too
    val half = parts.maxOf { (it.slow - it.fast) / 2 } + StepResult.GRACE
    val span = maxOf(parts.maxOf { abs(AfterRun.offTarget(it)) } + 2, half * 2, 14.0)
    val height = if (parts.size == 1) 84.dp else 128.dp
    val dot = if (parts.size <= 8) 30.dp else 22.dp
    val same = parts.all { Fmt.band(it.fast, it.slow) == Fmt.band(parts[0].fast, parts[0].slow) }
    Card {
        CardTitle(if (isRace) "Your race" else AfterRun.title(parts)) {
            Text(
                if (isRace) "against the plan" else if (same) "Target ${Fmt.band(parts[0].fast, parts[0].slow)}" else "against target",
                style = MaterialTheme.typography.titleSmall, color = Palette.GoodText,
            )
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(height)) {
            val band = height * (half / span).toFloat()
            Box(Modifier.align(Alignment.Center).padding(start = Gutter).fillMaxWidth().height(band).clip(RoundedCornerShape(10.dp)).background(Palette.GoodSoft))
            Text("quicker", style = MaterialTheme.typography.labelSmall, color = Palette.Slate, modifier = Modifier.align(Alignment.TopStart))
            Text("slower", style = MaterialTheme.typography.labelSmall, color = Palette.Slate, modifier = Modifier.align(Alignment.BottomStart))
            Row(Modifier.fillMaxWidth().padding(start = Gutter)) {
                parts.forEachIndexed { i, p ->
                    val ok = p.onOrAhead == true
                    val y = (height - dot) / 2 * (AfterRun.offTarget(p) / span).toFloat().coerceIn(-1f, 1f)
                    Box(
                        Modifier.weight(1f).fillMaxHeight()
                            .clickable(remember { MutableInteractionSource() }, indication = null) { picked = if (picked == i) null else i }
                            .clearAndSetSemantics { contentDescription = "${name(p)}, ${Fmt.pace(p.pace)} per kilometre, ${if (ok) "on target" else "slower than target"}" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.offset(y = y).size(dot).clip(CircleShape).background(if (ok) Palette.Good else Palette.Amber)
                                .then(if (picked == i) Modifier.border(3.dp, Palette.Ink, CircleShape) else Modifier),
                            contentAlignment = Alignment.Center,
                        ) { Icon(if (ok) Icons.Filled.Check else Icons.Filled.PriorityHigh, contentDescription = null, tint = Color.White, modifier = Modifier.size(dot * 0.6f)) }
                    }
                }
            }
        }
        if (parts.size <= 10) {
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth().padding(start = Gutter)) {
                parts.forEach { p ->
                    Text(
                        Fmt.pace(p.pace), style = MaterialTheme.typography.headlineSmall, fontSize = if (parts.size <= 6) 22.sp else 16.sp,
                        color = if (p.onOrAhead == true) Palette.Ink else Palette.WarnText, maxLines = 1, softWrap = false,
                        textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
                    )
                }
            }
            if (isRace) Row(Modifier.fillMaxWidth().padding(start = Gutter)) {
                parts.forEach { p ->
                    Text(
                        p.label.removePrefix("Kilometre ").removePrefix("To ").let { if (it.endsWith("km")) it else "$it km" },
                        style = MaterialTheme.typography.labelSmall, color = Palette.Slate, maxLines = 1, softWrap = false,
                        textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        picked?.let { i ->
            val p = parts[i]
            Spacer(Modifier.height(10.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Palette.Paper).padding(12.dp)) {
                Text(name(p), style = MaterialTheme.typography.titleSmall)
                Text("${Fmt.pace(p.pace)}/km, target ${Fmt.band(p.fast, p.slow)}", style = MaterialTheme.typography.bodyMedium)
                Text("${Fmt.km(p.metres)} km in ${Fmt.duration(p.sec)}", style = MaterialTheme.typography.bodyMedium, color = Palette.Slate)
            }
        }
    }
}

private fun name(p: StepResult) = RunStep.shown(p.label)
