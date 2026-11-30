package com.ghostmusic.piano

import com.ghostmusic.handtracking.HandSide
import com.ghostmusic.settings.HandMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CalibrationTest {
    private val frameNs = 33_333_333L

    @Test
    fun solverNeverPutsThresholdAboveWeakestStrike() {
        val s = FingerStats(10f, 2f, 40f, 80f, 70f, 90f, 300f, 800f, 8)
        for (sens in listOf(0f, 0.5f, 1f)) for (off in listOf(-15f, 0f)) {
            val th = ThresholdSolver.solve(s.copy(offsetDeg = off), sens)
            assertTrue(th.onAngle <= 68f + 1e-3f)
            assertTrue(th.offAngle < th.onAngle)
            assertTrue(th.onAngle > s.restMean)
        }
        assertTrue(ThresholdSolver.solve(s, 1f).onAngle < ThresholdSolver.solve(s, 0f).onAngle)
    }

    @Test
    fun overlappingDistributionsAreFlaggedNotSilentlyRaised() {
        val s = FingerStats(10f, 2f, 66f, 200f, 70f, 85f, 250f, 700f, 8)
        val th = ThresholdSolver.solve(s, 0.5f)
        assertTrue(th.weakSeparation)
        assertTrue(th.onAngle <= 68f)
        assertTrue("hız eşiği istemsiz hızın üstünde", th.onVelocity >= 200f)
    }

    @Test
    fun profileRoundTrip() {
        val p = CalibrationProfile(Array(10) { if (it % 3 == 0) FingerStats(1f, 2f, 3f, 4f, 5f, 6f, 7f, 8f, 9, 0.25f, -3f) else null })
        val q = CalibrationProfile.parse(p.serialize())
        for (f in 0 until 10) assertEquals(p.fingers[f], q.fingers[f])
        assertTrue(CalibrationProfile.parse("çöp").isEmpty())
    }

    /**
     * Tam kalibrasyon simülasyonu: her parmak 8 kez bükülür; komşu parmaklar istemsizce %35 eşlik eder
     * (yüzük–orta bağlantısı gibi). Sonuçta tüm parmaklar ≥ %95 isabetle ve sıfır yanlış notayla çıkmalı.
     */
    @Test
    fun fullCalibrationWithCoupledFingers() {
        val session = CalibrationSession(HandMode.TWO_HANDS, listOf(HandSide.LEFT, HandSide.RIGHT))
        val assigner = HandSideAssigner()
        var frame = 0L
        val flexL = FloatArray(5) { 12f }
        val flexR = FloatArray(5) { 12f }
        fun step() {
            val l = SyntheticHand.hand(HandSide.LEFT, flexL.copyOf(), 0.25f, 0.5f)
            val r = SyntheticHand.hand(HandSide.RIGHT, flexR.copyOf(), 0.75f, 0.5f)
            val f = SyntheticHand.frame(frame, (frame + 1) * frameNs, l, r)
            session.process(f, assigner.assign(f.hands, HandMode.TWO_HANDS))
            frame++
        }
        var guard = 0
        while (session.phase != CalibrationSession.Phase.DONE && guard++ < 20000) {
            val st = session.currentStep
            if (st?.side == null) {
                step()
                continue
            }
            val target = if (st.side == HandSide.LEFT) flexL else flexR
            // bir vuruş: 3 karede bük, 6 kare tut, 3 karede aç, 6 kare bekle
            val peak = 110f + (frame % 3) * 10f
            for (i in 0 until 18) {
                val a = when {
                    i < 3 -> 12f + (peak - 12f) * (i + 1) / 3f
                    i < 9 -> peak
                    i < 12 -> peak - (peak - 12f) * (i - 8) / 3f
                    else -> 12f
                }
                for (k in 0 until 5) target[k] = 12f
                target[st.finger] = a
                for (n in listOf(st.finger - 1, st.finger + 1)) if (n in 0..4) target[n] = 12f + 0.35f * (a - 12f)
                step()
                if (session.phase == CalibrationSession.Phase.DONE || session.currentStep !== st) break
            }
        }
        assertEquals(CalibrationSession.Phase.DONE, session.phase)
        val res = session.finish(0.5f)
        assertEquals(10, res.reports.size)
        for (r in res.reports) {
            assertFalse("parmak ${r.finger} başarısız", r.failed)
            assertTrue("parmak ${r.finger} isabet ${r.hitRate}", r.hitRate >= 0.95f)
            assertEquals("parmak ${r.finger} yanlış nota", 0, r.falseNotes)
        }
        // eşikler istemsiz eşlik hareketinin üzerinde, en zayıf kasıtlı vuruşun altında
        val th = res.profile.thresholds(0.5f)
        for (f in 0 until 10) {
            val st = res.profile.fingers[f]!!
            assertTrue("parmak $f eşik ${th[f].onAngle} > istemsiz ${st.passiveAngle}", th[f].onAngle > st.passiveAngle)
            assertTrue("parmak $f eşik ${th[f].onAngle} < vuruş P10 ${st.strikeAngleP10}", th[f].onAngle < st.strikeAngleP10)
        }
    }
}
