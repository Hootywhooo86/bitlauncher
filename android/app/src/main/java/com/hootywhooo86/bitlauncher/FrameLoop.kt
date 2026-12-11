package com.hootywhooo86.bitlauncher

import android.view.Choreographer

/**
 * Runs [onFrame] on every screen refresh (120 a second on the Fold) with the real time since the
 * last one, until it returns false. Things that move by elapsed time on the display's own clock
 * glide evenly; a fixed timer drifts against the refresh and stutters. Only for what the eye
 * follows (the train, the pet), and only while it moves.
 */
class FrameLoop(private val onFrame: (dtMs: Float) -> Boolean) {
    private var last = 0L
    var running = false
        private set

    private val callback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            val dt = if (last == 0L) 16.7f else ((frameTimeNanos - last) / 1_000_000f).coerceIn(0f, 100f)
            last = frameTimeNanos
            if (onFrame(dt)) Choreographer.getInstance().postFrameCallback(this) else running = false
        }
    }

    fun start() {
        if (running) return
        running = true
        last = 0L
        Choreographer.getInstance().postFrameCallback(callback)
    }

    fun stop() {
        running = false
        Choreographer.getInstance().removeFrameCallback(callback)
    }
}
