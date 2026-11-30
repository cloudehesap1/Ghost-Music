package com.ghostmusic.piano

import com.ghostmusic.handtracking.HandFrame
import com.ghostmusic.handtracking.HandSide
import com.ghostmusic.handtracking.TrackedHand
import com.ghostmusic.settings.HandMode
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Bir parmağın kalibrasyon ölçümleri (eşikler bunlardan hesaplanır; hassasiyet değişince yeniden hesaplanır). */
data class FingerStats(
    val restMean: Float,
    val restStd: Float,
    /** Diğer parmaklar bükülürken bu parmağın istemsiz bükülmesi — açı ve hız (P99; az örnekte en büyük değer). */
    val passiveAngle: Float,
    val passiveVelocity: Float,
    /** Kasıtlı vuruşların tepe açısı P10 / P50 ve tepe hızı P10 / P90. */
    val strikeAngleP10: Float,
    val strikeAngleP50: Float,
    val strikeVelocityP10: Float,
    val strikeVelocityP90: Float,
    val strikes: Int,
    val alpha: Float = ThresholdSolver.DEFAULT_ALPHA,
    /** Kullanıcının ince ayarı (derece, + = daha fazla bükmek gerekir). */
    val offsetDeg: Float = 0f,
)

/** 10 parmağın kalibrasyon profili (sol 0..4, sağ 5..9). Kalibre edilmemiş parmak null. */
class CalibrationProfile(val fingers: Array<FingerStats?>) {
    fun isEmpty() = fingers.all { it == null }

    fun thresholds(sensitivity: Float): List<FingerThresholds> = List(10) { f ->
        fingers[f]?.let { ThresholdSolver.solve(it, sensitivity) }
            ?: FingerThresholds.defaults(sensitivity, thumb = f % 5 == 0)
    }

    fun withOffset(finger: Int, offsetDeg: Float): CalibrationProfile {
        val copy = fingers.copyOf()
        copy[finger] = copy[finger]?.copy(offsetDeg = offsetDeg)
        return CalibrationProfile(copy)
    }

    /** Diğer profilden yalnızca dolu parmakları al (tek el kalibrasyonu diğer elin verisini silmesin). */
    fun mergedWith(newer: CalibrationProfile): CalibrationProfile =
        CalibrationProfile(Array(10) { newer.fingers[it] ?: fingers[it] })

    fun serialize(): String = buildString {
        append(VERSION)
        for (f in 0 until 10) {
            val s = fingers[f] ?: continue
            append('|').append(f)
            for (v in floatArrayOf(
                s.restMean, s.restStd, s.passiveAngle, s.passiveVelocity, s.strikeAngleP10, s.strikeAngleP50,
                s.strikeVelocityP10, s.strikeVelocityP90, s.strikes.toFloat(), s.alpha, s.offsetDeg,
            )) append(',').append(v)
        }
    }

    companion object {
        /** v2: 2B+3B parmak kapanma ölçümü (0..180). */
        const val VERSION = "v2"

        fun empty() = CalibrationProfile(arrayOfNulls(10))

        fun parse(text: String): CalibrationProfile {
            val arr = arrayOfNulls<FingerStats>(10)
            val parts = text.split('|')
            // Ölçüm yöntemi değişince eski profiller geçersiz sayılır (yeniden kalibrasyon gerekir).
            if (parts.isEmpty() || parts[0] != VERSION) return empty()
            for (p in parts.drop(1)) {
                val v = p.split(',')
                if (v.size != 12) continue
                val f = v[0].toIntOrNull() ?: continue
                if (f !in 0..9) continue
                val x = v.drop(1).map { it.toFloatOrNull() ?: return empty() }
                arr[f] = FingerStats(x[0], x[1], x[2], x[3], x[4], x[5], x[6], x[7], x[8].toInt(), x[9], x[10])
            }
            return CalibrationProfile(arr)
        }
    }
}

