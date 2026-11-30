package com.ghostmusic.piano

import com.ghostmusic.handtracking.HandSide
import com.ghostmusic.settings.HandMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TenFingerIndependenceTest {
    private val frameNs = 33_333_333L
    private val leftNotes = listOf(67, 65, 64, 62, 60)   // baş → serçe
    private val rightNotes = listOf(69, 71, 72, 74, 76)

    private fun player(sink: RecordingSink, mode: HandMode = HandMode.TWO_HANDS) =
        PianoPlayer(sink, PlayerConfig(mode, List(10) { FingerThresholds.defaults(0.5f, thumb = it % 5 == 0) }))

    private fun drive(p: PianoPlayer, frames: Int, flexAt: (Int, Int) -> Float, lx: Float = 0.25f, rx: Float = 0.75f) {
        for (i in 0 until frames) {
            val l = SyntheticHand.hand(HandSide.LEFT, FloatArray(5) { flexAt(i, it) }, lx, 0.5f)
            val r = SyntheticHand.hand(HandSide.RIGHT, FloatArray(5) { flexAt(i, 5 + it) }, rx, 0.5f)
            p.process(SyntheticHand.frame(i.toLong(), (i + 1) * frameNs, l, r))
        }
    }

    /** Parmağı [at]. karede kapatır (tepe [peak]°), 9 kare tutar, açar. */
    private fun strike(i: Int, at: Int, peak: Float = 180f): Float = when {
        i < at -> 10f
        i < at + 3 -> 10f + (i - at + 1) * (peak - 10f) / 3f
        i < at + 12 -> peak
        i < at + 15 -> peak - (i - at - 11) * (peak - 10f) / 3f
        else -> 10f
    }

    @Test
    fun eachFingerPlaysItsOwnFixedNote() {
        val sink = RecordingSink()
        drive(player(sink), 240, { i, f -> strike(i, 10 + f * 20) })
        val ons = sink.ons()
        assertEquals((0 until 10).toList(), ons.map { it.finger })
        assertEquals(leftNotes + rightNotes, ons.map { it.midi })
        assertEquals(10, sink.offs().size)
    }

    @Test
    fun allTenFingersTogetherPlayTenNotesAtFixedVolume() {
        val sink = RecordingSink()
        drive(player(sink), 40, { i, _ -> strike(i, 10) })
        val ons = sink.ons()
        assertEquals(10, ons.size)
        assertEquals((leftNotes + rightNotes).toSet(), ons.map { it.midi }.toSet())
        val frames = ons.map { it.frameId }
        assertTrue("10 nota en fazla 1 kare (33 ms) içinde: $frames", frames.max() - frames.min() <= 1)
        assertTrue("sabit şiddet", ons.all { it.vel == PlayerConfig.FIXED_VELOCITY })
    }

    @Test
    fun halfAndFullCloseHaveSameVolume() {
        val sink = RecordingSink()
        drive(player(sink), 80, { i, f -> if (f == 6) strike(i, 10, 100f) else if (f == 7) strike(i, 40, 180f) else 10f })
        val v = sink.ons().map { it.vel }
        assertEquals(2, v.size)
        assertEquals(v[0], v[1])
    }

    @Test
    fun holdingFourFingersIsUnaffectedByFifth() {
        val sink = RecordingSink()
        drive(player(sink), 200, { i, f ->
            when {
                f in 5..8 -> if (i < 5) 10f else if (i < 8) 10f + (i - 4) * 56f else 180f
                f == 9 -> strike(i % 30, 10)
                else -> 10f
            }
        })
        assertEquals(4, sink.ons().count { it.finger in 5..8 })
        assertEquals(0, sink.offs().count { it.finger in 5..8 })
        assertTrue(sink.ons().count { it.finger == 9 } >= 5)
    }

    @Test
    fun movingTheHandDoesNotChangeNotes() {
        val sink = RecordingSink()
        val p = player(sink)
        for (i in 0 until 120) {
            val x = if (i < 60) 0.6f else 0.95f
            val y = if (i < 60) 0.3f else 0.8f
            val f = strike(i % 60, 10)
            val r = SyntheticHand.hand(HandSide.RIGHT, floatArrayOf(10f, f, 10f, 10f, 10f), x, y)
            p.process(SyntheticHand.frame(i.toLong(), (i + 1) * frameNs, r))
        }
        val ons = sink.ons().filter { it.finger == 6 }
        assertEquals(2, ons.size)
        assertEquals(listOf(71, 71), ons.map { it.midi })
    }

    @Test
    fun handLeavingFrameEndsOnlyItsNotes() {
        val sink = RecordingSink()
        val p = player(sink)
        for (i in 0 until 60) {
            val f = if (i < 10) 10f else if (i < 13) 10f + (i - 9) * 56f else 180f
            val l = SyntheticHand.hand(HandSide.LEFT, FloatArray(5) { f }, 0.25f, 0.5f)
            val r = SyntheticHand.hand(HandSide.RIGHT, FloatArray(5) { f }, 0.75f, 0.5f)
            val hands = if (i < 30) arrayOf(l, r) else arrayOf(r)
            p.process(SyntheticHand.frame(i.toLong(), (i + 1) * frameNs, *hands))
        }
        assertEquals(5, sink.offs().count { it.finger < 5 })
        assertEquals(0, sink.offs().count { it.finger >= 5 })
    }

    @Test
    fun oneHandModePlaysFiveNotes() {
        val sink = RecordingSink()
        val p = player(sink, HandMode.ONE_HAND)
        for (i in 0 until 40) {
            val f = strike(i, 10)
            p.process(SyntheticHand.frame(i.toLong(), (i + 1) * frameNs,
                SyntheticHand.hand(HandSide.RIGHT, FloatArray(5) { f }, 0.5f, 0.5f)))
        }
        assertEquals(listOf(60, 62, 64, 65, 67), sink.ons().map { it.midi }.sorted())
    }
}
