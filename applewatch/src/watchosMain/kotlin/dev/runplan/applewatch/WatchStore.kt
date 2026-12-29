@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package dev.runplan.applewatch

import dev.runplan.core.TrackCsv
import dev.runplan.core.TrackPoint
import dev.runplan.core.WatchPlan
import dev.runplan.core.WatchRun
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.create
import platform.Foundation.dataWithContentsOfFile
import platform.posix.fclose
import platform.posix.fflush
import platform.posix.fileno
import platform.posix.fopen
import platform.posix.fsync
import platform.posix.fwrite
import platform.posix.memcpy
import platform.posix.remove
import platform.posix.rename

internal fun ByteArray.toNSData(): NSData =
    if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.convert()) }

internal fun NSData.toByteArray(): ByteArray = ByteArray(length.toInt()).also { out ->
    if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
}

/**
 * What the watch keeps, in the same files as the Galaxy Watch app: the plan as the iPhone last sent it,
 * the run being recorded, and finished runs until the iPhone says it has saved them. A run is never
 * deleted before that. Used on the main thread only.
 */
internal class WatchStore(private val dir: String) {
    private val planFile = "$dir/plan.txt"
    private val runs = "$dir/runs"
    /** The run being recorded, in two parts: a small one rewritten each time and a track that only grows. */
    private val head = "$dir/current.head"
    private val track = "$dir/current.track"

    init {
        NSFileManager.defaultManager.createDirectoryAtPath(runs, withIntermediateDirectories = true, attributes = null, error = null)
        recover()
    }

    /** Null until the iPhone has sent something. */
    var plan: WatchPlan? = read(planFile)?.let { runCatching { WatchPlan.decode(it) }.getOrNull() }
        private set

    /** Finished runs the iPhone hasn't got yet. */
    var waiting: Set<String> = ids()
        private set

    private fun ids(): Set<String> = NSFileManager.defaultManager.contentsOfDirectoryAtPath(runs, null).orEmpty()
        .mapNotNull { (it as? String)?.takeIf { n -> n.endsWith(EXT) }?.removeSuffix(EXT) }.toSet()

    /** The app or the watch stopped mid-run: keep what was saved up to then. Runs before any recording can start. */
    private fun recover() {
        val h = read(head) ?: return
        val r = WatchRun.decode(h + (read(track) ?: ByteArray(0))) ?: return
        if (r.sec < 1 || write(runFile(r.id), r.encode())) clearCurrent()
    }

    private fun clearCurrent() { remove(head); remove(track) }

    fun savePlan(p: WatchPlan) {
        plan = p
        write(planFile, p.encode())
        // the iPhone has these now: let them go
        waiting.filter { it in p.saved }.forEach { remove(runFile(it)) }
        waiting = ids()
    }

    /** Save the run so far. [added] are the fixes since the last save; [first] starts afresh. */
    fun saveProgress(run: WatchRun, added: List<TrackPoint>, first: Boolean) {
        if (first) clearCurrent()
        put(track, added.joinToString("") { TrackCsv.line(it) + "\n" }.encodeToByteArray(), "a")
        write(head, run.head().encodeToByteArray())
    }

    /** If this fails the run in progress stays, and is picked up the next time the app starts. */
    fun finish(run: WatchRun) {
        if (write(runFile(run.id), run.encode())) clearCurrent()
        waiting = ids()
    }

    fun discard() = clearCurrent()

    fun runFile(id: String) = "$runs/$id$EXT"

    private fun read(path: String): ByteArray? = NSData.dataWithContentsOfFile(path)?.toByteArray()

    /** Written to one side and swapped in, so a flat battery never leaves half a file. */
    private fun write(path: String, bytes: ByteArray): Boolean = put("$path.tmp", bytes, "w") && rename("$path.tmp", path) == 0

    private fun put(path: String, bytes: ByteArray, mode: String): Boolean {
        val f = fopen(path, mode) ?: return false
        val all = bytes.isEmpty() || bytes.usePinned { fwrite(it.addressOf(0), 1.convert(), bytes.size.convert(), f).toInt() } == bytes.size
        val kept = fflush(f) == 0 && fsync(fileno(f)) == 0
        return fclose(f) == 0 && all && kept
    }

    private companion object { const val EXT = ".run" }
}
