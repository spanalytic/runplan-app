package dev.runplan.app.ui.home

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.runplan.app.data.AppVersion
import dev.runplan.app.data.Updater
import dev.runplan.app.ui.theme.Palette
import kotlinx.coroutines.launch
import java.io.File

private sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val v: AppVersion) : UpdateState
    data class Downloading(val progress: Float) : UpdateState
    data class Ready(val apk: File) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/** The version, and updating from GitHub. The Google Play version has its own (src/play). */
@Composable
internal fun AppUpdate() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val installed = remember { AppVersion.installed(ctx) }
    var state by remember { mutableStateOf<UpdateState>(UpdateState.Idle) }

    fun check() {
        state = UpdateState.Checking
        scope.launch {
            state = runCatching { Updater.latest() }.fold(
                { v -> if (v.code > installed.code) UpdateState.Available(v) else UpdateState.UpToDate },
                { e -> UpdateState.Failed(e.message ?: "Couldn't check for updates.") },
            )
        }
    }

    fun install(apk: File) {
        if (Updater.canInstall(ctx)) Updater.install(ctx, apk) else Updater.requestInstallPermission(ctx)
    }

    Text("Version ${installed.name}", style = MaterialTheme.typography.bodyMedium, color = Palette.Slate)
    when (val st = state) {
        UpdateState.Idle -> Action("Check for updates", "Downloads the latest build from GitHub") { check() }
        UpdateState.Checking -> Text("Checking…", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 12.dp))
        UpdateState.UpToDate -> Action("You're up to date", "Tap to check again") { check() }
        is UpdateState.Available -> Action("Version ${st.v.name} is available", "Tap to download and install. Your plan and runs are kept.") {
            state = UpdateState.Downloading(0f)
            scope.launch {
                state = runCatching { Updater.download(ctx) { p -> state = UpdateState.Downloading(p) } }.fold(
                    { apk -> install(apk); UpdateState.Ready(apk) },
                    { e -> UpdateState.Failed(e.message ?: "Download failed.") },
                )
            }
        }
        is UpdateState.Downloading -> Text(
            "Downloading… ${(st.progress * 100).toInt()}%",
            style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 12.dp),
        )
        is UpdateState.Ready -> Action(
            "Install update",
            if (Updater.canInstall(ctx)) "Android will ask you to confirm the update"
            else "First allow RunPlan to install apps on the screen that opens, then come back and tap again",
        ) { install(st.apk) }
        is UpdateState.Failed -> Action("Update failed", "${st.message} Tap to try again.") { check() }
    }
}
