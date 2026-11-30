package com.ghostmusic.airstring

import com.ghostmusic.handtracking.HandFrame
import com.ghostmusic.handtracking.HandSide
import com.ghostmusic.handtracking.TrackedHand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AirStringPlayerTest {
    private val frameNs = 33_333_333L

    private class Sink : StringSink {
        val plucks = ArrayList<Pair<Int, Float>>()
        val damps = ArrayList<Int>()
        val amps = ArrayList<Int>()
        override fun pluck(stringId: Int, hz: Float, amp: Int, pan: Float, captureNs: Long, frameId: Long) {
            plucks.add(stringId to hz)
            amps.add(amp)
        }
        override fun damp(stringId: Int) {
            damps.add(stringId)
        }
    }

    /**
     * Sentetik el (görüntü koordinatları, en/boy 1:1). Avuç [x], [y] civarında.
     * [pinch]: baş ve işaret uçları birbirine değer. [tips]: uç konumlarını ezmek için (landmark -> (x, y)).
     */
    private fun hand(side: HandSide, x: Float, y: Float, pinch: Boolean, tips: Map<Int, Pair<Float, Float>> = emptyMap()): TrackedHand {
        val img = FloatArray(42)
        fun set(i: Int, px: Float, py: Float) { img[i * 2] = px; img[i * 2 + 1] = py }
        set(0, x, y + 0.15f)
        set(5, x - 0.05f, y); set(9, x, y - 0.01f); set(13, x + 0.03f, y); set(17, x + 0.06f, y)
        for (i in listOf(1, 2, 3)) set(i, x - 0.06f, y + 0.05f)
        for (i in listOf(6, 7, 10, 11, 14, 15, 18, 19)) set(i, x, y - 0.05f)
        if (pinch) {
            set(4, x - 0.03f, y - 0.12f); set(8, x - 0.03f, y - 0.12f)
        } else {
            set(4, x - 0.14f, y - 0.02f); set(8, x - 0.05f, y - 0.2f)
        }
        // diğer uçlar varsayılan olarak avucun altında (tellerden uzak)
        set(12, x, y + 0.25f); set(16, x + 0.03f, y + 0.25f); set(20, x + 0.06f, y + 0.25f)
        for ((i, p) in tips) set(i, p.first, p.second)
        return TrackedHand(side, 0.95f, img, FloatArray(63))
    }

    private var frame = 0L
    private fun step(p: AirStringPlayer, vararg hands: TrackedHand) {
        p.process(HandFrame(frame, (frame + 1) * frameNs, 0, 0, hands.toList(), 640, 640, true))
        frame++
    }

    /** İki el ortada tutma noktalarını birleştirir, (lx, rx)'e ayrılarak teli gerer, sonra sağ el bırakır. */
    private fun makeString(p: AirStringPlayer, lx: Float, rx: Float, y: Float = 0.5f) {
        val c = (lx + rx) / 2f
        repeat(3) { step(p, hand(HandSide.LEFT, c, y, true), hand(HandSide.RIGHT, c + 0.01f, y, true)) }
        for (i in 1..6) {
            val u = i / 6f
            step(p, hand(HandSide.LEFT, c + (lx - c) * u, y, true), hand(HandSide.RIGHT, c + 0.01f + (rx - c - 0.01f) * u, y, true))
        }
        repeat(2) { step(p, hand(HandSide.LEFT, lx, y, true), hand(HandSide.RIGHT, rx, y, false)) }
    }

    @Test
    fun pinchingBothHandsCreatesStringThatStaysAfterRelease() {
        val p = AirStringPlayer(Sink())
        repeat(3) { step(p, hand(HandSide.LEFT, 0.5f, 0.5f, true), hand(HandSide.RIGHT, 0.51f, 0.5f, true)) }
        repeat(3) { step(p, hand(HandSide.LEFT, 0.3f, 0.5f, true), hand(HandSide.RIGHT, 0.7f, 0.5f, true)) }
        assertNotNull("tutarken geçici tel görünür", p.visual.get()!!.pending)
        repeat(2) { step(p, hand(HandSide.LEFT, 0.3f, 0.5f, false), hand(HandSide.RIGHT, 0.7f, 0.5f, false)) }
        val v = p.visual.get()!!
        assertNull(v.pending)
        assertEquals(1, v.strings.size)
        // uzunluk 0.4 -> E3 + 12·log2(0.6/0.4) ≈ 59 (B3)
        assertEquals(59, v.strings[0].midi)
        // eller giderse tel yine yerinde
        repeat(5) { step(p) }
        assertEquals(1, p.visual.get()!!.strings.size)
    }

    @Test
    fun stretchingMakesLowerNote() {
        val p = AirStringPlayer(Sink())
        repeat(3) { step(p, hand(HandSide.LEFT, 0.5f, 0.5f, true), hand(HandSide.RIGHT, 0.51f, 0.5f, true)) }
        repeat(3) { step(p, hand(HandSide.LEFT, 0.4f, 0.5f, true), hand(HandSide.RIGHT, 0.6f, 0.5f, true)) }
        val short = p.visual.get()!!.pending!!.midi
        repeat(3) { step(p, hand(HandSide.LEFT, 0.1f, 0.5f, true), hand(HandSide.RIGHT, 0.9f, 0.5f, true)) }
        val long = p.visual.get()!!.pending!!.midi
        assertTrue("uzun tel ($long) kısa telden ($short) pes", long < short)
    }

    @Test
    fun pinchingWithoutHandsTouchingDoesNotCreateString() {
        val p = AirStringPlayer(Sink())
        // eller baştan ayrı tutuyor: tel oluşmamalı
        repeat(5) { step(p, hand(HandSide.LEFT, 0.3f, 0.5f, true), hand(HandSide.RIGHT, 0.7f, 0.5f, true)) }
        assertNull(p.visual.get()!!.pending)
        assertTrue(p.visual.get()!!.waitingForTouch)
        repeat(2) { step(p, hand(HandSide.LEFT, 0.3f, 0.5f, false), hand(HandSide.RIGHT, 0.7f, 0.5f, false)) }
        assertEquals(0, p.visual.get()!!.strings.size)
    }

    @Test
    fun fasterStrikeIsStronger() {
        val sink = Sink()
        val p = AirStringPlayer(sink)
        makeString(p, 0.3f, 0.7f)  // tel y ≈ 0.38
        // yavaş geçiş (~0.6/sn)
        for (ty in listOf(0.30f, 0.32f, 0.34f, 0.36f, 0.40f, 0.42f)) step(p, hand(HandSide.RIGHT, 0.8f, 0.8f, false, mapOf(12 to (0.45f to ty))))
        // hızlı geçiş (~4.5/sn)
        for (ty in listOf(0.53f, 0.38f + 0.075f, 0.38f - 0.075f, 0.23f)) step(p, hand(HandSide.RIGHT, 0.8f, 0.8f, false, mapOf(12 to (0.45f to ty))))
        assertEquals(2, sink.amps.size)
        assertTrue("hızlı ${sink.amps[1]} > yavaş ${sink.amps[0]}", sink.amps[1] > sink.amps[0] + 40)
    }

    @Test
    fun tooShortStringIsDiscarded() {
        val p = AirStringPlayer(Sink())
        makeString(p, 0.48f, 0.52f)
        assertEquals(0, p.visual.get()!!.strings.size)
    }

    @Test
    fun fingertipCrossingPlucksOnce() {
        val sink = Sink()
        val p = AirStringPlayer(sink)
        makeString(p, 0.3f, 0.7f)  // tel y ≈ 0.38, x 0.27..0.67
        val s = p.visual.get()!!.strings.single()
        for (ty in listOf(0.30f, 0.32f, 0.34f, 0.42f, 0.44f, 0.46f)) {
            step(p, hand(HandSide.RIGHT, 0.8f, 0.8f, false, mapOf(12 to (0.45f to ty))))
        }
        assertEquals(1, sink.plucks.size)
        assertEquals(s.hz, sink.plucks[0].second, 0.01f)
        // geri geçiş ikinci kez çalar (bekleme süresinden sonra)
        for (ty in listOf(0.40f, 0.32f)) step(p, hand(HandSide.RIGHT, 0.8f, 0.8f, false, mapOf(12 to (0.45f to ty))))
        assertEquals(2, sink.plucks.size)
    }

    @Test
    fun jitterNearStringDoesNotPluck() {
        val sink = Sink()
        val p = AirStringPlayer(sink)
        makeString(p, 0.3f, 0.7f)
        val y = p.visual.get()!!.strings.single().y1
        repeat(40) { i ->
            val ty = y + if (i % 2 == 0) 0.008f else -0.008f
            step(p, hand(HandSide.RIGHT, 0.8f, 0.8f, false, mapOf(12 to (0.45f to ty))))
        }
        assertEquals(0, sink.plucks.size)
    }

    @Test
    fun crossingOutsideStringEndsDoesNotPluck() {
        val sink = Sink()
        val p = AirStringPlayer(sink)
        makeString(p, 0.3f, 0.7f)
        for (ty in listOf(0.30f, 0.46f)) step(p, hand(HandSide.RIGHT, 0.8f, 0.8f, false, mapOf(12 to (0.9f to ty))))
        assertEquals(0, sink.plucks.size)
    }

    @Test
    fun atMostSixStringsAndClear() {
        val sink = Sink()
        val p = AirStringPlayer(sink)
        for (i in 0 until 7) makeString(p, 0.3f, 0.7f, 0.2f + i * 0.1f)
        assertEquals(AirStringPlayer.MAX_STRINGS, p.visual.get()!!.strings.size)
        assertEquals(1, sink.damps.size)
        p.clear()
        step(p)
        assertEquals(0, p.visual.get()!!.strings.size)
    }

    @Test
    fun trackingJumpDoesNotPluck() {
        val sink = Sink()
        val p = AirStringPlayer(sink)
        makeString(p, 0.3f, 0.7f)
        // uç tek karede telin bir yanından çok uzak öbür yanına "ışınlanır" (takip kopması)
        step(p, hand(HandSide.RIGHT, 0.8f, 0.8f, false, mapOf(12 to (0.45f to 0.05f))))
        step(p, hand(HandSide.RIGHT, 0.8f, 0.8f, false, mapOf(12 to (0.45f to 0.70f))))
        assertEquals(0, sink.plucks.size)
    }

    @Test
    fun handOrderSwapDoesNotCauseFalsePlucks() {
        val sink = Sink()
        val p = AirStringPlayer(sink)
        makeString(p, 0.3f, 0.7f)
        // iki el sabit, tellerin iki yanında uçlar var; MediaPipe sırası her karede değişiyor
        val l = hand(HandSide.LEFT, 0.2f, 0.8f, false, mapOf(12 to (0.4f to 0.30f)))
        val r = hand(HandSide.RIGHT, 0.8f, 0.8f, false, mapOf(12 to (0.5f to 0.46f)))
        repeat(30) { i -> if (i % 2 == 0) step(p, l, r) else step(p, r, l) }
        assertEquals(0, sink.plucks.size)
    }
}
