package com.matrixstudio.core

import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Renders rows of 13×13 frames as round LED dots into a PNG, so the Matrix Flow visuals can be
 * reviewed on a computer. Written to app/build/scene-sheet*.png by [SceneSheetTest].
 */
object SceneSheet {
    private const val DOT = 14       // pixels per LED
    private const val GAP = 18       // pixels between frames
    private const val LABEL_W = 170

    fun write(file: File, rows: List<Pair<String, List<IntArray>>>, shape: MatrixShape) {
        val n = shape.size
        val cell = n * DOT
        val cols = rows.maxOf { it.second.size }
        val w = LABEL_W + cols * (cell + GAP)
        val h = rows.size * (cell + GAP) + GAP
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color(8, 8, 8)
        g.fillRect(0, 0, w, h)
        g.font = Font(Font.MONOSPACED, Font.PLAIN, 14)
        rows.forEachIndexed { r, (label, frames) ->
            val y0 = GAP + r * (cell + GAP)
            g.color = Color(200, 200, 200)
            g.drawString(label, 10, y0 + cell / 2)
            frames.forEachIndexed { c, f ->
                val x0 = LABEL_W + c * (cell + GAP)
                for (i in 0 until shape.count) {
                    if (!shape.mask[i]) continue
                    val v = f[i].coerceIn(0, 255)
                    val lit = 28 + (v * (255 - 28)) / 255
                    g.color = Color(lit, lit, lit)
                    g.fillOval(x0 + (i % n) * DOT + 1, y0 + (i / n) * DOT + 1, DOT - 3, DOT - 3)
                }
            }
        }
        g.dispose()
        file.parentFile.mkdirs()
        ImageIO.write(img, "png", file)
    }
}
