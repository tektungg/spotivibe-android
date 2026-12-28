package com.tglabs.spotivibe.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextAlign
import com.tglabs.spotivibe.domain.SyncedWord
import com.tglabs.spotivibe.domain.WIPE_EDGE
import com.tglabs.spotivibe.domain.karaokeGlyphs
import com.tglabs.spotivibe.domain.wipePosition
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first

/**
 * Jam lirik yang diteruskan ke baris: posisi terakhir dan apakah lagu sedang
 * jalan. [progressMs] berupa lambda supaya tick 200 ms hanya sampai ke yang
 * membacanya, bukan meng-compose ulang semua baris.
 */
@Immutable
internal data class LyricsClock(val progressMs: () -> Long, val isPlaying: Boolean)

/** Kata bertimer satu baris (utama atau latar) plus akhir barisnya. */
@Immutable
internal data class KaraokeWords(val words: List<SyncedWord>, val lineEndMs: Long?)

/** Warna yang sudah dinyanyikan dan yang belum. Cahaya memakai warna [sung]. */
@Immutable
internal data class KaraokeColors(val sung: Color, val pending: Color)

/** Cahaya penuh: alpha dan blur bayangan teks. */
private const val GLOW_MAX_ALPHA = 0.35f
private const val GLOW_BASE_BLUR_DP = 4f
private const val GLOW_EXTRA_BLUR_DP = 2f

/** Di bawah ini cahaya tidak terlihat, jadi bayangannya tidak digambar sama sekali. */
private const val GLOW_VISIBLE = 0.02f

/** Membesar dari garis dasar, bukan dari tengah, supaya baris tidak terlihat bergoyang naik turun. */
private val BASELINE_ORIGIN = TransformOrigin(0.5f, 1f)

/**
 * Karaoke penuh untuk baris aktif: tiap suku kata disapu warna dari kiri,
 * membesar dan terangkat sedikit, dan bercahaya saat dinyanyikan. Suku kata
 * satu kata tidak pernah terpisah ke baris berbeda.
 *
 * Selama baris berjalan tidak ada recomposition maupun pengukuran teks: gerak
 * dari [KaraokeMotion] hanya dibaca di fase gambar.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KaraokeText(words: KaraokeWords, clock: LyricsClock, colors: KaraokeColors, style: TextStyle) {
    val motion = rememberKaraokeMotion(words, clock)
    FlowRow(
        horizontalArrangement = if (style.textAlign == TextAlign.End) Arrangement.End else Arrangement.Start,
    ) {
        motion.words.forEach { word ->
            Row { word.forEach { glyph -> GlyphText(glyph, colors, style) } }
        }
    }
}

@Composable
private fun rememberKaraokeMotion(words: KaraokeWords, clock: LyricsClock): KaraokeMotion {
    val motion = remember(words) {
        // Posisi awal dan state gerak dibaca saat dibuat. Kalau komposisi
        // berlangganan ke situ, barisnya di-compose ulang begitu ia bergerak.
        Snapshot.withoutReadObservation {
            KaraokeMotion(karaokeGlyphs(words.words, words.lineEndMs), clock.progressMs())
        }
    }
    LaunchedEffect(motion, clock) { motion.follow(clock) }
    return motion
}

/** Minta frame hanya selama ada yang bergerak, lalu tidur sampai posisinya berubah. */
private suspend fun KaraokeMotion.follow(clock: LyricsClock) {
    while (true) {
        val durationScale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
        var seenMs = 0L
        val needsFrame = withFrameNanos { frame ->
            seenMs = clock.progressMs()
            onFrame(frame, seenMs, clock.isPlaying, durationScale)
        }
        if (!needsFrame) snapshotFlow { clock.progressMs() }.first { it != seenMs }
    }
}

/**
 * Satu potongan teks. [BasicText] mengurus ukuran dan semantics-nya, tapi
 * gambarnya diganti: warna sapuan dan cahaya berubah tiap frame, dan lewat
 * [TextStyle] keduanya berarti mengukur ulang teks.
 */
@Composable
private fun GlyphText(motion: GlyphMotion, colors: KaraokeColors, style: TextStyle) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null, referentialEqualityPolicy()) }
    BasicText(
        text = motion.glyph.text,
        style = style,
        onTextLayout = { layout = it },
        modifier = Modifier
            .graphicsLayer {
                scaleX = motion.scale
                scaleY = motion.scale
                translationY = motion.liftEm * style.fontSize.toPx()
                transformOrigin = BASELINE_ORIGIN
            }
            .drawWithContent { layout?.let { drawGlyph(it, motion, colors) } },
    )
}

/** Di kedua ujung progress cukup warna polos; gradien hanya untuk yang sedang disapu. */
private fun DrawScope.drawGlyph(layout: TextLayoutResult, motion: GlyphMotion, colors: KaraokeColors) {
    val progress = motion.progress
    val shadow = glowShadow(motion.glow, colors.sung, density)
    when {
        progress <= 0f -> drawText(layout, color = colors.pending, shadow = shadow)
        progress >= 1f -> drawText(layout, color = colors.sung, shadow = shadow)
        else -> drawText(layout, brush = wipeBrush(progress, colors), shadow = shadow)
    }
}

/** Gradien sapuan: warna "sudah" sampai tepi, transisi selebar [WIPE_EDGE], lalu warna "belum". */
private fun wipeBrush(progress: Float, colors: KaraokeColors): Brush {
    val edge = wipePosition(progress)
    return Brush.horizontalGradient(
        0f to colors.sung,
        edge.coerceIn(0f, 1f) to colors.sung,
        (edge + WIPE_EDGE).coerceIn(0f, 1f) to colors.pending,
        1f to colors.pending,
    )
}

/** Blur dalam dp lalu dikali [densityScale]: radius piksel mentah terlalu kecil di layar rapat. */
private fun glowShadow(glow: Float, color: Color, densityScale: Float): Shadow {
    if (glow < GLOW_VISIBLE) return Shadow.None
    return Shadow(
        color = color.copy(alpha = color.alpha * GLOW_MAX_ALPHA * glow),
        blurRadius = (GLOW_BASE_BLUR_DP + GLOW_EXTRA_BLUR_DP * glow) * densityScale,
    )
}
