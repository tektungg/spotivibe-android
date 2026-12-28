package com.tglabs.spotivibe.ui.component

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt

/** Warna garis posisi: dasar, dan bagian yang sudah lewat (termasuk thumb). */
internal data class ProgressTrackColors(val base: Color, val played: Color)

/** Pecahan lagu yang sudah lewat, 0..1. Durasi nol tidak membagi dengan nol. */
internal fun playedRatio(progressMs: Long, durationMs: Long): Float =
    (progressMs.toFloat() / durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)

/** Bagian garis dalam piksel utuh: [playedPx] terisi, lalu thumb selebar [thumbPx]. */
internal data class TrackSpan(val playedPx: Int, val thumbPx: Int)

/**
 * Thumb menempel di ujung bagian terisi dan tidak pernah keluar garis: di
 * ujung lagu ia menyempit mengikuti ruang yang tersisa.
 */
internal fun trackSpan(widthPx: Int, ratio: Float, thumbPx: Int): TrackSpan {
    val played = (widthPx * ratio).roundToInt()
    return TrackSpan(playedPx = played, thumbPx = thumbPx.coerceAtMost(widthPx - played))
}

/**
 * Gambar garis posisi setinggi [thickness] di tengah area gambar, dengan thumb
 * selebar [thumbWidth] setinggi areanya (nol = tanpa thumb). Posisinya dibaca
 * pemanggil di fase gambar, jadi tick tidak menyentuh composition maupun layout.
 */
internal fun DrawScope.drawProgressTrack(
    ratio: Float,
    colors: ProgressTrackColors,
    thickness: Dp,
    thumbWidth: Dp = Dp.Hairline,
) {
    val height = size.height.roundToInt()
    val thicknessPx = thickness.roundToPx()
    val top = ((height - thicknessPx) / 2f).roundToInt()
    val span = trackSpan(size.width.roundToInt(), ratio, thumbWidth.roundToPx())
    drawRect(colors.base, Offset(0f, top.toFloat()), Size(size.width, thicknessPx.toFloat()))
    drawFromStart(colors.played, Offset(0f, top.toFloat()), Size(span.playedPx.toFloat(), thicknessPx.toFloat()))
    drawFromStart(colors.played, Offset(span.playedPx.toFloat(), 0f), Size(span.thumbPx.toFloat(), size.height))
}

/** Kotak yang [topLeft]-nya dihitung dari sisi awal baca, seperti `Row`. */
private fun DrawScope.drawFromStart(color: Color, topLeft: Offset, boxSize: Size) {
    if (boxSize.width <= 0f) return
    val isRtl = layoutDirection == LayoutDirection.Rtl
    val left = if (isRtl) size.width - topLeft.x - boxSize.width else topLeft.x
    drawRect(color, Offset(left, topLeft.y), boxSize)
}
