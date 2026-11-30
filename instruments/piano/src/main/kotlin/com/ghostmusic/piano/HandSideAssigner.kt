package com.ghostmusic.piano

import com.ghostmusic.handtracking.HandSide
import com.ghostmusic.handtracking.TrackedHand
import com.ghostmusic.settings.HandMode
import kotlin.math.hypot

/**
 * MediaPipe sonuçlarındaki elleri sol/sağ yuvalarına kararlı biçimde atar.
 * MediaPipe ellerin sırasını kareden kareye değiştirebilir ve sağ/sol etiketi ara sıra karışabilir;
 * atama, önceki konuma yakınlık + etiket + ekran konumu birlikte değerlendirilerek yapılır.
 */
class HandSideAssigner {
    private val prevX = floatArrayOf(Float.NaN, Float.NaN)
    private val prevY = floatArrayOf(Float.NaN, Float.NaN)
    private val missing = intArrayOf(0, 0)
    private var oneHandSide: HandSide? = null
    private val tmp = FloatArray(2)

    fun reset() {
        prevX.fill(Float.NaN)
        prevY.fill(Float.NaN)
        missing.fill(0)
        oneHandSide = null
    }

    /** Dönüş: [LEFT, RIGHT] dizisi; bulunmayan taraf null. */
    fun assign(hands: List<TrackedHand>, mode: HandMode): Array<TrackedHand?> {
        val out = arrayOfNulls<TrackedHand>(2)
        val n = minOf(hands.size, 2)
        val cx = FloatArray(n)
        val cy = FloatArray(n)
        for (i in 0 until n) {
            HandGeometry.palmCenter(hands[i].image, tmp)
            cx[i] = tmp[0]
            cy[i] = tmp[1]
        }
        if (n == 2) {
            val costA = cost(hands[0], cx[0], cy[0], 0) + cost(hands[1], cx[1], cy[1], 1) + if (cx[0] > cx[1]) 0.5f else 0f
            val costB = cost(hands[0], cx[0], cy[0], 1) + cost(hands[1], cx[1], cy[1], 0) + if (cx[1] > cx[0]) 0.5f else 0f
            if (costA <= costB) {
                out[0] = hands[0]; out[1] = hands[1]
                remember(0, cx[0], cy[0]); remember(1, cx[1], cy[1])
            } else {
                out[0] = hands[1]; out[1] = hands[0]
                remember(0, cx[1], cy[1]); remember(1, cx[0], cy[0])
            }
        } else if (n == 1) {
            val cL = cost(hands[0], cx[0], cy[0], 0) + if (cx[0] > 0.5f) 0.2f else 0f
            val cR = cost(hands[0], cx[0], cy[0], 1) + if (cx[0] < 0.5f) 0.2f else 0f
            val s = if (cL <= cR) 0 else 1
            out[s] = hands[0]
            remember(s, cx[0], cy[0])
            forget(1 - s)
        } else {
            forget(0)
            forget(1)
        }
        if (mode == HandMode.ONE_HAND) {
            // Tek el modu: tek bir eli izle; o el kaybolana kadar diğerine geçme.
            val keep = oneHandSide
            val chosen = when {
                keep != null && out[keep.ordinal] != null -> keep
                out[1] != null && out[0] != null -> if (out[1]!!.labelScore >= out[0]!!.labelScore) HandSide.RIGHT else HandSide.LEFT
                out[1] != null -> HandSide.RIGHT
                out[0] != null -> HandSide.LEFT
                else -> null
            }
            oneHandSide = chosen
            if (chosen == null) return arrayOfNulls(2)
            val r = arrayOfNulls<TrackedHand>(2)
            r[chosen.ordinal] = out[chosen.ordinal]
            return r
        }
        return out
    }

    /**
     * Maliyet = konum farkı (üst sınırlı) + etiket uyuşmazlığı (MediaPipe ne kadar eminse o kadar ağır).
     * Üst sınır sayesinde hızlı/uzun bir el hareketi, emin bir sağ/sol etiketini tek başına ters çeviremez.
     */
    private fun cost(h: TrackedHand, x: Float, y: Float, side: Int): Float {
        val label = if (h.labelSide.ordinal == side) 0f else 1.2f * h.labelScore.coerceIn(0.3f, 1f)
        val dist = if (prevX[side].isNaN()) 0.3f else minOf(0.35f, hypot(x - prevX[side], y - prevY[side]))
        return dist * 4f + label
    }

    private fun remember(s: Int, x: Float, y: Float) {
        prevX[s] = x
        prevY[s] = y
        missing[s] = 0
    }

    private fun forget(s: Int) {
        if (++missing[s] > 15) {
            prevX[s] = Float.NaN
            prevY[s] = Float.NaN
        }
    }
}
