package dev.runplan.app.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import dev.runplan.app.AndroidParts

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
actual fun DarkAwakeScreen() {
    val ctx = LocalContext.current
    val hostView = LocalView.current
    DisposableEffect(Unit) {
        hostView.keepScreenOn = true
        val bars = ctx.findActivity()?.window?.let { WindowCompat.getInsetsController(it, hostView) }
        bars?.isAppearanceLightStatusBars = false
        bars?.isAppearanceLightNavigationBars = false
        onDispose {
            hostView.keepScreenOn = false
            bars?.isAppearanceLightStatusBars = true
            bars?.isAppearanceLightNavigationBars = true
        }
    }
}

/** Asks for location (and notification) permission, then starts the service and opens the run screen. */
@Composable
actual fun rememberRunStarter(open: () -> Unit): (String?) -> Unit {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<String?>(null) }

    fun granted(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

    fun go(id: String?) {
        AndroidParts.prepareRun(id)
        open()
    }

    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val location = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            go(pending)
        } else {
            Toast.makeText(ctx, "RunPlan needs precise location to measure pace and distance.", Toast.LENGTH_LONG).show()
        }
    }

    // Google Play's rule: say in the app what location is for, before Android's own question
    var explain by remember { mutableStateOf(false) }
    if (explain) AlertDialog(
        onDismissRequest = { explain = false },
        title = { Text("RunPlan needs your location") },
        text = {
            Text(
                "While you record a run, RunPlan uses your location to measure your distance and pace and to draw your route. " +
                    "This carries on in the background, with the screen off or another app open, and stops when you finish the run.\n\n" +
                    "Your runs are saved on your phone.",
            )
        },
        confirmButton = {
            TextButton(onClick = {
                explain = false
                location.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }) { Text("Continue") }
        },
        dismissButton = { TextButton(onClick = { explain = false }) { Text("Not now") } },
    )

    return { id ->
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            go(id)
        } else {
            pending = id
            explain = true
        }
    }
}

@Composable
actual fun OnBack(enabled: Boolean, action: () -> Unit) = BackHandler(enabled, action)
