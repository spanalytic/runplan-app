package dev.runplan.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BackupFileTest {
    private val state = """{"runs":[{"id":"1766","note":"track 5 end 1\n"}]}"""
    private val tracks = linkedMapOf(
        "1766000000000" to listOf("t_ms,lat,lon", "1,52.1,-1.2", "2,52.2,-1.3"),
        "1766100000000" to listOf("t_ms,lat,lon", "5,-33.1,18.2"),
    )

    private fun backup(): List<String> = buildList {
        BackupFile.write(state, tracks.asSequence().map { (id, l) -> id to l.asSequence() }) { add(it) }
    }

    private fun read(lines: List<String>): Pair<String, Map<String, List<String>>> {
        val got = linkedMapOf<String, MutableList<String>>()
        val s = BackupFile.read(lines.asSequence()) { id, l -> got.getOrPut(id) { mutableListOf() } += l }
        return s to got
    }

    @Test fun comesBackAsItWentIn() {
        val (s, t) = read(backup())
        assertEquals(state, s)
        assertEquals<Map<String, List<String>>>(tracks, t)
    }

    @Test fun aBackupWithNoRunsIsFine() {
        val lines = buildList { BackupFile.write("{}", emptySequence()) { add(it) } }
        assertEquals("{}" to emptyMap(), read(lines))
    }

    @Test fun aFileCutShortIsRefused() {
        val whole = backup()
        for (n in 1 until whole.size) {
            val e = assertFailsWith<BackupException>("cut to $n lines") { read(whole.take(n)) }
            assertTrue("incomplete" in e.message!!, e.message)
        }
    }

    @Test fun otherFilesAndNewerBackupsAreRefused() {
        assertFailsWith<BackupException> { read(emptyList()) }
        assertFailsWith<BackupException> { read(listOf("PK\u0003\u0004", "x")) }
        val newer = listOf("RunPlan backup 2") + backup().drop(1)
        assertTrue("newer" in assertFailsWith<BackupException> { read(newer) }.message!!)
    }

    @Test fun aTrackCannotBeWrittenOutsideItsFolder() {
        for (id in listOf("../state", "a/b", "", "x.csv")) {
            assertFailsWith<BackupException>(id) { read(listOf("RunPlan backup 1", "{}", "track $id", "1,2,3", "end 1")) }
            assertFailsWith<IllegalArgumentException>(id) { BackupFile.write("{}", sequenceOf(id to emptySequence())) { } }
        }
    }

    @Test fun missingTracksAreNoticed() {
        val lines = backup()
        assertFailsWith<BackupException> { read(lines.filterIndexed { i, _ -> i !in 5..6 }) }
    }
}
