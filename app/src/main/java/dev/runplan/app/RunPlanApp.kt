package dev.runplan.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.widget.Toast
import dev.runplan.app.data.BugReport
import dev.runplan.app.data.Store
import dev.runplan.app.widget.HomeWidgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import java.io.File

class RunPlanApp : Application() {
    lateinit var store: Store
        private set

    override fun onCreate() {
        super.onCreate()
        BugReport.install(this)
        instance = this
        store = Store(this)
        store.notices.forEach { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
        Configuration.getInstance().apply {
            userAgentValue = packageName
            osmdroidBasePath = File(cacheDir, "osmdroid")
            osmdroidTileCache = File(cacheDir, "osmdroid/tiles")
        }
        scope.launch(Dispatchers.IO) { runCatching { store.backfillAnalytics() } }
        // keep the home screen widgets in step with runs and plan changes, once a burst of them has settled
        scope.launch {
            combine(store.state, store.plan) { s, p -> listOf(s.done, s.runs.size, p) }.distinctUntilChanged().collectLatest {
                delay(400)
                runCatching { HomeWidgets.refresh(this@RunPlanApp) }
            }
        }
        val notifications = getSystemService(NotificationManager::class.java)
        // Not a "silent" (low importance) channel: phones leave those off the lock screen.
        // It still makes no sound or buzz of its own.
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_RUN, "Active run", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Shows time left, pace and workout time on the lock screen while a run is recording"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            },
        )
        // a channel's importance can't be raised once made, so the first, low one was replaced
        runCatching { notifications.deleteNotificationChannel("run") }
    }

    companion object {
        const val CHANNEL_RUN = "run_live"

        /** Outlives screens and the run service: used for uploads. */
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        lateinit var instance: RunPlanApp
            private set
        val store: Store get() = instance.store
    }
}
