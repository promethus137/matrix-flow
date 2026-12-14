package com.matrixstudio.core

/** One timed lyric line. */
data class LyricLine(val timeMs: Long, val text: String)

/** Lyrics for one song: time-synced lines (empty if none were found). */
data class SongLyrics(val lines: List<LyricLine>) {
    val isEmpty: Boolean get() = lines.isEmpty()

    /**
     * True if the matrix font can show these lyrics: most lines are in Latin letters / digits.
     * Songs in other scripts (Malayalam, Tamil, Hindi, Japanese …) are false, and show the title instead.
     */
    val isDrawable: Boolean by lazy {
        lines.isNotEmpty() && lines.count { MatrixText.isDrawable(it.text) } >= lines.size * 0.7
    }

    /** Index of the line being sung at [positionMs], or -1 before the first line. */
    fun indexAt(positionMs: Long): Int {
        var lo = 0
        var hi = lines.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeMs <= positionMs) { found = mid; lo = mid + 1 } else hi = mid - 1
        }
        return found
    }

    /** How long line [i] lasts (until the next line; the last line gets [lastLineMs]). */
    fun durationOf(i: Int, lastLineMs: Long = 5_000): Long =
        if (i + 1 < lines.size) (lines[i + 1].timeMs - lines[i].timeMs).coerceAtLeast(1) else lastLineMs
}

/**
 * LRC parser ("[mm:ss.xx] text", several time tags per line allowed). Metadata tags ([ar:], [ti:] …)
 * and empty lines are skipped; an [offset:±ms] tag is applied.
 */
object LrcParser {
    private val TIME = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val OFFSET = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)

    fun parse(lrc: String?): SongLyrics {
        if (lrc.isNullOrBlank()) return SongLyrics(emptyList())
        val offset = OFFSET.find(lrc)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val out = ArrayList<LyricLine>()
        for (raw in lrc.lineSequence()) {
            val tags = TIME.findAll(raw).toList()
            if (tags.isEmpty()) continue
            val text = raw.substring(tags.last().range.last + 1).trim()
            if (text.isEmpty()) continue
            for (t in tags) {
                val min = t.groupValues[1].toLong()
                val sec = t.groupValues[2].toLong()
                val frac = t.groupValues[3]
                val ms = when (frac.length) { 0 -> 0L; 1 -> frac.toLong() * 100; 2 -> frac.toLong() * 10; else -> frac.take(3).toLong() }
                out += LyricLine((min * 60_000 + sec * 1000 + ms - offset).coerceAtLeast(0), text)
            }
        }
        return SongLyrics(out.sortedBy { it.timeMs })
    }
}

/** What the 3×5 matrix font can show. Accents are dropped first (é → E), so most Latin-script languages work. */
object MatrixText {
    private val MARKS = Regex("\\p{Mn}+")

    fun plain(text: String): String =
        java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD).replace(MARKS, "")

    /** Share of the visible characters the font has (0..1). */
    fun drawableShare(text: String): Float {
        val chars = plain(text).filter { !it.isWhitespace() }
        if (chars.isEmpty()) return 0f
        return chars.count { c -> c.uppercaseChar().let { it in Glyphs.DIGITS || it in Glyphs.LETTERS } }.toFloat() / chars.length
    }

    fun isDrawable(text: String): Boolean = drawableShare(text) >= 0.8f
}

object LyricsRenderer {
    /** Text fits between x = 1 and x = 11 on the middle rows (11 LEDs = three letters). */
    private const val VIEW = 11
    private const val LEFT = 1
    /** Slowest and fastest scroll, in ms per LED (about 7 to 22 LEDs a second). */
    private const val SLOW_MS_PER_LED = 140L
    private const val FAST_MS_PER_LED = 45L
    /** Pause on the first and last letters of a scrolling line. */
    private const val HOLD_START_MS = 250L
    private const val HOLD_END_MS = 200L
    /** A finished line stays up this long before the "waiting" dot (for long gaps). */
    private const val LINGER_MS = 2_500L

