package com.matrixstudio.core

import org.json.JSONArray
import org.json.JSONObject

/** Pen levels offered in the editor (LED brightness). */
val PEN_LEVELS = listOf(64, 128, 192, 255)

enum class Tool(val label: String) { PEN("Pen"), ERASER("Eraser"), FILL("Fill") }

/**
 * A drawing being edited: frames of size×size brightness (0..255), one shared frame time.
 * Immutable: every edit returns a new document, which makes undo trivial.
 * Pure Kotlin, unit-tested.
 */
data class EditorDoc(
    val size: Int,
    val frames: List<IntArray>,
    val delayMs: Int = 120,
    val current: Int = 0,
) {
    val shape: MatrixShape get() = MatrixShape(size)
    val frame: IntArray get() = frames[current]

    private fun withFrame(f: IntArray) = copy(frames = frames.toMutableList().also { it[current] = f })

    /** Paint one LED (and its mirror twin when [mirror]). Cells outside the circle are ignored. */
    fun paint(x: Int, y: Int, value: Int, mirror: Boolean = false): EditorDoc {
        val s = shape
        if (!s.inBounds(x, y)) return this
        val f = frame.copyOf()
        fun set(px: Int, py: Int) {
            if (s.inBounds(px, py) && s.mask[s.index(px, py)]) f[s.index(px, py)] = value.coerceIn(0, 255)
        }
        set(x, y)
        if (mirror) set(size - 1 - x, y)
        return if (f.contentEquals(frame)) this else withFrame(f)
    }

    /** Flood fill the area of equal brightness around (x, y), staying inside the circle. */
    fun fill(x: Int, y: Int, value: Int): EditorDoc {
        val s = shape
        if (!s.inBounds(x, y) || !s.mask[s.index(x, y)]) return this
        val f = frame.copyOf()
        val target = f[s.index(x, y)]
        if (target == value) return this
        val stack = ArrayDeque<Int>()
        stack.addLast(s.index(x, y))
        while (stack.isNotEmpty()) {
            val i = stack.removeLast()
            if (!s.mask[i] || f[i] != target) continue
            f[i] = value
            val cx = i % size
            val cy = i / size
            if (cx > 0) stack.addLast(i - 1)
            if (cx < size - 1) stack.addLast(i + 1)
            if (cy > 0) stack.addLast(i - size)
            if (cy < size - 1) stack.addLast(i + size)
        }
        return withFrame(f)
    }

    fun clear(): EditorDoc = withFrame(IntArray(size * size))

    fun invert(): EditorDoc {
        val s = shape
        return withFrame(IntArray(size * size) { i -> if (s.mask[i]) 255 - frame[i] else 0 })
    }

    /** Move the drawing by (dx, dy); what falls off the edge is lost. */
    fun shift(dx: Int, dy: Int): EditorDoc {
        val s = shape
        val f = IntArray(size * size)
        for (y in 0 until size) for (x in 0 until size) {
            val sx = x - dx
            val sy = y - dy
            if (s.inBounds(sx, sy) && s.mask[s.index(x, y)]) f[s.index(x, y)] = frame[s.index(sx, sy)]
        }
        return withFrame(f)
    }

    /** Copy of the current frame inserted after it (the usual way to animate). */
    fun duplicateFrame(): EditorDoc {
        val list = frames.toMutableList().apply { add(current + 1, frame.copyOf()) }
        return copy(frames = list, current = current + 1)
    }

    fun addBlankFrame(): EditorDoc {
        val list = frames.toMutableList().apply { add(current + 1, IntArray(size * size)) }
        return copy(frames = list, current = current + 1)
    }

    fun deleteFrame(): EditorDoc {
        if (frames.size <= 1) return clear()
        val list = frames.toMutableList().apply { removeAt(current) }
        return copy(frames = list, current = current.coerceAtMost(list.lastIndex))
    }

    /** Move the current frame one step left (-1) or right (+1). */
    fun moveFrame(by: Int): EditorDoc {
        val to = current + by
        if (to !in frames.indices) return this
        val list = frames.toMutableList()
        val f = list.removeAt(current)
        list.add(to, f)
        return copy(frames = list, current = to)
    }

    fun select(index: Int): EditorDoc = copy(current = index.coerceIn(0, frames.lastIndex))

    val isEmpty: Boolean get() = frames.all { f -> f.all { it == 0 } }

    companion object {
        fun blank(size: Int) = EditorDoc(size, listOf(IntArray(size * size)))

        /** Start editing an existing animation (built-in or imported). */
        fun from(anim: MatrixAnimation, shape: MatrixShape, maxFrames: Int = 400): EditorDoc {
            val count = anim.frameCountFor(shape).coerceIn(1, maxFrames)
            val frames = (0 until count).map { anim.frame(it, shape) }
            return EditorDoc(shape.size, frames, anim.delayFor(0).toInt().coerceIn(40, 2000))
        }
    }
}

/** Small undo history for the editor. */
class UndoStack(private val limit: Int = 40) {
    private val past = ArrayDeque<EditorDoc>()
    val canUndo get() = past.isNotEmpty()
    fun push(doc: EditorDoc) {
        past.addLast(doc)
        while (past.size > limit) past.removeFirst()
    }
    fun pop(): EditorDoc? = past.removeLastOrNull()
}

/** How the text maker shows text. */
enum class TextMode(val label: String) {
    SCROLL("Scrolling"),
    STILL("As it is"),
    WORDS("Word by word"),
}

