package com.matrixstudio.glyph

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import com.matrixstudio.core.MatrixShape
import com.matrixstudio.data.AppPrefs
import com.matrixstudio.toys.BackPlayerService
import com.matrixstudio.data.DiagLog
import com.nothing.ketchum.GlyphToy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import java.util.concurrent.Executors

/**
 * Base for every Glyph Toy. The system binds the service when the toy is selected
 * (on Phone (4a) Pro: as the Always-on Glyph Toy) and unbinds it when deselected.
 *
 * Audit L2: Nothing requires toy services to be exported without a permission, so other apps could
 * bind them too. Nothing sensitive is exposed: binding only starts drawing on the matrix, and the
 * "active toy" status shown in the app comes from a live heartbeat, not from the bind alone.
 *
 * Safety rules (audit C1 / H1 / H4):
 * - Frames are rendered on the toy's own background thread, never the app's main thread.
 * - A failing frame is logged and skipped ([guardFrame]); repeated failures blank the matrix
 *   instead of leaving a stale frame lit, and an escaped exception never crashes the app.
 * - On unbind the matrix is always turned off and the system's matrix timeout is restored.
 */
abstract class GlyphToyService(private val toyName: String) : Service() {

    protected lateinit var bridge: GlyphBridge
        private set
    protected lateinit var scope: CoroutineScope
        private set
    private var renderThread: ExecutorCoroutineDispatcher? = null
    protected val shape: MatrixShape get() = DeviceProfile.shape

    @Volatile
    private var consecutiveErrors = 0
    private var lastError: String? = null

    private val handler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (msg.what != GlyphToy.MSG_GLYPH_TOY) {
                super.handleMessage(msg)
                return
            }
            when (msg.data?.getString(GlyphToy.MSG_GLYPH_TOY_DATA)) {
                GlyphToy.EVENT_AOD -> onAodTick()
                GlyphToy.EVENT_CHANGE -> onLongPress()
                else -> Unit
            }
        }
    }
    private val messenger = Messenger(handler)

    final override fun onBind(intent: Intent?): IBinder {
        log("bound (toy selected)")
        AppPrefs.setBoundToy(this, toyName)
        consecutiveErrors = 0
        val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "glyph-$toyName") }.asCoroutineDispatcher()
        renderThread = thread
        // Last line of defence: anything escaping a loop is logged and the matrix is blanked.
        val onCrash = CoroutineExceptionHandler { _, t ->
            log("render loop crashed: ${t.javaClass.simpleName}: ${t.message} · matrix blanked", important = true)
            bridge.blank()
        }
        scope = CoroutineScope(SupervisorJob() + thread + onCrash)
        bridge = GlyphBridge(this, toyName)
        lastFrame = null // a fresh (or re-) connection always gets the next frame
        bridge.connect { lastFrame = null; onMatrixReady() }
        return messenger.binder
    }

    final override fun onUnbind(intent: Intent?): Boolean {
        log("unbound (toy deselected)")
        if (AppPrefs.boundToy(this) == toyName) AppPrefs.setBoundToy(this, null)
        scope.cancel()          // stop drawing first…
        onToyStopped()          // …then release listeners / audio
        bridge.restoreMatrixTimeout()
        bridge.release(turnOff = true)
        renderThread?.close()
        renderThread = null
        return false
    }

    // Audit M5: identical frames (clock, DND, night) aren't re-sent every second. A refresh still
    // goes out every RESEND_SAME_FRAME_MS in case the system cleared the matrix.
    private var lastFrame: IntArray? = null
    private var lastPushMs = 0L

    private var lastHeartbeatMs = 0L

    /** Something else drew on the matrix (e.g. Nothing's Glyph Timer): send the next frame even if unchanged. */
    protected fun forgetLastFrame() {
        lastFrame = null
    }

    private var seenHandOff = MatrixHandOff.epoch

    /** Always-on is on, or was only turned off by a back player that is no longer running (app was killed). */
    private fun aodShowing(): Boolean {
        if (AppPrefs.aodOn(this)) return true
        if (AppPrefs.aodOffByBackPlayer(this) && BackPlayerService.playing.value == null) {
            AppPrefs.setAodOn(this, true)
            return true
        }
        return false
    }

    protected fun show(frame: IntArray) {
        val now = System.currentTimeMillis()
        // Something else just let go of the matrix (Play on the back stopped): redraw right away.
        if (seenHandOff != MatrixHandOff.epoch) {
            seenHandOff = MatrixHandOff.epoch
            lastFrame = null
        }
        // Always-on switched off in the app: keep the back dark.
        @Suppress("NAME_SHADOWING")
        val frame = if (aodShowing()) frame else IntArray(frame.size)
        // L3: "this toy is really active" heartbeat, at most once a minute, only while connected.
        if (bridge.isReady && now - lastHeartbeatMs >= HEARTBEAT_MS) {
            lastHeartbeatMs = now
            AppPrefs.toyHeartbeat(this, toyName)
        }
        if (frame.contentEquals(lastFrame) && now - lastPushMs < RESEND_SAME_FRAME_MS && bridge.isReady) return
        bridge.pushToy(frame)
        lastFrame = frame
        lastPushMs = now
    }

    /**
     * Run one frame's work. Exceptions (other than cancellation) are logged once and the frame is
     * skipped; after [MAX_CONSECUTIVE_ERRORS] failures in a row the matrix is blanked and the loop
     * slows down, so a bug can't leave a frozen image lit or spin the CPU.
     */
    protected suspend inline fun guardFrame(block: () -> Unit) {
        try {
            block()
            frameSucceeded()
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            if (frameFailed(t)) delay(5_000) else delay(250)
        }
    }

    @PublishedApi
    internal fun frameSucceeded() {
        consecutiveErrors = 0
    }

    /** @return true when the matrix was blanked because of repeated failures. */
    @PublishedApi
    internal fun frameFailed(t: Throwable): Boolean {
        val msg = "${t.javaClass.simpleName}: ${t.message}"
        if (msg != lastError) log("frame failed: $msg", important = true)
        lastError = msg
        consecutiveErrors++
        if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
            if (consecutiveErrors == MAX_CONSECUTIVE_ERRORS) log("$MAX_CONSECUTIVE_ERRORS failures in a row · matrix blanked", important = true)
            bridge.blank()
            return true
        }
        return false
    }

    protected fun log(msg: String, important: Boolean = false) = DiagLog.add(this, "[$toyName] $msg", important)

    /** Matrix is connected and registered (also after a reconnect): start drawing. */
    protected abstract fun onMatrixReady()

    /** Called roughly once a minute while the toy is the AOD toy (main thread). */
    protected open fun onAodTick() {}

    /** Not available on Phone (4a) Pro (no Glyph Touch); kept for Phone (3). */
    protected open fun onLongPress() {}

    protected open fun onToyStopped() {}

    private companion object {
        const val MAX_CONSECUTIVE_ERRORS = 10
        const val RESEND_SAME_FRAME_MS = 30_000L
        const val HEARTBEAT_MS = 60_000L
    }
}

/** In-process signal: the app matrix was released, so toys should resend their current frame. */
object MatrixHandOff {
    @Volatile
    var epoch = 0
        private set

    fun released() {
        epoch++
    }
}