    /**
     * The line being sung, fitted to the time it has:
     * - short lines (up to three letters) just appear;
     * - longer lines start already on screen and scroll only as far as needed, at whatever speed
     *   fits the line's time (no empty entry/exit);
     * - if a line is too long for that even at full speed (fast songs), it is shown a few words at
     *   a time, each group getting a share of the line's time by its length.
     * A thin bar at the bottom shows how far into the song you are.
     */
    fun render(
        lyrics: SongLyrics, positionMs: Long, songMs: Long, tick: Int, shape: MatrixShape,
        title: String, artist: String = "",
    ): IntArray {
        val p = Pixels(shape)
        val c = p.center
        val i = lyrics.indexAt(positionMs)
        if (i < 0 || lyrics.isEmpty || !lyrics.isDrawable) {
            // Intro, no lyrics, or lyrics in a script the matrix can't show: the song's title scrolls.
            val sprite = Glyphs.textSprite(titleText(title, artist))
            val span = sprite.maxOf { it.length } + shape.size
            p.sprite(sprite, shape.size - (tick % span), 4, 255)
        } else {
            val text = MatrixText.plain(lyrics.lines[i].text).trim()
            val elapsed = (positionMs - lyrics.lines[i].timeMs).coerceAtLeast(0)
            val frame = place(text, elapsed, lyrics.durationOf(i, lastLineMs = 6_000))
            if (frame == null) p.disc(c, c, 0.5f + 0.5f * pulse(tick, 10), 255) // between lines
            else p.sprite(frame.first, frame.second, 4, 255)
        }
        if (songMs > 0) {
            val f = (positionMs.toFloat() / songMs).coerceIn(0f, 1f)
            for (x in 2..10) {
                val lit = (x - 2 + 0.5f) / 9f <= f
                p.set(x, 11, if (lit) 200 else 30)
            }
        }
        return p.applyMask()
    }

    /** Sprite and x for [text] at [elapsed] ms into a line lasting [dur] ms; null = show the waiting dot. */
    fun place(text: String, elapsed: Long, dur: Long): Pair<List<String>, Int>? {
        if (text.isEmpty()) return null
        val time = dur.coerceAtLeast(300)
        val whole = Glyphs.textSprite(text)
        val width = whole.maxOf { it.length }
        if (width == 0) return null
        val travel = (width - VIEW).coerceAtLeast(0)
        val fitsScrolling = travel == 0 || HOLD_START_MS + travel * FAST_MS_PER_LED + HOLD_END_MS <= time
        if (fitsScrolling) {
            val msPerLed = if (travel == 0) 0L else ((time - HOLD_START_MS - HOLD_END_MS) / travel).coerceIn(FAST_MS_PER_LED, SLOW_MS_PER_LED)
            val shown = HOLD_START_MS + travel * msPerLed + HOLD_END_MS
            if (elapsed > maxOf(shown, time.coerceAtMost(shown + LINGER_MS))) return null
            val x = if (travel == 0) (13 - width) / 2
            else LEFT - ((elapsed - HOLD_START_MS).coerceAtLeast(0) / msPerLed).toInt().coerceAtMost(travel)
            return whole to x
        }
        // Too fast to scroll the whole line: a few words at a time.
        val groups = wordGroups(text)
        val weights = groups.map { Glyphs.textSprite(it).maxOf { r -> r.length } + 4 }
        val total = weights.sum().toFloat()
        var start = 0L
        groups.forEachIndexed { g, words ->
            val slice = (time * (weights[g] / total)).toLong().coerceAtLeast(1)
            if (elapsed < start + slice || g == groups.lastIndex) {
                val sprite = Glyphs.textSprite(words)
                val w = sprite.maxOf { it.length }
                val t = (w - VIEW).coerceAtLeast(0)
                val x = if (t == 0) (13 - w) / 2
                else LEFT - (((elapsed - start).coerceIn(0, slice) * t) / slice).toInt()
                return sprite to x
            }
            start += slice
        }
        return null
    }

    /** Words packed into groups that fit on the matrix without scrolling where possible. */
    fun wordGroups(text: String): List<String> {
        val out = ArrayList<String>()
        var cur = ""
        for (word in text.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
            val joined = if (cur.isEmpty()) word else "$cur $word"
            if (cur.isNotEmpty() && Glyphs.textSprite(joined).maxOf { it.length } > VIEW) {
                out += cur
                cur = word
            } else cur = joined
        }
        if (cur.isNotEmpty()) out += cur
        return out
    }

    /** The title if the font can show it; else the artist; else "MUSIC". */
    fun titleText(title: String, artist: String): String = when {
        MatrixText.isDrawable(title) -> MatrixText.plain(title)
        MatrixText.isDrawable(artist) -> MatrixText.plain(artist)
        else -> "MUSIC"
    }
}
