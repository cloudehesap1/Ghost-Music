package com.ghostmusic.piano

import kotlin.math.pow

/** Bir parmağın eşikleri (derece, derece/sn). */
data class FingerThresholds(
    val onAngle: Float,
    val offAngle: Float,
    val onVelocity: Float,
    val maxVelocity: Float,
    /** Kalibrasyonda istemsiz hareket ile kasıtlı vuruş iyi ayrışmadıysa true. */
    val weakSeparation: Boolean = false,
) {
    companion object {
        /**
         * Kalibrasyon yapılmamışken kullanılan BAŞLANGIÇ değerleri. Cihazda test edilmemiş tahminlerdir;
         * gerçek eşikler kalibrasyonla belirlenir.
         */
        fun defaults(sensitivity: Float, thumb: Boolean): FingerThresholds {
            // Ölçek: 0 = düz parmak, 180 = tam kapalı. Hız şartı yok: parmak yeterince kapanınca çalar.
            val s = sensitivity.coerceIn(0f, 1f) - 0.5f
            val on = (if (thumb) 65f else 70f) - s * 30f
            return FingerThresholds(onAngle = on, offAngle = on - 25f, onVelocity = 0f, maxVelocity = 900f)
        }
    }
}

/**
 * Tek parmağın bağımsız nota durumu.
 * AÇIK → (bükülme eşiği ve hız eşiği aşılırsa) BASILI → (açılma eşiğinin altına inerse) AÇIK.
 * El yeniden bulunduğunda ilk [warmupFrames] kare yalnızca izlenir; o sırada parmak bükülüyse
 * önce açılması beklenir (BLOKE) — böylece kadraja yumruk hâlinde giren el nota üretmez.
 */
class FingerController(
    @Volatile var thresholds: FingerThresholds,
    private val warmupFrames: Int = 4,
    private val refractoryNs: Long = 60_000_000L,
) {
    enum class State { LOST, WARMUP, BLOCKED, OPEN, PRESSED }

    var state = State.LOST
        private set
    /** Filtrelenmiş bükülme açısı (derece). */
    var flex = 0f
        private set
    /** Bükülme hızı (derece/sn, pozitif = bükülüyor). */
    var velocity = 0f
        private set
    /** Son NOTE_ON'un MIDI hızı (1..127). */
    var lastMidiVelocity = 0
        private set
    var pressCount = 0
        private set

    private val filter = OneEuroFilter()
    private var lastT = 0L
    private var warm = 0
    private var lastOffNs = Long.MIN_VALUE / 2

    fun update(rawFlex: Float, tNs: Long): Int {
        if (state == State.LOST) {
            filter.reset()
            state = State.WARMUP
            warm = 0
            lastT = 0L
        }
        val f = filter.filter(rawFlex, tNs)
        velocity = if (lastT != 0L && tNs > lastT) (f - flex) / ((tNs - lastT) / 1e9f) else 0f
        flex = f
        lastT = tNs
        val th = thresholds
        when (state) {
            State.WARMUP -> {
                if (++warm >= warmupFrames) state = if (flex >= th.offAngle) State.BLOCKED else State.OPEN
            }
            State.BLOCKED -> if (flex < th.offAngle) state = State.OPEN
            State.OPEN -> {
                if (flex >= th.onAngle && velocity >= th.onVelocity && tNs - lastOffNs >= refractoryNs) {
                    state = State.PRESSED
                    lastMidiVelocity = velocityToMidi(velocity, th)
                    pressCount++
                    return NOTE_ON
                }
            }
            State.PRESSED -> {
                if (flex <= th.offAngle) {
                    state = State.OPEN
                    lastOffNs = tNs
                    return NOTE_OFF
                }
            }
            State.LOST -> Unit
        }
        return NONE
    }

    /** El kayboldu: basılıysa nota biter. */
    fun lost(tNs: Long): Int {
        val wasPressed = state == State.PRESSED
        state = State.LOST
        velocity = 0f
        if (wasPressed) {
            lastOffNs = tNs
            return NOTE_OFF
        }
        return NONE
    }

    val isPressed: Boolean get() = state == State.PRESSED

    companion object {
        const val NONE = 0
        const val NOTE_ON = 1
        const val NOTE_OFF = 2

        fun velocityToMidi(v: Float, th: FingerThresholds): Int {
            val span = (th.maxVelocity - th.onVelocity).coerceAtLeast(1f)
            val n = ((v - th.onVelocity) / span).coerceIn(0f, 1f)
            return (1 + 126 * n.toDouble().pow(0.7)).toInt().coerceIn(1, 127)
        }
    }
}
