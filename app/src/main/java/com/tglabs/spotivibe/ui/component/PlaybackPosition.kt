package com.tglabs.spotivibe.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.tglabs.spotivibe.domain.NowPlaying
import com.tglabs.spotivibe.domain.lyricsProgressMs
import kotlinx.coroutines.delay

/** Jarak antar pembaruan posisi di layar. */
private const val PROGRESS_TICK_MS = 200L

/** Slider tidak sedang digeser. */
private const val NOT_DRAGGING = -1L

/**
 * Posisi lagu yang maju tiap [PROGRESS_TICK_MS] selama lagu jalan.
 *
 * Tick hanya hidup selama Activity STARTED: di belakang layar tidak ada yang
 * melihatnya, dan `delay` tetap membangunkan CPU. Saat kembali, posisi langsung
 * dihitung ulang sebelum tick pertama.
 */
@Composable
internal fun rememberPlaybackProgress(track: NowPlaying): State<Long> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return produceState(track.extrapolatedProgressMs(), track, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            value = track.extrapolatedProgressMs()
            while (!track.isPaused) {
                delay(PROGRESS_TICK_MS)
                value = track.extrapolatedProgressMs()
            }
        }
    }
}

/**
 * Posisi untuk layar now playing. Kedua lambda stabil selama satu lagu dan baru
 * membaca state saat dipanggil, jadi yang ikut berubah tiap tick hanya yang
 * menampilkan posisi. Jangan dipanggil di badan composable layar.
 */
@Stable
internal class PlaybackPosition(progress: State<Long>, offsetMs: State<Int>) {

    private val playedMs by progress
    private val syncOffsetMs by offsetMs
    private var draggedMs by mutableLongStateOf(NOT_DRAGGING)

    /** Posisi playback sebenarnya, atau posisi jari saat slider digeser. Untuk slider. */
    val rawMs: () -> Long = { draggedMs.takeIf { it != NOT_DRAGGING } ?: playedMs }

    /** [rawMs] setelah koreksi offset. Untuk highlight per kata dan titik jeda. */
    val lyricsMs: () -> Long = { lyricsProgressMs(rawMs(), syncOffsetMs) }

    fun dragTo(positionMs: Long) {
        draggedMs = positionMs
    }

    fun stopDragging() {
        draggedMs = NOT_DRAGGING
    }
}

/** Geseran yang belum selesai ikut hilang saat lagu berganti. */
@Composable
internal fun rememberPlaybackPosition(track: NowPlaying, syncOffsetMs: Int): PlaybackPosition {
    val progress = rememberPlaybackProgress(track)
    val offset = rememberUpdatedState(syncOffsetMs)
    return remember(track.id, progress, offset) { PlaybackPosition(progress, offset) }
}
