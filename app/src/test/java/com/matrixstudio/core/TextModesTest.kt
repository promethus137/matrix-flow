package com.matrixstudio.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextModesTest {
    private val shape = MatrixShape(13)
    private fun inside(f: IntArray) = f.indices.all { f[it] == 0 || shape.mask[it] }

    @Test
    fun shortStillTextIsOneFrameInTheMiddle() {
        val (frames, delays) = TextAnimation.build("HI", TextMode.STILL, shape, 255, 100, 900)
        assertEquals(1, frames.size)
        assertEquals(900, delays[0])
        assertTrue((0 until 13).any { frames[0][6 * 13 + it] == 255 }) // middle row lit
        assertTrue(inside(frames[0]))
    }

    @Test
    fun longStillTextWrapsIntoTwoRowPages() {
        val text = "SEE YOU AT NINE TONIGHT"
        val rows = TextAnimation.rows(text)
        assertTrue(rows.all { Glyphs.textSprite(it).maxOf { r -> r.length } <= 11 })
        assertEquals(text.replace(" ", ""), rows.joinToString("").replace(" ", ""))
        val (frames, _) = TextAnimation.build(text, TextMode.STILL, shape, 255, 100, 900)
        assertEquals((rows.size + 1) / 2, frames.size)
        frames.forEach { assertTrue(inside(it)) }
    }

    @Test
    fun wordByWordShowsEachWordThenAGap() {
        val (frames, delays) = TextAnimation.build("GO HI", TextMode.WORDS, shape, 255, 100, 800)
        // GO, gap, HI, gap
        assertEquals(4, frames.size)
        assertEquals(800, delays[0])
        assertTrue(frames[1].all { it == 0 } && frames[3].all { it == 0 })
        // A long word scrolls: several frames for one word.
        val (long, _) = TextAnimation.build("WONDERFUL", TextMode.WORDS, shape, 255, 100, 800)
        assertTrue(long.size > 3)
        long.forEach { assertTrue(inside(it)) }
    }
}
