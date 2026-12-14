package com.matrixstudio.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorTest {

    private val n = 13
    private val shape = MatrixShape(n)
    private fun at(x: Int, y: Int) = y * n + x

    @Test
    fun paintingInsideAndOutsideTheCircle() {
        val d = EditorDoc.blank(n).paint(6, 6, 255)
        assertEquals(255, d.frame[at(6, 6)])
        // Corner is not an LED: nothing changes, same document back.
        val corner = d.paint(0, 0, 255)
        assertSame(d, corner)
    }

    @Test
    fun mirrorPaintsBothHalves() {
        val d = EditorDoc.blank(n).paint(2, 6, 200, mirror = true)
        assertEquals(200, d.frame[at(2, 6)])
        assertEquals(200, d.frame[at(10, 6)])
    }

    @Test
    fun fillCoversTheWholeEmptyCircleButNotTheCorners() {
        val d = EditorDoc.blank(n).fill(6, 6, 128)
        assertEquals(shape.litIndices.size, d.frame.count { it == 128 })
        assertEquals(0, d.frame[at(0, 0)])
    }

    @Test
    fun fillStopsAtLines() {
        // A vertical line splits the circle; fill on the left must not reach the right.
        var d = EditorDoc.blank(n)
        for (y in 0 until n) d = d.paint(6, y, 255)
        d = d.fill(2, 6, 100)
        assertEquals(100, d.frame[at(2, 6)])
        assertEquals(0, d.frame[at(10, 6)])
        assertEquals(255, d.frame[at(6, 6)])
    }

    @Test
    fun shiftInvertClear() {
        val d = EditorDoc.blank(n).paint(6, 6, 255)
        assertEquals(255, d.shift(1, 0).frame[at(7, 6)])
        assertEquals(0, d.shift(1, 0).frame[at(6, 6)])
        assertEquals(255, d.shift(0, -2).frame[at(6, 4)])
        val inv = d.invert()
        assertEquals(0, inv.frame[at(6, 6)])
        assertEquals(255, inv.frame[at(5, 6)])
        assertEquals(0, inv.frame[at(0, 0)]) // never lights the corners
        assertTrue(d.clear().isEmpty)
    }

    @Test
    fun framesDuplicateMoveDelete() {
        var d = EditorDoc.blank(n).paint(6, 6, 255)
        d = d.duplicateFrame()
        assertEquals(2, d.frames.size)
        assertEquals(1, d.current)
        assertArrayEquals(d.frames[0], d.frames[1])
        d = d.paint(7, 6, 255).moveFrame(-1)
        assertEquals(0, d.current)
        assertEquals(255, d.frames[0][at(7, 6)]) // the edited copy moved to the front
        d = d.deleteFrame()
        assertEquals(1, d.frames.size)
        assertEquals(0, d.frames[0][at(7, 6)])
        // Deleting the last frame clears it instead of leaving no frames.
        assertTrue(d.deleteFrame().isEmpty && d.deleteFrame().frames.size == 1)
    }

    @Test
    fun undoStackRemembersPreviousDocuments() {
        val u = UndoStack(limit = 2)
        val a = EditorDoc.blank(n)
        val b = a.paint(6, 6, 255)
        val c = b.paint(5, 5, 255)
        u.push(a); u.push(b); u.push(c)
        assertSame(c, u.pop())
        assertSame(b, u.pop())
        assertEquals(null, u.pop()) // limit 2: a was dropped
    }

    @Test
    fun textAnimationScrollsAcrossAndStaysInTheCircle() {
        val frames = TextAnimation.frames("HI", shape)
        assertEquals(7 + n, frames.size) // "HI" is 3+1+3 = 7 columns wide
        assertTrue(frames.first().all { it == 0 }) // starts just off the right edge
        assertTrue(frames.any { f -> f.count { it > 0 } >= 10 })
        assertTrue(frames.all { f -> f.indices.none { !shape.mask[it] && f[it] > 0 } })
    }

    @Test
    fun exportIsReadBackExactlyByTheImporter() {
        val d = EditorDoc.blank(n).paint(6, 6, 255).duplicateFrame().paint(3, 6, 128)
        val json = GlyphExport.toGlyphEditorJson("Test", d.frames, intArrayOf(90, 150), n)
        assertTrue(json.contains("\"v\":4"))
        val back = (GlyphJson.parse(json) as GlyphFile.Led).frames
        assertEquals("Test", back.name)
        assertEquals(2, back.frames.size)
        assertArrayEquals(intArrayOf(90, 150), back.delaysMs)
        assertArrayEquals(d.frames[1], back.frames[1])
    }

    @Test
    fun editingAnExistingAnimationKeepsItsFrames() {
        val d = EditorDoc.from(AnimationLibrary.RING_PULSE, shape)
        assertEquals(24, d.frames.size)
        assertArrayEquals(AnimationLibrary.RING_PULSE.frame(5, shape), d.frames[5])
    }
}
