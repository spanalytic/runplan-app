package dev.runplan.app.ui

import androidx.compose.runtime.Composable

/** While shown: keeps the screen awake, and turns the clock and battery at the top white for a dark page. */
@Composable
expect fun DarkAwakeScreen()

/**
 * Starts a run: asks for location the first time, gets the recording ready, then calls [open] to
 * show the run screen. The run is a session's id, a workout they built, or null for a free run.
 */
@Composable
expect fun rememberRunStarter(open: () -> Unit): (String?) -> Unit

/** The phone's own way back (Android's back gesture or button) does [action] instead while [enabled]. */
@Composable
expect fun OnBack(enabled: Boolean, action: () -> Unit)
