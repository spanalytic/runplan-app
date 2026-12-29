package dev.runplan.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.runplan.app.ui.theme.Palette
import dev.runplan.core.PaceZones
import dev.runplan.core.Paces
import dev.runplan.core.TrackPoint
import dev.runplan.core.Zone

/**
 * Interactive map of a run, the route coloured by the training zone of your pace. [covered] is how much
 * of its bottom has something over it: the iPhone keeps the route and Apple's name clear of that.
 */
@Composable
expect fun RouteMap(points: List<TrackPoint>, paces: Paces?, modifier: Modifier = Modifier, height: Dp = 280.dp, covered: Dp = 0.dp)

/** The colour of each point: the training zone of the pace there. */
internal fun paceColours(points: List<TrackPoint>, paces: Paces?): List<Color> = points.map { p ->
    val pace = if (p.fSpeed.isFinite() && p.fSpeed > 0.5) 1000 / p.fSpeed else Double.NaN
    Palette.zone(paces?.let { PaceZones.of(pace, it) } ?: if (pace.isFinite()) Zone.E else null)
}
