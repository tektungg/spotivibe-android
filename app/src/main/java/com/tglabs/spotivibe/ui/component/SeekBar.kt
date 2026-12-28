package com.tglabs.spotivibe.ui.component

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tglabs.spotivibe.ui.theme.LocalSvColors
import com.tglabs.spotivibe.ui.theme.SvSpace

private val TRACK_HEIGHT = 2.dp
private val THUMB_WIDTH = 2.dp
private val THUMB_HEIGHT = 14.dp

/** Cukup untuk "59:59"; tetap, supaya garis tidak bergeser saat angkanya berganti. */
private val TIME_WIDTH = 34.dp

/** Waktu berjalan, garis posisi yang bisa digeser, dan durasi. */
@Composable
internal fun SeekRow(state: TransportState, seek: SeekActions) {
    val sv = LocalSvColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = SvSpace.s5),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SvSpace.s3),
    ) {
        ProgressTimeText(state.progressMs, sv.ink2, Modifier.width(TIME_WIDTH))
        SeekTrack(state, seek, Modifier.weight(1f))
        DurationText(state.durationMs, sv.ink3, Modifier.width(TIME_WIDTH), TextAlign.End)
    }
}

@Composable
private fun SeekTrack(state: TransportState, seek: SeekActions, modifier: Modifier) {
    val sv = LocalSvColors.current
    val colors = ProgressTrackColors(base = sv.rule, played = sv.accent)
    val durationMs = state.durationMs.coerceAtLeast(1L)
    val canSeek = state.controls.canSeek
    val currentSeek by rememberUpdatedState(seek)
    Spacer(
        modifier = modifier
            .height(THUMB_HEIGHT)
            .pointerInput(durationMs, canSeek) {
                if (!canSeek) return@pointerInput
                detectHorizontalDragGestures(
                    onDragEnd = { /* onSeek handled by caller via onDrag(-1) convention */ },
                    onHorizontalDrag = { change, _ ->
                        currentSeek.onDrag(dragPositionMs(change.position.x, size.width, durationMs))
                    },
                )
            }
            .drawBehind {
                drawProgressTrack(playedRatio(state.progressMs(), durationMs), colors, TRACK_HEIGHT, THUMB_WIDTH)
            },
    )
}

/** Posisi lagu di bawah jari pada [x], dijepit ke 0..[durationMs]. */
internal fun dragPositionMs(x: Float, widthPx: Int, durationMs: Long): Long {
    if (widthPx <= 0) return 0L
    return ((x / widthPx).coerceIn(0f, 1f) * durationMs).toLong()
}
