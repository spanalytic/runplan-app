package dev.runplan.app

import android.annotation.SuppressLint
import android.content.Context

/** What the shared code needs from Android's app. Set when the app starts. */
@SuppressLint("StaticFieldLeak")   // the application context lives as long as the app
object AndroidParts {
    lateinit var context: Context
    /** Gets the recording service ready for a session (or null for a free run). */
    lateinit var prepareRun: (String?) -> Unit
}
