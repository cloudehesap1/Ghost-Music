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
        val closed = SyntheticHand.hand(HandSide.RIGHT, floatArrayOf(140f, 200f, 200f, 200f, 200f), 0.5f, 0.5f)
        HandGeometry.fingerFlex(closed.world, closed.image, SyntheticHand.ASPECT, out)
        assertTrue("kapalı baş parmak: ${out[0]}", out[0] > 120f)
        for (k in 1 until 5) assertTrue("kapalı parmak $k: ${out[k]}", out[k] > 150f)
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

    /**
     * Gerçek cihaz ekran görüntüsünden (30 Kasım) alınan nokta koordinatları: sol el, avuç kameraya dönük,
     * orta ve yüzük parmakları kapalı; baş, işaret ve serçe düz. Önceki 3B ölçüm düz parmakları "kapalı" sanıyordu.
     */
    @Test
    fun realScreenshotPoseIsReadCorrectly() {
        val px = mapOf(
            0 to (898f to 1133f), 4 to (1391f to 537f),
            5 to (1063f to 621f), 8 to (1091f to 200f),
            9 to (945f to 625f), 12 to (1000f to 657f),
            13 to (830f to 652f), 16 to (906f to 709f),
            17 to (716f to 700f), 20 to (708f to 377f),
        )
        // ekran 2576×1159 piksel; koordinatlar piksel olduğundan en/boy = 1 ile normalize edilir
        val img = FloatArray(42)
        for ((i, p) in px) { img[i * 2] = p.first / 1000f; img[i * 2 + 1] = p.second / 1000f }
        val out = FloatArray(5)
        HandGeometry.fingerFlex(FloatArray(63), img, 1f, out)
        val def = FingerThresholds.defaults(0.5f, thumb = false)
        assertTrue("baş açık: ${out[0]}", out[0] < 30f)
        assertTrue("işaret açık: ${out[1]}", out[1] < def.offAngle)
        assertTrue("serçe açık: ${out[4]}", out[4] < def.offAngle)
        assertTrue("orta kapalı: ${out[2]}", out[2] > def.onAngle)
        assertTrue("yüzük kapalı: ${out[3]}", out[3] > def.onAngle)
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