/** Text → animation frames (3×5 font). */
object TextAnimation {
    /** One LED row of text fits 11 LEDs (x 1..11) on the round matrix. */
    private const val ROW = 11

    /**
     * Frames and per-frame delays for [mode]. [stepMs] is the scroll step; still text and words are
     * held for [holdMs] each.
     */
    fun build(text: String, mode: TextMode, shape: MatrixShape, brightness: Int, stepMs: Int, holdMs: Int): Pair<List<IntArray>, IntArray> =
        when (mode) {
            TextMode.SCROLL -> frames(text, shape, brightness).let { it to IntArray(it.size) { stepMs } }
            TextMode.STILL -> stillPages(text, shape, brightness).let { it to IntArray(it.size) { holdMs } }
            TextMode.WORDS -> words(text, shape, brightness, stepMs, holdMs)
        }

    private fun width(s: String) = Glyphs.textSprite(s).maxOf { it.length }

    /** Text wrapped into rows of ≤ 11 LEDs (whole words where they fit, long words split). */
    fun rows(text: String): List<String> {
        val out = ArrayList<String>()
        var cur = ""
        for (word in text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }) {
            val joined = if (cur.isEmpty()) word else "$cur $word"
            when {
                width(joined) <= ROW -> cur = joined
                width(word) <= ROW -> { if (cur.isNotEmpty()) out += cur; cur = word }
                else -> {
                    if (cur.isNotEmpty()) out += cur
                    var piece = ""
                    for (ch in word) {
                        if (piece.isNotEmpty() && width(piece + ch) > ROW) { out += piece; piece = "" }
                        piece += ch
                    }
                    cur = piece
                }
            }
        }
        if (cur.isNotEmpty()) out += cur
        return out.ifEmpty { listOf("") }
    }

    /** Still text: one row in the middle, or two rows; longer text becomes several pages. */
    fun stillPages(text: String, shape: MatrixShape, brightness: Int): List<IntArray> {
        val rows = rows(text)
        if (rows.size == 1) {
            val p = Pixels(shape)
            centred(p, rows[0], (shape.size - 5) / 2, brightness)
            return listOf(p.applyMask())
        }
        return rows.chunked(2).map { pair ->
            val p = Pixels(shape)
            centred(p, pair[0], 1, brightness)
            pair.getOrNull(1)?.let { centred(p, it, 7, brightness) }
            p.applyMask()
        }
    }

    /** Each word in turn, held in the middle; a word wider than the matrix scrolls through. */
    fun words(text: String, shape: MatrixShape, brightness: Int, stepMs: Int, holdMs: Int): Pair<List<IntArray>, IntArray> {
        val frames = ArrayList<IntArray>()
        val delays = ArrayList<Int>()
        for (word in text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.ifEmpty { listOf(" ") }) {
            val sprite = Glyphs.textSprite(word)
            val w = sprite.maxOf { it.length }
            if (w <= shape.size) {
                val p = Pixels(shape)
                p.sprite(sprite, (shape.size - w) / 2, (shape.size - 5) / 2, brightness)
                frames += p.applyMask(); delays += holdMs
            } else {
                // Starts on screen, scrolls just far enough to show the end, pauses at both ends.
                val travel = w - ROW
                for (step in 0..travel) {
                    val p = Pixels(shape)
                    p.sprite(sprite, 1 - step, (shape.size - 5) / 2, brightness)
                    frames += p.applyMask()
                    delays += if (step == 0 || step == travel) holdMs / 2 else stepMs
                }
            }
            // A short blank between words, so repeated words still read as separate.
            frames += Pixels(shape).applyMask(); delays += (holdMs / 6).coerceAtLeast(60)
        }
        return frames to delays.toIntArray()
    }

    private fun centred(p: Pixels, text: String, y: Int, brightness: Int) {
        if (text.isEmpty()) return
        val sprite = Glyphs.textSprite(text)
        p.sprite(sprite, (p.size - sprite.maxOf { it.length }) / 2, y, brightness)
    }

    /** Scrolling text (vertically centred), one frame per LED step. */
    fun frames(text: String, shape: MatrixShape, brightness: Int = 255): List<IntArray> {
        val sprite = Glyphs.textSprite(text.ifBlank { " " })
        val width = sprite.maxOf { it.length }
        val span = width + shape.size
        return (0 until span).map { step ->
            val p = Pixels(shape)
            p.sprite(sprite, shape.size - step, (shape.size - 5) / 2, brightness)
            p.applyMask()
        }
    }
}

/**
 * Export in Glyph Matrix Editor's "Data → JSON" format (also what Glyph Museum downloads use),
 * so files open in Glyph Matrix Editor and other tools that read it.
 */
object GlyphExport {
    fun toGlyphEditorJson(name: String, frames: List<IntArray>, delaysMs: IntArray, size: Int): String {
        val layout = GlyphLayouts.bySize(size) ?: error("unsupported size $size")
        val version = if (size == 13) 4 else 1
        val arr = JSONArray()
        frames.forEachIndexed { i, f ->
            val o = JSONObject()
            if (frames.size > 1) o.put("d", delaysMs.getOrElse(i) { 100 })
            o.put("p", JSONArray(layout.fromGrid(f).toList()))
            arr.put(o)
        }
        return JSONObject()
            .put("v", version)
            .put("frames", arr)
            .put("meta", JSONObject().put("title", name).put("app", "Matrix Flow"))
            .toString()
    }
}
