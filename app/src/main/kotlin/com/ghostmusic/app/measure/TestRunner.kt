package com.ghostmusic.app.measure

import com.ghostmusic.app.session.AudioNoteSink
import com.ghostmusic.audio.OnsetLatency
import com.ghostmusic.audio.PianoAudioEngine
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Cihaz üzerinde ölçülebilir testler (T1/T2, T4, T6, T7a/T7b, T12). Nota olaylarını dinler, sonuçları hesaplar,
 * ham olayları CSV'ye yazar. Olaylar el takip iş parçacığından gelir; UI ana iş parçacığından okur (synchronized).
 */
class TestRunner(private val audio: PianoAudioEngine) : AudioNoteSink.Listener {
    enum class Kind { NONE, FALSE_TRIGGER, LEAKAGE, TEN_FINGER }

    data class Ev(val tNs: Long, val on: Boolean, val finger: Int, val midi: Int, val vel: Int, val captureNs: Long, val frameId: Long)

    private val lock = Any()
    private val log = ArrayList<Ev>()
    val latencies = ArrayList<Float>()
    private var onsetSeq = 0
    private val onsetLog = ArrayList<OnsetLatency>()

    @Volatile var kind = Kind.NONE
        private set
    @Volatile var status = ""
        private set
    val results = ArrayList<String>()

    // T1/T2
    private var ftScenario = ""
    private var ftStartNs = 0L
    private var ftDurationNs = 180_000_000_000L
    private var ftCount = 0

    // T4
    private var lkPerFinger = 50
    private var lkTarget = 0
    private var lkRound = 0
    private var lkPromptNs = 0L
    private var lkTargetDone = false
    private var lkTargetHit = false
    private var lkDoneAt = 0L
    private var lkExpected = 0
    private var lkHits = 0
    private var lkAdj = 0
    private var lkNonAdj = 0

    // T6 / T7
    private var tfTrials = 100
    private var tfIndex = 0
    private var tfWindowStart = -1L
    private val tfFingers = HashSet<Int>()
    private var tfDuplicate = false
    private var tfSuccess = 0
    private val t7a = ArrayList<Float>()
    private val t7b = ArrayList<Float>()
    private var tfFirstCapture = 0L
    private var tfAwaitOpen = false

    override fun onNoteOn(finger: Int, midi: Int, velocity: Int, captureNs: Long, frameId: Long) {
        synchronized(lock) {
        val now = System.nanoTime()
        log.add(Ev(now, true, finger, midi, velocity, captureNs, frameId))
        when (kind) {
            Kind.FALSE_TRIGGER -> ftCount++
            Kind.LEAKAGE -> if (!lkTargetDone || now < lkDoneAt) {
                if (finger == lkTarget && !lkTargetHit) lkTargetHit = true
                else if (finger != lkTarget) {
                    if (adjacent(finger, lkTarget)) lkAdj++ else lkNonAdj++
                }
            }
            Kind.TEN_FINGER -> {
                if (tfAwaitOpen) return
                if (tfWindowStart < 0) {
                    tfWindowStart = now
                    tfFirstCapture = captureNs
                    tfFingers.clear()
                    tfDuplicate = false
                }
                if (!tfFingers.add(finger)) tfDuplicate = true
            }
            Kind.NONE -> Unit
        }
    }
    }

    override fun onNoteOff(finger: Int, captureNs: Long, frameId: Long) {
        synchronized(lock) {
        val now = System.nanoTime()
        log.add(Ev(now, false, finger, -1, 0, captureNs, frameId))
        if (kind == Kind.LEAKAGE && finger == lkTarget && lkTargetHit && !lkTargetDone) {
            lkTargetDone = true
            lkDoneAt = now + 150_000_000L
        }
    }
    }

    private fun adjacent(a: Int, b: Int) = a / 5 == b / 5 && abs(a - b) == 1

