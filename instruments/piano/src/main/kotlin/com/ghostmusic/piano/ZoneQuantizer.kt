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

/** Elin avuç konumundan o elin 5 parmaklık pencere başlangıcını (beyaz tuş indeksi) hesaplar. */
class HandRangeMapper(val range: PianoLayout.HandRange) {
    private val xq = ZoneQuantizer(8)
    private val yq = ZoneQuantizer(range.blockStarts.size)
    var baseWhite: Int = range.blockStarts[range.blockStarts.size / 2]
        private set

    fun reset() {
        xq.reset()
        yq.reset()
    }

    /** [palmX], [palmY]: ekran koordinatı 0..1 (y aşağı doğru artar). */
    fun update(palmX: Float, palmY: Float): Int {
        val xn = ((palmX - range.xFrom) / (range.xTo - range.xFrom)).coerceIn(0f, 1f)
        // Dikey kullanılabilir alan 0.12..0.88; üst = en tiz blok.
        val yn = 1f - ((palmY - 0.12f) / 0.76f).coerceIn(0f, 1f)
        val xo = xq.update(xn)
        val bi = yq.update(yn)
        val base = range.blockStarts[bi] + xo
        baseWhite = base.coerceIn(range.loWhite, range.hiWhite - 4)
        return baseWhite
    }
}
