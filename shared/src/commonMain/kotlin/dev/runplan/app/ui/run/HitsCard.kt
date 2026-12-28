package dev.runplan.app.ui.run

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardDoubleArrowRight
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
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

/** The target itself; the few seconds either side that still count are drawn in the paler [Palette.GoodSoft]. */
private val Target = Color(0xFFC3E5D6)
/** Room at each end of a line, so a dot at the very end isn't cut off. */
private val Inset = 8.dp
/** More parts than this start folded to the first [FOLDED]. */
private const val MOST = 12
private const val FOLDED = 10

/**
 * Each part run at a target pace on its own line from slower to quicker, over a green stripe that is
 * the target, with its pace and a tick when it was on target, an arrow when it was quicker (which
 * counts too) or an amber mark when it was slower. Paler edges on the stripe are the few seconds that
 * still count, so a ticked dot is always on green. Tap a line for the numbers.
 */
@Composable
fun HitsCard(parts: List<StepResult>, isRace: Boolean) {
    var picked by remember(parts) { mutableStateOf<Int?>(null) }
    var all by remember(parts) { mutableStateOf(parts.size <= MOST) }
    val line = remember(parts) { AfterRun.TargetLine(parts) }
    val shown = if (all) parts else parts.take(FOLDED)
    // one stripe down the card, unless some targets are wider than others
    val joined = parts.all { line.band(it).let { b -> abs(b.start - line.band(parts[0]).start) < 0.002 } }
    val size = if (parts.size <= 6) 21.sp else 18.sp
    // the columns either side of the lines grow with the phone's text size
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val rowHeight = maxOf(if (parts.size <= 6) 34.dp else 28.dp, 26.dp * scale)
    val left = if (parts.size == 1) 0.dp else (if (isRace) 42.dp else 22.dp) * scale
    // targets that change from part to part (a race speeds up) are given beside each line instead of over the stripe
    val own = if (line.target != null) 0.dp else (if (isRace) 38.dp else 66.dp) * scale
    val right = (if (parts.any { it.pace >= 599.5 }) 58.dp else 46.dp) * scale

    Card {
        CardTitle(if (isRace) "Your race" else AfterRun.title(parts)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(14.dp).clip(RoundedCornerShape(4.dp)).background(Target))
                Text(if (isRace) "race plan" else "target", style = MaterialTheme.typography.titleSmall, color = Palette.GoodText)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.width(left))
            if (own > 0.dp) Text(if (isRace) "plan" else "target", style = MaterialTheme.typography.labelSmall, color = Palette.GoodText, maxLines = 1, softWrap = false, modifier = Modifier.width(own))
            LineHeader(line, parts[0], Modifier.weight(1f))
            Spacer(Modifier.width(right + 22.dp))
        }
        Spacer(Modifier.height(4.dp))
        shown.forEachIndexed { i, p ->
            val ok = p.onOrAhead == true
            val said = "${name(p)}, ${Fmt.pace(p.pace)} per kilometre, ${if (p.hit == true) "on target" else if (ok) "quicker than target" else "slower than target"}"
            fun tap() { picked = if (picked == i) null else i }
            Row(
                Modifier.fillMaxWidth().height(rowHeight)
                    .clickable(remember { MutableInteractionSource() }, indication = null) { tap() }
                    .clearAndSetSemantics { contentDescription = said; onClick("Show the numbers") { tap(); true } },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (parts.size > 1) Text(
                    if (isRace) kilometre(p) else "${i + 1}",
                    style = MaterialTheme.typography.labelMedium, color = if (picked == i) Palette.Ink else Palette.Slate, maxLines = 1, softWrap = false, modifier = Modifier.width(left),
                )
                if (own > 0.dp) Text(
                    if (isRace) Fmt.pace((p.fast + p.slow) / 2) else Fmt.band(p.fast, p.slow),
                    style = if (isRace) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall, color = Palette.GoodText, maxLines = 1, softWrap = false, modifier = Modifier.width(own),
                )
                TargetRow(line, p, ok, first = i == 0 || !joined, last = i == shown.lastIndex || !joined, picked = picked == i, Modifier.weight(1f).fillMaxHeight())
                Text(
                    Fmt.pace(p.pace), style = MaterialTheme.typography.headlineSmall, fontSize = size, color = if (ok) Palette.Ink else Palette.WarnText,
                    maxLines = 1, softWrap = false, textAlign = TextAlign.End, modifier = Modifier.width(right),
                )
                Spacer(Modifier.width(6.dp))
                Box(Modifier.size(16.dp).clip(CircleShape).background(if (ok) Palette.Good else Palette.Amber), contentAlignment = Alignment.Center) {
                    Icon(if (p.hit == true) Icons.Filled.Check else if (ok) Icons.Filled.KeyboardDoubleArrowRight else Icons.Filled.PriorityHigh, contentDescription = null, tint = Color.White, modifier = Modifier.size(11.dp))
                }
            }
        }
        // only said when a dot sits there
        if (shown.any { it.hit == true && line.at(it) !in line.band(it) }) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.padding(start = left), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(12.dp).clip(RoundedCornerShape(4.dp)).background(Palette.GoodSoft))
                Text("within ${StepResult.GRACE.toInt()} seconds, still counts", style = MaterialTheme.typography.labelSmall, color = Palette.Slate)
            }
        }
        if (!all) TextButton(onClick = { all = true }, contentPadding = PaddingValues(0.dp)) { Text("Show all ${parts.size}") }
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

