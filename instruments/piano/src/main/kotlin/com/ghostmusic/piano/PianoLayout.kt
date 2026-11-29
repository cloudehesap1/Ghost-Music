package com.ghostmusic.piano

import com.ghostmusic.handtracking.HandSide
import com.ghostmusic.settings.HandMode

/** Beyaz tuş indeksleri: 0 = C2 (MIDI 36) … 35 = C7 (MIDI 96). MVP yalnızca beyaz tuşları çalar. */
object PianoLayout {
    const val LOWEST_MIDI = 36
    const val WHITE_COUNT = 36
    private val STEPS = intArrayOf(0, 2, 4, 5, 7, 9, 11)
    private val NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    val NOTE_NAMES: Array<String> = Array(128) { m -> NAMES[m % 12] + (m / 12 - 1) }

    fun whiteToMidi(w: Int): Int = LOWEST_MIDI + (w / 7) * 12 + STEPS[w % 7]
    fun isBlack(midi: Int): Boolean = when (midi % 12) { 1, 3, 6, 8, 10 -> true; else -> false }

    /** Bir elin çalabileceği aralık ve oktav blokları. */
    class HandRange(val loWhite: Int, val hiWhite: Int, val blockStarts: IntArray, val xFrom: Float, val xTo: Float)

    fun rangeFor(mode: HandMode, side: HandSide): HandRange = when (mode) {
        HandMode.TWO_HANDS -> if (side == HandSide.LEFT) {
            HandRange(0, 13, intArrayOf(0, 7), 0.0f, 0.62f)           // C2–B3
        } else {
            HandRange(14, 35, intArrayOf(14, 21, 28), 0.38f, 1.0f)    // C4–C7
        }
        HandMode.ONE_HAND -> HandRange(0, 35, intArrayOf(0, 7, 14, 21, 28), 0.1f, 0.9f)  // C2–C7
    }

    /**
     * Parmak indeksi (0 = baş parmak … 4 = serçe) için 5 parmaklık pencere içindeki beyaz tuş ofseti.
     * Ayna görüntüsünde sol elin serçesi en solda (en pes), sağ elin baş parmağı en solda.
     */
    fun fingerOffset(side: HandSide, finger: Int): Int = if (side == HandSide.LEFT) 4 - finger else finger

    /** Global parmak kimliği: sol el 0..4, sağ el 5..9. */
    fun fingerId(side: HandSide, finger: Int): Int = (if (side == HandSide.LEFT) 0 else 5) + finger
}
