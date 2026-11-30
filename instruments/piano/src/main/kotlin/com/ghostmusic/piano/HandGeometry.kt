package com.ghostmusic.piano

import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Parmak kapanma ölçümü. Sonuç "derece eşdeğeri" 0..180 ölçeğindedir (0 = düz, 180 = tam kapalı).
 *
 * İki ölçümün büyüğü alınır:
 *  - 3B: MediaPipe dünya koordinatlarından eklem bükülmeleri toplamı. Avuç kameraya dönükken parmak kameraya doğru
 *    kıvrılınca derinlik (z) tahmini zayıfladığı için bu ölçüm tam kapanmayı olduğundan az gösterebilir.
 *  - 2B: görüntüde parmak ucu–bilek uzaklığının parmak kökü–bilek uzaklığına oranı (baş parmakta uç ile işaret parmağı
 *    kökü arasındaki uzaklığın avuç genişliğine oranı). Parmak avuca kapandıkça bu oran belirgin biçimde küçülür.
 */
object HandGeometry {
    private val MCP = intArrayOf(2, 5, 9, 13, 17)
    private val TIP = intArrayOf(4, 8, 12, 16, 20)

    /** [world]: 21×3, [image]: 21×2 (0..1), [aspect]: görüntü genişliği / yüksekliği. */
    fun fingerFlex(world: FloatArray, image: FloatArray, aspect: Float, out: FloatArray) {
        // 3B açı toplamları
        val thumb3d = bend(world, 1, 2, 3) + bend(world, 2, 3, 4)
        out[0] = max(scaled(thumb3d / 110f), thumb2d(image, aspect))
        for (k in 1..4) {
            val m = MCP[k]
            val a = bend(world, 0, m, m + 1) + bend(world, m, m + 1, m + 2) + bend(world, m + 1, m + 2, m + 3)
            out[k] = max(scaled(a / 180f), finger2d(image, aspect, k))
        }
    }

    private fun scaled(c: Float) = c.coerceIn(0f, 1f) * 180f

    /** Uzun parmaklar: |uç − bilek| / |kök − bilek|. Düz ≈ 1.9–2.1, avuca kapalı ≈ 0.6–0.9. */
    private fun finger2d(img: FloatArray, aspect: Float, k: Int): Float {
        val dRoot = dist(img, 0, MCP[k], aspect)
        if (dRoot < 1e-4f) return 0f
        val r = dist(img, 0, TIP[k], aspect) / dRoot
        return scaled((1.75f - r) / (1.75f - 0.85f))
    }

    /** Baş parmak: |uç − işaret kökü| / |işaret kökü − serçe kökü|. Açık ≈ 1.2+, avuca katlanmış ≈ 0.3. */
    private fun thumb2d(img: FloatArray, aspect: Float): Float {
        val w = dist(img, 5, 17, aspect)
        if (w < 1e-4f) return 0f
        val d = dist(img, 4, 5, aspect) / w
        return scaled((0.9f - d) / (0.9f - 0.35f))
    }

    private fun dist(img: FloatArray, a: Int, b: Int, aspect: Float): Float =
        hypot((img[a * 2] - img[b * 2]) * aspect, img[a * 2 + 1] - img[b * 2 + 1])

    /** Yalnızca 3B açı toplamları (derece) — testler ve tanılama için. */
    fun flexAngles3d(world: FloatArray, out: FloatArray) {
        out[0] = bend(world, 1, 2, 3) + bend(world, 2, 3, 4)
        for (k in 1..4) {
            val m = MCP[k]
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

    /** Avuç merkezi (ekran koordinatı 0..1): bilek + 4 parmak kökü. */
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
