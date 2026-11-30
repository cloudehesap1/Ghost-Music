package com.ghostmusic.airstring

import com.ghostmusic.handtracking.HandFrame
import com.ghostmusic.handtracking.TrackedHand
import com.ghostmusic.piano.HandSideAssigner
import com.ghostmusic.piano.PianoLayout
import com.ghostmusic.settings.HandMode
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

/** Tel sesinin gideceği yer (ses motoru, testler). */
interface StringSink {
    fun pluck(stringId: Int, hz: Float, amp: Int, pan: Float, captureNs: Long, frameId: Long)
    fun damp(stringId: Int)
}

/** Ekrana sabitlenmiş bir tel (görüntü koordinatları 0..1). */
class AirString(val id: Int, val x1: Float, val y1: Float, val x2: Float, val y2: Float, val midi: Int) {
    val hz: Float get() = (440.0 * 2.0.pow((midi - 69) / 12.0)).toFloat()
    val noteName: String get() = PianoLayout.NOTE_NAMES[midi]
}

/** Ekran için anlık durum (değişmez). */
class AirStringVisual(
    val strings: List<AirString>,
    /** tel kimliği -> son çekilme zamanı (System.nanoTime tabanı) */
    val lastPluckNs: Map<Int, Long>,
    /** tel kimliği -> son çekilmenin gücü 0..1 (titreşim genliği) */
    val lastPluckPower: Map<Int, Float>,
    /** İki el tutuyor ama parmaklar birbirine değmiyor: "ellerini birleştir" ipucu için. */
    val waitingForTouch: Boolean,
    /** Oluşturulmakta olan tel (iki el tutuyorken), yoksa null. */
    val pending: AirString?,
    val hands: List<TrackedHand>,
    /** el başına tutma noktası (görüntü koordinatı) veya null */
    val pinchPoints: List<FloatArray?>,
)

/**
 * Hava gitarı:
 *  - İki elde de baş + işaret parmağı birleşik (tutma) ve iki elin tutma noktaları BİRBİRİNE DEĞİNCE tel başlar;
 *    eller ayrıldıkça uzar. Eller ayrı ayrı tutuyorsa tel oluşmaz.
 *  - Ellerden biri bırakınca tel ekranda olduğu yerde sabit kalır (yeterince uzunsa).
 *  - Perde telin uzunluğundan gelir (uzun tel = pes), en yakın yarım tona yuvarlanır (E2..E5).
 *  - Herhangi bir parmak ucu telin üzerinden geçince tel çalar; geçiş hızı ne kadar yüksekse ses o kadar güçlü
 *    (ve tel o kadar çok titrer).
 * Yalnızca el takip sonuç iş parçacığından çağrılır; [clear] herhangi bir iş parçacığından çağrılabilir.
 */
class AirStringPlayer(private val sink: StringSink) {
    companion object {
        const val MAX_STRINGS = 6
        const val PINCH_ON = 0.35f      // |baş ucu − işaret ucu| / avuç genişliği
        const val PINCH_OFF = 0.55f
        const val MIN_LENGTH = 0.12f    // görüntü yüksekliği birimi
        const val REF_LENGTH = 0.6f     // bu uzunluk = E3 (52)
        const val REF_MIDI = 52
        const val MIN_MIDI = 40         // E2
        const val MAX_MIDI = 76         // E5
        const val BAND = 0.012f         // telin iki yanındaki ölü bölge (titremeden çalmayı önler)
        const val REFRACTORY_NS = 60_000_000L
        /** İki elin tutma noktaları arasındaki uzaklık / avuç genişliği bunun altındaysa "değdi" sayılır. */
        const val TOUCH_START = 0.8f
        /** Geçiş hızı (görüntü yüksekliği/sn) -> güç: SLOW'da en yumuşak, FAST'te en sert. */
        const val SPEED_SLOW = 0.3f
        const val SPEED_FAST = 3.5f
        const val MIN_AMP = 30
        const val MAX_AMP = 127

        fun ampForSpeed(speed: Float): Int {
            val n = ((speed - SPEED_SLOW) / (SPEED_FAST - SPEED_SLOW)).coerceIn(0f, 1f)
            return (MIN_AMP + (MAX_AMP - MIN_AMP) * n.toDouble().pow(0.7)).roundToInt()
        }
        /** Parmak ucu tek karede bundan fazla sıçrarsa takip kopması sayılır; çekiş üretmez. */
        const val MAX_JUMP = 0.35f
        private val TIPS = intArrayOf(4, 8, 12, 16, 20)

        fun midiForLength(len: Float): Int =
            (REF_MIDI + 12.0 * log2(REF_LENGTH / len.coerceAtLeast(0.01f).toDouble())).roundToInt().coerceIn(MIN_MIDI, MAX_MIDI)
    }