/**
 * Eşik yöntemi:
 *   taban  = max(istemsiz P99, dinlenme ortalaması + 4σ)
 *   açma   = taban + α·(kasıtlı P10 − taban),   α varsayılan 0.35 (gerçek vuruşu kaçırmamak öncelikli)
 *   KURAL  : açma eşiği hiçbir zaman kasıtlı vuruşların P10 değerinin 2° altından yukarı çıkamaz.
 *   kapama = açma − max(8°, kasıtlı aralığın %30'u)
 *   Ayrışma zayıfsa (aralık < 8°) eşik sessizce yükseltilmez; hız eşiği de devreye girer ve parmak işaretlenir.
 */
object ThresholdSolver {
    const val DEFAULT_ALPHA = 0.35f
    const val MIN_GAP_DEG = 8f

    fun solve(s: FingerStats, sensitivity: Float): FingerThresholds {
        val sens = sensitivity.coerceIn(0f, 1f)
        val alpha = (s.alpha * (1.5f - sens)).coerceIn(0.05f, 0.9f)
        val floor = max(s.passiveAngle, s.restMean + 4f * s.restStd)
        val gap = s.strikeAngleP10 - floor
        val weak = gap < MIN_GAP_DEG
        var on = if (!weak) floor + alpha * gap else floor + 0.5f * max(gap, 0f)
        on = min(on, s.strikeAngleP10 - 2f)
        on += s.offsetDeg
        on = max(on, s.restMean + 2f * s.restStd + 5f)
        val hyst = max(8f, 0.3f * (s.strikeAngleP50 - s.restMean))
        var off = on - hyst
        off = max(off, s.restMean + 2f * s.restStd)
        if (off > on - 3f) off = on - 3f
        // Ayrışma iyiyse hız şartı yok (parmak eşiği geçince çalar). Yalnızca zayıf ayrışmada,
        // istemsiz hareketi elemek için hız şartı eklenir.
        val onVel = if (!weak) {
            0f
        } else {
            (s.passiveVelocity * 1.1f).coerceIn(40f, max(40f, 0.8f * s.strikeVelocityP10))
        }
        val maxVel = max(onVel + 100f, s.strikeVelocityP90)
        return FingerThresholds(on, off, onVel, maxVel, weak)
    }
}

/** Tek bir kalibrasyon adımı (dinlenme ya da bir parmağın vuruşları) için kaydedilen veri. */
class StepRecording(val side: HandSide, val finger: Int) {
    var n = 0
        private set
    var times = LongArray(256)
        private set
    var flex = FloatArray(256 * 5)
        private set

    fun add(t: Long, f: FloatArray) {
        if (n == times.size) {
            times = times.copyOf(n * 2)
            flex = flex.copyOf(n * 10)
        }
        times[n] = t
        System.arraycopy(f, 0, flex, n * 5, 5)
        n++
    }
}

/** Bir parmağın kalibrasyon sonucu (kullanıcıya gösterilir). */
data class FingerReport(
    val finger: Int,
    val strikes: Int,
    val hitRate: Float,
    val falseNotes: Int,
    val weak: Boolean,
    val failed: Boolean,
)

class CalibrationResult(val profile: CalibrationProfile, val reports: List<FingerReport>)

/**
 * Kalibrasyon akışı: önce eller açık ve hareketsiz (2 sn), sonra her parmak tek tek [strikesPerFinger] kez bükülür.
 * Bir parmak bükülürken diğer parmakların istemsiz hareketi de kaydedilir.
 */
