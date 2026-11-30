package com.ghostmusic.piano

import com.ghostmusic.handtracking.HandFrame
import com.ghostmusic.handtracking.HandSide
import com.ghostmusic.handtracking.TrackedHand
import kotlin.math.cos
import kotlin.math.sin

/** Testler için verilen bükülme açılarına sahip sentetik el iskeleti üretir. */
object SyntheticHand {
    private const val SEG = 0.03f
    const val ASPECT = 640f / 480f

    /** [flex]: 5 parmağın toplam bükülme açısı (derece). [palmX/Y]: ekran konumu. */
    fun hand(side: HandSide, flex: FloatArray, palmX: Float, palmY: Float, score: Float = 0.95f): TrackedHand {
        val w = FloatArray(63)
        // bilek orijinde, parmak kökleri +y yönünde
        val mcpX = floatArrayOf(-0.03f, -0.015f, 0f, 0.015f, 0.03f)
        // baş parmak: 1,2,3,4 — iki eklemde (2 ve 3) eşit bükülme
        thumb(w, minOf(flex[0], 140f))
        for (k in 1..4) {
            val m = 1 + 4 * k
            // parmak, bilek->kök doğrultusunda uzanır; bükülme bu doğrultu ile z ekseni arasındaki düzlemde
            chain(w, intArrayOf(m, m + 1, m + 2, m + 3), mcpX[k], 0.08f, flex[k] / 3f, startBend = true, joints = 3)
        }
        // Görüntü koordinatları: dünya x-y düzleminin izdüşümü (y aşağı). Kare 640×480 (en/boy 4:3) olduğundan
        // x, en/boy oranına bölünür ki ekranda eş ölçekli olsun.
        val img = FloatArray(42)
        for (i in 0 until 21) {
            img[i * 2] = palmX + w[i * 3] * 2f / ASPECT
            img[i * 2 + 1] = palmY - w[i * 3 + 1] * 2f
        }
        return TrackedHand(side, score, img, w)
    }

    /**
     * Baş parmak görüntü düzleminde (x-y) avucun içine doğru katlanır: başlangıç yönü sol-yukarı (135°),
     * iki eklemde (2 ve 3) saat yönünde eşit bükülme.
     */
    private fun thumb(w: FloatArray, total: Float) {
        val per = Math.toRadians((total / 2f).toDouble())
        var ang = Math.toRadians(135.0)
        var x = -0.02
        var y = 0.02
        setP(w, 1, x.toFloat(), y.toFloat(), 0f)
        for (j in 2..4) {
            if (j >= 3) ang -= per
            x += SEG * cos(ang)
            y += SEG * sin(ang)
            setP(w, j, x.toFloat(), y.toFloat(), 0f)
        }
    }

    private fun setP(w: FloatArray, i: Int, x: Float, y: Float, z: Float) {
        w[i * 3] = x; w[i * 3 + 1] = y; w[i * 3 + 2] = z
    }

    /**
     * Zincir: idx[0] kök. startBend=true ise ilk bükülme kökte (bilek->kök vektörüne göre) uygulanır.
     * Bükülme y-z düzleminde.
     */
    private fun chain(w: FloatArray, idx: IntArray, x: Float, y0: Float, perJoint: Float, startBend: Boolean, joints: Int) {
        setP(w, idx[0], x, y0, 0f)
        val len = kotlin.math.sqrt(x * x + y0 * y0)
        val dx = x / len
        val dy = y0 / len
        var ang = 0.0
        var px = x
        var py = y0
        var pz = 0f
        var bendsLeft = joints
        for (j in 1 until idx.size) {
            val applyHere = if (startBend) true else j >= 2
            if (applyHere && bendsLeft > 0) {
                ang += Math.toRadians(perJoint.toDouble())
                bendsLeft--
            }
            px += (SEG * cos(ang) * dx).toFloat()
            py += (SEG * cos(ang) * dy).toFloat()
            pz += (SEG * sin(ang)).toFloat()
            setP(w, idx[j], px, py, pz)
        }
    }

    fun frame(id: Long, tNs: Long, vararg hands: TrackedHand) =
        HandFrame(id, tNs, tNs, tNs, hands.toList(), 640, 480, true)
}

class RecordingSink : NoteSink {
    data class Ev(val type: String, val finger: Int, val midi: Int, val vel: Int, val frameId: Long)
    val events = ArrayList<Ev>()
    override fun noteOn(finger: Int, midi: Int, velocity: Int, captureNs: Long, frameId: Long) {
        events.add(Ev("on", finger, midi, velocity, frameId))
    }
    override fun noteOff(finger: Int, captureNs: Long, frameId: Long) {
        events.add(Ev("off", finger, -1, 0, frameId))
    }
    override fun allOff() {
        events.add(Ev("alloff", -1, -1, 0, -1))
    }
    fun ons() = events.filter { it.type == "on" }
    fun offs() = events.filter { it.type == "off" }
}
