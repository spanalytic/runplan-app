package dev.runplan.app.run

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import dev.runplan.app.MainActivity
import dev.runplan.app.R
import dev.runplan.app.RunPlan
import dev.runplan.app.RunPlanApp
import dev.runplan.app.data.RunRecord
import dev.runplan.core.CoachSettings
import dev.runplan.core.Day
import dev.runplan.core.Fmt
import dev.runplan.core.WatchPlan
import dev.runplan.core.WatchRun
import dev.runplan.core.WearPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.zip.GZIPInputStream

/** What Settings says about the watch. */
enum class WatchStatus { NO_WATCH, NOT_INSTALLED, READY }

/**
 * Keeps a watch that records by itself in step with the phone: it gets the next two weeks of the plan,
 * and its finished runs are saved here like any other. Both travel as data items, which the phone and
 * watch exchange by themselves whenever they are in range. Does nothing without a watch.
 */
object WatchSync {
    /** Set in the watch app's resources. */
    private const val CAPABILITY = "runplan_watch"
    private val lock = Mutex()

    /** Send the plan as it stands now. Sending the same thing again costs nothing. */
    suspend fun sendPlan(ctx: Context) {
        val store = RunPlan.store
        val s = store.state.value
        val plan = WatchPlan.of(
            store.plan.value, s.done, Day.today().epochDay,
            CoachSettings(s.settings.voice, s.settings.paceAlerts, s.settings.splits), s.watchRuns.take(SAVED_SENT),
        )
        runCatching {
            Wearable.getDataClient(ctx).putDataItem(PutDataRequest.create(WearPaths.PLAN).setData(plan.encode()).setUrgent()).await()
        }
    }

    /** Save any runs the watch has handed over, and tell it they're safe. */
    suspend fun takeRuns(ctx: Context) = withContext(Dispatchers.IO) {
        lock.withLock {
            val data = Wearable.getDataClient(ctx)
            val runs = runCatching {
                val items = data.getDataItems(Uri.parse("wear://*${WearPaths.RUN}/"), DataClient.FILTER_PREFIX).await()
                try {
                    items.filter { it.uri.lastPathSegment !in RunPlan.store.state.value.watchRuns }.mapNotNull { it.assets[WearPaths.RUN_ASSET] }.mapNotNull { a ->
                        runCatching {
                            WatchRun.decode(GZIPInputStream(data.getFdForAsset(a).await().inputStream).use { it.readBytes() })
                        }.getOrNull()
                    }
                } finally { items.release() }
            }.getOrDefault(emptyList())
            val added = runs.mapNotNull { RunPlan.store.addWatchRun(it) }
            added.forEach { announce(ctx, it) }
            // the plan that goes back lists the runs saved, so the watch can let them go
            if (added.isNotEmpty()) sendPlan(ctx)
        }
    }

    suspend fun status(ctx: Context): WatchStatus = runCatching {
        val installed = Wearable.getCapabilityClient(ctx).getCapability(CAPABILITY, CapabilityClient.FILTER_ALL).await().nodes
        when {
            installed.isNotEmpty() -> WatchStatus.READY
            Wearable.getNodeClient(ctx).connectedNodes.await().isNotEmpty() -> WatchStatus.NOT_INSTALLED
            else -> WatchStatus.NO_WATCH
        }
    }.getOrDefault(WatchStatus.NO_WATCH)

    @SuppressLint("MissingPermission")
    private fun announce(ctx: Context, r: RunRecord) {
        val open = PendingIntent.getActivity(
            ctx, r.id.hashCode(),
            Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_SUMMARY, r.id).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, RunPlanApp.CHANNEL_WATCH)
            .setSmallIcon(R.drawable.ic_stat_run)
            .setContentTitle("Your watch run is saved")
            .setContentText("${r.title}, ${Fmt.km(r.metres)} km in ${Fmt.duration(r.sec)}")
            .setContentIntent(open)
            .setAutoCancel(true)
            .setColor(ContextCompat.getColor(ctx, R.color.signal))
            // the watch has already said so
            .setLocalOnly(true)
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify("watch-run", r.id.hashCode(), n) }
    }

    /** The watch only has to hear about the runs it may still be holding. */
    private const val SAVED_SENT = 50
}

/** Wakes the app when the watch hands over a run or asks for the plan, even if RunPlan isn't open. */
class WatchListener : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) = runBlocking { WatchSync.takeRuns(applicationContext) }

    override fun onMessageReceived(event: MessageEvent) {
        if (event.path == WearPaths.HELLO) runBlocking {
            WatchSync.takeRuns(applicationContext)
            WatchSync.sendPlan(applicationContext)
        }
    }
}
