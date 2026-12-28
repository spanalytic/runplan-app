package dev.runplan.wear

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class WatchApp : Application() {
    lateinit var store: WatchStore
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        store = WatchStore(filesDir)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_RUN, "Active run", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Brings you back to the run while it is recording" },
        )
    }

    companion object {
        const val CHANNEL_RUN = "run"
        /** Outlives the screen and the recording service: finishes saving and sending a run. */
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        lateinit var instance: WatchApp
            private set
        val store: WatchStore get() = instance.store
    }
}
