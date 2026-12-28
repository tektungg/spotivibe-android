package com.tglabs.spotivibe.ui.component

import androidx.compose.runtime.mutableStateOf
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackPositionTest {

    private val progress = mutableStateOf(10_000L)
    private val offset = mutableStateOf(300)
    private val position = PlaybackPosition(progress, offset)

    @Test
    fun `slider memakai posisi asli dan lirik memakai offset`() {
        assertEquals(10_000L, position.rawMs())
        assertEquals(10_300L, position.lyricsMs())
    }

    @Test
    fun `offset negatif tidak membuat posisi lirik negatif`() {
        progress.value = 100L
        offset.value = -500
        assertEquals(0L, position.lyricsMs())
    }

    /** Lirik ikut jari, supaya user melihat kata apa yang ia tuju. */
    @Test
    fun `geseran menggantikan posisi untuk slider dan lirik`() {
        position.dragTo(50_000L)
        progress.value = 10_200L
        assertEquals(50_000L, position.rawMs())
        assertEquals(50_300L, position.lyricsMs())
    }

    @Test
    fun `geser ke awal lagu bukan berarti tidak digeser`() {
        position.dragTo(0L)
        assertEquals(0L, position.rawMs())
    }

    @Test
    fun `selesai geser kembali ke posisi playback`() {
        position.dragTo(50_000L)
        position.stopDragging()
        assertEquals(10_000L, position.rawMs())
    }
}
