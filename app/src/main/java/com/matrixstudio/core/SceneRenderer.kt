package com.matrixstudio.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Matrix Flow visuals for the round 13×13 LED matrix (smooth shapes from Draw.kt).
 * Every scene has several styles; [tick] advances every frame the toy draws (about 80 ms).
 * Used by the toy and, with demo data, by the app's previews, so both always look the same.
 */
object SceneRenderer {

    // ============================================================================== calls

    fun call(ringing: Boolean, tick: Int, shape: MatrixShape, elapsedMs: Long = 0): IntArray =
        call(CallStyle.RIPPLES, ringing, tick, shape, elapsedMs)

    /** Ringing: one of the [CallStyle]s. In a call (every style): elapsed time. */
    fun call(style: CallStyle, ringing: Boolean, tick: Int, shape: MatrixShape, elapsedMs: Long = 0): IntArray {
        if (!ringing) return inCall(elapsedMs, tick, shape)
        val p = Pixels(shape)
        when (style) {
            CallStyle.RIPPLES -> ripples(p, tick)
            CallStyle.GLOW -> glow(p, tick)
            CallStyle.BOUNCE -> bounce(p, tick)
            CallStyle.VOICE -> voice(p, tick)
        }
        return p.applyMask()
    }

    private const val RECEIVER_X = 2 // (13 - 9) / 2

    /** The receiver buzzes for 0.8 s, then rests for 0.6 s (like a ringing phone). */
    private fun buzz(tick: Int) = if (tick % 18 < 10) (if (tick % 2 == 0) -1 else 1) else 0

    /** Clear a band so the receiver stands out from whatever is behind it. */
    private fun clearBand(p: Pixels, rows: IntRange) {
        for (x in 1 until p.size - 1) for (y in rows) p.data[p.shape.index(x, y)] = 0
    }

    private fun ripples(p: Pixels, tick: Int) {
        val c = p.center
        for (k in 0 until 2) {
            val t = ((tick + k * 9) % 18) / 18f
            p.ring(c, c, 2.8f + t * 4.0f, 1.0f, (255 * (1f - t * 0.85f)).roundToInt())
        }
        p.cutDisc(c, c, 2.6f)
        clearBand(p, 4..8)
        p.sprite(Glyphs.RECEIVER, RECEIVER_X + buzz(tick), 4, 255)
    }

    /** The rim glows with a double heartbeat while the receiver buzzes. */
    private fun glow(p: Pixels, tick: Int) {
        val c = p.center
        val beat = BEAT[tick % BEAT.size]
        p.ring(c, c, 5.9f, 1.7f, (40 + 215 * beat).roundToInt())
        p.ring(c, c, 4.4f, 0.9f, (25 + 110 * BEAT[(tick + BEAT.size - 1) % BEAT.size]).roundToInt())
        clearBand(p, 3..8)
        p.sprite(Glyphs.RECEIVER, RECEIVER_X + buzz(tick), 4, 255)
    }

    private val BEAT = floatArrayOf(1f, 0.55f, 0.2f, 0.85f, 0.45f, 0.15f, 0.05f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)

    /** The receiver hops off the bottom, with a shadow that shrinks as it rises. */
    private fun bounce(p: Pixels, tick: Int) {
        val c = p.center
        val h = abs(sin(tick * 0.32f))
        val top = (6.5f - 3.6f * h).roundToInt()
        val shadow = 3.2f - 2.2f * h
        p.line(c - shadow, 11f, c + shadow, 11f, 0.9f, (60 + 120 * (1f - h)).roundToInt())
        if (h < 0.2f) p.arc(c, c, 6.1f, 0.9f, 0.375f, 0.25f, 200) // the "thud" lights the rim below
        p.sprite(Glyphs.RECEIVER, RECEIVER_X, top, 255)
    }

