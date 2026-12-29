@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package dev.runplan.app.data

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSDataWritingAtomic
import platform.Foundation.NSDataWritingFileProtectionCompleteUntilFirstUserAuthentication
import platform.Foundation.NSFileManager
import platform.Foundation.create
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.writeToFile
import platform.posix.memcpy

internal fun ByteArray.toNSData(): NSData =
    if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }

internal fun NSData.toByteArray(): ByteArray = ByteArray(length.toInt()).also { out ->
    if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
}

/** [Files] in a folder on the iPhone. Readable while the phone is locked, so a run keeps saving in a pocket. */
class FolderFiles(private val dir: String) : Files {
    private val fm = NSFileManager.defaultManager
    private fun at(path: String) = "$dir/$path"

    override fun exists(path: String) = fm.fileExistsAtPath(at(path))

    override fun read(path: String): String? {
        if (!exists(path)) return null
        val data = NSData.dataWithContentsOfFile(at(path)) ?: error("Couldn't read $path")
        return data.toByteArray().decodeToString(throwOnInvalidSequence = true)
    }

    override fun write(path: String, text: String, flush: Boolean) {
        val to = at(path)
        fm.createDirectoryAtPath(to.substringBeforeLast('/'), withIntermediateDirectories = true, attributes = null, error = null)
        // atomically: written to a file beside it, then swapped in
        val ok = text.encodeToByteArray().toNSData()
            .writeToFile(to, NSDataWritingAtomic or NSDataWritingFileProtectionCompleteUntilFirstUserAuthentication, null)
        check(ok) { "Couldn't save $path" }
    }

    override fun copy(from: String, to: String) {
        delete(to)
        check(fm.copyItemAtPath(at(from), at(to), null)) { "Couldn't copy $from" }
    }

    override fun delete(path: String) { fm.removeItemAtPath(at(path), null) }
}
