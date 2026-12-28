package com.tglabs.spotivibe.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tglabs.spotivibe.domain.LyricsState
import com.tglabs.spotivibe.domain.UiState
import com.tglabs.spotivibe.ui.component.HeaderMenuActions
import com.tglabs.spotivibe.ui.component.PlayerSectionActions
import com.tglabs.spotivibe.ui.component.SongSyncDialog
import com.tglabs.spotivibe.ui.screen.LyricsSearchActions
import com.tglabs.spotivibe.ui.screen.LyricsSearchModel
import com.tglabs.spotivibe.ui.screen.LyricsSearchScreen
import com.tglabs.spotivibe.ui.screen.MainScreen
import com.tglabs.spotivibe.ui.screen.SettingsScreen
import com.tglabs.spotivibe.ui.theme.SpotivibeTheme
import com.tglabs.spotivibe.ui.vm.SpotivibeViewModel
import kotlinx.coroutines.flow.Flow

/** Aksi yang hanya bisa dikerjakan Activity: membuka layar sistem. */
class ActivityActions(
    val openNotificationAccess: () -> Unit,
    val toggleOverlay: () -> Unit,
    val copyDebugReport: () -> Unit,
    val shareDebugReport: () -> Unit,
)

/** Layar yang sedang tampil. Disimpan sebagai nama supaya lolos rotasi. */
private enum class Route { Main, Settings, Search }

/**
 * Akar UI: tema dan pilihan layar.
 *
 * Dulu seluruh routing ini tinggal di `MainActivity.onCreate`. Dipisah supaya
 * Activity cuma mengurus hal yang memang miliknya (izin, layar sistem), dan
 * tiap layar disusun di fungsinya sendiri.
 */
@Composable
fun AppRoot(viewModel: SpotivibeViewModel, darkModeFlow: Flow<Boolean>, actions: ActivityActions) {
    // Default true sambil DataStore memuat, supaya cold start tidak berkedip terang.
    val darkMode by darkModeFlow.collectAsState(initial = true)
    val state = viewModel.uiState.collectAsStateWithLifecycle().value
    // Accent dinamis per lagu dari PlaybackController, diteruskan ke tema supaya
    // LocalSvColors.current.accent selalu mengikuti lagu yang sedang diputar.
    val accent = (state as? UiState.Playing)?.accentColor
    SpotivibeTheme(darkTheme = darkMode, accent = accent) {
        var route by rememberSaveable { mutableStateOf(Route.Main) }
        val playing = state as? UiState.Playing
        when {
            route == Route.Search && playing != null ->
                SearchRoute(viewModel, playing, onClose = { route = Route.Main })
            route == Route.Settings ->
                SettingsRoute(viewModel, state, actions, onClose = { route = Route.Main })
            else -> MainRoute(
                viewModel = viewModel,
                state = state,
                actions = actions,
                onNavigate = { route = it },
            )
        }
    }
}

@Composable
private fun SearchRoute(viewModel: SpotivibeViewModel, playing: UiState.Playing, onClose: () -> Unit) {
    val close = {
        onClose()
        viewModel.resetSearch()
    }
    LyricsSearchScreen(
        model = LyricsSearchModel(
            initialTitle = playing.track.title,
            initialArtist = playing.track.artist,
            state = viewModel.searchState.collectAsStateWithLifecycle().value,
            hasRememberedOverride = viewModel.hasRememberedOverride.collectAsStateWithLifecycle().value,
            sources = viewModel.sourcePicker.collectAsStateWithLifecycle().value,
        ),
        actions = LyricsSearchActions(
            onSearch = { t, a -> viewModel.searchLyrics(t, a) },
            onPick = { hasil, ingat ->
                viewModel.applySearchResult(hasil, ingat)
                close()
            },
            onForget = {
                viewModel.forgetOverride()
                close()
            },
            onBack = close,
            onPickSource = { entry, ingat -> viewModel.pickSource(entry, ingat, onApplied = close) },
        ),
    )
}

@Composable
private fun SettingsRoute(
    viewModel: SpotivibeViewModel,
    state: UiState,
    actions: ActivityActions,
    onClose: () -> Unit,
) {
    SettingsScreen(
        state = state,
        onBack = onClose,
        onToggleDarkMode = { viewModel.toggleDarkMode() },
        onSetFontSize = { size -> viewModel.setFontSize(size) },
        playerActions = PlayerSectionActions(
            onOpenAccess = actions.openNotificationAccess,
            onCopyReport = actions.copyDebugReport,
            onShareReport = actions.shareDebugReport,
        ),
        onSetLyricsOffsetMs = { ms -> viewModel.setLyricsOffsetMs(ms) },
        onSetDeviceOffsetMs = { ms -> viewModel.setDeviceOffsetMs(ms) },
        onSetLineSpacing = { dp -> viewModel.setLineSpacing(dp) },
        onToggleHighContrast = { viewModel.toggleHighContrast() },
        onToggleSmoothScroll = { viewModel.toggleSmoothScroll() },
        onToggleHaptic = { viewModel.toggleHaptic() },
        onToggleLyricEffects = { viewModel.toggleLyricEffects() },
        communitySources = viewModel.communitySources.collectAsStateWithLifecycle().value,
        onToggleCommunitySources = { viewModel.toggleCommunitySources() },
        lyricsStats = viewModel.lyricsStats.collectAsStateWithLifecycle().value,
        onResetLyricsStats = { viewModel.resetLyricsStats() },
    )
}

@Composable
private fun MainRoute(
    viewModel: SpotivibeViewModel,
    state: UiState,
    actions: ActivityActions,
    onNavigate: (Route) -> Unit,
) {
    var showSongSync by rememberSaveable { mutableStateOf(false) }
    val hasSaved = viewModel.hasRememberedOverride.collectAsStateWithLifecycle().value
    val playing = state as? UiState.Playing
    val canReject = (playing?.lyricsState as? LyricsState.Ready)?.result?.answerId != null
    MainScreen(
        state = state,
        onGrantAccess = actions.openNotificationAccess,
        onTogglePlayPause = { viewModel.togglePlayPause() },
        onNext = { viewModel.next() },
        onPrevious = { viewModel.previous() },
        onSeek = { positionMs -> viewModel.seekTo(positionMs) },
        onToggleRomanization = { viewModel.toggleRomanization() },
        onToggleOverlay = actions.toggleOverlay,
        onToggleDarkMode = { viewModel.toggleDarkMode() },
        onBumpFontSize = { delta -> viewModel.bumpFontSize(delta) },
        menu = HeaderMenuActions(
            onSearchLyrics = { onNavigate(Route.Search) },
            onOpenSettings = { onNavigate(Route.Settings) },
            onSyncSong = { showSongSync = true },
            // Lirik tersimpan punya pintunya sendiri: "Forget saved lyrics".
            onWrongLyrics = { viewModel.rejectShownLyrics() }.takeIf { canReject && !hasSaved },
            onFetchAgain = { viewModel.fetchLyricsAgain() }.takeIf { !hasSaved },
            showForgetOverride = hasSaved,
            onForgetOverride = { viewModel.forgetOverride() },
        ),
    )
    if (showSongSync && playing != null) {
        SongSyncDialog(
            title = playing.track.title,
            songOffsetMs = playing.syncOffsets.songMs,
            onChange = { ms -> viewModel.setSongOffsetMs(ms) },
            onDismiss = { showSongSync = false },
        )
    }
}