    /** Receiver at the top, a voice-like wave below it. */
    private fun voice(p: Pixels, tick: Int) {
        p.sprite(Glyphs.RECEIVER, RECEIVER_X + buzz(tick), 2, 255)
        val loud = 0.35f + 0.65f * pulse(tick, 9)
        var px = 1f
        var py = 0f
        for (i in 0..20) {
            val x = 1f + i * 0.5f
            val env = sin(PI.toFloat() * (x - 1f) / 10f)
            val y = 8.8f + 1.9f * loud * env * sin(x * 1.25f + tick * 0.9f)
            if (i > 0) p.line(px, py, x, y, 0.9f, 230)
            px = x
            py = y
        }
    }

    private fun inCall(elapsedMs: Long, tick: Int, shape: MatrixShape): IntArray {
        val p = Pixels(shape)
        if (elapsedMs <= 0) {
            p.sprite(Glyphs.RECEIVER, RECEIVER_X, 4, 200)
        } else {
            val s = elapsedMs / 1000
            val (top, bottom) = if (s >= 3600) s / 3600 to (s % 3600) / 60 else s / 60 to s % 60
            Glyphs.drawClock(p, top.toInt(), bottom.toInt())
        }
        p.dotAt((tick % 50) / 50f, 6.1f, 0.55f, 200) // a light circling the rim: "call in progress"
        return p.applyMask()
    }

    // ======================================================================= notification

    fun notification(info: NotificationInfo, ageMs: Long, shape: MatrixShape, style: NotificationStyle = NotificationStyle.REVEAL): IntArray {
        val p = Pixels(shape)
        val c = p.center
        val breathe = 0.82f + 0.18f * pulse(((ageMs / 80) % 1000).toInt(), 30)
        when (style) {
            NotificationStyle.REVEAL -> {
                drawIcon(p, info)
                if (ageMs < REVEAL_MS) {
                    // A circle grows from the centre, uncovering the icon.
                    val r = easeOut(ageMs / REVEAL_MS.toFloat()) * 9.5f
                    for (y in 0 until shape.size) for (x in 0 until shape.size) {
                        val i = y * shape.size + x
                        p.data[i] = (p.data[i] * (r + 0.5f - hypot(x - c, y - c)).coerceIn(0f, 1f)).roundToInt()
                    }
                } else if (ageMs < REVEAL_MS + SWEEP_MS) {
                    comet(p, (ageMs - REVEAL_MS) / SWEEP_MS.toFloat())
                } else {
                    p.scale(breathe)
                }
            }
            NotificationStyle.FLASH -> {
                drawIcon(p, info)
                if (ageMs < 1200) { if ((ageMs / 200) % 2 == 1L) p.scale(0f) } else p.scale(breathe)
            }
            NotificationStyle.HALO -> {
                drawIcon(p, info)
                val grow = easeOut((ageMs / 600f).coerceAtMost(1f))
                val v = if (ageMs < 600) 255 else (70 + 185 * pulse(((ageMs / 80) % 1000).toInt(), 18)).roundToInt()
                p.ring(c, c, 1f + 5.1f * grow, 1.0f, v)
            }
            NotificationStyle.NAME -> {
                val text = info.appLabel.ifBlank { "NEW" }
                val sprite = Glyphs.textSprite(text)
                val span = sprite.maxOf { it.length } + shape.size
                p.sprite(sprite, shape.size - ((ageMs / 110).toInt() % span), 4)
                p.ring(c, c, 6.1f, 0.8f, 45)
            }
        }
        return p.applyMask()
    }

    /** App icon, or its first letter inside a chat bubble. */
    private fun drawIcon(p: Pixels, info: NotificationInfo) {
        val icon = info.icon
        if (icon != null && icon.size == p.shape.count && icon.any { it > 0 }) {
            for (i in icon.indices) p.data[i] = icon[i]
            return
        }
        p.sprite(Glyphs.BUBBLE, (p.size - 11) / 2, 1, 200)
        val letter = info.appLabel.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar() ?: '!'
        val sprite = Glyphs.LETTERS[letter] ?: Glyphs.DIGITS[letter] ?: Glyphs.LETTERS.getValue('!')
        p.sprite(sprite, (p.size - sprite.maxOf { it.length }) / 2, 2, 255)
    }

