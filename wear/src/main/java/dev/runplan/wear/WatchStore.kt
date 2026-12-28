package dev.runplan.wear

import dev.runplan.core.TrackCsv
import dev.runplan.core.TrackPoint
import dev.runplan.core.WatchPlan
import dev.runplan.core.WatchRun
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * What the watch keeps: the plan as the phone last sent it, the run being recorded, and finished runs
 * until the phone says it has saved them. A run is never deleted before that.
 */
class WatchStore(private val dir: File) {
    private val planFile = File(dir, "plan.txt")
    private val runs = File(dir, "runs").apply { mkdirs() }
    /** The run being recorded, in two parts: a small one rewritten each time and a track that only grows. */
    private val head = File(dir, "current.head")
    private val track = File(dir, "current.track")
    /** One at a time and in order, so a save under way can't bring back a run just finished or discarded. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val io = Dispatchers.IO.limitedParallelism(1)

    private val _plan = MutableStateFlow(if (planFile.exists()) runCatching { WatchPlan.decode(planFile.readBytes()) }.getOrNull() else null)
    /** Null until the phone has sent something. */
    val plan: StateFlow<WatchPlan?> = _plan.asStateFlow()

    /** Set when the last recording was cut off and has been saved as far as it got. */
    var recovered: WatchRun? = null
        private set

    init { recover() }

    private val _waiting = MutableStateFlow(ids())
    /** Finished runs the phone hasn't got yet. */
    val waiting: StateFlow<Set<String>> = _waiting.asStateFlow()

    private fun ids(): Set<String> = runs.list().orEmpty().filter { it.endsWith(EXT) }.map { it.removeSuffix(EXT) }.toSet()

    /** The app or the watch stopped mid-run: keep what was saved up to then. Runs before any recording can start. */
    private fun recover() {
        if (!head.exists()) return
        runCatching {
            val r = WatchRun.decode(head.readBytes() + if (track.exists()) track.readBytes() else ByteArray(0)) ?: return
            if (r.sec >= 1) { write(File(runs, r.id + EXT), r.encode()); recovered = r }
            clearCurrent()
        }
    }

    private fun clearCurrent() { head.delete(); track.delete() }

    /** Written to one side and swapped in, so a flat battery never leaves half a file. */
    private fun write(f: File, bytes: ByteArray) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        FileOutputStream(tmp).use { it.write(bytes); it.fd.sync() }
        if (!tmp.renameTo(f)) { tmp.copyTo(f, overwrite = true); tmp.delete() }
    }

    suspend fun savePlan(p: WatchPlan) {
        withContext(io) { runCatching { write(planFile, p.encode()) } }
        _plan.value = p
    }

    /** Save the run so far. [added] are the fixes since the last save; [first] starts afresh. */
    suspend fun saveProgress(run: WatchRun, added: List<TrackPoint>, first: Boolean) = withContext(io) {
        runCatching {
            if (first) clearCurrent()
            FileOutputStream(track, true).bufferedWriter().use { w -> added.forEach { w.write(TrackCsv.line(it) + "\n") } }
            write(head, run.head().toByteArray())
        }
    }

    suspend fun finish(run: WatchRun) = withContext(io) {
        // if this fails the run in progress stays, and is picked up the next time the app starts
        runCatching { write(File(runs, run.id + EXT), run.encode()) }.onSuccess { clearCurrent() }
        _waiting.value = ids()
    }

    suspend fun discard() = withContext(io) { clearCurrent() }

    suspend fun read(id: String): ByteArray? = withContext(io) { runCatching { File(runs, id + EXT).readBytes() }.getOrNull() }

    /** The phone has these: let them go. */
    suspend fun forget(ids: Collection<String>) = withContext(io) {
        ids.forEach { File(runs, it + EXT).delete() }
        _waiting.value = ids()
    }

    private companion object { const val EXT = ".run" }
}
