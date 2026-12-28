@file:OptIn(ExperimentalComposeUiApi::class)

package dev.runplan.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.backhandler.BackHandler
import dev.runplan.app.IosApp
import dev.runplan.app.run.IosRun
import dev.runplan.app.run.LocationAnswer
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString

@Composable
actual fun DarkAwakeScreen() = DisposableEffect(Unit) {
    UIApplication.sharedApplication.idleTimerDisabled = true
    IosApp.darkPage = true
    onDispose {
        UIApplication.sharedApplication.idleTimerDisabled = false
        IosApp.darkPage = false
    }
}

@Composable
actual fun rememberRunStarter(open: () -> Unit): (String?) -> Unit = { id ->
    IosRun.location.ask { answer ->
        when (answer) {
            LocationAnswer.YES -> { IosRun.prepare(id); open() }
            LocationAnswer.NO -> settings("RunPlan needs your location to measure pace and distance. In Settings, tap Location and choose While Using the App.")
            LocationAnswer.ONLY_ROUGH -> settings("RunPlan needs your exact location to measure pace and distance. In Settings, tap Location and turn on Precise Location.")
        }
    }
}

private fun settings(message: String) = Alerts.show("Location is off", message, "Open Settings") {
    NSURL.URLWithString(UIApplicationOpenSettingsURLString)?.let { UIApplication.sharedApplication.openURL(it, emptyMap<Any?, Any>(), null) }
}

/** The iPhone's way back is a swipe from the left edge. */
@Composable
actual fun OnBack(enabled: Boolean, action: () -> Unit) = BackHandler(enabled, action)