    /** A bright head with a fading tail, [head] turns round the rim. */
    private fun comet(p: Pixels, head: Float) {
        for (k in 0 until 7) {
            val at = head - k * 0.035f
            if (at >= 0f) p.dotAt(at, 6.1f, 0.6f, (255 * (1f - k / 7f)).roundToInt())
        }
    }

    // ============================================================================== timer

    /** Timers started in this app. ([TimerStyle.SYSTEM] is drawn by Nothing; here it falls back to digits.) */
    fun timer(remainingMs: Long, totalMs: Long, style: TimerStyle, shape: MatrixShape): IntArray {
        val p = Pixels(shape)
        val c = p.center
        val fraction = if (totalMs > 0) (remainingMs.toFloat() / totalMs).coerceIn(0f, 1f) else 0f
        val secondsLeft = ceil(remainingMs / 1000.0).toLong()
        val withinSecond = 1f - (remainingMs % 1000) / 1000f // 0 at the start of a second → 1 at its end
        when (style) {
            TimerStyle.SYSTEM, TimerStyle.DIGITS -> {
                p.arc(c, c, 6.1f, 1.0f, 0f, fraction, 120)
                p.dotAt(fraction, 6.1f, 0.6f, 255)
                if (secondsLeft in 1..9 && totalMs >= 10_000) {
                    val big = scale2(Glyphs.DIGITS.getValue('0' + secondsLeft.toInt()))
                    p.sprite(big, (shape.size - 6) / 2, (shape.size - 10) / 2, (255 - 150 * withinSecond).roundToInt())
                } else {
                    val (top, bottom) = if (secondsLeft >= 3600) secondsLeft / 3600 to (secondsLeft % 3600) / 60
                    else secondsLeft / 60 to secondsLeft % 60
                    Glyphs.drawClock(p, top.toInt(), bottom.toInt())
                }
            }
            TimerStyle.RING -> {
                p.arc(c, c, 4.6f, 2.6f, 0f, fraction, 220)
                p.disc(c, c, 0.6f + 0.9f * (1f - withinSecond), 255)
            }
            TimerStyle.SAND -> hourglass(p, fraction, withinSecond)
            TimerStyle.DOTS -> {
                val lit = ceil(fraction * 12).toInt()
                for (k in 0 until 12) {
                    val v = when {
                        k < lit - 1 -> 200
                        k == lit - 1 -> (255 - 170 * withinSecond).roundToInt() // the running dot blinks
                        else -> 30
                    }
                    p.dotAt(k / 12f, 5.4f, 0.7f, v)
                }
                val text = if (secondsLeft >= 60) ceil(secondsLeft / 60.0).toInt().toString() else secondsLeft.toString()
                val sprite = Glyphs.textSprite(text)
                p.sprite(sprite, (shape.size - sprite.maxOf { it.length }) / 2, 4, 255)
            }
        }
        return p.applyMask()
    }

    /** Sand in the top chamber drains through the neck into the bottom one. */
    private fun hourglass(p: Pixels, fraction: Float, withinSecond: Float) {
        val n = p.size
        val c = p.center
        fun inside(x: Int, y: Int) = abs(x - c) <= abs(y - c) + 0.5f
        val topSurface = c - fraction * 6f          // sand top in the upper chamber
        val bottomSurface = (n - 1) - (1f - fraction) * 6f // sand top in the lower chamber
        for (y in 0 until n) for (x in 0 until n) {
            if (!p.shape.mask[y * n + x]) continue
            val inGlass = inside(x, y)
            val edge = abs(abs(x - c) - (abs(y - c) + 1f)) < 0.5f
            when {
                inGlass && y < c && y + 0.5f >= topSurface -> p.max(x, y, 220)
                inGlass && y > c && y + 0.5f >= bottomSurface -> p.max(x, y, 220)
                edge -> p.max(x, y, 45)
            }
        }
        if (fraction > 0f) {
            // A grain falls from the neck to the pile once a second.
            val y = c + withinSecond * (bottomSurface - c)
            p.disc(c, y, 0.45f, 255)
            p.set(c.toInt(), c.toInt(), 200)
        }
    }

