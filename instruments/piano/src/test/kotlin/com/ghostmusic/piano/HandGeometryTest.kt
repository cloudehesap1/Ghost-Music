package com.ghostmusic.piano

import com.ghostmusic.handtracking.HandSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HandGeometryTest {
    @Test
    fun angles3dMatchSyntheticHand() {
        val target = floatArrayOf(20f, 0f, 45f, 90f, 150f)
        val h = SyntheticHand.hand(HandSide.RIGHT, target, 0.5f, 0.5f)
        val out = FloatArray(5)
        HandGeometry.flexAngles3d(h.world, out)
        for (k in 0 until 5) assertEquals("parmak $k", target[k], out[k], 0.5f)
    }

    @Test
    fun straightFingersAreOpenAndClosedFingersAreFullyClosed() {
        val out = FloatArray(5)
        val open = SyntheticHand.hand(HandSide.RIGHT, FloatArray(5) { 5f }, 0.5f, 0.5f)
        HandGeometry.fingerFlex(open.world, open.image, SyntheticHand.ASPECT, out)
        for (k in 0 until 5) assertTrue("açık parmak $k: ${out[k]}", out[k] < 20f)
        val closed = SyntheticHand.hand(HandSide.RIGHT, floatArrayOf(110f, 200f, 200f, 200f, 200f), 0.5f, 0.5f)
        HandGeometry.fingerFlex(closed.world, closed.image, SyntheticHand.ASPECT, out)
        for (k in 0 until 5) assertTrue("kapalı parmak $k: ${out[k]}", out[k] > 150f)
    }

    @Test
    fun closureGrowsMonotonically() {
        val out = FloatArray(5)
        var prev = -1f
        for (a in 0..200 step 10) {
            val h = SyntheticHand.hand(HandSide.LEFT, FloatArray(5) { a.toFloat() }, 0.4f, 0.5f)
            HandGeometry.fingerFlex(h.world, h.image, SyntheticHand.ASPECT, out)
            assertTrue("orta parmak $a°: ${out[2]} < $prev", out[2] >= prev - 0.01f)
            prev = out[2]
        }
    }

    @Test
    fun palmCenterIsAverageOfPalmPoints() {
        val h = SyntheticHand.hand(HandSide.LEFT, FloatArray(5), 0.3f, 0.6f)
        val out = FloatArray(2)
        HandGeometry.palmCenter(h.image, out)
        val ids = intArrayOf(0, 5, 9, 13, 17)
        assertEquals(ids.map { h.image[it * 2] }.average().toFloat(), out[0], 1e-5f)
        assertEquals(ids.map { h.image[it * 2 + 1] }.average().toFloat(), out[1], 1e-5f)
    }
}
