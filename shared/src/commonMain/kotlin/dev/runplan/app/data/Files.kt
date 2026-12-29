package dev.runplan.app.data

/** The app's own folder on the phone. Paths are relative to it, like "tracks/123.csv". */
interface Files {
    fun exists(path: String): Boolean
    /** Null when there is no such file. Fails if there is one and it can't be read. */
    fun read(path: String): String?
    /** Writes all of [text] or nothing: a crash never leaves half a file. [flush] waits until it is safely on disk. */
    fun write(path: String, text: String, flush: Boolean = false)
    fun copy(from: String, to: String)
    /** A folder goes with everything in it. */
    fun delete(path: String)
}