    private val assigner = HandSideAssigner()
    private val strings = ArrayList<AirString>()
    private val lastPluck = HashMap<Int, Long>()
    private val lastPower = HashMap<Int, Float>()
    private val palmW = FloatArray(2)
    private var prevT = 0L
    private var nextId = 0
    private val pinched = BooleanArray(2)
    private var creating = false
    private var pending: AirString? = null
    /** (el yuvası*5 + uç) -> tel kimliği -> taraf (-1/+1) */
    private val sides = HashMap<Int, HashMap<Int, Int>>()
    @Volatile private var clearRequested = false
    /** (el yuvası*5 + uç) -> önceki uç konumu (en/boy düzeltilmiş) */
    private val prevTip = HashMap<Int, FloatArray>()

    val visual = AtomicReference<AirStringVisual?>(null)

    fun clear() {
        clearRequested = true
    }

    fun stringCount(): Int = visual.get()?.strings?.size ?: 0

    fun process(frame: HandFrame) {
        val t = frame.captureNs
        val aspect = frame.imageWidth.toFloat() / frame.imageHeight.coerceAtLeast(1)
        if (clearRequested) {
            clearRequested = false
            for (s in strings) sink.damp(s.id)
            strings.clear()
            sides.clear()
            prevTip.clear()
            pending = null
            creating = false
        }
        val slots: Array<TrackedHand?> = assigner.assign(frame.hands, HandMode.TWO_HANDS)
        val pinchPts = arrayOfNulls<FloatArray>(2)
        for (s in 0..1) {
            val h = slots[s]
            if (h == null) {
                pinched[s] = false
                continue
            }
            palmW[s] = palmWidth(h.image, aspect)
            val r = pinchRatio(h.image, aspect)
            pinched[s] = if (pinched[s]) r < PINCH_OFF else r < PINCH_ON
            if (pinched[s]) {
                pinchPts[s] = floatArrayOf((h.image[8] + h.image[16]) / 2f, (h.image[9] + h.image[17]) / 2f)
            }
        }
        // --- tel oluşturma ---
        val a = pinchPts[0]
        val b = pinchPts[1]
        var waiting = false
        if (a != null && b != null) {
            val len = hypot((a[0] - b[0]) * aspect, a[1] - b[1])
            // Tel yalnızca iki elin tutma noktaları birbirine değince başlar; sonra eller ayrıldıkça uzar.
            if (!creating && len < TOUCH_START * minOf(palmW[0], palmW[1])) creating = true
            if (creating) {
                pending = AirString(-1, a[0], a[1], b[0], b[1], midiForLength(len))
            } else {
                waiting = true
            }
        } else if (creating) {
            creating = false
            val p = pending
            pending = null
            if (p != null && hypot((p.x1 - p.x2) * aspect, p.y1 - p.y2) >= MIN_LENGTH) {
                val s = AirString(nextId++ % 200, p.x1, p.y1, p.x2, p.y2, p.midi)
                strings.add(s)
                if (strings.size > MAX_STRINGS) {
                    val old = strings.removeAt(0)
                    sink.damp(old.id)
                    for (m in sides.values) m.remove(old.id)
                }
                // yeni telin taraflarını şimdiki parmak konumlarıyla başlat (oluşur oluşmaz çalmasın)
                for (sl in 0..1) {
                    val h = slots[sl] ?: continue
                    for (k in TIPS.indices) {
                        val side = sideOf(s, h.image[TIPS[k] * 2], h.image[TIPS[k] * 2 + 1], aspect)
                        if (side != 0) sides.getOrPut(sl * 5 + k) { HashMap() }[s.id] = side
                    }
                }
            }
        }
        // --- çalma: parmak ucu telin bir yanından öbür yanına geçerse ---
        val dt = if (prevT == 0L || t <= prevT) 1f / 30f else (t - prevT) / 1e9f
        prevT = t
        for (sl in 0..1) {
            val h = slots[sl]
            if (h == null) {
                for (k in TIPS.indices) {
                    sides.remove(sl * 5 + k)
                    prevTip.remove(sl * 5 + k)
                }
                continue
            }
            for (k in TIPS.indices) {
                // tutan elin baş ve işaret parmağı çalmaz
                if (pinched[sl] && (k == 0 || k == 1)) {
                    sides.remove(sl * 5 + k)
                    continue
                }
                val px = h.image[TIPS[k] * 2]
                val py = h.image[TIPS[k] * 2 + 1]
                val key = sl * 5 + k
                val pt = prevTip.getOrPut(key) { floatArrayOf(px * aspect, py) }
                val moved = hypot(px * aspect - pt[0], py - pt[1])
                val jumped = moved > MAX_JUMP
                pt[0] = px * aspect
                pt[1] = py
                val m = sides.getOrPut(key) { HashMap() }
                for (s in strings) {
                    val side = sideOf(s, px, py, aspect)
                    if (side == 0) continue  // ölü bölgede: tarafı değiştirme
                    val prev = m[s.id]
                    m[s.id] = side
                    if (!jumped && prev != null && prev != side && t - (lastPluck[s.id] ?: Long.MIN_VALUE / 2) >= REFRACTORY_NS) {
                        lastPluck[s.id] = t
                        val amp = ampForSpeed(moved / dt)
                        lastPower[s.id] = amp / MAX_AMP.toFloat()
                        val pan = (((s.x1 + s.x2) / 2f) * 2f - 1f).coerceIn(-1f, 1f) * 0.7f
                        sink.pluck(s.id, s.hz, amp, pan, t, frame.frameId)
                    }
                }
            }
        }
        visual.set(
            AirStringVisual(strings.toList(), HashMap(lastPluck), HashMap(lastPower), waiting, pending, frame.hands, pinchPts.toList())
        )
    }