    /** UI'dan ~10 Hz çağrılır: zamanlayıcılar ve gecikme kayıtları. */
    fun tick() {
        synchronized(lock) {
        val now = System.nanoTime()
        val ons = audio.onsetsSince(onsetSeq)
        for (o in ons) {
            onsetSeq = maxOf(onsetSeq, o.seq)
            onsetLog.add(o)
            if (!o.latencyMs.isNaN() && o.latencyMs > 0f && o.latencyMs < 2000f) latencies.add(o.latencyMs)
        }
        when (kind) {
            Kind.FALSE_TRIGGER -> {
                val el = now - ftStartNs
                status = "$ftScenario · kalan ${((ftDurationNs - el) / 1e9).toInt()} sn · yanlış nota $ftCount"
                if (el >= ftDurationNs) {
                    val perMin = ftCount / (ftDurationNs / 60e9)
                    val target = if (ftScenario.startsWith("T1")) 0.2 else 1.0
                    finish("$ftScenario: ${"%.2f".format(perMin)} yanlış nota/dk (hedef ≤ $target) → " + if (perMin <= target) "GEÇTİ" else "KALDI")
                }
            }
            Kind.LEAKAGE -> {
                val timeout = now - lkPromptNs > 4_000_000_000L
                if ((lkTargetDone && now >= lkDoneAt) || timeout) {
                    lkExpected++
                    if (lkTargetHit) lkHits++
                    lkRound++
                    if (lkRound >= lkPerFinger) {
                        lkRound = 0
                        lkTarget++
                    }
                    if (lkTarget >= 10) {
                        val n = lkExpected.toDouble()
                        // komşu parmak sayısı: kenar parmakların 1, diğerlerinin 2 komşusu var -> ortalama 1.6
                        val adjRate = lkAdj / (n * 1.6)
                        val nonAdjRate = lkNonAdj / (n * 2.4)
                        finish(
                            "T4 sızıntı: ${lkExpected} vuruş, hedef parmak isabeti %${"%.1f".format(100.0 * lkHits / n)}; " +
                                "komşu parmakta yanlış %${"%.2f".format(100 * adjRate)} (hedef ≤5), " +
                                "komşu olmayanda %${"%.2f".format(100 * nonAdjRate)} (hedef ≤1) → " +
                                if (adjRate <= 0.05 && nonAdjRate <= 0.01) "GEÇTİ" else "KALDI"
                        )
                    } else {
                        newLeakPrompt(now)
                    }
                } else {
                    status = "T4: ${com.ghostmusic.app.ui.fingerLabel(lkTarget)} parmağını bük ve aç (${lkRound + 1}/$lkPerFinger)"
                }
            }
            Kind.TEN_FINGER -> {
                if (tfAwaitOpen) {
                    if (audio.stats().heldVoices == 0) tfAwaitOpen = false
                    status = "T6: deneme ${tfIndex + 1}/$tfTrials — parmaklarınızı açın"
                } else if (tfWindowStart >= 0 && now - tfWindowStart > 500_000_000L) {
                    val ok = tfFingers.size == 10 && !tfDuplicate
                    if (ok) tfSuccess++
                    // T7: bu denemenin başlangıçları (sunum zamanları)
                    val trial = onsetLog.filter { it.captureNs >= tfFirstCapture - 1_000_000L && it.presentationNs > 0 }
                    if (trial.size >= 2) {
                        val pres = trial.map { it.presentationNs }
                        t7b.add((pres.max() - pres.min()) / 1e6f)
                        for ((_, g) in trial.groupBy { it.frameId }) {
                            if (g.size >= 2) t7a.add((g.maxOf { it.presentationNs } - g.minOf { it.presentationNs }) / 1e6f)
                        }
                    }
                    tfIndex++
                    tfWindowStart = -1
                    tfAwaitOpen = true
                    if (tfIndex >= tfTrials) {
                        val p95a = p95(t7a)
                        val p95b = p95(t7b)
                        finish(
                            "T6: $tfSuccess/$tfTrials denemede 10 notanın tamamı (hedef ≥ %95) → " +
                                (if (tfSuccess >= ceil(0.95 * tfTrials)) "GEÇTİ" else "KALDI") +
                                "\nT7a (aynı karedeki notalar, motor + ses çıkışı): p95 ${"%.1f".format(p95a)} ms (hedef ≤ 20) → " +
                                (if (!p95a.isNaN() && p95a <= 20f) "GEÇTİ" else if (p95a.isNaN()) "ÖLÇÜLEMEDİ" else "KALDI") +
                                "\nT7b (toplam fark, insan + kamera dahil): p95 ${"%.1f".format(p95b)} ms (yalnızca raporlanır)"
                        )
                    }
                } else {
                    status = "T6: deneme ${tfIndex + 1}/$tfTrials — 10 parmağınızı birlikte bükün · başarılı $tfSuccess"
                }
            }
            Kind.NONE -> Unit
        }
    }
    }

