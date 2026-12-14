package com.matrixstudio.glyph

import com.matrixstudio.data.AppPrefs
import com.matrixstudio.core.LedLevels
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.matrixstudio.core.MatrixShape
import com.matrixstudio.data.DiagLog
import com.nothing.ketchum.Common
import com.nothing.ketchum.Glyph
import com.nothing.ketchum.GlyphMatrixManager

/** Which phone we are on and how big its matrix is. */
object DeviceProfile {

    /** Phone (4a) Pro is the target device, so 13 is the fallback. */
    private const val FALLBACK_LENGTH = 13

    val matrixLength: Int by lazy { readSdkLength() ?: FALLBACK_LENGTH }

    val shape: MatrixShape by lazy { MatrixShape(matrixLength) }

    val deviceName: String get() = if (matrixLength >= 25) "Phone (3)" else "Phone (4a) Pro"

    /** Target passed to GlyphMatrixManager.register(). */
    val registerTarget: String
        get() = if (matrixLength >= 25) Glyph.DEVICE_23112 else Glyph.DEVICE_25111p

    var lengthSource: String = "not read yet"
        private set

    /** Asks the SDK; falls back to 13 if it throws or returns nonsense (the log says which). */
    private fun readSdkLength(): Int? = try {
        val length = Common.getDeviceMatrixLength()
        if (length in 5..64) {
            lengthSource = "SDK"
            length
        } else {
            lengthSource = "fallback ($FALLBACK_LENGTH): SDK returned $length"
            null
        }
    } catch (t: Throwable) {
        lengthSource = "fallback ($FALLBACK_LENGTH): ${t.javaClass.simpleName}"
        null
    }
}

/**
 * One SDK connection for the whole app process (GlyphMatrixManager is a singleton, shared by the
 * app screen and the toy services). Main thread only.
 *
 * - Users are counted: the first connects, the last one to leave disconnects (unInit).
 * - Every user's "ready" action runs on the first connect AND after every reconnect (audit H3).
 * - If the Glyph service drops, all users are marked not-ready at once and we reconnect:
 *   Android normally rebinds by itself; a back-off retry (2 s → 60 s) is the fallback.
 * - register() returning false or init() throwing never leaves a half-made connection (M2, M3).
 */
private object GlyphConnection {
    private val main = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var manager: GlyphMatrixManager? = null
    private var ready = false
    private val users = LinkedHashMap<GlyphBridge, (GlyphMatrixManager) -> Unit>()
    private var retryDelayMs = FIRST_RETRY_MS
    private val retry = Runnable { reconnectNow() }

    fun acquire(context: Context, user: GlyphBridge, onReady: (GlyphMatrixManager) -> Unit) {
        appContext = context.applicationContext
        users[user] = onReady
        val m = manager
        if (m != null) {
            if (ready) onReady(m) // otherwise it runs when the connection comes up
            return
        }
        connect()
    }

    fun release(user: GlyphBridge) {
        if (users.remove(user) == null || users.isNotEmpty()) return
        main.removeCallbacks(retry)
        try {
            manager?.unInit()
        } catch (t: Throwable) {
            log("unInit failed: ${t.message}")
        }
        manager = null
        ready = false
        retryDelayMs = FIRST_RETRY_MS
    }

    private fun connect() {
        val ctx = appContext ?: return
        val m = try {
            GlyphMatrixManager.getInstance(ctx)
        } catch (t: Throwable) {
            log("Glyph service unavailable: ${t.javaClass.simpleName}: ${t.message}")
            scheduleRetry()
            return
        }
        try {
            m.init(callback(m))
            manager = m // only once init really started (M3)
        } catch (t: Throwable) {
            log("init failed: ${t.javaClass.simpleName}: ${t.message}")
            scheduleRetry()
        }
    }

    private fun callback(m: GlyphMatrixManager) = object : GlyphMatrixManager.Callback {
        override fun onServiceConnected(name: ComponentName?) {
            val registered = try {
                m.register(DeviceProfile.registerTarget)
            } catch (t: Throwable) {
                log("register failed: ${t.javaClass.simpleName}: ${t.message}")
                false
            }
            if (!registered) { // M2: the result used to be ignored
                log("register refused for ${DeviceProfile.registerTarget}")
                ready = false
                scheduleRetry()
                return
            }
            ready = true
            retryDelayMs = FIRST_RETRY_MS
            main.removeCallbacks(retry)
            users.entries.toList().forEach { (_, onReady) -> onReady(m) }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            ready = false
            users.keys.forEach { it.onDisconnected() }
            log("Glyph service disconnected · reconnecting")
            scheduleRetry()
        }
    }