    /** Rings bursting out of a flashing centre. */
    fun timerDone(tick: Int, shape: MatrixShape): IntArray {
        val p = Pixels(shape)
        val c = p.center
        for (k in 0 until 2) {
            val t = ((tick + k * 6) % 12) / 12f
            p.ring(c, c, 1.5f + t * 5.5f, 0.9f, (255 * (1f - t * 0.7f)).roundToInt())
        }
        p.disc(c, c, if (tick % 12 < 6) 1.6f else 0.9f, 255)
        return p.applyMask()
    }

    // =========================================================================== charging

    fun charging(percent: Int, tick: Int, shape: MatrixShape, style: ChargingStyle = ChargingStyle.LIQUID): IntArray {
        val p = Pixels(shape)
        val c = p.center
        val level = percent.coerceIn(0, 100) / 100f
        when (style) {
            ChargingStyle.LIQUID -> {
                liquid(p, level, tick)
                p.ring(c, c, 6.1f, 0.8f, 35) // faint outline of the "glass"
                bolt(p, halo = true)
            }
            ChargingStyle.RING -> {
                p.arc(c, c, 6.0f, 1.1f, 0f, level.coerceAtLeast(0.02f), 140)
                p.dotAt(level * ((tick % 25) / 25f), 6.0f, 0.65f, 255) // light running up to the level
                bolt(p, halo = false)
            }
            ChargingStyle.PERCENT -> {
                p.arc(c, c, 6.1f, 0.9f, 0f, level.coerceAtLeast(0.02f), 90)
                p.dotAt(level * ((tick % 25) / 25f), 6.1f, 0.6f, 255)
                val sprite = Glyphs.textSprite(percent.coerceIn(0, 100).toString())
                p.sprite(sprite, (shape.size - sprite.maxOf { it.length }) / 2, 4, 255)
            }
            ChargingStyle.SPARKS -> {
                p.arc(c, c, 6.1f, 0.9f, 0f, level.coerceAtLeast(0.02f), 60)
                // Sparks rise from the bottom towards the bolt.
                SPARK_COLUMNS.forEachIndexed { k, x ->
                    val t = ((tick + k * 5) % 14) / 14f
                    p.disc(x.toFloat(), 12f - t * 9f, 0.6f, (255 * (1f - t * 0.8f)).roundToInt())
                }
                bolt(p, halo = true, v = (190 + 65 * pulse(tick, 12)).roundToInt())
            }
        }
        return p.applyMask()
    }

    private val SPARK_COLUMNS = intArrayOf(2, 9, 4, 11, 6, 1, 8, 3, 10)

    /** Liquid up to [level], with a moving wave: bright surface, dim body. */
    private fun liquid(p: Pixels, level: Float, tick: Int, body: Int = 70) {
        val n = p.size
        val surface = (n - 0.5f) - level * n
        for (y in 0 until n) for (x in 0 until n) {
            if (!p.shape.mask[y * n + x]) continue
            val depth = y + 0.5f - (surface + 0.55f * sin(tick * 0.22f + x * 0.75f))
            val amount = depth.coerceIn(0f, 1f)
            if (amount > 0f) p.max(x, y, ((if (depth < 1.5f) 230 else body) * amount).roundToInt())
        }
    }

