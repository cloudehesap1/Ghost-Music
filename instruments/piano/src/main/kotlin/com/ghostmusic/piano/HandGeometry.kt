package com.ghostmusic.piano

import kotlin.math.acos
import kotlin.math.sqrt

/** Parmak bükülme açıları (derece) — MediaPipe 3B dünya koordinatlarından. */
object HandGeometry {
    /**
     * Her parmak için eklem bükülmelerinin toplamı.
     * Düz parmak ≈ 0°, tam bükülü ≈ 180–250°. Baş parmakta MCP + IP, diğerlerinde MCP + PIP + DIP.
     * Elin kameraya uzaklığı ve yatay konumu açıyı değiştirmez.
     */
    fun flexAngles(world: FloatArray, out: FloatArray) {
        out[0] = bend(world, 1, 2, 3) + bend(world, 2, 3, 4)
        for (k in 1..4) {
            val m = 1 + 4 * k  // 5, 9, 13, 17
            out[k] = bend(world, 0, m, m + 1) + bend(world, m, m + 1, m + 2) + bend(world, m + 1, m + 2, m + 3)
        }
    }

    /** a->b ve b->c vektörleri arasındaki açı (0 = düz devam). */
    fun bend(p: FloatArray, a: Int, b: Int, c: Int): Float {
        val ux = p[b * 3] - p[a * 3]
        val uy = p[b * 3 + 1] - p[a * 3 + 1]
        val uz = p[b * 3 + 2] - p[a * 3 + 2]
        val vx = p[c * 3] - p[b * 3]
        val vy = p[c * 3 + 1] - p[b * 3 + 1]
        val vz = p[c * 3 + 2] - p[b * 3 + 2]
        val nu = sqrt(ux * ux + uy * uy + uz * uz)
        val nv = sqrt(vx * vx + vy * vy + vz * vz)
        if (nu < 1e-6f || nv < 1e-6f) return 0f
        val cos = ((ux * vx + uy * vy + uz * vz) / (nu * nv)).coerceIn(-1f, 1f)
        return Math.toDegrees(acos(cos).toDouble()).toFloat()
    }

    /** Avuç merkezi (ekran koordinatı 0..1): bilek + 4 parmak kökü; parmak bükülmesinden az etkilenir. */
    fun palmCenter(image: FloatArray, out: FloatArray) {
        var x = 0f
        var y = 0f
        for (i in intArrayOf(0, 5, 9, 13, 17)) {
            x += image[i * 2]
            y += image[i * 2 + 1]
        }
        out[0] = x / 5f
        out[1] = y / 5f
    }
}
