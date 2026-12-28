package com.tglabs.spotivibe.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.tglabs.spotivibe.domain.NowPlaying
import com.tglabs.spotivibe.domain.SeekVerifier
import com.tglabs.spotivibe.domain.lyricsProgressMs
import kotlinx.coroutines.delay

/** Jarak antar pembaruan posisi di layar. */
private const val PROGRESS_TICK_MS = 200L

/** Slider tidak sedang digeser. */
private const val NOT_DRAGGING = -1L

/**
 * Seek yang sudah dikirim tapi belum dilaporkan player.
 *
 * Laporan datang beberapa puluh sampai ratusan ms setelah seek. Sampai saat itu
 * [reported] masih menyebut posisi lama, dan memakainya membuat slider melompat
 * balik lalu maju lagi.
 */
internal data class PendingSeek(val reported: NowPlaying, val targetMs: Long, val sentAtMs: Long) {

    /**
     * Laporan baru selalu menang. Tanpa laporan sampai tenggat yang sama dengan
     * [SeekVerifier], seek dianggap ditolak dan posisi lama yang benar.
     */
    fun isAwaiting(track: NowPlaying, nowMs: Long): Boolean =
        track == reported && nowMs - sentAtMs < SeekVerifier.CONFIRM_WINDOW_MS

    fun positionMs(nowMs: Long): Long =
        reported.copy(progressMs = targetMs, capturedAtMs = sentAtMs).extrapolatedProgressMs(nowMs)
}

/** Posisi [track] pada [nowMs], memakai target [pending] selama player belum melapor. */
internal fun playbackPositionMs(track: NowPlaying, pending: PendingSeek?, nowMs: Long): Long =
    if (pending != null && pending.isAwaiting(track, nowMs)) pending.positionMs(nowMs) else track.extrapolatedProgressMs(nowMs)

/**
 * Posisi lagu yang maju tiap [PROGRESS_TICK_MS] selama lagu jalan.
 *
 * Tick hanya hidup selama Activity STARTED: di belakang layar tidak ada yang
 * melihatnya, dan `delay` tetap membangunkan CPU. Saat kembali, posisi langsung
 * dihitung ulang sebelum tick pertama. Saat pause tick hanya jalan untuk
 * menunggu nasib [pendingSeek].
 */
@Composable
internal fun rememberPlaybackProgress(track: NowPlaying, pendingSeek: State<PendingSeek?>): MutableLongState {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val progress = remember { mutableLongStateOf(track.extrapolatedProgressMs()) }
    LaunchedEffect(track, lifecycle, pendingSeek.value) {
        // Dibaca ulang tiap tick: tick yang jatuh tepat setelah seek, sebelum
        // efek ini dimulai ulang, tidak boleh menulis posisi lama.
        fun refresh() {
            progress.longValue = playbackPositionMs(track, pendingSeek.value, System.currentTimeMillis())
        }
        fun isAwaitingSeek() = pendingSeek.value?.isAwaiting(track, System.currentTimeMillis()) == true
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var isTicking = true
            while (isTicking) {
                isTicking = !track.isPaused || isAwaitingSeek()
                refresh()
                delay(PROGRESS_TICK_MS)
            }
        }
    }
    return progress
}

/**
 * Posisi untuk layar now playing. Kedua lambda stabil selama satu lagu dan baru
 * membaca state saat dipanggil, jadi yang ikut berubah tiap tick hanya yang
 * menampilkan posisi. Jangan dipanggil di badan composable layar.
 */
@Stable
internal class PlaybackPosition(
    private val progress: MutableLongState,
    private val pendingSeek: MutableState<PendingSeek?>,
    offsetMs: State<Int>,
) {
    private val syncOffsetMs by offsetMs
    private var draggedMs by mutableLongStateOf(NOT_DRAGGING)

    /** Posisi playback sebenarnya, atau posisi jari saat slider digeser. Untuk slider. */
    val rawMs: () -> Long = { draggedMs.takeIf { it != NOT_DRAGGING } ?: progress.longValue }

    /** [rawMs] setelah koreksi offset. Untuk highlight per kata dan titik jeda. */
    val lyricsMs: () -> Long = { lyricsProgressMs(rawMs(), syncOffsetMs) }

    /** Aksi slider untuk [track]: geser menimpa posisi, lepas mengirim [onSeek]. */
    fun seekActions(track: NowPlaying, onSeek: (Long) -> Unit) = SeekActions(
        onDrag = { draggedMs = it },
        onSeek = { positionMs ->
            pendingSeek.value = PendingSeek(track, positionMs, System.currentTimeMillis())
            progress.longValue = positionMs
            draggedMs = NOT_DRAGGING
            onSeek(positionMs)
        },
        onDragCancel = { draggedMs = NOT_DRAGGING },
    )
}

/** Geseran yang belum selesai ikut hilang saat lagu berganti. */
@Composable
internal fun rememberPlaybackPosition(track: NowPlaying, syncOffsetMs: Int): PlaybackPosition {
    val pendingSeek = remember { mutableStateOf<PendingSeek?>(null) }
    val progress = rememberPlaybackProgress(track, pendingSeek)
    val offset = rememberUpdatedState(syncOffsetMs)
    return remember(track.id, progress, pendingSeek, offset) { PlaybackPosition(progress, pendingSeek, offset) }
}
