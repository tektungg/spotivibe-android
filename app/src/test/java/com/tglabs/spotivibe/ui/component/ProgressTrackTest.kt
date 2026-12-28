package com.tglabs.spotivibe.ui.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressTrackTest {

    @Test
    fun `rasio dijepit dan durasi nol aman`() {
        assertEquals(0f, playedRatio(0, 0), 0f)
        assertEquals(0.25f, playedRatio(50, 200), 0f)
        assertEquals(1f, playedRatio(300, 200), 0f)
        assertEquals(0f, playedRatio(-5, 200), 0f)
    }

    @Test
    fun `thumb menempel di ujung bagian terisi`() {
        assertEquals(TrackSpan(playedPx = 0, thumbPx = 5), trackSpan(700, 0f, 5))
        assertEquals(TrackSpan(playedPx = 350, thumbPx = 5), trackSpan(700, 0.5f, 5))
    }

    @Test
    fun `thumb tidak pernah keluar garis`() {
        for (permille in 0..1_000) {
            val span = trackSpan(701, permille / 1_000f, 5)
            assertTrue("$permille: $span", span.thumbPx >= 0 && span.playedPx + span.thumbPx <= 701)
        }
    }

    @Test
    fun `posisi geser mengikuti jari dan dijepit ke lagu`() {
        assertEquals(50_000L, dragPositionMs(250f, 1_000, 200_000))
        assertEquals(0L, dragPositionMs(-40f, 1_000, 200_000))
        assertEquals(200_000L, dragPositionMs(1_400f, 1_000, 200_000))
        assertEquals("slider belum diukur", 0L, dragPositionMs(10f, 0, 200_000))
    }

    @Test
    fun `label waktu`() {
        assertEquals("0:00", formatPlaybackTime(-1))
        assertEquals("0:00", formatPlaybackTime(999))
        assertEquals("1:14", formatPlaybackTime(74_321))
        assertEquals("61:05", formatPlaybackTime(3_665_000))
    }
}
