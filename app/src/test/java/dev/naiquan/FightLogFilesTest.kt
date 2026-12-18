package dev.naiquan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FightLogFilesTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun rotatesByUtf8BytesAndKeepsPreviousHeader() {
        val dir = temp.newFolder()
        val log = FightLogFiles(limit = 10)
        val main = File(dir, "fight-1-1.log")
        val previous = File(dir, "fight-1-1.previous.log")
        log.append(dir, "fight-1-1", "v\n", "拳\n")
        log.append(dir, "fight-1-1", "v\n", "掌\n")
        assertEquals(10L, main.length())
        assertFalse(previous.exists())
        log.append(dir, "fight-1-1", "v\n", "左拳\n")
        assertEquals("v\n拳\n掌\n", previous.readText())
        log.append(dir, "fight-1-1", "v\n", "右拳\n")
        assertEquals("v\n左拳\n", previous.readText())
        assertEquals("v\n右拳\n", main.readText())
        assertEquals(2, dir.listFiles()!!.size)
    }

    @Test fun keepsSixFightsAndIgnoresUnrelatedFilesAfterRestart() {
        val dir = temp.newFolder()
        val other = File(dir, "fight-not-a-session.log").apply { writeText("other") }
        for (i in 1..6) {
            for (suffix in listOf("log", "previous.log")) {
                val file = File(dir, "fight-$i-1.$suffix")
                file.writeText("old")
                assertTrue(file.setLastModified(1700000000000L + i * 10000L))
            }
        }
        FightLogFiles().append(dir, "fight-7-1", "v\n", "new\n")
        assertFalse(File(dir, "fight-1-1.log").exists())
        assertFalse(File(dir, "fight-1-1.previous.log").exists())
        assertEquals("old", File(dir, "fight-2-1.previous.log").readText())
        assertEquals("v\nnew\n", File(dir, "fight-7-1.log").readText())
        assertEquals("other", other.readText())
        assertEquals(12, dir.listFiles()!!.size)
    }

    @Test fun rejectsInvalidBatchBeforeChangingStorage() {
        val dir = temp.newFolder()
        val log = FightLogFiles(limit = 10)
        assertThrows(IllegalArgumentException::class.java) {
            log.append(dir, "unexpected", "v\n", "x")
        }
        assertThrows(IllegalArgumentException::class.java) {
            log.append(dir, "fight-1-1", "v\n", "超出限额")
        }
        assertTrue(dir.listFiles()!!.isEmpty())
    }
}
