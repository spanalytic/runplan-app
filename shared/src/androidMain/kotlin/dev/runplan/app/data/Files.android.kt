package dev.runplan.app.data

import java.io.File
import java.io.FileOutputStream

/** [Files] in a folder, with plain Java files. */
class FolderFiles(private val dir: File) : Files {
    private fun at(path: String) = File(dir, path)

    override fun exists(path: String) = at(path).exists()
    override fun read(path: String): String? = at(path).takeIf { it.exists() }?.readText()

    /** Writes to a temporary file, then swaps it in. */
    override fun write(path: String, text: String, flush: Boolean) {
        val f = at(path)
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        FileOutputStream(tmp).use { out ->
            val w = out.bufferedWriter()
            w.write(text)
            w.flush()
            if (flush) out.fd.sync()
        }
        if (!tmp.renameTo(f)) { tmp.copyTo(f, overwrite = true); tmp.delete() }
    }

    override fun copy(from: String, to: String) { at(from).copyTo(at(to), overwrite = true) }
    override fun delete(path: String) { at(path).deleteRecursively() }
}
