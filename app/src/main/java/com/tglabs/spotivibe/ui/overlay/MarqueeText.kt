package com.tglabs.spotivibe.ui.overlay

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.tglabs.spotivibe.domain.MarqueeBox
import com.tglabs.spotivibe.domain.MarqueeKnot
import com.tglabs.spotivibe.domain.MarqueeWord
import com.tglabs.spotivibe.domain.marqueeKnots
import com.tglabs.spotivibe.domain.marqueeOffsetAt
import com.tglabs.spotivibe.domain.msUntilMarqueeMoves
import kotlinx.coroutines.delay

/** Waktu nyanyi satu baris, bahan gerak [MarqueeText]. */
@Immutable
internal data class MarqueeTiming(
    val startMs: Long,
    val endMs: Long,
    /** Lihat `wordEndOffsets`. Kosong = geser rata sepanjang baris. */
    val wordEnds: List<Pair<Int, Long>> = emptyList(),
)

/** Sumber waktu gerak. [version] berubah saat player melapor, supaya seek dan pause langsung terbaca. */
@Immutable
internal data class MarqueeClock(val positionMs: () -> Long, val isPaused: Boolean, val version: Any?)

/** Lebar pudar di tepi, sekaligus jarak aman kata aktif dari tepi kanan. */
private val EDGE_FADE = 14.dp

/** Tidur terlama di antara dua gerakan. Menjaga responsif terhadap perubahan offset. */
private const val MAX_HOLD_MS = 250L

/**
 * Teks satu baris yang bergeser mengikuti nyanyian kalau tidak muat. Teks yang
 * muat tidak bergerak dan tidak meminta frame sama sekali.
 */
@Composable
internal fun MarqueeText(text: String, style: TextStyle, color: Color, timing: MarqueeTiming, clock: MarqueeClock) {
    var visiblePx by remember { mutableIntStateOf(0) }
    var layout by remember(text, style) { mutableStateOf<TextLayoutResult?>(null) }
    val fadePx = with(LocalDensity.current) { EDGE_FADE.toPx() }
    val knots = remember(layout, visiblePx, timing) {
        layout?.takeIf { visiblePx > 0 }?.let { knotsFor(it, visiblePx.toFloat(), fadePx, timing) }.orEmpty()
    }
    val offset = marqueeOffset(knots, clock)

    Box(
        Modifier
            .fillMaxWidth()
            .onSizeChanged { visiblePx = it.width }
            .clipToBounds()
            .edgeFade(enabled = knots.isNotEmpty(), fadePx = fadePx, offset = offset) { knots.last().offsetPx },
    ) {
        Text(
            text = text,
            style = style,
            color = color,
            maxLines = 1,
            softWrap = false,
            onTextLayout = { layout = it },
            modifier = Modifier
                .wrapContentWidth(Alignment.Start, unbounded = true)
                .graphicsLayer { translationX = -offset() },
        )
    }
}

private fun knotsFor(layout: TextLayoutResult, visiblePx: Float, leadPx: Float, timing: MarqueeTiming): List<MarqueeKnot> {
    val length = layout.layoutInput.text.length
    val words = timing.wordEnds
        .filter { (end, _) -> end in 1..length }
        .map { (end, startMs) -> MarqueeWord(layout.getBoundingBox(end - 1).right, startMs) }
    return marqueeKnots(MarqueeBox(layout.size.width.toFloat(), visiblePx, leadPx), timing.startMs, timing.endMs, words)
}

/** Offset sebagai lambda, dibaca di fase gambar saja: baris tidak recompose tiap frame. */
@Composable
private fun marqueeOffset(knots: List<MarqueeKnot>, clock: MarqueeClock): () -> Float {
    val state = remember(knots) { mutableFloatStateOf(marqueeOffsetAt(knots, clock.positionMs())) }
    val position by rememberUpdatedState(clock.positionMs)
    LaunchedEffect(knots, clock.isPaused, clock.version) {
        if (knots.isEmpty()) return@LaunchedEffect
        state.floatValue = marqueeOffsetAt(knots, position())
        while (!clock.isPaused) {
            val wait = msUntilMarqueeMoves(knots, position()) ?: break
            if (wait > 0) delay(wait.coerceAtMost(MAX_HOLD_MS)) else withFrameMillis { }
            state.floatValue = marqueeOffsetAt(knots, position())
        }
        state.floatValue = marqueeOffsetAt(knots, position())
    }
    return state::floatValue
}

/** Pudarkan tepi yang masih menyembunyikan teks. */
private fun Modifier.edgeFade(enabled: Boolean, fadePx: Float, offset: () -> Float, end: () -> Float): Modifier {
    if (!enabled) return this
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        if (offset() > 0f) {
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), 0f, fadePx), blendMode = BlendMode.DstIn)
        }
        if (offset() < end()) {
            val colors = listOf(Color.Black, Color.Transparent)
            drawRect(Brush.horizontalGradient(colors, size.width - fadePx, size.width), blendMode = BlendMode.DstIn)
        }
    }
}
