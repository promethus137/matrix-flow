package com.matrixstudio.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsTest {
    private val shape = MatrixShape(13)

    @Test
    fun parsesTimesTagsAndOffsets() {
        val lrc = """
            [ar:Someone]
            [ti:Test song]
            [00:01.50] first line
            [00:05.2]second line
            [01:02.345][01:10.00] repeated
            [00:09.00]
            no tag here
        """.trimIndent()
        val l = LrcParser.parse(lrc).lines
        assertEquals(listOf(1500L, 5200L, 62_345L, 70_000L), l.map { it.timeMs })
        assertEquals("first line", l[0].text)
        assertEquals("repeated", l[3].text)

        val shifted = LrcParser.parse("[offset:+500]\n[00:02.00]a")
        assertEquals(1500L, shifted.lines.single().timeMs)
        assertTrue(LrcParser.parse(null).isEmpty)
        assertTrue(LrcParser.parse("just text").isEmpty)
    }

    @Test
    fun findsTheLineBeingSung() {
        val s = SongLyrics(listOf(LyricLine(1000, "a"), LyricLine(4000, "b"), LyricLine(9000, "c")))
        assertEquals(-1, s.indexAt(500))
        assertEquals(0, s.indexAt(1000))
        assertEquals(1, s.indexAt(8999))
        assertEquals(2, s.indexAt(60_000))
        assertEquals(3000L, s.durationOf(0))
    }

    @Test
    fun lyricsInOtherScriptsShowTheTitleInstead() {
        val malayalam = SongLyrics(listOf(LyricLine(0, "മഞ്ഞക്കിളിയുടെ"), LyricLine(5_000, "മൂളിപ്പാട്ടുണ്ടേ")))
        val japanese = SongLyrics(listOf(LyricLine(0, "こんにちは世界"), LyricLine(5_000, "ありがとう")))
        assertFalse(malayalam.isDrawable)
        assertFalse(japanese.isDrawable)
        val title = LyricsRenderer.render(SongLyrics(emptyList()), 1_000, 60_000, 4, shape, "Kanmani")
        assertTrue(LyricsRenderer.render(malayalam, 1_000, 60_000, 4, shape, "Kanmani").contentEquals(title))
        // Accented Latin is fine (accents are dropped).
        assertTrue(SongLyrics(listOf(LyricLine(0, "Corazón de melón"), LyricLine(4_000, "Él está aquí"))).isDrawable)
        assertEquals("CORAZON", MatrixText.plain("CORAZÓN"))
        // A title the font can't show falls back to the artist, then to MUSIC.
        assertEquals("Raveendran", LyricsRenderer.titleText("മഞ്ഞക്കിളി", "Raveendran"))
        assertEquals("MUSIC", LyricsRenderer.titleText("മഞ്ഞക്കിളി", "രവീന്ദ്രൻ"))
    }

    @Test
    fun shortLinesJustAppearAndLongerOnesFitTheirTime() {
        // Up to three letters: no scrolling, centred.
        val short = LyricsRenderer.place("OH", 0, 2_000)!!
        assertEquals(LyricsRenderer.place("OH", 1_500, 2_000)!!.second, short.second)
        // A longer line starts already on screen (x = 1), not off the right edge...
        assertEquals(1, LyricsRenderer.place("HELLO THERE", 0, 4_000)!!.second)
        // ...and has reached its end before its time is up.
        val sprite = Glyphs.textSprite("HELLO THERE")
        val travel = sprite.maxOf { it.length } - 11
        assertEquals(1 - travel, LyricsRenderer.place("HELLO THERE", 3_900, 4_000)!!.second)
    }

    @Test
    fun fastLinesAreShownAFewWordsAtATimeWithNoWordSkipped() {
        val line = "WE ARE RUNNING OUT OF TIME TONIGHT"
        val groups = LyricsRenderer.wordGroups(line)
        assertTrue(groups.size >= 4)
        assertEquals(line, groups.joinToString(" "))
        // 1.2 s for the whole line: far too fast to scroll it, so groups follow one another.
        val seen = (0 until 1_200 step 20).map { t -> LyricsRenderer.place(line, t.toLong(), 1_200)!!.first }
            .distinct().map { rows -> groups.indexOfFirst { Glyphs.textSprite(it) == rows } }
        assertEquals((0 until groups.size).toList(), seen.distinct())
    }

    @Test
    fun ledLevelsUseTheDevicesFullRange() {
        assertEquals(0, LedLevels.level(0))
        assertEquals(4095, LedLevels.level(255))
        assertTrue(LedLevels.level(128) in 800..1100) // mid grey stays mid (gamma), not 2048
        assertTrue(LedLevels.level(1) >= 1)
        assertTrue((1..255).all { LedLevels.level(it) >= LedLevels.level(it - 1) })
        assertTrue(LedLevels.toDevice(intArrayOf(10, 255), full = false).contentEquals(intArrayOf(10, 255)))
    }

    @Test
    fun theLineScrollsAsTheSongPlays() {
        val s = SongLyrics(listOf(LyricLine(0, "HELLO THERE"), LyricLine(20_000, "NEXT")))
        val a = LyricsRenderer.render(s, 1_000, 60_000, 0, shape, "T")
        val b = LyricsRenderer.render(s, 2_000, 60_000, 0, shape, "T")
        assertFalse(a.contentEquals(b))
        assertTrue(a.any { it == 255 })
        // Progress bar on row 11 grows with the song.
        val early = LyricsRenderer.render(s, 1_000, 60_000, 0, shape, "T")
        val late = LyricsRenderer.render(s, 50_000, 60_000, 0, shape, "T")
        assertTrue((2..10).count { late[11 * 13 + it] == 200 } > (2..10).count { early[11 * 13 + it] == 200 })
        // No lyrics: the fallback title still draws something.
        assertTrue(LyricsRenderer.render(SongLyrics(emptyList()), 0, 0, 3, shape, "TITLE").any { it > 0 })
    }
}
