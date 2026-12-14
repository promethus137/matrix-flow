package com.matrixstudio.core

/** Tiny pixel font and icons sized for a 13x13 matrix. */
object Glyphs {

    /** 3x5 digits. */
    val DIGITS: Map<Char, List<String>> = mapOf(
        '0' to listOf("###", "#.#", "#.#", "#.#", "###"),
        '1' to listOf(".#.", "##.", ".#.", ".#.", "###"),
        '2' to listOf("###", "..#", "###", "#..", "###"),
        '3' to listOf("###", "..#", ".##", "..#", "###"),
        '4' to listOf("#.#", "#.#", "###", "..#", "..#"),
        '5' to listOf("###", "#..", "###", "..#", "###"),
        '6' to listOf("###", "#..", "###", "#.#", "###"),
        '7' to listOf("###", "..#", ".#.", ".#.", ".#."),
        '8' to listOf("###", "#.#", "###", "#.#", "###"),
        '9' to listOf("###", "#.#", "###", "..#", "###"),
    )

    /** 3x5 letters (M, N, W wider) for dot-matrix titles and, later, scrolling text. */
    val LETTERS: Map<Char, List<String>> = mapOf(
        'A' to listOf(".#.", "#.#", "###", "#.#", "#.#"),
        'B' to listOf("##.", "#.#", "##.", "#.#", "##."),
        'C' to listOf(".##", "#..", "#..", "#..", ".##"),
        'D' to listOf("##.", "#.#", "#.#", "#.#", "##."),
        'E' to listOf("###", "#..", "##.", "#..", "###"),
        'F' to listOf("###", "#..", "##.", "#..", "#.."),
        'G' to listOf(".##", "#..", "#.#", "#.#", ".##"),
        'H' to listOf("#.#", "#.#", "###", "#.#", "#.#"),
        'I' to listOf("###", ".#.", ".#.", ".#.", "###"),
        'J' to listOf("..#", "..#", "..#", "#.#", ".#."),
        'K' to listOf("#.#", "#.#", "##.", "#.#", "#.#"),
        'L' to listOf("#..", "#..", "#..", "#..", "###"),
        'M' to listOf("#...#", "##.##", "#.#.#", "#...#", "#...#"),
        'N' to listOf("#..#", "##.#", "#.##", "#..#", "#..#"),
        'O' to listOf(".#.", "#.#", "#.#", "#.#", ".#."),
        'P' to listOf("##.", "#.#", "##.", "#..", "#.."),
        'Q' to listOf(".#.", "#.#", "#.#", "##.", ".##"),
        'R' to listOf("##.", "#.#", "##.", "#.#", "#.#"),
        'S' to listOf(".##", "#..", ".#.", "..#", "##."),
        'T' to listOf("###", ".#.", ".#.", ".#.", ".#."),
        'U' to listOf("#.#", "#.#", "#.#", "#.#", "###"),
        'V' to listOf("#.#", "#.#", "#.#", "#.#", ".#."),
        'W' to listOf("#...#", "#...#", "#.#.#", "##.##", "#...#"),
        'X' to listOf("#.#", "#.#", ".#.", "#.#", "#.#"),
        'Y' to listOf("#.#", "#.#", ".#.", ".#.", ".#."),
        'Z' to listOf("###", "..#", ".#.", "#..", "###"),
        ' ' to listOf("..", "..", "..", "..", ".."),
        '-' to listOf("...", "...", "###", "...", "..."),
        '.' to listOf(".", ".", ".", ".", "#"),
        '!' to listOf("#", "#", "#", ".", "#"),
        '?' to listOf("##.", "..#", ".#.", "...", ".#."),
        ':' to listOf(".", "#", ".", "#", "."),
    )

    /** Rows of a 5-high sprite for [text] (unknown characters are skipped), 1 column between characters. */
    fun textSprite(text: String): List<String> {
        val chars = text.uppercase().mapNotNull { c -> DIGITS[c] ?: LETTERS[c] }
        if (chars.isEmpty()) return List(5) { "" }
        return (0 until 5).map { row -> chars.joinToString(".") { it[row] } }
    }

    /** Phone handset, 9x9. */
    val PHONE = listOf(
        "##.......",
        "###......",
        "###......",
        ".##......",
        "..##.....",
        "...##..##",
        "....#####",
        "......###",
        ".......##",
    )


    /** Classic telephone receiver seen from the side, 9x4 (calls). */
    val RECEIVER = listOf(
        "..#####..",
        ".#######.",
        "###...###",
        "##.....##",
    )

    /** Chat bubble with a tail, 11x9 (notification without an app icon); text goes inside. */
    val BUBBLE = listOf(
        ".#########.",
        "#.........#",
        "#.........#",
        "#.........#",
        "#.........#",
        "#.........#",
        ".####.####.",
        "....#.#....",
        ".....#.....",
    )

    /** Lightning bolt, 5x9 (charging). */
    val BOLT = listOf(
        "...##",
        "..##.",
        ".##..",
        "#####",
        "..##.",
        ".##..",
        "##...",
        "#....",
        ".....",
    )

    /** Crescent moon, 7x7 (Do Not Disturb, night). */
    val MOON = listOf(
        "..###..",
        ".##....",
        "##.....",
        "##.....",
        "##.....",
        ".##...#",
        "..####.",
    )

    /** Empty battery outline, 9x5; fill drawn separately (low battery). */
    val BATTERY = listOf(
        "########.",
        "#......##",
        "#......##",
        "#......##",
        "########.",
    )

    /** Bell, 7x8 (notification without an icon). */
    val BELL = listOf(
        "...#...",
        "..###..",
        ".#####.",
        ".#####.",
        ".#####.",
        "#######",
        ".......",
        "...#...",
    )

    /** Draw two digits (e.g. "09") starting at (x, y). 3 + 1 gap + 3 = 7 px wide. */
    fun drawTwoDigits(p: Pixels, text: String, x: Int, y: Int, v: Int = 255) {
        text.take(2).forEachIndexed { i, c ->
            DIGITS[c]?.let { p.sprite(it, x + i * 4, y, v) }
        }
    }

    /** Stacked HH over MM clock, centred. Fits inside the 13x13 circle. */
    fun drawClock(p: Pixels, hour: Int, minute: Int) {
        val x = (p.size - 7) / 2
        val top = (p.size - 11) / 2
        drawTwoDigits(p, "%02d".format(hour), x, top)
        drawTwoDigits(p, "%02d".format(minute), x, top + 6, 140)
    }
}
