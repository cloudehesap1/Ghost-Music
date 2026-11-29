package com.ghostmusic.piano

import kotlin.math.PI
import kotlin.math.abs

/** One Euro filtresi (Casiez vd., 2012): yavaş harekette titreşimi bastırır, hızlı harekette gecikme eklemez. */
class OneEuroFilter(
    var minCutoff: Float = 1.5f,
    var beta: Float = 0.02f,
    var dCutoff: Float = 1.0f,
) {
    private var initialized = false
    private var xPrev = 0f
    private var dxPrev = 0f
    private var tPrev = 0L

    fun reset() {
        initialized = false
    }

    fun filter(x: Float, tNs: Long): Float {
        if (!initialized) {
            initialized = true
            xPrev = x
            dxPrev = 0f
            tPrev = tNs
            return x
        }
        var dt = (tNs - tPrev) / 1e9f
        if (dt <= 0f) dt = 1f / 30f
        val dx = (x - xPrev) / dt
        val edx = lerp(dxPrev, dx, alpha(dt, dCutoff))
        val cutoff = minCutoff + beta * abs(edx)
        val xf = lerp(xPrev, x, alpha(dt, cutoff))
        xPrev = xf
        dxPrev = edx
        tPrev = tNs
        return xf
    }

    private fun alpha(dt: Float, cutoff: Float): Float {
        val tau = 1f / (2f * PI.toFloat() * cutoff)
        return 1f / (1f + tau / dt)
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
}