    /** Bright bolt in the middle; with [halo], a dark outline so it stands out of whatever is behind. */
    private fun bolt(p: Pixels, halo: Boolean, v: Int = 255) {
        val n = p.size
        val bx = (n - 5) / 2
        val by = (n - 9) / 2
        val cells = HashSet<Int>()
        Glyphs.BOLT.forEachIndexed { dy, row -> row.forEachIndexed { dx, ch -> if (ch == '#') cells += p.shape.index(bx + dx, by + dy) } }
        if (halo) for (i in cells) {
            for (a in listOf(i - 1, i + 1)) if (a / n == i / n && a !in cells) p.data[a] = 0
        }
        for (i in cells) p.data[i] = v
    }

    // ======================================================================== low battery

    fun lowBattery(percent: Int, tick: Int, shape: MatrixShape, style: LowBatteryStyle = LowBatteryStyle.BATTERY): IntArray {
        val p = Pixels(shape)
        val c = p.center
        val blink = if (tick % 12 < 6) 255 else 40
        when (style) {
            LowBatteryStyle.BATTERY -> {
                val y0 = (shape.size - 7) / 2
                for (x in 0..10) for (y in 0 until 7) {
                    val edge = x == 0 || x == 10 || y == 0 || y == 6
                    val corner = (x == 0 || x == 10) && (y == 0 || y == 6)
                    if (edge && !corner) p.set(x, y0 + y, 170)
                }
                for (y in 2..4) p.set(11, y0 + y, 170)
                val cols = ((percent.coerceIn(0, 100) / 100f) * 7).roundToInt().coerceIn(2, 7)
                for (x in 0 until cols) for (y in 2..4) p.set(2 + x, y0 + y, blink)
            }
            LowBatteryStyle.RING -> {
                p.ring(c, c, 5.8f, 1.4f, 45)
                p.arc(c, c, 5.8f, 1.6f, 0f, (percent / 100f).coerceIn(0.12f, 1f), blink)
                p.sprite(Glyphs.LETTERS.getValue('!'), (shape.size - 1) / 2, 4, blink)
            }
            LowBatteryStyle.PERCENT -> {
                val sprite = Glyphs.textSprite(percent.coerceIn(0, 100).toString())
                p.sprite(sprite, (shape.size - sprite.maxOf { it.length }) / 2, 3, blink)
                p.line(c - 2f, 10f, c + 2f, 10f, 0.9f, 90)
            }
        }
        return p.applyMask()
    }

    // ================================================================================ DND

    fun dnd(tick: Int, shape: MatrixShape, style: DndStyle = DndStyle.MOON, hour: Int = 0, minute: Int = 0): IntArray {
        val p = Pixels(shape)
        val c = p.center
        when (style) {
            DndStyle.MOON -> {
                p.disc(c - 0.6f, c + 0.4f, 4.4f, 230)
                p.cutDisc(c + 1.7f, c - 1.4f, 3.8f)
                p.disc(c + 4.0f, c + 1.0f, 0.6f, (80 + 175 * pulse(tick, 26)).roundToInt())
                p.disc(c + 2.0f, c + 4.0f, 0.6f, (80 + 175 * pulse(tick, 26, 0.5f)).roundToInt())
                p.disc(c + 4.0f, c - 3.0f, 0.5f, (60 + 140 * pulse(tick, 34, 0.25f)).roundToInt())
            }
            DndStyle.SLEEPY -> {
                // Z's float up and to the right, fading away.
                val z = Glyphs.LETTERS.getValue('Z')
                for (k in 0 until 3) {
                    val t = ((tick + k * 12) % 36) / 36f
                    val x = (2 + t * 6).roundToInt()
                    val y = (8 - t * 7).roundToInt()
                    val v = (255 * (if (t < 0.15f) t / 0.15f else 1f - (t - 0.15f) / 0.85f)).roundToInt()
                    p.sprite(z, x, y, v.coerceIn(0, 255))
                }
            }
            DndStyle.DIM_CLOCK -> {
                Glyphs.drawClock(p, hour, minute)
                p.scale(0.5f)
            }
            DndStyle.OFF -> Unit
        }
        return p.applyMask()
    }

