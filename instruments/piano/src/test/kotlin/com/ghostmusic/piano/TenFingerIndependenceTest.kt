package com.ghostmusic.piano

import com.ghostmusic.handtracking.HandSide
import com.ghostmusic.settings.HandMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TenFingerIndependenceTest {
    private val frameNs = 33_333_333L

    private fun player(sink: RecordingSink, mode: HandMode = HandMode.TWO_HANDS) =
        PianoPlayer(sink, PlayerConfig(mode, List(10) { FingerThresholds(60f, 40f, 120f, 900f) }))

    /** [flexAt](frameIndex, globalFingerId) -> açı */
    private fun drive(p: PianoPlayer, frames: Int, flexAt: (Int, Int) -> Float, lx: Float = 0.25f, rx: Float = 0.75f) {
        for (i in 0 until frames) {
            val l = SyntheticHand.hand(HandSide.LEFT, FloatArray(5) { flexAt(i, it) }, lx, 0.5f)
            val r = SyntheticHand.hand(HandSide.RIGHT, FloatArray(5) { flexAt(i, 5 + it) }, rx, 0.5f)
            p.process(SyntheticHand.frame(i.toLong(), (i + 1) * frameNs, l, r))
        }
    }

    private fun strike(i: Int, at: Int): Float = when {
        i < at -> 10f
        i < at + 3 -> 10f + (i - at + 1) * 40f
        i < at + 12 -> 130f
        i < at + 15 -> 130f - (i - at - 11) * 40f
        else -> 10f
    }

    @Test
    fun eachFingerControlsOnlyItsOwnNote() {
        val sink = RecordingSink()
        val p = player(sink)
        // parmak f, (10 + f*20). karede vurur; diğerleri hareketsiz
        drive(p, 240, { i, f -> strike(i, 10 + f * 20) })
        val ons = sink.ons()
        assertEquals(10, ons.size)
        assertEquals((0 until 10).toList(), ons.map { it.finger })
        assertEquals(10, sink.offs().size)
    }

    @Test
    fun allTenFingersTogetherPlayTenDistinctNotes() {
        val sink = RecordingSink()
        val p = player(sink)
        drive(p, 40, { i, _ -> strike(i, 10) })
        val ons = sink.ons()
        assertEquals(10, ons.size)
        assertEquals(10, ons.map { it.finger }.toSet().size)
        assertEquals(10, ons.map { it.midi }.toSet().size)
        assertEquals("hepsi aynı kamera karesinde", 1, ons.map { it.frameId }.toSet().size)
        // sol el C2–B3, sağ el C4–C7
        ons.filter { it.finger < 5 }.forEach { assertTrue(it.midi in 36..59) }
        ons.filter { it.finger >= 5 }.forEach { assertTrue(it.midi in 60..96) }
    }

    @Test
    fun holdingFourFingersIsUnaffectedByFifth() {
        val sink = RecordingSink()
        val p = player(sink)
        // sağ el: 5..8 basılı kalır, 9 (serçe) tekrar tekrar vurur
        drive(p, 200, { i, f ->
            when {
                f in 5..8 -> if (i < 5) 10f else if (i < 8) 10f + (i - 4) * 40f else 130f
                f == 9 -> strike(i % 30, 10)
                else -> 10f
            }
        })
        val offsHeld = sink.offs().count { it.finger in 5..8 }
        val onsHeld = sink.ons().count { it.finger in 5..8 }
        assertEquals("basılı parmaklar bir kez çalar", 4, onsHeld)
        assertEquals("basılı parmaklar kesilmez", 0, offsHeld)
        assertTrue(sink.ons().count { it.finger == 9 } >= 5)
    }

    @Test
    fun heldNoteKeepsPitchWhenHandMoves() {
        val sink = RecordingSink()
        val p = player(sink)
        // sağ işaret parmağı basılı; el sağa kayar; sonra bırakılır ve tekrar vurulur
        for (i in 0 until 120) {
            val x = if (i < 40) 0.45f else 0.95f
            val f = if (i in 10..60) (if (i < 13) 10f + (i - 9) * 40f else 130f) else if (i in 61..63) 130f - (i - 60) * 40f else if (i in 80..82) 10f + (i - 79) * 40f else if (i > 82 && i < 100) 130f else 10f
            val r = SyntheticHand.hand(HandSide.RIGHT, floatArrayOf(10f, f, 10f, 10f, 10f), x, 0.5f)
            p.process(SyntheticHand.frame(i.toLong(), (i + 1) * frameNs, r))
        }
        val ons = sink.ons().filter { it.finger == 6 }
        assertEquals(2, ons.size)
        assertTrue("el kayınca yeni vuruş farklı (daha tiz) notada", ons[1].midi > ons[0].midi)
    }

    @Test
    fun handLeavingFrameEndsOnlyItsNotes() {
        val sink = RecordingSink()
        val p = player(sink)
        for (i in 0 until 60) {
            val f = if (i < 10) 10f else if (i < 13) 10f + (i - 9) * 40f else 130f
            val l = SyntheticHand.hand(HandSide.LEFT, FloatArray(5) { f }, 0.25f, 0.5f)
            val r = SyntheticHand.hand(HandSide.RIGHT, FloatArray(5) { f }, 0.75f, 0.5f)
            val hands = if (i < 30) arrayOf(l, r) else arrayOf(r)  // sol el 30. karede kadrajdan çıkar
            p.process(SyntheticHand.frame(i.toLong(), (i + 1) * frameNs, *hands))
        }
        assertEquals(5, sink.offs().count { it.finger < 5 })
        assertEquals(0, sink.offs().count { it.finger >= 5 })
    }

    @Test
    fun oneHandModeCoversWholeRange() {
        val sink = RecordingSink()
        val p = player(sink, HandMode.ONE_HAND)
        val seen = HashSet<Int>()
        var frame = 0L
        for (y in listOf(0.85f, 0.15f)) for (x in listOf(0.1f, 0.9f)) {
            for (i in 0 until 40) {
                val f = strike(i, 10)
                val r = SyntheticHand.hand(HandSide.RIGHT, FloatArray(5) { f }, x, y)
                p.process(SyntheticHand.frame(frame, (frame + 1) * frameNs, r))
                frame++
            }
        }
        sink.ons().forEach { seen.add(it.midi) }
        assertTrue("en pes C2 (36): $seen", seen.contains(36))
        assertTrue("en tiz C7 (96): $seen", seen.contains(96))
    }
}
