package com.rewardadguard.app.manager

import com.rewardadguard.app.data.EventRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 2026-12-10: guard events must survive the 500-row trim as day files. */
class EventFileMirrorTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun event(t: Long, message: String? = null) = EventRecord(
        timestamp = t,
        sessionId = "S1",
        eventType = "RETURN_FAILED",
        category = "RETURN",
        sourcePackage = "jp.paddleinc.walk",
        destinationPackage = "com.shopback.app",
        detectionMethod = "GLOBAL_ACTION_BACK",
        action = "RETURN_ATTEMPT",
        result = "FAILED",
        message = message,
        error = null
    )

    @Test
    fun appendsOneLinePerEventWithHeaderOnce() {
        val now = 1_796_890_000_000L
        val dir = File(tmp.root, "guard_logs")
        val mirror = EventFileMirror({ dir }, clock = { now })
        mirror.append(event(now, "a"))
        mirror.append(event(now + 1, "b"))
        val file = File(dir, "guard_${EventFileMirror.dayOf(now)}.csv")
        val lines = file.readLines()
        assertEquals(3, lines.size)
        assertEquals(EventFileMirror.HEADER, lines[0])
        assertTrue(lines[1].contains("RETURN_FAILED,RETURN,jp.paddleinc.walk,com.shopback.app"))
    }

    @Test
    fun messagesStayOnOneQuotedLine() {
        assertEquals("\"a, \"\"b\"\" c\"", EventFileMirror.csv("a, \"b\"\nc"))
        assertEquals("", EventFileMirror.csv(""))
    }

    @Test
    fun pruneKeepsOnlyRecentDaysAndForeignFiles() {
        val day = 24L * 60 * 60 * 1000
        val now = 1_796_890_000_000L
        val dir = tmp.newFolder("logs")
        val old = File(dir, "guard_${EventFileMirror.dayOf(now - 8 * day)}.csv").apply { writeText("x") }
        val kept = File(dir, "guard_${EventFileMirror.dayOf(now - 6 * day)}.csv").apply { writeText("x") }
        val other = File(dir, "notes.txt").apply { writeText("x") }
        EventFileMirror({ dir }, retentionDays = 7, clock = { now }).prune(dir)
        assertFalse(old.exists())
        assertTrue(kept.exists())
        assertTrue(other.exists())
    }

    @Test
    fun noDirectoryMeansNoWriteAndNoCrash() {
        EventFileMirror({ null }).append(event(1L))
        assertNull(EventFileMirror.dayFromName("guard_2026.csv"))
        assertEquals("20261210", EventFileMirror.dayFromName("guard_20261210.csv"))
    }
}