    /**
     * Noktanın tele göre tarafı: +1 / −1; tel boyunca dışarıda veya ölü bölgedeyse 0.
     * Hesap en/boy oranı düzeltilmiş uzayda yapılır.
     */
    private fun sideOf(s: AirString, px: Float, py: Float, aspect: Float): Int {
        val ax = s.x1 * aspect
        val ay = s.y1
        val dx = (s.x2 - s.x1) * aspect
        val dy = s.y2 - s.y1
        val len2 = dx * dx + dy * dy
        if (len2 < 1e-8f) return 0
        val qx = px * aspect - ax
        val qy = py - ay
        val u = (qx * dx + qy * dy) / len2
        if (u < -0.03f || u > 1.03f) return 0
        val dist = (dx * qy - dy * qx) / kotlin.math.sqrt(len2)
        if (abs(dist) < BAND) return 0
        return if (dist > 0) 1 else -1
    }

    private fun palmWidth(img: FloatArray, aspect: Float): Float {
        val w = hypot((img[5 * 2] - img[17 * 2]) * aspect, img[5 * 2 + 1] - img[17 * 2 + 1])
        val l = hypot((img[0] - img[9 * 2]) * aspect, img[1] - img[9 * 2 + 1])
        return maxOf(w, 0.5f * l)
    }

    private fun pinchRatio(img: FloatArray, aspect: Float): Float {
        val w = hypot((img[5 * 2] - img[17 * 2]) * aspect, img[5 * 2 + 1] - img[17 * 2 + 1])
        val l = hypot((img[0] - img[9 * 2]) * aspect, img[1] - img[9 * 2 + 1])
        val ref = maxOf(w, 0.5f * l)
        if (ref < 1e-4f) return 99f
        return hypot((img[4 * 2] - img[8 * 2]) * aspect, img[4 * 2 + 1] - img[8 * 2 + 1]) / ref
    }
}
