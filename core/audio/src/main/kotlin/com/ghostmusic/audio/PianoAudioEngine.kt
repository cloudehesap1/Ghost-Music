package com.ghostmusic.audio

import android.content.res.AssetManager

/** Motor parametre kimlikleri — C++ tarafındaki ParamId ile birebir aynı sırada. */
enum class EngineParam(val id: Int) {
    MasterGainDb(0),
    RestrikeFadeMs(1),
    RestrikeCurve(2),
    RestrikeMode(3),
    RestrikeScaleLowPitch(4),
    RestrikeScaleHighPitch(5),
    RestrikeScaleSoft(6),
    RestrikeScaleHard(7),
    ReleaseMsLowPitch(8),
    ReleaseMsHighPitch(9),
    ReleaseNoiseDb(10),
    ReleaseNoiseVeltrack(11),
    MaxVoices(12),
    LoadHigh(13),
    LoadLow(14),
}

/** Motordan okunan anlık istatistikler. */
data class AudioStats(
    val framesRendered: Long,
    val callbacks: Long,
    val noteOns: Long,
    val noteOffs: Long,
    val starvations: Long,
    val stolenVoices: Long,
    val heldVoicesStolen: Long,
    val droppedEvents: Long,
    val missingSamples: Long,
    val activeVoices: Int,
    val peakVoices: Int,
    val heldVoices: Int,
    val effectiveMaxVoices: Int,
    val loadEma: Float,
    val loadMax: Float,
    val overloadBlocks: Long,
    val xruns: Int,
    val bufferFrames: Int,
    val burstFrames: Int,
    val sampleRate: Int,
    val outputLatencyMs: Float,
    val maxSameFrameSpreadFrames: Long,
    val reopenCount: Int,
    val decodeErrors: Long,
    val residentBytes: Long,
) {
    val maxSameFrameSpreadMs: Float get() = if (sampleRate > 0) maxSameFrameSpreadFrames * 1000f / sampleRate else 0f
}

/** Bir nota başlangıcının kamera karesinden hoparlöre kadar geçen süresi. */
data class OnsetLatency(val seq: Int, val captureNs: Long, val presentationNs: Long, val frameId: Long) {
    val latencyMs: Float get() = if (presentationNs > 0 && captureNs > 0) (presentationNs - captureNs) / 1e6f else Float.NaN
}

/**
 * Düşük gecikmeli piyano ses motoru (Oboe + C++ sampler).
 * noteOn/noteOff herhangi bir iş parçacığından çağrılabilir; C++ tarafında tek üretici kilidiyle sıralanır.
 */
class PianoAudioEngine {
    private var handle: Long = NativeBridge.nativeCreate()
    @Volatile var isLoaded: Boolean = false
        private set
    @Volatile var isRunning: Boolean = false
        private set
    var loadError: String? = null
        private set

    /** Engelleyici: arka plan iş parçacığında çağırın. */
    fun load(assets: AssetManager, dir: String = "piano"): Boolean {
        if (isLoaded) return true
        val ok = NativeBridge.nativeLoad(handle, assets, dir)
        if (!ok) loadError = NativeBridge.nativeError(handle)
        isLoaded = ok
        return ok
    }

    fun start(): Boolean {
        if (!isLoaded) return false
        isRunning = NativeBridge.nativeStart(handle)
        return isRunning
    }

    fun stop() {
        if (!isLoaded) return
        NativeBridge.nativeAllOff(handle)
        NativeBridge.nativeStop(handle)
        isRunning = false
    }

    fun noteOn(finger: Int, midi: Int, velocity: Int, captureNs: Long, frameId: Long): Boolean =
        isLoaded && NativeBridge.nativeNoteOn(handle, finger, midi, velocity, captureNs, frameId)

    fun noteOff(finger: Int, captureNs: Long, frameId: Long): Boolean =
        isLoaded && NativeBridge.nativeNoteOff(handle, finger, captureNs, frameId)

    /** Hava gitarı: [stringId] teli [hz] frekansında çekilir. [amp] 0..127, [pan] -1..1. */
    fun pluck(stringId: Int, hz: Float, amp: Int = 110, pan: Float = 0f): Boolean =
        isLoaded && NativeBridge.nativePluck(handle, stringId, hz, amp.coerceIn(0, 127), (pan.coerceIn(-1f, 1f) * 100).toInt())

    /** Teli susturur; [stringId] = 255 tüm teller. */
    fun damp(stringId: Int) {
        if (isLoaded) NativeBridge.nativeDamp(handle, stringId)
    }

    fun allNotesOff() {
        if (isLoaded) NativeBridge.nativeAllOff(handle)
    }

    fun setParam(param: EngineParam, value: Float) {
        if (isLoaded) NativeBridge.nativeSetParam(handle, param.id, value)
    }

    /** 0..1 ses seviyesi -> dB (0 = sessiz). */
    fun setVolume(volume01: Float) {
        val v = volume01.coerceIn(0f, 1f)
        val db = if (v <= 0.001f) -120f else -9f + 20f * kotlin.math.log10(v)
        setParam(EngineParam.MasterGainDb, db)
    }

    private val statBuf = LongArray(26)

    @Synchronized
    fun stats(): AudioStats {
        NativeBridge.nativeStats(handle, statBuf)
        val v = statBuf
        return AudioStats(
            framesRendered = v[0], callbacks = v[1], noteOns = v[2], noteOffs = v[3], starvations = v[4],
            stolenVoices = v[5], heldVoicesStolen = v[6], droppedEvents = v[7], missingSamples = v[8],
            activeVoices = v[9].toInt(), peakVoices = v[10].toInt(), heldVoices = v[11].toInt(),
            effectiveMaxVoices = v[12].toInt(), loadEma = v[13] / 1e6f, loadMax = v[14] / 1e6f,
            overloadBlocks = v[15], xruns = v[16].toInt(), bufferFrames = v[17].toInt(), burstFrames = v[18].toInt(),
            sampleRate = v[19].toInt(), outputLatencyMs = v[20] / 1000f, maxSameFrameSpreadFrames = v[21],
            reopenCount = v[22].toInt(), decodeErrors = v[23], residentBytes = v[24],
        )
    }

    private val onsetBuf = LongArray(4 * 64)

    /** [sinceSeq]'den sonraki nota başlangıçları (gecikme ölçümü). */
    @Synchronized
    fun onsetsSince(sinceSeq: Int): List<OnsetLatency> {
        val n = NativeBridge.nativeOnsets(handle, sinceSeq, onsetBuf)
        return List(n) { i ->
            OnsetLatency(onsetBuf[i * 4].toInt(), onsetBuf[i * 4 + 1], onsetBuf[i * 4 + 2], onsetBuf[i * 4 + 3])
        }
    }

    fun release() {
        if (handle != 0L) {
            NativeBridge.nativeDestroy(handle)
            handle = 0L
            isLoaded = false
        }
    }
}
