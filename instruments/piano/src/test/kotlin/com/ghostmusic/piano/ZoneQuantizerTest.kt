package com.ghostmusic.piano

import org.junit.Assert.assertEquals
import org.junit.Test

class ZoneQuantizerTest {
    @Test
    fun jitterAtBoundaryDoesNotFlip() {
        val q = ZoneQuantizer(8)
        q.update(0.24f)
        val start = q.zone
        repeat(50) { q.update(if (it % 2 == 0) 0.245f else 0.255f) }
        assertEquals(start, q.zone)
    }

    @Test
    fun clearMoveChangesZoneAfterDwell() {
        val q = ZoneQuantizer(8)
        q.update(0.1f)
        assertEquals(0, q.zone)
        q.update(0.6f); q.update(0.6f)
        assertEquals(0, q.zone)
        q.update(0.6f)
        assertEquals(4, q.zone)
    }
}
