package com.matrixstudio.toys

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import com.matrixstudio.core.SpectrumAnalyzer
import com.matrixstudio.data.DiagLog

/**
 * Reads the spectrum of whatever the phone is playing (Android's Visualizer on the output mix,
 * audio session 0). It does not record the microphone, but Android requires the
 * RECORD_AUDIO permission for it.
 *
 * [start] when music starts, [stop] when it ends (saves battery). Thread-safe: used by the toy's
 * render thread and stopped from the main thread.
 */
class AudioTap(private val context: Context, bands: Int) {

    @Volatile
    private var visualizer: Visualizer? = null

    /** After a failed start, don't try again before this time (audit M1: no create/fail loop). */
    private var retryAfterMs = 0L
    private var fft = ByteArray(0)
    private var samplingRateHz = 44_100
    private val analyzer = SpectrumAnalyzer(bands)
    private var failedReason: String? = null

    val isRunning: Boolean get() = visualizer?.enabled == true

    fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** @return true if real audio levels are available. Thread-safe (render thread + main thread). */
    @Synchronized
    fun start(): Boolean {
        if (isRunning) return true
        if (!hasPermission()) {
            logOnce("audio permission not granted: showing placeholder bars")
            return false
        }
        if (System.currentTimeMillis() < retryAfterMs) return false
        var created: Visualizer? = null
        return try {
            val v = Visualizer(0)
            created = v
            val range = Visualizer.getCaptureSizeRange()
            v.enabled = false
            v.captureSize = minOf(1024, range[1]).coerceAtLeast(range[0])
            v.scalingMode = Visualizer.SCALING_MODE_NORMALIZED
            v.enabled = true
            fft = ByteArray(v.captureSize)
            samplingRateHz = (v.samplingRate / 1000).takeIf { it > 0 } ?: 44_100
            visualizer = v
            failedReason = null
            DiagLog.add(context, "[UltimateAOD] visualizer on · capture ${v.captureSize} · ${samplingRateHz} Hz")
            true
        } catch (t: Throwable) {
            logOnce("visualizer unavailable: ${t.javaClass.simpleName}: ${t.message}")
            // Release the half-set-up engine too (it isn't stored in [visualizer] yet).
            runCatching { created?.release() }
            stop()
            retryAfterMs = System.currentTimeMillis() + RETRY_AFTER_FAILURE_MS
            false
        }
    }

    /** Latest levels (0..1 per band), or null if the tap isn't running. */
    @Synchronized
    fun levels(): FloatArray? {
        val v = visualizer ?: return null
        return try {
            if (v.getFft(fft) == Visualizer.SUCCESS) analyzer.update(fft, samplingRateHz) else analyzer.decay()
        } catch (t: Throwable) {
            logOnce("visualizer read failed: ${t.message}")
            null
        }
    }

    /** Falling peak markers for the bars / spikes, or null if the tap isn't running. */
    @Synchronized
    fun peaks(): FloatArray? = if (visualizer != null) analyzer.peaks() else null

    @Synchronized
    fun stop() {
        visualizer?.let {
            try {
                it.enabled = false
                it.release()
            } catch (_: Throwable) {
            }
            DiagLog.add(context, "[UltimateAOD] visualizer off")
        }
        visualizer = null
    }

    private fun logOnce(reason: String) {
        if (reason != failedReason) DiagLog.add(context, "[UltimateAOD] $reason", important = true)
        failedReason = reason
    }

    private companion object {
        const val RETRY_AFTER_FAILURE_MS = 30_000L
    }
}
