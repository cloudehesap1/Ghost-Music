package com.ghostmusic.piano

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FingerControllerTest {
    private val th = FingerThresholds(onAngle = 60f, offAngle = 40f, onVelocity = 120f, maxVelocity = 900f)
    private val frameNs = 33_333_333L

    private fun run(ctl: FingerController, values: List<Float>, start: Long = 0L): List<Int> =
        values.mapIndexed { i, v -> ctl.update(v, start + (i + 1) * frameNs) }

    private fun ramp(from: Float, to: Float, frames: Int) = List(frames) { from + (to - from) * (it + 1) / frames }

    @Test
    fun fastBendTriggersOnceAndOpeningReleases() {
        val ctl = FingerController(th)
        val seq = List(10) { 10f } + ramp(10f, 120f, 4) + List(10) { 120f } + ramp(120f, 10f, 4) + List(10) { 10f }
        val ev = run(ctl, seq)
        assertEquals(1, ev.count { it == FingerController.NOTE_ON })
        assertEquals(1, ev.count { it == FingerController.NOTE_OFF })
        assertTrue(ev.indexOf(FingerController.NOTE_ON) < ev.indexOf(FingerController.NOTE_OFF))
    }

    @Test
    fun slowBendDoesNotTrigger() {
        val ctl = FingerController(th)
        val seq = List(10) { 10f } + ramp(10f, 120f, 90) + List(10) { 120f }  // ~37°/sn
        assertEquals(0, run(ctl, seq).count { it == FingerController.NOTE_ON })
    }

    @Test
    fun withoutVelocityGateSlowCloseAlsoPlays() {
        val ctl = FingerController(FingerThresholds.defaults(0.5f, thumb = false))
        val seq = List(10) { 10f } + ramp(10f, 150f, 90) + List(10) { 150f }
        assertEquals(1, run(ctl, seq).count { it == FingerController.NOTE_ON })
    }

    @Test
    fun fullCloseAndHalfClosePlay() {
        for (peak in listOf(90f, 180f)) {
            val ctl = FingerController(FingerThresholds.defaults(0.5f, thumb = false))
            val ev = run(ctl, List(10) { 10f } + ramp(10f, peak, 3) + List(8) { peak } + ramp(peak, 10f, 3) + List(8) { 10f })
            assertEquals("tepe $peak", 1, ev.count { it == FingerController.NOTE_ON })
            assertEquals("tepe $peak", 1, ev.count { it == FingerController.NOTE_OFF })
        }
    }

    @Test
    fun handEnteringAsFistDoesNotTriggerUntilOpened() {
        val ctl = FingerController(th)
        val bent = run(ctl, List(20) { 130f })
        assertEquals(0, bent.count { it == FingerController.NOTE_ON })
        val later = run(ctl, ramp(130f, 10f, 4) + List(6) { 10f } + ramp(10f, 120f, 4) + List(4) { 120f }, 20 * frameNs)
        assertEquals(1, later.count { it == FingerController.NOTE_ON })
    }

    @Test
    fun losingHandWhilePressedEndsNote() {
        val ctl = FingerController(th)
        run(ctl, List(10) { 10f } + ramp(10f, 120f, 4) + List(3) { 120f })
        assertTrue(ctl.isPressed)
        assertEquals(FingerController.NOTE_OFF, ctl.lost(10_000_000_000L))
        assertEquals(FingerController.NONE, ctl.lost(10_100_000_000L))
    }

    @Test
    fun harderStrikeGivesHigherVelocity() {
        val soft = FingerController(th)
        run(soft, List(10) { 10f } + ramp(10f, 90f, 8) + List(4) { 90f })
        val hard = FingerController(th)
        run(hard, List(10) { 10f } + ramp(10f, 140f, 2) + List(4) { 140f })
        assertTrue("sert ${hard.lastMidiVelocity} > yumuşak ${soft.lastMidiVelocity}", hard.lastMidiVelocity > soft.lastMidiVelocity)
    }
}