    private fun scheduleRetry() {
        if (users.isEmpty()) return
        main.removeCallbacks(retry)
        main.postDelayed(retry, retryDelayMs)
        retryDelayMs = (retryDelayMs * 2).coerceAtMost(MAX_RETRY_MS)
    }

    /** Fallback when the system didn't rebind on its own: start a fresh connection. */
    private fun reconnectNow() {
        if (ready || users.isEmpty()) return
        try {
            manager?.unInit()
        } catch (_: Throwable) {
        }
        manager = null
        connect()
    }

    /** Connection problems are always recorded (important). */
    private fun log(msg: String) {
        appContext?.let { DiagLog.add(it, "[Glyph] $msg", important = true) }
    }

    private const val FIRST_RETRY_MS = 2_000L
    private const val MAX_RETRY_MS = 60_000L
}

/**
 * The ONLY class that talks to the Nothing SDK. Everything else works with plain IntArrays.
 *
 * - [pushToy]: for Glyph Toy services (setMatrixFrame). Safe to call from the toy's render thread.
 * - [pushApp]: for the app screen (setAppMatrixFrame; Glyph Toys take priority over it).
 */
class GlyphBridge(context: Context, private val owner: String) {
    private val appContext = context.applicationContext

    @Volatile
    private var gmm: GlyphMatrixManager? = null

    @Volatile
    var isReady = false
        private set

    val shape: MatrixShape get() = DeviceProfile.shape

    /** [onReady] runs when connected and again after every reconnect (main thread). */
    fun connect(onReady: () -> Unit = {}) {
        GlyphConnection.acquire(appContext, this) { manager ->
            gmm = manager
            isReady = true
            log("connected · ${DeviceProfile.deviceName} · ${DeviceProfile.matrixLength}x${DeviceProfile.matrixLength}")
            onReady()
        }
    }

    /** Called by [GlyphConnection] when the Glyph service drops: stop pushing into a dead connection. */
    internal fun onDisconnected() {
        isReady = false
        gmm = null
    }

    /** Frames are 0..255 everywhere in the app; the device wants 0..4095 (see [LedLevels]). */
    private fun device(frame: IntArray) = LedLevels.toDevice(frame, AppPrefs.fullLedRange(appContext))

    fun pushToy(frame: IntArray) = safely("setMatrixFrame") { gmm?.setMatrixFrame(device(frame)) }

    fun pushApp(frame: IntArray) = safely("setAppMatrixFrame") { gmm?.setAppMatrixFrame(device(frame)) }

    fun closeApp() = safely("closeAppMatrix") { gmm?.closeAppMatrix() }

    /** All LEDs off, but the toy keeps the matrix (used when rendering keeps failing). */
    fun blank() = safely("blank") { gmm?.setMatrixFrame(IntArray(DeviceProfile.shape.count)) }

    /**
     * Audit H1: earlier builds called the undocumented setGlyphMatrixTimeout(false) to keep the
     * matrix awake. Phase 0 T5b showed animations run without it, so it is no longer called, and
     * on unbind the system timeout is switched back on in case an old build left it off.
     */
    fun restoreMatrixTimeout() = safely("setGlyphMatrixTimeout(true)") { gmm?.setGlyphMatrixTimeout(true) }

    fun release(turnOff: Boolean) {
        if (turnOff) safely("turnOff") { gmm?.turnOff() }
        GlyphConnection.release(this)
        gmm = null
        isReady = false
    }

    @Volatile
    private var lastError: String? = null

    private inline fun safely(what: String, block: () -> Unit) {
        if (gmm == null) return
        try {
            block()
        } catch (t: Throwable) {
            val msg = "$what failed: ${t.javaClass.simpleName}: ${t.message}"
            if (msg != lastError) log(msg, important = true) // once, not 30 times a second
            lastError = msg
        }
    }

    private fun log(msg: String, important: Boolean = false) = DiagLog.add(appContext, "[$owner] $msg", important)
}
