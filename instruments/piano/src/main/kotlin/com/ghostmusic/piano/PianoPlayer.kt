package com.ghostmusic.piano

import com.ghostmusic.handtracking.HandFrame
import com.ghostmusic.handtracking.HandSide
import com.ghostmusic.handtracking.TrackedHand
import com.ghostmusic.settings.HandMode
import java.util.concurrent.atomic.AtomicReference

/** Nota olaylarının gideceği yer (ses motoru, test kaydedici vb.). */
interface NoteSink {
    fun noteOn(finger: Int, midi: Int, velocity: Int, captureNs: Long, frameId: Long)
    fun noteOff(finger: Int, captureNs: Long, frameId: Long)
    fun allOff()
}

/** Oynatıcı yapılandırması — UI iş parçacığından atomik olarak değiştirilir. */
data class PlayerConfig(
    val handMode: HandMode,
    /** 10 parmak: sol 0..4, sağ 5..9. */
    val thresholds: List<FingerThresholds>,
    /** El bu süreden uzun görünmezse o elin notaları biter (kısa takip kopmalarında notalar kesilmesin). */
    val lostGraceNs: Long = 250_000_000L,
    /** Tüm notalar bu sabit şiddette çalar (parmağın ne kadar hızlı/çok kapandığından bağımsız). */
    val velocity: Int = FIXED_VELOCITY,
) {
    companion object {
        const val FIXED_VELOCITY = 100
    }
}

/** Ekran için bir elin anlık durumu (her karede yeni nesne; değişmez). */
class HandVisual(
    val side: HandSide,
    val image: FloatArray,
    val fingerMidi: IntArray,
    val pressed: BooleanArray,
    val flex: FloatArray,
    val onAngle: FloatArray,
    val offAngle: FloatArray,
)

class PianoVisualState(
    val frameId: Long,
    val handMode: HandMode,
    val hands: Array<HandVisual?>,
    /** Parmak başına toplam nota sayacı — ekran efektleri yeni vuruşları buradan anlar. */
    val pressCounts: IntArray,
    /** Parmak başına çalan nota (yoksa -1). */
    val soundingMidi: IntArray,
)

/**
 * 10 bağımsız parmak: her parmak sabit bir notayı kontrol eder. Parmak kapanınca nota başlar, açılınca biter.
 * Yalnızca el takip sonuç iş parçacığından çağrılır.
 */
class PianoPlayer(private val sink: NoteSink, initial: PlayerConfig) {
    private val configRef = AtomicReference(initial)
    private var appliedMode: HandMode? = null
    private val controllers = Array(10) { i -> FingerController(initial.thresholds[i]) }
    private val playingMidi = IntArray(10) { -1 }
    private val assigner = HandSideAssigner()
    private val lastSeenNs = longArrayOf(0L, 0L)
    private val flexBuf = FloatArray(5)

    val visual = AtomicReference<PianoVisualState?>(null)

    fun setConfig(c: PlayerConfig) = configRef.set(c)
    val config: PlayerConfig get() = configRef.get()

    private fun applyConfig(c: PlayerConfig, tNs: Long, frameId: Long) {
        if (appliedMode != c.handMode) {
            for (f in 0 until 10) {
                if (controllers[f].lost(tNs) == FingerController.NOTE_OFF) sink.noteOff(f, tNs, frameId)
                playingMidi[f] = -1
            }
            assigner.reset()
            appliedMode = c.handMode
        }
        for (f in 0 until 10) controllers[f].thresholds = c.thresholds[f]
    }

    fun process(frame: HandFrame) {
        val c = configRef.get()
        val t = frame.captureNs
        applyConfig(c, t, frame.frameId)
        val aspect = frame.imageWidth.toFloat() / frame.imageHeight.coerceAtLeast(1)
        val assigned: Array<TrackedHand?> = assigner.assign(frame.hands, c.handMode)
        val visuals = arrayOfNulls<HandVisual>(2)
        for (s in 0..1) {
            val side = if (s == 0) HandSide.LEFT else HandSide.RIGHT
            val hand = assigned[s]
            if (hand == null) {
                if (t - lastSeenNs[s] > c.lostGraceNs) {
                    for (k in 0 until 5) {
                        val f = PianoLayout.fingerId(side, k)
                        if (controllers[f].lost(t) == FingerController.NOTE_OFF) {
                            sink.noteOff(f, t, frame.frameId)
                            playingMidi[f] = -1
                        }
                    }
                }
                continue
            }
            lastSeenNs[s] = t
            HandGeometry.fingerFlex(hand.world, hand.image, aspect, flexBuf)
            val fingerMidi = IntArray(5)
            val pressed = BooleanArray(5)
            val flex = FloatArray(5)
            val on = FloatArray(5)
            val off = FloatArray(5)
            for (k in 0 until 5) {
                val f = PianoLayout.fingerId(side, k)
                val midi = PianoLayout.noteFor(c.handMode, side, k)
                val ctl = controllers[f]
                when (ctl.update(flexBuf[k], t)) {
                    FingerController.NOTE_ON -> {
                        playingMidi[f] = midi
                        sink.noteOn(f, midi, c.velocity, t, frame.frameId)
                    }
                    FingerController.NOTE_OFF -> {
                        sink.noteOff(f, t, frame.frameId)
                        playingMidi[f] = -1
                    }
                }
                fingerMidi[k] = midi
                pressed[k] = ctl.isPressed
                flex[k] = ctl.flex
                on[k] = ctl.thresholds.onAngle
                off[k] = ctl.thresholds.offAngle
            }
            visuals[s] = HandVisual(side, hand.image, fingerMidi, pressed, flex, on, off)
        }
        visual.set(
            PianoVisualState(
                frame.frameId, c.handMode, visuals,
                IntArray(10) { controllers[it].pressCount },
                IntArray(10) { if (controllers[it].isPressed) playingMidi[it] else -1 },
            )
        )
    }

    /** Oturum kapanırken: tüm notaları bitir. */
    fun stopAll(tNs: Long) {
        for (f in 0 until 10) {
            controllers[f].lost(tNs)
            playingMidi[f] = -1
        }
        sink.allOff()
    }
}
