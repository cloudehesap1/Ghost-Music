package com.ghostmusic.airdraw

import com.ghostmusic.handtracking.HandFrame
import com.ghostmusic.handtracking.HandSide
import com.ghostmusic.handtracking.TrackedHand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AirDrawControllerTest {
    private val frameNs = 33_333_333L
    private lateinit var c: AirDrawController
    private var frame = 0L

    @Before
    fun setUp() {
        c = AirDrawController()
        c.mapping = ViewMapping(640, 480, 640, 480)  // görüntü = görünüm
        frame = 0
    }

    /** Sentetik el: avuç (x, y); [s] ölçek (kameraya yakınlık). Tutmada kalem ucu (x − 0.03s, y − 0.12s). */
    private fun hand(x: Float, y: Float, pinch: Boolean, s: Float = 1f, pinky: Pair<Float, Float>? = null): TrackedHand {
        val img = FloatArray(42)
        fun set(i: Int, px: Float, py: Float) { img[i * 2] = px; img[i * 2 + 1] = py }
        set(0, x, y + 0.15f * s)
        set(5, x - 0.05f * s, y); set(9, x, y - 0.01f * s); set(13, x + 0.03f * s, y); set(17, x + 0.06f * s, y)
        for (i in listOf(1, 2, 3)) set(i, x - 0.06f * s, y + 0.05f * s)
        for (i in listOf(6, 7, 10, 11, 14, 15, 18, 19)) set(i, x, y - 0.05f * s)
        if (pinch) {
            set(4, x - 0.03f * s, y - 0.12f * s); set(8, x - 0.03f * s, y - 0.12f * s)
        } else {
            set(4, x - 0.14f * s, y - 0.02f * s); set(8, x - 0.05f * s, y - 0.2f * s)
        }
        set(12, x, y + 0.2f * s); set(16, x + 0.03f * s, y + 0.2f * s); set(20, x + 0.06f * s, y + 0.2f * s)
        pinky?.let { set(20, it.first, it.second) }
        return TrackedHand(HandSide.RIGHT, 0.95f, img, FloatArray(63))
    }

    private fun step(vararg h: TrackedHand) {
        c.process(HandFrame(frame, (frame + 1) * frameNs, 0, 0, h.toList(), 640, 480, true))
        frame++
    }

    private fun v() = c.visual.get()!!

    private fun drawLine(x0: Float, x1: Float, y: Float, s: Float = 1f) {
        for (i in 0..10) step(hand(x0 + (x1 - x0) * i / 10f, y, true, s))
        repeat(2) { step(hand(x1, y, false, s)) }
    }

    /** Serçe ucunu öğenin ortasında [frames] kare tut. */
    private fun dwell(rect: FloatArray, frames: Int) {
        val px = (rect[0] + rect[2]) / 2f
        val py = (rect[1] + rect[3]) / 2f
        repeat(frames) { step(hand(0.5f, 0.5f, false, pinky = px to py)) }
        step(hand(0.5f, 0.5f, false))  // serçe uzaklaşır
    }

    private fun toolRect(item: ToolItem) = FloatArray(4).also { DrawLayout.toolRect(item.ordinal, it) }
    private fun colorRect(i: Int) = FloatArray(4).also { DrawLayout.colorRect(i, it) }

    @Test
    fun pinchDrawsAndReleaseLiftsPen() {
        drawLine(0.3f, 0.6f, 0.5f)
        assertEquals(1, v().strokes.size)
        assertTrue(v().strokes[0].count >= 8)
        assertTrue(v().active.isEmpty())
    }

    @Test
    fun openHandDoesNotDraw() {
        repeat(10) { i -> step(hand(0.3f + i * 0.03f, 0.5f, false)) }
        assertEquals(0, v().strokes.size)
    }

    @Test
    fun pinkyDwellSelectsColorOnlyAfterDelay() {
        val before = v().let { step(hand(0.5f, 0.5f, false)); v().color }
        dwell(colorRect(2), 6)  // 200 ms: seçmez
        assertEquals(before, v().color)
        dwell(colorRect(2), 13)  // 433 ms: seçer
        assertEquals(Palette.COLORS[2], v().color)
        drawLine(0.3f, 0.6f, 0.5f)
        assertEquals(Palette.COLORS[2], v().strokes.last().color)
    }

    @Test
    fun selectingBrushAndThreeDToggleOnceWhileHovering() {
        dwell(toolRect(ToolItem.NEON), 13)
        assertEquals(Brush.NEON, v().brush)
        dwell(toolRect(ToolItem.THREE_D), 40)  // uzun bekleme yine yalnızca bir kez değiştirir
        assertTrue(v().threeD)
        dwell(toolRect(ToolItem.THREE_D), 13)
        assertFalse(v().threeD)
    }

    @Test
    fun threeDStrokesCarryDepthFromHandDistance() {
        dwell(toolRect(ToolItem.THREE_D), 13)
        // el uzaktan yakına gelirken çiz
        for (i in 0..14) step(hand(0.35f + i * 0.015f, 0.5f, true, s = 1f + i * 0.08f))
        repeat(2) { step(hand(0.6f, 0.5f, false)) }
        val st = v().strokes.single()
        assertTrue(st.threeD)
        val z0 = st.pts[2]
        val z1 = st.pts[(st.count - 1) * 3 + 2]
        assertTrue("uzak $z0 < yakın $z1", z1 > z0 + 0.5f)
    }

    @Test
    fun undoAndClear() {
        drawLine(0.3f, 0.6f, 0.4f)
        drawLine(0.3f, 0.6f, 0.6f)
        assertEquals(2, v().strokes.size)
        dwell(toolRect(ToolItem.UNDO), 13)
        assertEquals(1, v().strokes.size)
        drawLine(0.3f, 0.6f, 0.6f)
        dwell(toolRect(ToolItem.CLEAR), 13)
        assertEquals(0, v().strokes.size)
    }

    @Test
    fun eraserSplitsStroke() {
        drawLine(0.2f, 0.7f, 0.5f)
        dwell(toolRect(ToolItem.ERASER), 13)
        // çizgi y = 0.38'de (kalem ucu = avuç − (0.03, 0.12)); silgi ucu çizginin ortasına
        repeat(3) { step(hand(0.48f, 0.5f, true)) }
        repeat(2) { step(hand(0.48f, 0.5f, false)) }
        assertEquals(2, v().strokes.size)
    }

    @Test
    fun drawingDoesNotStartInsideBars() {
        // kalem ucu üst çubukta (y ≈ 0.11)
        repeat(6) { i -> step(hand(0.3f + i * 0.02f, 0.23f, true)) }
        repeat(2) { step(hand(0.4f, 0.23f, false)) }
        assertEquals(0, v().strokes.size)
    }
}
