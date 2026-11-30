package com.ghostmusic.piano

import com.ghostmusic.handtracking.HandSide
import com.ghostmusic.settings.HandMode

/**
 * Sabit nota düzeni: her parmak her zaman aynı notayı çalar (elin konumu notayı değiştirmez).
 * Çift el: sol serçe → sol baş = C4 D4 E4 F4 G4, sağ baş → sağ serçe = A4 B4 C5 D5 E5 (10 nota).
 * Tek el: baş → serçe = C4 D4 E4 F4 G4 (5 nota).
 */
object PianoLayout {
    private val NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    val NOTE_NAMES: Array<String> = Array(128) { m -> NAMES[m % 12] + (m / 12 - 1) }

    // indeks: parmak 0 = baş … 4 = serçe
    private val LEFT_TWO = intArrayOf(67, 65, 64, 62, 60)
    private val RIGHT_TWO = intArrayOf(69, 71, 72, 74, 76)
    private val ONE_HAND = intArrayOf(60, 62, 64, 65, 67)

    fun noteFor(mode: HandMode, side: HandSide, finger: Int): Int = when (mode) {
        HandMode.TWO_HANDS -> if (side == HandSide.LEFT) LEFT_TWO[finger] else RIGHT_TWO[finger]
        HandMode.ONE_HAND -> ONE_HAND[finger]
    }

    /** Global parmak kimliği: sol el 0..4, sağ el 5..9. */
    fun fingerId(side: HandSide, finger: Int): Int = (if (side == HandSide.LEFT) 0 else 5) + finger
}
