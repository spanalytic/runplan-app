package dev.runplan.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.runplan.app.ui.theme.Palette
import dev.runplan.core.DayDot
import dev.runplan.core.PlanView

/** The white rounded card every page is built from, with the gap above it. */
@Composable
fun Card(
    background: Color = MaterialTheme.colorScheme.surface,
    padding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Spacer(Modifier.height(14.dp))
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(background).padding(padding),
        content = content,
    )
}

/** A card's title, with an optional chip or value on the right. */
@Composable
fun CardTitle(title: String, right: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
        right()
    }
}

/** A rounded bar filled to [fraction]. */
@Composable
fun FillBar(fraction: Float, track: Color = Palette.Soft, fill: Color = Palette.Signal, height: Dp = 10.dp) {
    Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(height / 2)).background(track)) {
        if (fraction > 0f) Box(Modifier.fillMaxWidth(fraction.coerceIn(0.03f, 1f)).height(height).clip(RoundedCornerShape(height / 2)).background(fill))
    }
}

/** A short label in a pill: green with a tick when good, amber when it needs a look, blue otherwise (with an optional [icon]). */
@Composable
fun Chip(text: String, good: Boolean?, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    val (bg, fg, dot) = when (good) {
        true -> Triple(Palette.GoodSoft, Palette.GoodText, Palette.Good)
        false -> Triple(Palette.WarnSoft, Palette.WarnText, Palette.Amber)
        null -> Triple(Palette.BlueSoft, Palette.BlueText, Palette.Signal)
    }
    Row(
        modifier.clip(RoundedCornerShape(50)).background(bg).padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            good != null -> {
                Box(Modifier.size(16.dp).clip(CircleShape).background(dot), contentAlignment = Alignment.Center) {
                    Icon(if (good) Icons.Filled.Check else Icons.Filled.PriorityHigh, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                }
                Spacer(Modifier.width(6.dp))
            }
            icon != null -> {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(5.dp))
            }
            else -> Spacer(Modifier.width(4.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1)
    }
}

private val DAY_LETTERS = listOf("M", "T", "W", "T", "F", "S", "S")

/**
 * Monday to Sunday of a week: a dot per day, coloured by session, ticked when done. With
 * [highlight] today sits on a blue tile. [dayModifier] can make a day tappable.
 */
@Composable
fun WeekStrip(days: List<DayDot>, highlight: Boolean = false, dayModifier: (DayDot) -> Modifier = { Modifier }) {
    Row(Modifier.fillMaxWidth()) {
        days.forEachIndexed { i, d ->
            val desc = when {
                d.workout != null && d.done -> "${d.workout!!.type.label}, done"
                d.workout != null -> d.workout!!.type.label
                d.ran -> "Run"
                else -> "Rest"
            }
            Column(
                Modifier.weight(1f)
                    .then(if (highlight) Modifier.clip(RoundedCornerShape(14.dp)).background(if (d.today) Palette.BlueSoft else Color.Transparent) else Modifier)
                    .then(dayModifier(d))
                    .then(if (highlight) Modifier.padding(vertical = 8.dp) else Modifier)
                    .semantics(mergeDescendants = true) { contentDescription = desc },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    DAY_LETTERS[i], style = MaterialTheme.typography.labelLarge,
                    color = if (d.today) Palette.Ink else Palette.Slate,
                    fontWeight = if (d.today) FontWeight.Bold else FontWeight.Medium,
                )
                Spacer(Modifier.height(6.dp))
                Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                    val c = d.workout?.let { Palette.zone(PlanView.keyZone(it)) } ?: Color.Transparent
                    val past = d.epochDay < (days.firstOrNull { it.today }?.epochDay ?: d.epochDay)
                    when {
                        d.workout != null && d.done -> Ticked(c)
                        d.workout != null -> Box(Modifier.fillMaxSize().border(3.dp, if (past) c.copy(alpha = 0.4f) else c, CircleShape))
                        d.ran -> Ticked(Palette.Slate)
                        d.today && !highlight -> Box(Modifier.fillMaxSize().border(2.dp, Palette.Ink, CircleShape))
                        else -> Box(Modifier.size(6.dp).clip(CircleShape).background(if (highlight) Palette.Line else Palette.Soft))
                    }
                }
            }
        }
    }
}

@Composable
private fun Ticked(c: Color) {
    Box(Modifier.fillMaxSize().clip(CircleShape).background(c), contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
    }
}
