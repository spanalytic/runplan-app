package dev.runplan.app.data

import dev.runplan.core.BackupException
import dev.runplan.core.Distance
import dev.runplan.core.Goal
import dev.runplan.core.Profile
import dev.runplan.core.StepResult
import dev.runplan.core.TrackPoint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A phone's folder, in memory. */
class MemoryFiles : Files {
    val all = linkedMapOf<String, String>()
    override fun exists(path: String) = path in all
    override fun read(path: String) = all[path]
    override fun write(path: String, text: String, flush: Boolean) { all[path] = text }
    override fun copy(from: String, to: String) { all[to] = all.getValue(from) }
    override fun delete(path: String) { all.keys.removeAll { it == path || it.startsWith("$path/") } }
}

class StoreTest {
    // Monday 7 December 2026, racing ten weeks on
    private val monday = 20794L
    private val profile = Profile(Distance.K5, 1650.0, Goal.K10, monday, monday + 69, listOf(1, 3, 5, 6), 24.0)
    private val track = (0..600).map { TrackPoint(500_000L + it * 1000, 51.5 + it * 27e-6, -0.15, 20.0, 4f, 3f, 0.3f, it * 3.0, 51.5 + it * 27e-6, -0.15, 3.0) }

    private fun run(id: String, day: Long, workout: String? = null) = RunRecord(
        id, day, workout, "Easy run", id.toLong(), 600.0, 1800.0,
        listOf(StepResult("Easy", "E", 385.0, Double.NaN, 600.0, 1800.0)), listOf(333.0), startClockMs = 500_000, stepStartsMs = listOf(500_000),
    )

    @Test fun everythingIsThereNextTime() {
        val files = MemoryFiles()
        val a = Store(files)
        a.setProfile(profile)
        val session = a.plan.value!!.workouts.first()
        a.addRun(run("1796600000000", session.epochDay, session.id), track)
        a.setSettings(Settings(voice = false))
        val b = Store(files)
        assertEquals(a.state.value, b.state.value)
        assertEquals(a.plan.value, b.plan.value)
        assertTrue(session.id in b.state.value.done)
        assertEquals(track, b.readTrack("1796600000000"))
        assertTrue(b.notices.isEmpty())
    }

    @Test fun aBackupMovesAPlanAndRunsToAnotherPhone() {
        val old = Store(MemoryFiles())
        old.setProfile(profile)
        old.addRun(run("1796600000000", monday), track)
        old.addRun(run("1796700000000", monday + 1), track.take(100))
        val file = buildList { assertEquals(2, old.writeBackup { add(it) }) }

        val files = MemoryFiles()
        val new = Store(files)
        new.addRun(run("1796800000000", monday + 2), track.take(50))
        assertEquals(2, new.readBackup(file.asSequence()))
        assertEquals(profile, new.state.value.profile)
        assertEquals(listOf("1796800000000", "1796700000000", "1796600000000"), new.state.value.runs.map { it.id })
        assertEquals(track, new.readTrack("1796600000000"))
        assertEquals(50, new.readTrack("1796800000000").size)
        assertTrue(files.all.keys.none { it.startsWith("restore") }, "nothing left lying about")
        // the same file again adds nothing
        assertEquals(0, new.readBackup(file.asSequence()))
    }

    @Test fun aBackupCutShortChangesNothing() {
        val old = Store(MemoryFiles())
        old.setProfile(profile)
        old.addRun(run("1796600000000", monday), track)
        val file = buildList { old.writeBackup { add(it) } }
        val new = Store(MemoryFiles())
        assertFailsWith<BackupException> { new.readBackup(file.dropLast(1).asSequence()) }
        assertNull(new.state.value.profile)
        assertTrue(new.state.value.runs.isEmpty())
    }

    @Test fun aRunCutOffByACrashIsKept() {
        val files = MemoryFiles()
        Store(files).saveCheckpoint(run("1796600000000", monday), track)
        val next = Store(files)
        assertEquals("1796600000000", next.state.value.runs.single().id)
        assertTrue("interrupted" in next.notices.single())
        assertTrue(Store(files).notices.isEmpty(), "said once")
    }

    @Test fun damagedDataIsKeptAsideAndTheBackupUsed() {
        val files = MemoryFiles()
        Store(files).setProfile(profile)
        Store(files)   // a clean start takes the backup
        files.all["state.json"] = """{"profile": {"rece"""
        val s = Store(files)
        assertEquals(profile, s.state.value.profile)
        assertTrue(files.all.keys.any { it.startsWith("state.json.damaged-") })
    }
}
