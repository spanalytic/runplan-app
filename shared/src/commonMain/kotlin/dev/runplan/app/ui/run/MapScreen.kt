package dev.runplan.app.ui.run

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.runplan.app.RunPlan
import dev.runplan.app.ui.components.RouteMap
import dev.runplan.app.ui.home.RunNumbers
import dev.runplan.app.ui.theme.Palette
import dev.runplan.core.PaceZones
import dev.runplan.core.Paces
import dev.runplan.core.TrackPoint
import dev.runplan.core.Zone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.IO

/** Full-screen, pannable map of one run. */
@Composable
fun MapScreen(id: String, onBack: () -> Unit) {
    val state by RunPlan.store.state.collectAsStateWithLifecycle()
    val plan by RunPlan.store.plan.collectAsStateWithLifecycle()
    val r = state.runs.firstOrNull { it.id == id }
    val track by produceState(emptyList<TrackPoint>(), id) {
        value = withContext(Dispatchers.IO) { RunPlan.store.readTrack(id) }
    }
    var covered by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize().background(Palette.Paper)) {
        if (track.size >= 2) RouteMap(track, plan?.paces, height = maxHeight, covered = covered)
        FilledIconButton(
            onClick = onBack,
            modifier = Modifier.statusBarsPadding().padding(12.dp),
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White, contentColor = Palette.Ink),
        ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        if (r != null) {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { covered = with(density) { it.height.toDp() } }.background(Color.White)
                    .navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                RunNumbers(r)
                Spacer(Modifier.height(8.dp))
                PaceLegend(track, plan?.paces)
            }
        }
    }
}

/** What the route's colours mean: the kinds of running whose pace shows up in this run. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaceLegend(track: List<TrackPoint>, paces: Paces?) {
    if (paces == null) return
    val zones = remember(track, paces) {
        track.mapNotNull { p -> if (p.fSpeed.isFinite() && p.fSpeed > 0.5) PaceZones.of(1000 / p.fSpeed, paces) else null }.toSet()
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Zone.entries.filter { it in zones }.forEach { z ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(Palette.zone(z)))
                Spacer(Modifier.width(5.dp))
                Text(z.label, style = MaterialTheme.typography.labelSmall, color = Palette.Slate)
            }
        }
    }
}
