package com.matrixstudio.core

import com.matrixstudio.importer.SourceDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Audit Medium items that can be checked without a phone. */
class AuditFixesTest {

    @Test
    fun importFramesStayWithinTheMemoryBudget() { // M8
        assertEquals(SourceDecoder.WORK_SIZE, SourceDecoder.workSizeFor(1))
        val big = SourceDecoder.workSizeFor(SourceDecoder.MAX_FRAMES)
        assertTrue("400 frames → $big px", big in 64..110)
        val bytes = SourceDecoder.MAX_FRAMES.toLong() * big * big * 4
        assertTrue("$bytes bytes", bytes <= 16L * 1024 * 1024)
        // Never below what 13×13 needs (8 source pixels per LED).
        assertTrue(SourceDecoder.workSizeFor(100_000) >= 13 * 4)
    }

    @Test
    fun sceneLabelsNeverContainTheAppName() { // M6
        val scene = Scene.Notification(NotificationInfo("k", "WhatsApp", null, 0), 0)
        assertFalse(scene.label.contains("WhatsApp"))
    }
}
