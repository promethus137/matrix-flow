package com.matrixstudio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.lerp
import com.matrixstudio.core.MatrixAnimation
import com.matrixstudio.core.MatrixShape
import kotlinx.coroutines.delay

/** On-screen copy of the Glyph Matrix: lets us design and test without the phone's back. */
@Composable
fun MatrixDots(frame: IntArray, shape: MatrixShape, modifier: Modifier = Modifier) {
    Canvas(modifier.aspectRatio(1f)) {
        val cell = size.minDimension / shape.size
        val r = cell * 0.36f
        for (i in 0 until shape.count) {
            if (!shape.mask[i]) continue
            val x = i % shape.size
            val y = i / shape.size
            val level = (frame.getOrElse(i) { 0 }.coerceIn(0, 255)) / 255f
            drawCircle(
                color = lerp(Palette.DotOff, Palette.White, level),
                radius = r,
                center = Offset(x * cell + cell / 2, y * cell + cell / 2),
            )
        }
    }
}

/** Plays an animation in the on-screen matrix. */
@Composable
fun AnimatedMatrix(animation: MatrixAnimation, shape: MatrixShape, modifier: Modifier = Modifier) {
    var index by remember(animation.id) { mutableIntStateOf(0) }
    LaunchedEffect(animation.id) {
        val count = animation.frameCountFor(shape)
        if (count <= 1) return@LaunchedEffect
        while (true) {
            delay(animation.delayFor(index))
            index = (index + 1) % count
        }
    }
    val frame = remember(animation.id, index) { animation.frame(index, shape) }
    MatrixDots(frame, shape, modifier)
}

/** Plays already-converted frames (used by the import preview). */
@Composable
fun FramesPlayer(frames: List<IntArray>, delaysMs: IntArray, shape: MatrixShape, modifier: Modifier = Modifier) {
    var index by remember(frames) { mutableIntStateOf(0) }
    LaunchedEffect(frames) {
        if (frames.size <= 1) return@LaunchedEffect
        while (true) {
            delay(delaysMs[index].toLong())
            index = (index + 1) % frames.size
        }
    }
    MatrixDots(frames.getOrElse(index) { shape.blank() }, shape, modifier)
}
