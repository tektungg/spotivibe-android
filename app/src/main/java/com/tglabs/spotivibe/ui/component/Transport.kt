package com.tglabs.spotivibe.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.tglabs.spotivibe.domain.PlayerControls
import com.tglabs.spotivibe.ui.theme.LocalSvColors
import com.tglabs.spotivibe.ui.theme.SvIcons
import com.tglabs.spotivibe.ui.theme.SvSpace

/** Apa yang ditampilkan [Transport]. */
@Immutable
data class TransportState(
    /**
     * Posisi playback sebenarnya, TANPA offset lirik. Lambda supaya tick posisi
     * hanya menggambar ulang garis dan label waktunya.
     */
    val progressMs: () -> Long,
    val durationMs: Long,
    val isPaused: Boolean,
    /**
     * Tombol yang diizinkan player. Tombol yang tidak diizinkan tetap
     * tergambar tapi redup dan mati, supaya tata letak tidak bergeser saat
     * pindah player. Seek yang tidak diizinkan mematikan geser di slider.
     */
    val controls: PlayerControls = PlayerControls.Optimistic,
)

/** Geseran slider. Tiap geseran berakhir dengan tepat satu [onSeek] atau [onDragCancel]. */
@Immutable
data class SeekActions(
    /** Posisi di bawah jari, tiap kali jari bergerak. */
    val onDrag: (Long) -> Unit,
    /** Jari dilepas di posisi terakhir [onDrag]. */
    val onSeek: (Long) -> Unit,
    /** Geseran batal: kembalikan slider ke posisi lagu tanpa seek. */
    val onDragCancel: () -> Unit,
)

/** Tombol di bawah slider. */
@Immutable
data class TransportActions(
    val onTogglePlayPause: () -> Unit,
    val onNext: () -> Unit,
    val onPrevious: () -> Unit,
)

/**
 * Editorial transport. Minimal chrome:
 * - Hairline rule above
 * - Seek bar: mono tabular time labels left/right, 2px hairline track,
 *   accent-filled progress, 2×14dp vertical thumb (no circle)
 * - Buttons row: only prev / play / next centered. Play = 52dp accent
 *   circle dengan accent-ink icon. Prev/next = monoline icons in ink2.
 *
 * [compact] merapatkan jarak vertikal untuk panel pendek. Ukuran TOMBOL tidak
 * ikut mengecil: 44 dp sudah di bawah ambang target sentuh Material 48 dp, dan
 * mengecilkannya lagi menukar bug tata letak dengan bug aksesibilitas. Yang
 * dipangkas hanya padding.
 */
@Composable
fun Transport(
    state: TransportState,
    seek: SeekActions,
    actions: TransportActions,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val gap = if (compact) SvSpace.s2 else SvSpace.s4
    Column(modifier = modifier.fillMaxWidth()) {
        HairlineRule(modifier = Modifier.padding(bottom = gap))
        SeekRow(state, seek)
        Spacer(modifier = Modifier.height(gap))
        TransportButtons(
            isPaused = state.isPaused,
            controls = state.controls,
            actions = actions,
            modifier = Modifier.padding(bottom = if (compact) SvSpace.s2 else SvSpace.s5),
        )
    }
}

@Composable
private fun TransportButtons(
    isPaused: Boolean,
    controls: PlayerControls,
    actions: TransportActions,
    modifier: Modifier,
) {
    val sv = LocalSvColors.current
    Row(
        modifier = Modifier.fillMaxWidth().then(modifier),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SkipButton(SvIcons.Prev, "Previous", controls.canSkipPrevious, actions.onPrevious)
        Spacer(modifier = Modifier.width(SvSpace.s8))
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(sv.accent.dimUnless(controls.canPlayPause))
                .clickable(enabled = controls.canPlayPause, onClick = actions.onTogglePlayPause),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isPaused) SvIcons.Play else SvIcons.Pause,
                contentDescription = if (isPaused) "Play" else "Pause",
                tint = sv.accentInk,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(modifier = Modifier.width(SvSpace.s8))
        SkipButton(SvIcons.Next, "Next", controls.canSkipNext, actions.onNext)
    }
}

@Composable
private fun SkipButton(icon: ImageVector, contentDescription: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = LocalSvColors.current.ink2.dimUnless(enabled),
            modifier = Modifier.size(22.dp),
        )
    }
}

/** Kontrol yang tidak diizinkan player tetap terlihat, tapi jelas tidak aktif. */
private const val DISABLED_ALPHA = 0.3f

private fun Color.dimUnless(enabled: Boolean): Color =
    if (enabled) this else copy(alpha = alpha * DISABLED_ALPHA)
