package dev.runplan.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.runplan.app.PRIVACY_URL
import dev.runplan.app.RunPlan
import dev.runplan.app.data.AppVersion
import dev.runplan.app.data.BugReport
import dev.runplan.app.run.WatchStatus
import dev.runplan.app.run.WatchSync
import dev.runplan.app.ui.components.rememberToday
import dev.runplan.app.ui.home.Action
import dev.runplan.app.ui.home.Section
import dev.runplan.app.ui.theme.Palette
import dev.runplan.app.widget.HomeWidgets
import dev.runplan.app.widget.WidgetArt
import dev.runplan.app.widget.WidgetKind
import kotlinx.coroutines.launch
import java.io.File

/** The home screen widgets as they'd look now; tapping one adds it. */
@Composable
fun WidgetGallery() {
    val ctx = LocalContext.current
    if (!remember { HomeWidgets.canAdd(ctx) }) return
    val state by RunPlan.store.state.collectAsStateWithLifecycle()
    val plan by RunPlan.store.plan.collectAsStateWithLifecycle()
    val today = rememberToday()
    val views = remember(state, plan, today) { WidgetArt(ctx).let { art -> WidgetKind.entries.associateWith { art.view(it, state, plan, today) } } }
    Section("Home screen widgets")
    Text("Tap one to add it to your home screen.", style = MaterialTheme.typography.bodyMedium, color = Palette.Slate)
    Spacer(Modifier.height(12.dp))
    @Composable
    fun Sample(kind: WidgetKind, modifier: Modifier) {
        val v = views.getValue(kind)
        Image(
            v.picture.asImageBitmap(), contentDescription = "Add the ${kind.title} widget", contentScale = ContentScale.Fit,
            modifier = modifier.aspectRatio(kind.widthDp / kind.heightDp.toFloat()).clip(RoundedCornerShape(22.dp))
                .background(MaterialTheme.colorScheme.surface).clickable { HomeWidgets.add(ctx, kind) },
        )
    }
    Sample(WidgetKind.NEXT, Modifier.fillMaxWidth())
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Sample(WidgetKind.COUNTDOWN, Modifier.weight(1f))
        Sample(WidgetKind.WEEK, Modifier.weight(1f))
    }
}

/** How a watch fits in, and whether one is set up. */
@Composable
fun Watch() {
    val ctx = LocalContext.current
    val status by produceState<WatchStatus?>(null) { value = WatchSync.status(ctx) }
    Section("Watch")
    when (status) {
        WatchStatus.READY -> Text("Your watch has RunPlan and your plan.", style = MaterialTheme.typography.titleMedium, color = Palette.GoodText)
        WatchStatus.NOT_INSTALLED -> Text("RunPlan isn't on your watch yet.", style = MaterialTheme.typography.titleMedium)
        else -> {}
    }
    Text(
        "Press Start wherever you like. Start on your Galaxy Watch and you can leave your phone at home: the run comes over when " +
            "they're next together. Start on your phone and the watch shows the run and buzzes at every change.",
        style = MaterialTheme.typography.bodyMedium, color = Palette.Slate,
    )
}

@Composable
fun ReportProblem() {
    val ctx = LocalContext.current
    val version = remember { AppVersion.installed(ctx).name }
    var crash by remember { mutableStateOf(BugReport.lastCrash(ctx)) }
    Action(
        "Report a problem",
        if (crash != null) "Opens a GitHub issue with your version, phone and the crash from ${crash!!.whenText}"
        else "Opens a GitHub issue with your version and phone filled in",
    ) { BugReport.open(ctx, version) }
    if (crash != null) {
        Action("Clear crash report", "Once you've reported it") {
            BugReport.clearCrash(ctx)
            crash = null
        }
    }
}

@Composable
fun PrivacyPolicy() {
    val ctx = LocalContext.current
    Action("Privacy policy", "What stays on your phone, and what doesn't") {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_URL))) }
    }
}
