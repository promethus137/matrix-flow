package com.matrixstudio.core

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** How the music visualizer is drawn on the matrix. */
enum class VisualizerStyle(val label: String) {
    BARS("Bars"),     // spectrum rising from the bottom of each column
    MIRROR("Mirror"), // bars growing up and down from the middle row
    RING("Ring"),     // circular spectrum around a bass-driven centre
    WAVE("Wave"),     // a glowing wave whose height follows the music
    NOW_PLAYING("Now playing"), // song title and artist scrolling (needs notification access)
    COVER("Album cover"),       // album art converted to 13×13 (needs notification access)
    LYRICS("Lyrics"),           // time-synced lyrics from lrclib.net (needs notification access + internet)
    ;

    /** Styles drawn from the audio spectrum (the others use track info). */
    val isLyrics: Boolean get() = this == LYRICS

    val usesAudio: Boolean get() = this == BARS || this == MIRROR || this == RING || this == WAVE
}

/**
 * Turns Android Visualizer FFT bytes into [bands] smooth 0..1 levels (low → high frequencies).
 * Pure Kotlin so it can be unit-tested.
 *
 * - Log-spaced bands (40 Hz … 12 kHz), like a hi-fi spectrum display.
 * - Automatic gain: a slowly falling peak, so quiet and loud songs both fill the matrix.
 * - Fast attack, slow release: lively without flicker.
 */
class SpectrumAnalyzer(val bands: Int) {

    private val levels = FloatArray(bands)
    private val peaks = FloatArray(bands)
    private var peakDb = MIN_PEAK_DB

    /** Latest levels (0..1). */
    fun levels(): FloatArray = levels.copyOf()

    /** Peak markers (0..1): jump up with the level, then fall slowly, like a hi-fi meter. */
    fun peaks(): FloatArray = peaks.copyOf()

    private fun updatePeaks() {
        for (b in 0 until bands) peaks[b] = max(levels[b], peaks[b] - PEAK_FALL)
    }

    /**
     * @param fft Visualizer.getFft() bytes: [Re0, Re(n/2), Re1, Im1, Re2, Im2, …]
     * @param samplingRateHz sampling rate of the captured audio (e.g. 44100)
     */
    fun update(fft: ByteArray, samplingRateHz: Int): FloatArray {
        val bins = fft.size / 2
        if (bins < 4 || samplingRateHz <= 0) return levels()
        val binHz = samplingRateHz / 2f / bins

        val raw = FloatArray(bands)
        var frameMax = 0f
        for (b in 0 until bands) {
            val lowHz = bandEdge(b)
            val highHz = bandEdge(b + 1)
            val first = max(1, (lowHz / binHz).toInt())
            val last = max(first, min(bins - 1, (highHz / binHz).toInt()))
            var energy = 0f
            for (k in first..last) {
                val re = fft[2 * k].toFloat()
                val im = fft[2 * k + 1].toFloat()
                energy = max(energy, hypot(re, im))
            }
            val db = 20f * log10(energy + 1f)
            raw[b] = db
            frameMax = max(frameMax, db)
        }

        // Automatic gain: jump up to new peaks, drift down slowly.
        peakDb = max(MIN_PEAK_DB, max(frameMax, peakDb * PEAK_DECAY))
        for (b in 0 until bands) {
            val target = ((raw[b] - FLOOR_DB) / (peakDb - FLOOR_DB)).coerceIn(0f, 1f)
            val current = levels[b]
            levels[b] = if (target > current) current + (target - current) * ATTACK else current + (target - current) * RELEASE
        }
        updatePeaks()
        return levels()
    }

    /** Let the bars fall back when the music pauses. */
    fun decay(): FloatArray {
        for (b in 0 until bands) levels[b] *= (1f - RELEASE)
        updatePeaks()
        return levels()
    }

    private fun bandEdge(i: Int): Float = LOW_HZ * (HIGH_HZ / LOW_HZ).pow(i.toFloat() / bands)

    companion object {
        const val LOW_HZ = 40f
        const val HIGH_HZ = 12_000f
        const val FLOOR_DB = 6f
        const val MIN_PEAK_DB = 24f
        const val PEAK_DECAY = 0.996f
        const val ATTACK = 0.65f
        const val RELEASE = 0.18f
        const val PEAK_FALL = 0.03f
    }
}

