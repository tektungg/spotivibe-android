package com.tglabs.spotivibe.ui.overlay

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.tglabs.spotivibe.domain.SyncedLine
import com.tglabs.spotivibe.domain.isInterlude
import com.tglabs.spotivibe.domain.lineSungEndMs
import com.tglabs.spotivibe.domain.wordEndOffsets
import com.tglabs.spotivibe.ui.theme.LocalSvColors
import com.tglabs.spotivibe.ui.theme.SvMotion
import com.tglabs.spotivibe.ui.theme.SvType

private const val IDLE_TEXT = "♪ Spotivibe"
private val MINI_LYRIC_STYLE: TextStyle =
    SvType.LyricPassive.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
private val MINI_ROMAJI_STYLE: TextStyle = SvType.Romanization.copy(fontSize = 11.sp)

/** Isi baris lirik di mini bar. */
@Immutable
internal data class MiniLyric(
    val lines: List<SyncedLine>,
    /** Baris yang ditampilkan, bisa lebih dulu dari baris aktif. */
    val index: Int,
    /** Sedang pratinjau: belum dinyanyikan, tampil redup. */
    val upcoming: Boolean,
    val romaji: String?,
    /** Judul lagu atau lirik polos, untuk lagu tanpa baris bertimer. */
    val fallback: String,
)

/** Teks mini bar: baris lirik yang bisa berjalan, atau teks pengganti yang diam. */
@Composable
internal fun MiniBarLyric(lyric: MiniLyric, clock: MarqueeClock, modifier: Modifier = Modifier) {
    val line = lyric.lines.getOrNull(lyric.index)
    Column(modifier) {
        if (line == null || line.isInterlude) {
            StaticLyric(if (line == null) lyric.fallback else "")
        } else {
            // key: baris baru mulai dari warnanya sendiri, bukan memudar dari warna baris lama.
            key(line.id, line.timeMs) { TimedLyric(line, lyric, clock) }
        }
    }
}

@Composable
private fun StaticLyric(text: String) {
    val sv = LocalSvColors.current
    Text(
        text = text.ifBlank { IDLE_TEXT },
        style = MINI_LYRIC_STYLE,
        color = if (text.isBlank()) sv.ink4 else sv.ink1,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun TimedLyric(line: SyncedLine, lyric: MiniLyric, clock: MarqueeClock) {
    val sv = LocalSvColors.current
    val light = tween<androidx.compose.ui.graphics.Color>(SvMotion.DurLine, easing = SvMotion.EaseOut)
    val color by animateColorAsState(if (lyric.upcoming) sv.ink3 else sv.ink1, light, label = "miniLyric")
    val romajiColor by animateColorAsState(if (lyric.upcoming) sv.ink4 else sv.accentDim, light, label = "miniRomaji")
    val timing = remember(lyric.lines, lyric.index) {
        MarqueeTiming(line.timeMs, lineSungEndMs(lyric.lines, lyric.index) ?: line.timeMs, wordEndOffsets(line))
    }
    MarqueeText(line.text, MINI_LYRIC_STYLE, color, timing, clock)
    if (lyric.romaji != null) {
        // Romanisasi tidak punya waktu per kata, jadi bergeser rata selama barisnya dinyanyikan.
        MarqueeText(lyric.romaji, MINI_ROMAJI_STYLE, romajiColor, timing.copy(wordEnds = emptyList()), clock)
    }
}
