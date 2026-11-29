package com.ghostmusic.piano

import com.ghostmusic.handtracking.HandSide
import org.junit.Assert.assertEquals
import org.junit.Test

class HandGeometryTest {
    @Test
    fun flexAnglesMatchSyntheticHand() {
        val target = floatArrayOf(20f, 0f, 45f, 90f, 150f)
        val h = SyntheticHand.hand(HandSide.RIGHT, target, 0.5f, 0.5f)
        val out = FloatArray(5)
        HandGeometry.flexAngles(h.world, out)
        for (k in 0 until 5) assertEquals("parmak $k", target[k], out[k], 0.5f)
    }

    @Test
    fun palmCenterIsAverageOfPalmPoints() {
        val h = SyntheticHand.hand(HandSide.LEFT, FloatArray(5), 0.3f, 0.6f)
        val out = FloatArray(2)
        HandGeometry.palmCenter(h.image, out)
        assertEquals(0.3f, out[0], 1e-4f)
        assertEquals(0.6f, out[1], 1e-4f)
    }
}
