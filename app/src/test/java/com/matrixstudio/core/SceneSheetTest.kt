package com.matrixstudio.core

import org.junit.Test
import java.io.File

/** Writes app/build/scene-sheet.png: every Matrix Flow style over time (for visual review). */
class SceneSheetTest {
    private val shape = MatrixShape(13)
    private val ticks = (0 until 8).map { it * 2 }

    @Test
    fun writeSceneSheet() {
        val note = NotificationInfo("k", "WhatsApp", null, 0)
        val rows = mutableListOf<Pair<String, List<IntArray>>>()
        CallStyle.entries.forEach { st -> rows += "Call ${st.label}" to ticks.map { SceneRenderer.call(st, true, it, shape) } }
        rows += "In call 2:05" to ticks.map { SceneRenderer.call(false, it * 4, shape, 125_000L + it * 1000) }
        NotificationStyle.entries.forEach { st -> rows += "Notif ${st.label}" to ticks.map { SceneRenderer.notification(note, it * 130L, shape, st) } }
        TimerStyle.entries.filter { it != TimerStyle.SYSTEM }.forEach { st ->
            rows += "Timer ${st.label}" to ticks.map { SceneRenderer.timer(200_000L - it * 300, 300_000, st, shape) }
        }
        rows += "Timer 0:07" to ticks.map { SceneRenderer.timer(7_900L - it * 200, 300_000, TimerStyle.DIGITS, shape) }
        rows += "Timer done" to ticks.map { SceneRenderer.timerDone(it, shape) }
        ChargingStyle.entries.forEach { st -> rows += "Charge ${st.label}" to ticks.map { SceneRenderer.charging(45, it, shape, st) } }
        listOf(VisualizerStyle.BARS, VisualizerStyle.MIRROR, VisualizerStyle.RING, VisualizerStyle.WAVE).forEach { st ->
            rows += "Music ${st.label}" to ticks.map {
                VisualizerRenderer.render(st, VisualizerRenderer.demoLevels(13, it * 2), shape, VisualizerRenderer.demoPeaks(13, it * 2), it * 2)
            }
        }
        LowBatteryStyle.entries.forEach { st -> rows += "LowBat ${st.label}" to ticks.map { SceneRenderer.lowBattery(9, it, shape, st) } }
        DndStyle.entries.filter { it != DndStyle.OFF }.forEach { st -> rows += "DND ${st.label}" to ticks.map { SceneRenderer.dnd(it * 2, shape, st, 23, 41) } }
        ClockStyle.entries.forEach { st -> rows += "Clock ${st.label}" to ticks.map { SceneRenderer.clock(st, 10, 8 + it * 3, it * 7, shape) } }
        val song = SongLyrics(listOf(LyricLine(0, "We are running out of time"), LyricLine(4_000, "Hold on")))
        rows += "Lyrics 1 row" to ticks.map { LyricsRenderer.render(song, it * 280L, 60_000, it, shape, "Song") }
        SceneSheet.write(File("build/scene-sheet.png"), rows, shape)
    }
}
