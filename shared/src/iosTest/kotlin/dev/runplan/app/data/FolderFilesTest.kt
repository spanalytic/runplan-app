package dev.runplan.app.data

import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FolderFilesTest {
    private val files = FolderFiles(NSTemporaryDirectory() + NSUUID().UUIDString)

    @Test fun filesComeBackAsWritten() {
        assertNull(files.read("state.json"))
        files.write("state.json", "Zoë's run – 5:47/km", flush = true)
        files.write("state.json", "Zoë's second", flush = false)
        assertEquals("Zoë's second", files.read("state.json"))
        files.write("empty", "")
        assertEquals("", files.read("empty"))
    }

    @Test fun foldersAreMadeAndGoWithTheirFiles() {
        files.write("restore/1.csv", "a")
        files.copy("restore/1.csv", "2.csv")
        files.copy("restore/1.csv", "2.csv")   // over the old one
        files.delete("restore")
        assertFalse(files.exists("restore/1.csv"))
        assertTrue(files.exists("2.csv"))
        files.delete("not there")
    }
}
