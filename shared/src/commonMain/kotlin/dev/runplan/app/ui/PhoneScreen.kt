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

/**
 * Lets them choose where to save a file called `name`, whose lines `write` hands over one by one (away
 * from the main thread). `done` hears whether it was saved, and nothing if they changed their mind.
 */
@Composable
expect fun rememberFileSaver(): (name: String, write: (line: (String) -> Unit) -> Unit, done: (Boolean) -> Unit) -> Unit

/** A file they chose. */
fun interface ChosenFile {
    /** Reads it a line at a time. Call away from the main thread. */
    fun read(use: (Sequence<String>) -> Unit)
}

/** Lets them choose any file. */
@Composable
expect fun rememberFileChooser(chosen: (ChosenFile) -> Unit): () -> Unit
