package com.tglabs.spotivibe.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.tglabs.spotivibe.domain.UiState
import com.tglabs.spotivibe.ui.component.HeaderMenuActions
import com.tglabs.spotivibe.ui.theme.LocalSvColors
import com.tglabs.spotivibe.ui.theme.LocalSvWindow

/**
 * State-based router. NowPlayingScreen handles its own ambient bg.
 * Other states (Disconnected / Connecting / Idle / Error) use solid
 * sv.bg0 — no gradient, no glow, editorial flat surface.
 */
@Composable
fun MainScreen(
    state: UiState,
    /** Buka Settings → Notification access milik sistem. */
    onGrantAccess: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleRomanization: () -> Unit,
    onToggleOverlay: () -> Unit,
    onToggleDarkMode: () -> Unit,
    onBumpFontSize: (Int) -> Unit,
    menu: HeaderMenuActions,
    modifier: Modifier = Modifier,
) {
    val sv = LocalSvColors.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(sv.bg0),
    ) {
        when (state) {
            is UiState.NeedsAccess -> AccessScreen(onGrantAccess = onGrantAccess)
            is UiState.Idle -> EmptyState(kind = EmptyKind.Idle)
            is UiState.Playing -> {
                // Lebar, BUKAN orientasi. Orientasi tidak bisa membedakan HP
                // landscape dari tablet landscape.
                if (LocalSvWindow.current.isWide) {
                    NowPlayingTabletScreen(
                        state = state,
                        onTogglePlayPause = onTogglePlayPause,
                        onNext = onNext,
                        onPrevious = onPrevious,
                        onSeek = onSeek,
                        onToggleRomanization = onToggleRomanization,
                        onToggleOverlay = onToggleOverlay,
                        menu = menu,
                    )
                } else {
                    NowPlayingScreen(
                        state = state,
                        onTogglePlayPause = onTogglePlayPause,
                        onNext = onNext,
                        onPrevious = onPrevious,
                        onSeek = onSeek,
                        onToggleRomanization = onToggleRomanization,
                        onToggleOverlay = onToggleOverlay,
                        onToggleDarkMode = onToggleDarkMode,
                        onBumpFontSize = onBumpFontSize,
                        menu = menu,
                    )
                }
            }
        }
    }
}
