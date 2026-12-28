package com.tglabs.spotivibe.ui.component

import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import com.tglabs.spotivibe.domain.NowPlaying
import com.tglabs.spotivibe.domain.SeekVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackPositionTest {

    private val progress = mutableLongStateOf(10_000L)
    private val pending = mutableStateOf<PendingSeek?>(null)
    private val offset = mutableStateOf(300)
    private val position = PlaybackPosition(progress, pending, offset)
    private val track = NowPlaying(
        id = "uji", title = "", artist = "", album = "", imageUri = null,
        durationMs = 200_000L, progressMs = 10_000L, isPaused = false, capturedAtMs = 1_000_000L,
    )
    private val seeks = mutableListOf<Long>()
    private val actions = position.seekActions(track) { seeks += it }

    @Test
    fun `slider memakai posisi asli dan lirik memakai offset`() {
        assertEquals(10_000L, position.rawMs())
        assertEquals(10_300L, position.lyricsMs())
    }

    @Test
    fun `offset negatif tidak membuat posisi lirik negatif`() {
        progress.longValue = 100L
        offset.value = -500
        assertEquals(0L, position.lyricsMs())
    }

    /** Lirik ikut jari, supaya user melihat kata apa yang ia tuju. */
    @Test
    fun `geseran menggantikan posisi untuk slider dan lirik`() {
        actions.onDrag(50_000L)
        progress.longValue = 10_200L
        assertEquals(50_000L, position.rawMs())
        assertEquals(50_300L, position.lyricsMs())
        assertEquals("seek baru dikirim saat dilepas", emptyList<Long>(), seeks)
    }

    @Test
    fun `geser ke awal lagu bukan berarti tidak digeser`() {
        actions.onDrag(0L)
        assertEquals(0L, position.rawMs())
    }

    @Test
    fun `geseran batal kembali ke posisi playback tanpa seek`() {
        actions.onDrag(50_000L)
        actions.onDragCancel()
        assertEquals(10_000L, position.rawMs())
        assertEquals(emptyList<Long>(), seeks)
        assertNull(pending.value)
    }

    /** Tidak boleh ada satu frame pun yang menampilkan posisi lama. */
    @Test
    fun `melepas slider langsung menetap di target`() {
        actions.onDrag(50_000L)
        actions.onSeek(50_000L)
        assertEquals(50_000L, position.rawMs())
        assertEquals(listOf(50_000L), seeks)
    }

    // ── Menunggu laporan player ──────────────────────────────────

    private val sentAt = 1_005_000L
    private val seek = PendingSeek(track, targetMs = 50_000L, sentAtMs = sentAt)

    @Test
    fun `sebelum player melapor posisi maju dari target`() {
        assertEquals(50_400L, playbackPositionMs(track, seek, sentAt + 400))
    }

    @Test
    fun `saat pause target tidak maju`() {
        val paused = track.copy(isPaused = true)
        assertEquals(50_000L, playbackPositionMs(paused, seek.copy(reported = paused), sentAt + 400))
    }

    @Test
    fun `laporan baru menggantikan target`() {
        val reported = track.copy(progressMs = 49_900L, capturedAtMs = sentAt + 100)
        assertEquals(50_200L, playbackPositionMs(reported, seek, sentAt + 400))
    }

    @Test
    fun `tanpa laporan sampai tenggat posisi kembali ke laporan lama`() {
        val now = sentAt + SeekVerifier.CONFIRM_WINDOW_MS
        assertEquals(track.extrapolatedProgressMs(now), playbackPositionMs(track, seek, now))
    }

    // ── Hasil geseran ────────────────────────────────────────────

    @Test
    fun `geseran berakhir di posisi terakhir dan hanya sekali`() {
        val drag = SliderDrag()
        assertNull("belum digeser", drag.finish())
        drag.moveTo(10_000L)
        drag.moveTo(70_000L)
        assertEquals(70_000L, drag.finish())
        assertNull("sudah dipakai", drag.finish())
    }
}