class CalibrationSession(
    mode: HandMode,
    detectedSides: List<HandSide>,
    private val strikesPerFinger: Int = 8,
    private val restDurationNs: Long = 2_000_000_000L,
    private val stepTimeoutNs: Long = 25_000_000_000L,
) {
    enum class Phase { WAITING_FOR_HANDS, REST, FINGER, DONE }

    class Step(val side: HandSide?, val finger: Int)  // side == null -> dinlenme

    val sides: List<HandSide> = if (mode == HandMode.TWO_HANDS) listOf(HandSide.LEFT, HandSide.RIGHT) else detectedSides.take(1)
    val steps: List<Step> = buildList {
        add(Step(null, -1))
        for (s in sides) for (k in 0 until 5) add(Step(s, k))
    }
    var stepIndex = 0
        private set
    var phase = if (sides.isEmpty()) Phase.DONE else Phase.WAITING_FOR_HANDS
        private set
    var strikesInStep = 0
        private set
    var restProgress = 0f
        private set

    private val filters = Array(10) { OneEuroFilter() }
    private val restRec = HashMap<HandSide, StepRecording>()
    private val fingerRec = HashMap<Int, StepRecording>()  // global parmak kimliği -> kayıt
    private val strikePeaks = HashMap<Int, MutableList<FloatArray>>()  // (açı, hız)
    private val passive = HashMap<Int, MutableList<FloatArray>>()  // (açı, hız)
    private var stepStartNs = 0L
    private var restAccumNs = 0L
    private var lastNs = 0L
    private val flexBuf = FloatArray(5)
    private val filtered = Array(2) { FloatArray(5) }
    private val raw = Array(2) { FloatArray(5) }
    private val prevFiltered = Array(2) { FloatArray(5) }
    private val prevT = LongArray(2)
    private val restMean = Array(2) { FloatArray(5) }

    // vuruş algılama durumu
    private var inStrike = false
    private var peakAngle = 0f
    private var peakVel = 0f
    private var strikeEndNs = 0L
    private val otherMax = FloatArray(5)
    private val otherVelMax = FloatArray(5)
    private var collectingTailUntil = 0L

    val currentStep: Step? get() = steps.getOrNull(stepIndex)

    /** Kare başına çağrılır. [assigned]: HandSideAssigner çıktısı [LEFT, RIGHT]. */
    fun process(frame: HandFrame, assigned: Array<TrackedHand?>) {
        if (phase == Phase.DONE) return
        val t = frame.captureNs
        val dt = if (lastNs == 0L) 0L else t - lastNs
        lastNs = t
        // tüm görünen ellerin filtrelenmiş açıları
        for (s in 0..1) {
            val h = assigned[s] ?: continue
            HandGeometry.fingerFlex(h.world, h.image, frame.imageWidth.toFloat() / frame.imageHeight.coerceAtLeast(1), flexBuf)
            System.arraycopy(flexBuf, 0, raw[s], 0, 5)
            System.arraycopy(filtered[s], 0, prevFiltered[s], 0, 5)
            for (k in 0 until 5) filtered[s][k] = filters[s * 5 + k].filter(flexBuf[k], t)
        }
        val needed = currentStep?.let { st -> if (st.side == null) sides else listOf(st.side!!) } ?: return
        val allVisible = needed.all { assigned[it.ordinal] != null }
        when (phase) {
            Phase.WAITING_FOR_HANDS -> if (allVisible) {
                phase = Phase.REST
                stepStartNs = t
                restAccumNs = 0
            }
            Phase.REST -> {
                if (!allVisible) return
                restAccumNs += dt
                restProgress = (restAccumNs.toFloat() / restDurationNs).coerceIn(0f, 1f)
                for (side in sides) {
                    restRec.getOrPut(side) { StepRecording(side, -1) }.add(t, filtered[side.ordinal])
                }
                if (restAccumNs >= restDurationNs) {
                    for (side in sides) {
                        val r = restRec[side]!!
                        for (k in 0 until 5) restMean[side.ordinal][k] = mean(r, k)
                    }
                    nextStep(t)
                }
            }
            Phase.FINGER -> {
                val st = currentStep!!
                val side = st.side!!
                val s = side.ordinal
                if (assigned[s] == null) return
                val gid = PianoLayout.fingerId(side, st.finger)
                // Ham açılar kaydedilir: doğrulamada gerçek algılayıcı (kendi filtresiyle) aynen tekrar oynatır.
                fingerRec.getOrPut(gid) { StepRecording(side, st.finger) }.add(t, raw[s])
                val dtS = (t - prevT[s]).coerceAtLeast(1L) / 1e9f
                prevT[s] = t
                val k = st.finger
                val a = filtered[s][k]
                val v = (a - prevFiltered[s][k]) / dtS
                val base = restMean[s][k]
                if (!inStrike) {
                    if (collectingTailUntil > 0L) {
                        trackOthers(s, k, dtS)
                        if (t >= collectingTailUntil) finishPassive(side, k)
                    }
                    if (a > base + 20f && v > 30f) {
                        if (collectingTailUntil > 0L) finishPassive(side, k)
                        inStrike = true
                        peakAngle = a
                        peakVel = v
                        otherMax.fill(-1e9f)
                        otherVelMax.fill(0f)
                    }
                } else {
                    peakAngle = max(peakAngle, a)
                    peakVel = max(peakVel, v)
                    trackOthers(s, k, dtS)
                    if (a < base + 12f) {
                        inStrike = false
                        strikePeaks.getOrPut(gid) { mutableListOf() }.add(floatArrayOf(peakAngle, peakVel))
                        strikesInStep++
                        strikeEndNs = t
                        collectingTailUntil = t + 150_000_000L
                    }
                }
                val timedOut = t - stepStartNs > stepTimeoutNs
                if ((strikesInStep >= strikesPerFinger && !inStrike && collectingTailUntil == 0L) || timedOut) {
                    if (collectingTailUntil > 0L) finishPassive(side, k)
                    nextStep(t)
                }
            }
            Phase.DONE -> Unit
        }
    }

    private fun trackOthers(s: Int, target: Int, dtS: Float) {
        for (g in 0 until 5) {
            if (g == target) continue
            otherMax[g] = max(otherMax[g], filtered[s][g])
            otherVelMax[g] = max(otherVelMax[g], (filtered[s][g] - prevFiltered[s][g]) / dtS)
        }
    }

    private fun finishPassive(side: HandSide, target: Int) {
        for (g in 0 until 5) {
            if (g == target || otherMax[g] < -1e8f) continue
            passive.getOrPut(PianoLayout.fingerId(side, g)) { mutableListOf() }.add(floatArrayOf(otherMax[g], otherVelMax[g]))
        }
        collectingTailUntil = 0L
    }

    private fun nextStep(t: Long) {
        stepIndex++
        strikesInStep = 0
        inStrike = false
        collectingTailUntil = 0L
        stepStartNs = t
        phase = if (stepIndex >= steps.size) Phase.DONE else Phase.FINGER
        prevT.fill(t)
    }

    /** Kalibrasyon bitince sonuçları hesaplar; eşikleri kaydedilen veri üzerinde doğrular. */
    fun finish(sensitivity: Float): CalibrationResult {
        val stats = arrayOfNulls<FingerStats>(10)
        val reports = ArrayList<FingerReport>()
        for (side in sides) {
            val rest = restRec[side]
            for (k in 0 until 5) {
                val gid = PianoLayout.fingerId(side, k)
                val peaks = strikePeaks[gid].orEmpty()
                if (rest == null || peaks.size < 3) {
                    reports.add(FingerReport(gid, peaks.size, 0f, 0, weak = false, failed = true))
                    continue
                }
                val pas = passive[gid].orEmpty()
                val restM = mean(rest, k)
                val restS = std(rest, k, restM)
                var st = FingerStats(
                    restMean = restM,
                    restStd = restS,
                    passiveAngle = if (pas.isEmpty()) restM + 3f * restS else percentile(pas.map { it[0] }, 0.99f),
                    passiveVelocity = if (pas.isEmpty()) 0f else percentile(pas.map { it[1] }, 0.99f),
                    strikeAngleP10 = percentile(peaks.map { it[0] }, 0.10f),
                    strikeAngleP50 = percentile(peaks.map { it[0] }, 0.50f),
                    strikeVelocityP10 = percentile(peaks.map { it[1] }, 0.10f),
                    strikeVelocityP90 = percentile(peaks.map { it[1] }, 0.90f),
                    strikes = peaks.size,
                )
                // Doğrulama: isabet < %95 ise α'yı düşür (eşiği istemsiz harekete biraz daha yaklaştır).
                var rep = replay(st, side, k, sensitivity)
                var iter = 0
                while (rep.first < 0.95f && st.alpha > 0.06f && iter < 4) {
                    st = st.copy(alpha = (st.alpha - 0.1f).coerceAtLeast(0.05f))
                    rep = replay(st, side, k, sensitivity)
                    iter++
                }
                stats[gid] = st
                val th = ThresholdSolver.solve(st, sensitivity)
                reports.add(FingerReport(gid, peaks.size, rep.first, rep.second, th.weakSeparation, failed = false))
            }
        }
        return CalibrationResult(CalibrationProfile(stats), reports)
    }

    /** Kaydedilen adımları gerçek algılayıcıyla tekrar oynatır: (hedef parmak isabet oranı, diğer parmaklardaki yanlış nota). */
    private fun replay(target: FingerStats, side: HandSide, finger: Int, sensitivity: Float): Pair<Float, Int> {
        val gid = PianoLayout.fingerId(side, finger)
        var hits = 0
        var expected = 0
        var falseNotes = 0
        // 1) kendi adımında: kaç vuruş algılanıyor
        fingerRec[gid]?.let { rec ->
            expected = strikePeaks[gid]?.size ?: 0
            val ctl = FingerController(ThresholdSolver.solve(target, sensitivity))
            prime(ctl, target.restMean, rec)
            for (i in 0 until rec.n) if (ctl.update(rec.flex[i * 5 + finger], rec.times[i]) == FingerController.NOTE_ON) hits++
        }
        // 2) diğer parmakların adımlarında bu parmak yanlışlıkla çalıyor mu
        for (g in 0 until 5) {
            if (g == finger) continue
            val rec = fingerRec[PianoLayout.fingerId(side, g)] ?: continue
            val ctl = FingerController(ThresholdSolver.solve(target, sensitivity))
            prime(ctl, target.restMean, rec)
            for (i in 0 until rec.n) if (ctl.update(rec.flex[i * 5 + finger], rec.times[i]) == FingerController.NOTE_ON) falseNotes++
        }
        val rate = if (expected == 0) 0f else min(hits, expected).toFloat() / expected
        return rate to falseNotes
    }

    /**
     * Gerçek kullanımda algılayıcı sürekli çalışır ve parmak adım başlamadan önce dinlenme konumundadır.
     * Tekrar oynatmada da algılayıcı, adımın ilk karesinden önce dinlenme açısıyla hazırlanır
     * (aksi hâlde adımın ilk vuruşu ısınma karelerine denk gelip haksız yere "kaçırıldı" sayılır).
     */
    private fun prime(ctl: FingerController, restAngle: Float, rec: StepRecording) {
        if (rec.n == 0) return
        val t0 = rec.times[0]
        for (i in 8 downTo 1) ctl.update(restAngle, t0 - i * 33_333_333L)
    }

    private fun mean(r: StepRecording, k: Int): Float {
        if (r.n == 0) return 0f
        var s = 0.0
        for (i in 0 until r.n) s += r.flex[i * 5 + k]
        return (s / r.n).toFloat()
    }

    private fun std(r: StepRecording, k: Int, m: Float): Float {
        if (r.n < 2) return 0f
        var s = 0.0
        for (i in 0 until r.n) {
            val d = r.flex[i * 5 + k] - m
            s += d * d
        }
        return sqrt(s / (r.n - 1)).toFloat()
    }

    companion object {
        /** Doğrusal ara değerlemeli yüzdelik. Az örnekte P99 ≈ en büyük değer. */
        fun percentile(values: List<Float>, p: Float): Float {
            if (values.isEmpty()) return 0f
            val v = values.sorted()
            val pos = p * (v.size - 1)
            val lo = pos.toInt()
            val hi = min(lo + 1, v.size - 1)
            return v[lo] + (v[hi] - v[lo]) * (pos - lo)
        }
    }
}
