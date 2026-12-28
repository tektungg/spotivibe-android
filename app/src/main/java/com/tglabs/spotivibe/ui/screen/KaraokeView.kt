package com.tglabs.spotivibe.ui.screen

import com.tglabs.spotivibe.ui.theme.svSafeContent
import androidx.compose.foundation.layout.WindowInsetsSides
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.tglabs.spotivibe.ui.component.DurationText
import com.tglabs.spotivibe.ui.component.LyricsContent
import com.tglabs.spotivibe.ui.component.LyricsList
import com.tglabs.spotivibe.ui.component.LyricsListOptions
import com.tglabs.spotivibe.ui.component.MonoEyebrow
import com.tglabs.spotivibe.ui.component.ProgressTimeText
import com.tglabs.spotivibe.ui.component.ProgressTrackColors
import com.tglabs.spotivibe.ui.component.drawProgressTrack
import com.tglabs.spotivibe.ui.component.playedRatio
import com.tglabs.spotivibe.ui.theme.LocalSvColors
import com.tglabs.spotivibe.ui.theme.SvIcons
import com.tglabs.spotivibe.ui.theme.SvSpace
import com.tglabs.spotivibe.ui.theme.SvType

/** Keterangan lagu di tepi layar karaoke. Durasi 0 menyembunyikan garis posisi. */
@Immutable
data class KaraokeTrackInfo(val artist: String = "", val lang: String = "", val durationMs: Long = 0L)

/** Ukuran lirik terhadap setelan user, dan batas atasnya. */
private const val KARAOKE_FONT_SCALE = 1.7f
private const val KARAOKE_FONT_MAX_SP = 56

private val PROGRESS_THICKNESS = 1.dp

/**
 * Karaoke fullscreen — minimal chrome, lyrics fill screen.
 * - Top-left: mono "FULLSCREEN · {lang}" eyebrow + artist below.
 * - Top-right: 36dp hairline circle close X (backdrop tint).
 * - Center: oversized lyrics 1.7× user setting (cap 56sp).
 * - Bottom: 1px hairline progress + mono tabular elapsed/duration +
 *   subtle "tap × to exit" hint.
 *
 * Hides system bars via WindowCompat / WindowInsetsControllerCompat.
 * Restores on dispose (exit via X tap or hardware back).
 */
@Composable
fun KaraokeView(
    content: LyricsContent,
    track: KaraokeTrackInfo,
    /** Setelan ukuran font user, sebelum diperbesar untuk layar penuh. */
    fontSize: Int,
    onExit: () -> Unit,
) {
    HideSystemBars()
    BackHandler(onBack = onExit)

    val karaokeFontSize = (fontSize * KARAOKE_FONT_SCALE).toInt().coerceAtMost(KARAOKE_FONT_MAX_SP)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LocalSvColors.current.bg0),
    ) {
        // Lyrics fill the whole screen
        LyricsList(
            content = content,
            options = LyricsListOptions(fontSize = karaokeFontSize),
            modifier = Modifier.fillMaxSize(),
        )
        TrackMeta(
            track = track,
            modifier = Modifier
                .align(Alignment.TopStart)
                // Bar disembunyikan di mode ini, jadi insets tinggal cutout
                // (dan bar transien saat diusap). Padding desain tetap.
                .svSafeContent(WindowInsetsSides.Top + WindowInsetsSides.Start)
                .padding(top = SvSpace.s12, start = SvSpace.s5),
        )
        CloseButton(
            onClick = onExit,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .svSafeContent(WindowInsetsSides.Top + WindowInsetsSides.End)
                .padding(top = SvSpace.s12, end = SvSpace.s5),
        )
        KaraokeFooter(
            progressMs = content.progressMs,
            durationMs = track.durationMs,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .svSafeContent(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                .padding(start = SvSpace.s5, end = SvSpace.s5, bottom = SvSpace.s8),
        )
    }
}

/** Hide system bars on entry, restore on exit. */
@Composable
private fun HideSystemBars() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as Activity).window
        val insets = WindowCompat.getInsetsController(window, view)
        insets.hide(WindowInsetsCompat.Type.systemBars())
        insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose {
            insets.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

@Composable
private fun TrackMeta(track: KaraokeTrackInfo, modifier: Modifier) {
    val sv = LocalSvColors.current
    Column(modifier = modifier) {
        MonoEyebrow(
            text = if (track.lang.isNotBlank()) "FULLSCREEN · ${track.lang}" else "FULLSCREEN",
            color = sv.ink3,
        )
        if (track.artist.isNotBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = track.artist,
                style = SvType.H3.copy(fontSize = 14.sp),
                color = sv.ink2,
            )
        }
    }
}

@Composable
private fun CloseButton(onClick: () -> Unit, modifier: Modifier) {
    val sv = LocalSvColors.current
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(sv.bg2.copy(alpha = 0.6f))
            .border(1.dp, sv.rule, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = SvIcons.Close,
            contentDescription = "Exit fullscreen",
            tint = sv.ink1,
            modifier = Modifier.size(16.dp),
        )
    }
}

/** Garis posisi dengan waktunya, dan petunjuk keluar. */
@Composable
private fun KaraokeFooter(progressMs: () -> Long, durationMs: Long, modifier: Modifier) {
    val sv = LocalSvColors.current
    Column(modifier = modifier) {
        if (durationMs > 0L) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProgressTimeText(progressMs, sv.ink2)
                Spacer(modifier = Modifier.padding(start = SvSpace.s3))
                ProgressLine(progressMs, durationMs, Modifier.weight(1f))
                Spacer(modifier = Modifier.padding(start = SvSpace.s3))
                DurationText(durationMs, sv.ink3)
            }
            Spacer(modifier = Modifier.height(SvSpace.s2))
        }
        Text(
            text = "tap × to exit fullscreen",
            style = SvType.BodyItalic.copy(fontSize = 13.sp),
            color = sv.ink3,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ProgressLine(progressMs: () -> Long, durationMs: Long, modifier: Modifier) {
    val sv = LocalSvColors.current
    val colors = ProgressTrackColors(base = sv.rule, played = sv.accent)
    Spacer(
        modifier = modifier
            .height(PROGRESS_THICKNESS)
            .drawBehind {
                drawProgressTrack(playedRatio(progressMs(), durationMs), colors, PROGRESS_THICKNESS)
            },
    )
}
