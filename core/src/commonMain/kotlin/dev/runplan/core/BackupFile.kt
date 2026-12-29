package dev.runplan.core

/** A backup that can't be used. The message is shown to the user as it is. */
class BackupException(message: String) : Exception(message)

/**
 * The backup file: everything needed to carry on in another copy of the app. Plain text, one item
 * per line, so a long history never has to fit in memory and any platform can read it:
 *
 *     RunPlan backup 1
 *     {the app's state as JSON, on one line}
 *     track <run id>
 *     <the run's GPS track, as CSV lines>
 *     …
 *     end <number of tracks>
 *
 * The last line is how a file that was cut short is told from a whole one.
 */
object BackupFile {
    private const val NAME = "RunPlan backup "
    private const val VERSION = 1
    private const val TRACK = "track "
    private const val END = "end "
    /** Run ids become file names, so nothing that could point somewhere else. */
    private val SAFE_ID = Regex("[A-Za-z0-9_-]{1,64}")

    fun fileName(date: String) = "runplan-backup-$date.runplan"

    /** Writes a backup, a line at a time. [state] is the app's JSON. */
    fun write(state: String, tracks: Sequence<Pair<String, Sequence<String>>>, line: (String) -> Unit) {
        require('\n' !in state) { "The state must be on one line." }
        line("$NAME$VERSION")
        line(state)
        var n = 0
        tracks.forEach { (id, rows) ->
            require(SAFE_ID.matches(id)) { "Not a run id: $id" }
            line(TRACK + id)
            rows.forEach { if (it.isNotEmpty()) line(it) }
            n++
        }
        line("$END$n")
    }

    /**
     * Reads a backup, handing over each track line as it comes, and returns the app's JSON.
     * Nothing handed over may be used until this returns: only then is the file known to be whole.
     * @throws BackupException if it isn't a backup, is from a newer app, or was cut short
     */
    fun read(lines: Sequence<String>, track: (id: String, line: String) -> Unit): String {
        val it = lines.iterator()
        val head = if (it.hasNext()) it.next() else ""
        if (!head.startsWith(NAME)) throw BackupException("That file isn't a RunPlan backup.")
        val version = head.removePrefix(NAME).trim().toIntOrNull() ?: throw BackupException("That file isn't a RunPlan backup.")
        if (version > VERSION) throw BackupException("That backup is from a newer version of RunPlan. Update the app, then try again.")
        val state = if (it.hasNext()) it.next() else throw BackupException(CUT_SHORT)
        var id: String? = null
        var n = 0
        while (it.hasNext()) {
            val l = it.next()
            when {
                l.startsWith(TRACK) -> {
                    id = l.removePrefix(TRACK).trim()
                    if (!SAFE_ID.matches(id)) throw BackupException("That backup is damaged.")
                    n++
                }
                l.startsWith(END) -> {
                    if (l.removePrefix(END).trim().toIntOrNull() != n) throw BackupException("That backup is damaged.")
                    return state
                }
                l.isEmpty() -> Unit
                else -> track(id ?: throw BackupException("That backup is damaged."), l)
            }
        }
        throw BackupException(CUT_SHORT)
    }

    private const val CUT_SHORT = "That backup is incomplete. Save it again from the other app, then try again."
}
