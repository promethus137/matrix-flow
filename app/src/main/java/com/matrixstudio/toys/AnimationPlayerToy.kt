package com.matrixstudio.toys

import com.matrixstudio.data.AnimationStore
import com.matrixstudio.data.AppPrefs
import com.matrixstudio.glyph.GlyphToyService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Plays the animation picked in the app, at its own frame timing, on the toy's render thread.
 * The choice is re-read after every loop, so tapping a new animation in the app takes effect.
 */
class AnimationPlayerToy : GlyphToyService("Animations") {

    private var loop: Job? = null

    override fun onMatrixReady() {
        loop?.cancel()
        loop = scope.launch {
            while (isActive) {
                var count = 1
                var anim: com.matrixstudio.core.MatrixAnimation? = null
                guardFrame {
                    val loaded = AnimationStore.byId(this@AnimationPlayerToy, AppPrefs.activeAnimationId(this@AnimationPlayerToy))
                    anim = loaded
                    count = loaded.frameCountFor(shape)
                }
                val a = anim ?: continue
                for (i in 0 until count) {
                    if (!isActive) break
                    var wait = 100L
                    guardFrame {
                        show(a.frame(i, shape))
                        wait = a.delayFor(i)
                    }
                    delay(wait)
                }
            }
        }
    }

    override fun onAodTick() {
        // Don't push frame 0 here (T5 showed it froze the matrix on a single dot);
        // just make sure the frame loop is still running.
        if (loop?.isActive != true) {
            log("frame loop had stopped: restarting")
            onMatrixReady()
        }
    }

    override fun onToyStopped() {
        loop?.cancel()
    }
}