/** One part: the line, its piece of the green stripe and the dot. */
@Composable
private fun TargetRow(line: AfterRun.TargetLine, p: StepResult, ok: Boolean, first: Boolean, last: Boolean, picked: Boolean, modifier: Modifier) {
    Canvas(modifier) {
        val pad = Inset.toPx()
        fun x(at: Double) = pad + at.toFloat() * (size.width - 2 * pad)
        val gap = if (first && last) 2.dp.toPx() else 0f
        val top = if (first) CornerRadius(8.dp.toPx()) else CornerRadius.Zero
        val end = if (last) CornerRadius(8.dp.toPx()) else CornerRadius.Zero
        fun stripe(r: ClosedFloatingPointRange<Double>, top: CornerRadius, end: CornerRadius, color: Color) = drawPath(
            Path().apply { addRoundRect(RoundRect(Rect(Offset(x(r.start), gap), Size(x(r.endInclusive) - x(r.start), size.height - 2 * gap)), top, top, end, end)) }, color,
        )
        stripe(line.allowed(p), top, end, Palette.GoodSoft)
        stripe(line.band(p), CornerRadius.Zero, CornerRadius.Zero, Target)
        val y = size.height / 2
        drawLine(Palette.Slate.copy(alpha = if (picked) 0.45f else 0.18f), Offset(1.dp.toPx(), y), Offset(size.width - 1.dp.toPx(), y), 2.dp.toPx(), StrokeCap.Round)
        val dot = Offset(x(line.at(p)), y)
        drawCircle(Color.White, 7.5.dp.toPx(), dot)
        drawCircle(if (ok) Palette.Good else Palette.Amber, 5.5.dp.toPx(), dot)
    }
}

/**
 * "slower 5:24 5:14 quicker" over the lines, each time over its end of the green stripe. The words
 * move to a row above when large text leaves no room beside the times.
 */
@Composable
private fun LineHeader(line: AfterRun.TargetLine, any: StepResult, modifier: Modifier) {
    val target = line.target
    Layout(
        modifier = modifier,
        content = {
            Text("slower", style = MaterialTheme.typography.labelSmall, color = Palette.Slate, maxLines = 1, softWrap = false)
            Text("quicker", style = MaterialTheme.typography.labelSmall, color = Palette.Slate, maxLines = 1, softWrap = false)
            if (target != null) listOf(target.slow, target.fast).forEach {
                Text(Fmt.pace(it), style = MaterialTheme.typography.headlineSmall, fontSize = 17.sp, lineHeight = 20.sp, color = Palette.GoodText, maxLines = 1, softWrap = false)
            }
        },
    ) { ms, c ->
        val ps = ms.map { it.measure(Constraints()) }
        val (slower, quicker) = ps
        val w = c.maxWidth
        val gap = 6.dp.roundToPx()
        // very large text: "quicker" drops below "slower" rather than running into it
        val drop = if (slower.width + gap + quicker.width > w) slower.height else 0
        val words = drop + maxOf(slower.height, quicker.height)
        if (ps.size < 4) return@Layout layout(w, words) { slower.place(0, 0); quicker.place(w - quicker.width, drop) }
        val (slow, fast) = ps.drop(2)
        val pad = Inset.toPx()
        fun x(at: Double) = pad + at.toFloat() * (w - 2 * pad)
        val band = line.band(any)
        // centred over the stripe's ends, but never touching each other
        val mid = (x(band.start) + x(band.endInclusive)) / 2
        val slowX = minOf(x(band.start) - slow.width / 2f, mid - gap / 2f - slow.width).toInt()
        val fastX = maxOf(x(band.endInclusive) - fast.width / 2f, mid + gap / 2f).toInt()
        val beside = slower.width + gap <= slowX && fastX + fast.width + gap <= w - quicker.width
        val times = maxOf(slow.height, fast.height)
        val timesY = if (beside) 0 else words + 2.dp.roundToPx()
        layout(w, timesY + times) {
            val wordsY = if (beside) (times - words) / 2 + 1.dp.roundToPx() else 0
            slower.place(0, wordsY); quicker.place(w - quicker.width, wordsY + drop)
            slow.place(slowX, timesY); fast.place(fastX, timesY)
        }
    }
}

/** "3 km" for a race's third kilometre, "15 km" for the 5 km up to there. */
private fun kilometre(p: StepResult) = p.label.removePrefix("Kilometre ").removePrefix("To ").let { if (it.endsWith("km")) it else "$it km" }

private fun name(p: StepResult) = RunStep.shown(p.label)