    private fun finish(r: String) {
        results.add(r)
        status = r
        kind = Kind.NONE
    }

    fun startFalseTrigger(scenario: String, seconds: Int = 180) {
        synchronized(lock) {
        ftScenario = scenario
        ftDurationNs = seconds * 1_000_000_000L
        ftStartNs = System.nanoTime()
        ftCount = 0
        kind = Kind.FALSE_TRIGGER
    }
    }

    fun startLeakage(perFinger: Int) {
        synchronized(lock) {
        lkPerFinger = perFinger
        lkTarget = 0
        lkRound = 0
        lkExpected = 0
        lkHits = 0
        lkAdj = 0
        lkNonAdj = 0
        newLeakPrompt(System.nanoTime())
        kind = Kind.LEAKAGE
    }
    }

    private fun newLeakPrompt(now: Long) {
        lkPromptNs = now
        lkTargetDone = false
        lkTargetHit = false
    }

    fun startTenFinger(trials: Int) {
        synchronized(lock) {
        tfTrials = trials
        tfIndex = 0
        tfSuccess = 0
        tfWindowStart = -1
        tfAwaitOpen = false
        t7a.clear()
        t7b.clear()
        kind = Kind.TEN_FINGER
    }
    }

    fun cancel() {
        synchronized(lock) {
        kind = Kind.NONE
        status = "İptal edildi"
    }
    }

    fun latencySummary(): String = synchronized(lock) {
        if (latencies.isEmpty()) return@synchronized "T12 iç gecikme: henüz ölçüm yok"
        val s = latencies.sorted()
        val p50 = s[s.size / 2]
        val p95 = s[minOf(s.size - 1, (s.size * 0.95).toInt())]
        "T12 iç gecikme (kamera karesi → ses çıkışı), n=${s.size}: ortanca ${"%.1f".format(p50)} ms (hedef ≤100), " +
            "p95 ${"%.1f".format(p95)} ms (hedef ≤150) → " + if (p50 <= 100f && p95 <= 150f) "GEÇTİ" else "KALDI"
    }

    fun exportCsv(dir: File, header: String): File = synchronized(lock) {
        dir.mkdirs()
        val f = File(dir, "ghost-music-olcum-${System.currentTimeMillis()}.csv")
        f.bufferedWriter().use { w ->
            w.appendLine("# $header")
            for (r in results) w.appendLine("# SONUÇ: ${r.replace('\n', ' ')}")
            w.appendLine("# ${latencySummary()}")
            w.appendLine("tur,zaman_ns,parmak,midi,hiz,kamera_ns,kare,sunum_ns,gecikme_ms")
            for (e in log) w.appendLine("${if (e.on) "on" else "off"},${e.tNs},${e.finger},${e.midi},${e.vel},${e.captureNs},${e.frameId},,")
            for (o in onsetLog) w.appendLine("onset,,,,,${o.captureNs},${o.frameId},${o.presentationNs},${o.latencyMs}")
        }
        f
    }

    companion object {
        fun p95(v: List<Float>): Float {
            if (v.isEmpty()) return Float.NaN
            val s = v.sorted()
            return s[minOf(s.size - 1, (s.size * 0.95).toInt())]
        }
    }
}
