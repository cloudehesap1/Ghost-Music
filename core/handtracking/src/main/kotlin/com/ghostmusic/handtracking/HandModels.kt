package com.ghostmusic.handtracking

/** Kullanıcının gerçek eli (ayna görüntüsüne göre düzeltilmiş). */
enum class HandSide { LEFT, RIGHT }

/**
 * Tek bir el.
 * [image]: 21 nokta × (x, y) — ekranda gösterilen (aynalanmış, döndürülmüş) görüntüye göre 0..1.
 * [world]: 21 nokta × (x, y, z) — metre; elin yaklaşık merkezine göre (kamera uzaklığından bağımsız).
 */
class TrackedHand(
    val labelSide: HandSide,
    val labelScore: Float,
    val image: FloatArray,
    val world: FloatArray,
)

/** Bir kamera karesinin el takip sonucu. */
class HandFrame(
    val frameId: Long,
    /** Kameranın kare zaman damgası, System.nanoTime() tabanına çevrilmiş. */
    val captureNs: Long,
    /** Karenin uygulamaya ulaştığı an (System.nanoTime). */
    val arrivalNs: Long,
    /** MediaPipe sonucunun geldiği an (System.nanoTime). */
    val resultNs: Long,
    val hands: List<TrackedHand>,
    val imageWidth: Int,
    val imageHeight: Int,
    val captureClockReliable: Boolean,
)

object HandLandmarkIndex {
    const val WRIST = 0
    val TIPS = intArrayOf(4, 8, 12, 16, 20)
    /** El iskeleti bağlantıları (çizim için). */
    val CONNECTIONS = intArrayOf(
        0, 1, 1, 2, 2, 3, 3, 4,
        0, 5, 5, 6, 6, 7, 7, 8,
        5, 9, 9, 10, 10, 11, 11, 12,
        9, 13, 13, 14, 14, 15, 15, 16,
        13, 17, 0, 17, 17, 18, 18, 19, 19, 20,
    )
}
