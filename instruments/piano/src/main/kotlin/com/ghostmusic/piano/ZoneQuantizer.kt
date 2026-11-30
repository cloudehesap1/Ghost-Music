package com.ghostmusic.piano

/**
 * 0..1 arası değeri [count] bölgeye ayırır. Sınırda titremeyi önlemek için bölge değişimi,
 * değer sınırı bölge genişliğinin [margin] katı kadar geçip [dwellFrames] kare orada kalınca olur.
 */
class ZoneQuantizer(private val count: Int, private val margin: Float = 0.3f, private val dwellFrames: Int = 3) {
    var zone = -1
        private set
    private var candidate = -1
    private var candidateFrames = 0

    fun reset() {
        zone = -1
        candidate = -1
        candidateFrames = 0
    }

    fun update(v01: Float): Int {
        if (count <= 1) {
            zone = 0
            return 0
        }
        val v = v01.coerceIn(0f, 0.99999f)
        val raw = (v * count).toInt().coerceIn(0, count - 1)
        if (zone < 0) {
            zone = raw
            return zone
        }
        if (raw == zone) {
            candidate = -1
            candidateFrames = 0
            return zone
        }
        val w = 1f / count
        val lo = zone * w - margin * w
        val hi = (zone + 1) * w + margin * w
        if (v in lo..hi) {
            candidate = -1
            candidateFrames = 0
            return zone
        }
        if (raw == candidate) {
            if (++candidateFrames >= dwellFrames) {
                zone = raw
                candidate = -1
                candidateFrames = 0
            }
        } else {
            candidate = raw
            candidateFrames = 1
            if (dwellFrames <= 1) zone = raw
        }
        return zone
    }
}
