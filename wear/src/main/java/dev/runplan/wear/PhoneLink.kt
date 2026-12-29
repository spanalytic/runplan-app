package dev.runplan.wear

import android.content.Context
import android.net.Uri
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import dev.runplan.core.WatchPlan
import dev.runplan.core.WearPaths
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

/**
 * Keeps the watch and phone in step. The plan and finished runs travel as data items, which the watch
 * passes on by itself whenever the phone is next in range, even if neither app is open.
 */
object PhoneLink {
    private val lock = Mutex()

    /** Ask the phone for the latest plan. Harmless with no phone about. */
    suspend fun hello(ctx: Context) {
        runCatching {
            Wearable.getNodeClient(ctx).connectedNodes.await().forEach { n ->
                runCatching { Wearable.getMessageClient(ctx).sendMessage(n.id, WearPaths.HELLO, ByteArray(0)).await() }
            }
        }
    }

    /** Take in the newest plan, let go of runs the phone has saved, and hand over the rest. */
    suspend fun sync(ctx: Context, store: WatchStore) = lock.withLock {
        val data = Wearable.getDataClient(ctx)
        runCatching { latestPlan(ctx, data) }.getOrNull()?.let { if (it != store.plan.value) store.savePlan(it) }

        val saved = store.plan.value?.saved.orEmpty().toSet()
        val gone = store.waiting.value.filter { it in saved }
        if (gone.isNotEmpty()) {
            store.forget(gone)
            gone.forEach { id -> runCatching { data.deleteDataItems(Uri.parse("wear:${WearPaths.RUN}/$id")).await() } }
        }
        for (id in store.waiting.value) {
            val bytes = store.read(id) ?: continue
            runCatching {
                val put = PutDataRequest.create("${WearPaths.RUN}/$id").putAsset(WearPaths.RUN_ASSET, Asset.createFromBytes(gzip(bytes))).setUrgent()
                data.putDataItem(put).await()
            }
        }
    }

    private suspend fun latestPlan(ctx: Context, data: DataClient): WatchPlan? {
        val items = data.getDataItems(Uri.parse("wear://*${WearPaths.PLAN}")).await()
        val found = try { items.mapNotNull { i -> i.data?.let { (i.uri.host ?: "") to it } } } finally { items.release() }
        if (found.isEmpty()) return null
        // after moving to a new phone the old one's plan can linger: prefer the phone that's here
        val here = if (found.size > 1) runCatching { Wearable.getNodeClient(ctx).connectedNodes.await().map { it.id } }.getOrDefault(emptyList()) else emptyList()
        return WatchPlan.decode((found.firstOrNull { it.first in here } ?: found.last()).second)
    }

    private fun gzip(b: ByteArray): ByteArray = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()
}
