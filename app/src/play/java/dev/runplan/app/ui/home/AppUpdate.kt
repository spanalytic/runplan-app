package dev.runplan.app.ui.home

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.runplan.app.data.AppVersion
import dev.runplan.app.ui.theme.Palette

/** The version. Google Play does the updating, so there is nothing to check here (see src/direct). */
@Composable
internal fun AppUpdate() {
    val ctx = LocalContext.current
    val installed = remember { AppVersion.installed(ctx) }
    Text("Version ${installed.name}. Updates come from Google Play.", style = MaterialTheme.typography.bodyMedium, color = Palette.Slate)
}
