package com.tglabs.spotivibe.ui.component

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.tglabs.spotivibe.domain.SyncedWord

/**
 * Highlight per kata tanpa efek: kata yang sudah dinyanyikan memakai warna
 * [KaraokeColors.sung] + Medium, sisanya [KaraokeColors.pending] + Normal.
 * Hanya di-compose ulang saat ada kata baru yang dinyanyikan, bukan tiap tick.
 */
@Composable
internal fun WordHighlightText(
    words: List<SyncedWord>,
    progressMs: () -> Long,
    colors: KaraokeColors,
    style: TextStyle,
) {
    val sungCount by remember(words, progressMs) {
        derivedStateOf { sungWordCount(words, progressMs()) }
    }
    Text(text = highlightedWords(words, sungCount, colors), style = style)
}

/** Banyaknya kata yang sudah mulai dinyanyikan pada [progressMs]. */
internal fun sungWordCount(words: List<SyncedWord>, progressMs: Long): Int =
    words.count { it.timeMs <= progressMs }

/**
 * Waktu mulai kata terakhir dari [sungCount] kata yang sudah dinyanyikan, atau
 * null kalau belum ada. Menurut waktu, bukan urutan: suku kata TTML boleh
 * ditulis tidak berurutan.
 */
internal fun lastSungStartMs(words: List<SyncedWord>, sungCount: Int): Long? =
    words.map { it.timeMs }.sorted().getOrNull(sungCount - 1)

private fun highlightedWords(words: List<SyncedWord>, sungCount: Int, colors: KaraokeColors): AnnotatedString {
    val sungUntilMs = lastSungStartMs(words, sungCount)
    return buildAnnotatedString {
        words.forEach { word ->
            val isSung = sungUntilMs != null && word.timeMs <= sungUntilMs
            val span = SpanStyle(
                color = if (isSung) colors.sung else colors.pending,
                fontWeight = if (isSung) FontWeight.Medium else FontWeight.Normal,
            )
            withStyle(span) { append(word.text) }
        }
    }
}
