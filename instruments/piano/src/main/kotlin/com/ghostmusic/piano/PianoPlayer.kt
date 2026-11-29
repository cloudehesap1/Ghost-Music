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
    val lostGraceNs: Long = 120_000_000L,
)

/** Ekran için bir elin anlık durumu (her karede yeni nesne; değişmez). */
class HandVisual(
    val side: HandSide,
    val image: FloatArray,
    val baseWhite: Int,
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
 * 10 bağımsız parmak kontrolcüsünü çalıştırır. Yalnızca el takip sonuç iş parçacığından çağrılır.
 * Her parmak kendi durumunu taşır; bir parmağın bükülmesi diğerlerinin durumunu değiştirmez.
 */
class PianoPlayer(private val sink: NoteSink, initial: PlayerConfig) {
    private val configRef = AtomicReference(initial)
    private var appliedMode: HandMode? = null
    private val controllers = Array(10) { i -> FingerController(initial.thresholds[i]) }
    private val latchedMidi = IntArray(10) { -1 }
    private val assigner = HandSideAssigner()
    private var mappers = arrayOfNulls<HandRangeMapper>(2)
    private val lastSeenNs = longArrayOf(0L, 0L)
    private val flexBuf = FloatArray(5)
    private val palm = FloatArray(2)

    val visual = AtomicReference<PianoVisualState?>(null)

    fun setConfig(c: PlayerConfig) = configRef.set(c)
    val config: PlayerConfig get() = configRef.get()

    private fun applyConfig(c: PlayerConfig, tNs: Long, frameId: Long) {
        if (appliedMode != c.handMode) {
            // Mod değişti: tüm notaları bitir, durumları sıfırla.
            for (f in 0 until 10) {
                if (controllers[f].lost(tNs) == FingerController.NOTE_OFF) sink.noteOff(f, tNs, frameId)
                latchedMidi[f] = -1
            }
            assigner.reset()
            mappers = arrayOf(
                HandRangeMapper(PianoLayout.rangeFor(c.handMode, HandSide.LEFT)),
                HandRangeMapper(PianoLayout.rangeFor(c.handMode, HandSide.RIGHT)),
            )
            appliedMode = c.handMode
        }
        for (f in 0 until 10) controllers[f].thresholds = c.thresholds[f]
    }

    fun process(frame: HandFrame) {
        val c = configRef.get()
        val t = frame.captureNs
        applyConfig(c, t, frame.frameId)
        val assigned: Array<TrackedHand?> = assigner.assign(frame.hands, c.handMode)
        val visuals = arrayOfNulls<HandVisual>(2)
        for (s in 0..1) {
            val side = if (s == 0) HandSide.LEFT else HandSide.RIGHT
            val hand = assigned[s]
            val mapper = mappers[s]!!
            if (hand == null) {
                if (t - lastSeenNs[s] > c.lostGraceNs) {
                    for (k in 0 until 5) {
                        val f = PianoLayout.fingerId(side, k)
                        if (controllers[f].lost(t) == FingerController.NOTE_OFF) {
                            sink.noteOff(f, t, frame.frameId)
                            latchedMidi[f] = -1
                        }
                    }
                    mapper.reset()
                }
                continue
            }
            lastSeenNs[s] = t
            HandGeometry.flexAngles(hand.world, flexBuf)
            HandGeometry.palmCenter(hand.image, palm)
            val base = mapper.update(palm[0], palm[1])
            val fingerMidi = IntArray(5)
            val pressed = BooleanArray(5)
            val flex = FloatArray(5)
            val on = FloatArray(5)
            val off = FloatArray(5)
            for (k in 0 until 5) {
                val f = PianoLayout.fingerId(side, k)
                val midi = PianoLayout.whiteToMidi(base + PianoLayout.fingerOffset(side, k))
                val ctl = controllers[f]
                when (ctl.update(flexBuf[k], t)) {
                    FingerController.NOTE_ON -> {
                        latchedMidi[f] = midi  // perde vuruş anında sabitlenir
                        sink.noteOn(f, midi, ctl.lastMidiVelocity, t, frame.frameId)
                    }
                    FingerController.NOTE_OFF -> {
                        sink.noteOff(f, t, frame.frameId)
                        latchedMidi[f] = -1
                    }
                }
                fingerMidi[k] = if (ctl.isPressed && latchedMidi[f] >= 0) latchedMidi[f] else midi
                pressed[k] = ctl.isPressed
                flex[k] = ctl.flex
                on[k] = ctl.thresholds.onAngle
                off[k] = ctl.thresholds.offAngle
            }
            visuals[s] = HandVisual(side, hand.image, base, fingerMidi, pressed, flex, on, off)
        }
        visual.set(
            PianoVisualState(
                frame.frameId, c.handMode, visuals,
                IntArray(10) { controllers[it].pressCount },
                IntArray(10) { if (controllers[it].isPressed) latchedMidi[it] else -1 },
            )
        )
    }

    /** Oturum kapanırken: tüm notaları bitir. */
    fun stopAll(tNs: Long) {
        for (f in 0 until 10) {
            controllers[f].lost(tNs)
            latchedMidi[f] = -1
        }
        sink.allOff()
    }
}