    // ============================================================================= clocks

    fun clock(style: ClockStyle, hour: Int, minute: Int, second: Int, shape: MatrixShape): IntArray {
        val p = Pixels(shape)
        val c = p.center
        when (style) {
            ClockStyle.DIGITAL -> {
                Glyphs.drawClock(p, hour, minute)
                p.dotAt(second / 60f, 6.1f, 0.5f, 120) // seconds walk round the rim
            }
            ClockStyle.RING -> {
                Glyphs.drawTwoDigits(p, "%02d".format(hour), (shape.size - 7) / 2, (shape.size - 5) / 2, 255)
                p.arc(c, c, 6.1f, 1.0f, 0f, (minute / 60f).coerceAtLeast(0.01f), 140)
                p.dotAt(second / 60f, 6.1f, 0.6f, 255)
            }
            ClockStyle.ANALOG -> {
                p.dotAt(0f, 6.1f, 0.5f, 150)
                for (q in 1..3) p.dotAt(q / 4f, 6.1f, 0.4f, 70)
                p.ray(((hour % 12) + minute / 60f) / 12f, 0f, 3.4f, 1.9f, 230)
                p.ray((minute + second / 60f) / 60f, 0f, 5.4f, 1.35f, 255)
                p.dotAt(second / 60f, 6.1f, 0.6f, 200)
                p.disc(c, c, 0.9f, 255)
            }
            ClockStyle.MINIMAL -> {
                // 12 hour marks; the current hour bright, the minute as an inner dot.
                for (k in 0 until 12) p.dotAt(k / 12f, 5.6f, 0.6f, 70)
                p.dotAt((hour % 12) / 12f, 5.6f, 0.9f, 255)
                p.dotAt(minute / 60f, 3.4f, 0.8f, 230)
                p.disc(c, c, 0.7f, 150)
            }
            ClockStyle.BINARY -> {
                val n = shape.size
                fun row(value: Int, bits: Int, y: Int) {
                    val x0 = (n - (bits * 2 - 1)) / 2
                    for (b in 0 until bits) {
                        val on = (value shr (bits - 1 - b)) and 1 == 1
                        p.set(x0 + b * 2, y, if (on) 255 else 40)
                        p.set(x0 + b * 2, y + 1, if (on) 255 else 40)
                    }
                }
                row(hour, 5, n / 2 - 3)
                row(minute, 6, n / 2 + 1)
            }
        }
        return p.applyMask()
    }

    // ========================================================================= music text

    /** Song title and artist scrolling across the middle (3×5 font). */
    fun scrollText(text: String, tick: Int, shape: MatrixShape): IntArray {
        val p = Pixels(shape)
        val sprite = Glyphs.textSprite(text.ifBlank { "MUSIC" })
        val span = sprite.maxOf { it.length } + shape.size
        p.sprite(sprite, shape.size - (tick % span), (shape.size - 5) / 2)
        return p.applyMask()
    }

    // ============================================================================ helpers

    /** Outer ring of real LEDs, clockwise from the top. */
    fun edgeIndices(shape: MatrixShape): IntArray {
        val n = shape.size
        val c = (n - 1) / 2f
        val edge = shape.litIndices.filter { i ->
            val x = i % n
            val y = i / n
            listOf(x - 1 to y, x + 1 to y, x to y - 1, x to y + 1).any { (a, b) -> !(shape.inBounds(a, b) && shape.mask[shape.index(a, b)]) }
        }
        return edge.sortedBy { i ->
            val a = atan2((i % n - c).toDouble(), -(i / n - c).toDouble())
            (a + 2 * PI) % (2 * PI)
        }.toIntArray()
    }

    private const val REVEAL_MS = 450L
    private const val SWEEP_MS = 1200L
}
