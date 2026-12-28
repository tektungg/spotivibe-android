package com.tglabs.spotivibe.ui.component

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.tglabs.spotivibe.ui.theme.SvType

private const val MS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L

private val TimeStyle = SvType.MonoTabular.copy(fontSize = 11.sp)

/** Label waktu berjalan. Di-compose ulang sekali sedetik, bukan tiap tick posisi. */
@Composable
internal fun ProgressTimeText(progressMs: () -> Long, color: Color, modifier: Modifier = Modifier) {
    val seconds by remember(progressMs) { derivedStateOf { progressMs() / MS_PER_SECOND } }
    Text(text = formatPlaybackTime(seconds * MS_PER_SECOND), style = TimeStyle, color = color, modifier = modifier)
}

/** Label durasi, gayanya sama dengan [ProgressTimeText]. */
@Composable
internal fun DurationText(
    durationMs: Long,
    color: Color,
    modifier: Modifier = Modifier,
    textAlign: TextAlign? = null,
) {
    Text(
        text = formatPlaybackTime(durationMs),
        style = TimeStyle,
        color = color,
        modifier = modifier,
        textAlign = textAlign,
    )
}

/** "1:14". Posisi negatif dianggap nol. */
internal fun formatPlaybackTime(ms: Long): String {
    val totalSeconds = (ms / MS_PER_SECOND).coerceAtLeast(0)
    return "%d:%02d".format(totalSeconds / SECONDS_PER_MINUTE, totalSeconds % SECONDS_PER_MINUTE)
}
