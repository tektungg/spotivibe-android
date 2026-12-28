package com.tglabs.spotivibe.ui.vm

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.tglabs.spotivibe.data.PlaybackController
import com.tglabs.spotivibe.data.PreferencesRepository
import com.tglabs.spotivibe.domain.LyricsResult
import com.tglabs.spotivibe.domain.PlayerControls
import com.tglabs.spotivibe.domain.SyncOffsets
import com.tglabs.spotivibe.domain.UiState
import com.tglabs.spotivibe.data.supportedScripts
import com.tglabs.spotivibe.domain.hasRomanizableText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SpotivibeViewModel(
    private val controller: PlaybackController,
    private val preferencesRepository: PreferencesRepository,
    private val lyricsRepository: com.tglabs.spotivibe.data.LyricsRepository,
    private val overrideRepository: com.tglabs.spotivibe.data.LyricsOverrideRepository,
    private val rejectionRepository: com.tglabs.spotivibe.data.LyricRejectionRepository,
) : ViewModel() {

    // ── Pencarian lirik manual ───────────────────────────────────

    private val _searchState =
        MutableStateFlow<com.tglabs.spotivibe.domain.LyricsSearchState>(
            com.tglabs.spotivibe.domain.LyricsSearchState.Idle
        )
    val searchState: StateFlow<com.tglabs.spotivibe.domain.LyricsSearchState> =
        _searchState.asStateFlow()

    /**
     * Apakah lagu yang sedang diputar punya lirik tersimpan permanen.
     *
     * Ikut `revision` karena override disimpan di ConcurrentHashMap yang tidak
     * bisa diobservasi sendiri; tanpa itu menu tidak akan pernah menyadari
     * pilihan baru sampai lagunya berganti.
     */
    val hasRememberedOverride: StateFlow<Boolean> = combine(
        controller.track,
        overrideRepository.revision,
    ) { track, _ ->
        track?.id?.let { overrideRepository.isRemembered(it) } ?: false
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), false)

    fun searchLyrics(title: String, artist: String) {
        viewModelScope.launch {
            _searchState.value = com.tglabs.spotivibe.domain.LyricsSearchState.Loading
            _searchState.value = lyricsRepository.searchLyrics(title, artist)
        }
    }

    fun resetSearch() {
        _searchState.value = com.tglabs.spotivibe.domain.LyricsSearchState.Idle
    }

    /**
     * Terapkan lirik pilihan user ke track yang sedang diputar.
     *
     * Hasil pencarian dipasang ke track SPOTIFY yang sedang diputar, bukan ke
     * track milik entry LRCLIB. Itu seluruh gunanya: menghubungkan lagu yang
     * metadatanya tidak cocok dengan lirik yang benar.
     */
    fun applySearchResult(
        result: com.tglabs.spotivibe.domain.LyricsSearchResult,
        remember: Boolean,
    ) {
        val trackId = controller.track.value?.id ?: return
        viewModelScope.launch {
            overrideRepository.apply(
                trackId = trackId,
                result = result.result.copy(trackId = trackId),
                lrclibId = result.lrclibId,
                remember = remember,
            )
            controller.reloadLyrics()
        }
    }

    // ── Pemilih sumber ───────────────────────────────────────────

    private val _askingSource = MutableStateFlow<com.tglabs.spotivibe.domain.ProviderId?>(null)

    /** Sumber lirik lagu aktif untuk pemilih di layar pencarian. */
    val sourcePicker: StateFlow<com.tglabs.spotivibe.domain.SourcePickerModel> = combine(
        controller.sourceReport,
        controller.track,
        preferencesRepository.communitySources,
        _askingSource,
        controller.lyrics,
    ) { report, track, community, asking, showing ->
        com.tglabs.spotivibe.domain.sourcePickerModel(report, track?.id.orEmpty(), community, asking, showing)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), com.tglabs.spotivibe.domain.SourcePickerModel())

    /**
     * Pakai lirik dari [entry] untuk lagu yang sedang diputar. Sumber yang
     * belum punya jawaban ditanya dulu; kalau ternyata kosong, tidak ada yang
     * diterapkan dan barisnya cukup diperbarui. [onApplied] dipanggil hanya
     * kalau lirik benar-benar diterapkan, supaya layar bisa ditutup.
     */
    fun pickSource(entry: com.tglabs.spotivibe.domain.SourceEntry, remember: Boolean, onApplied: () -> Unit) {
        val track = controller.track.value ?: return
        if (_askingSource.value != null) return
        viewModelScope.launch {
            val chosen = entry.result?.let { entry } ?: run {
                _askingSource.value = entry.id
                try {
                    lyricsRepository.askSource(entry.id, track.toQuery())
                } finally {
                    _askingSource.value = null
                }
            }
            val result = chosen.result ?: return@launch
            overrideRepository.apply(
                trackId = track.id,
                result = result.copy(trackId = track.id),
                lrclibId = com.tglabs.spotivibe.domain.NO_LRCLIB_ID,
                remember = remember,
            )
            controller.reloadLyrics()
            onApplied()
        }
    }

    private fun com.tglabs.spotivibe.domain.NowPlaying.toQuery() =
        com.tglabs.spotivibe.data.provider.TrackQuery(id, title, artist, album, durationMs)

    fun forgetOverride() {
        val trackId = controller.track.value?.id ?: return
        viewModelScope.launch {
            overrideRepository.forget(trackId)
            controller.reloadLyrics()
        }
    }

    // ── Lirik salah ──────────────────────────────────────────────

    /**
     * Tolak lirik yang sedang tampil untuk lagu ini, lalu cari penggantinya.
     * Pilihan sesi ikut dilepas; kalau tidak, ia terus menang atas hasil baru.
     */
    fun rejectShownLyrics() {
        val shown = controller.lyrics.value ?: return
        val answerId = shown.answerId ?: return
        val trackId = controller.track.value?.id?.takeIf { it == shown.trackId } ?: return
        viewModelScope.launch {
            rejectionRepository.reject(trackId, answerId)
            overrideRepository.forget(trackId)
            controller.reloadLyrics(forceRefresh = true, discardShown = true)
        }
    }

    /** Lupakan semua penolakan untuk lagu ini dan tanya semua sumber lagi, melewati cache. */
    fun fetchLyricsAgain() {
        val trackId = controller.track.value?.id ?: return
        viewModelScope.launch {
            rejectionRepository.clear(trackId)
            overrideRepository.forget(trackId)
            controller.reloadLyrics(forceRefresh = true, discardShown = true)
        }
    }

    /**
     * Combine 8 flows → UiState. Accent dihitung di PlaybackController (off main)
     * jadi ViewModel cuma forward — tidak ada heavy compute di Main thread.
     */
    val uiState: StateFlow<UiState> = combine(
        listOf(
            controller.hasAccess,
            controller.track,
            controller.albumBitmap,
            controller.lyricsState,
            controller.currentLineIndex,
            controller.romaji,
            controller.accent,
            controller.controls,
            preferencesRepository.romanizationEnabled,
            preferencesRepository.overlayEnabled,
            preferencesRepository.darkMode,
            preferencesRepository.lyricsFontSize,
            controller.syncOffsets,
            preferencesRepository.lineSpacing,
            preferencesRepository.highContrast,
            preferencesRepository.smoothScroll,
            preferencesRepository.hapticEnabled,
            controller.isOnline,
            preferencesRepository.lyricEffects,
            controller.playerLabel,
            controller.sourceReport,
        )
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val hasAccess = values[0] as Boolean
        val track = values[1] as com.tglabs.spotivibe.domain.NowPlaying?
        val bitmap = values[2] as Bitmap?
        val lyricsState = values[3] as com.tglabs.spotivibe.domain.LyricsState
        val currentLineIndex = values[4] as Int
        val romaji = values[5] as Map<Int, String?>
        val accent = values[6] as Color?
        val controls = values[7] as PlayerControls
        val romaEnabled = values[8] as Boolean
        val overlayEnabled = values[9] as Boolean
        val darkMode = values[10] as Boolean
        val fontSize = values[11] as Int
        val syncOffsets = values[12] as SyncOffsets
        val lineSpacing = values[13] as Int
        val highContrast = values[14] as Boolean
        val smoothScroll = values[15] as Boolean
        val haptic = values[16] as Boolean
        val isOnline = values[17] as Boolean
        val lyricEffects = values[18] as Boolean
        val playerLabel = values[19] as String?
        val sourceReport = values[20] as com.tglabs.spotivibe.domain.SourceReport?

        when {
            !hasAccess -> UiState.NeedsAccess
            else -> track?.let { t ->
                val synced = (lyricsState as? com.tglabs.spotivibe.domain.LyricsState.Ready)
                    ?.result?.synced
                // Script yang didukung VARIAN ini, bukan semua script.
                // `lite` tanpa kamus Jepang tidak boleh menawarkan tombolnya.
                val canRoma = synced?.let {
                    hasRomanizableText(it.map { l -> l.text }, supportedScripts())
                } ?: false
                UiState.Playing(
                    track = t,
                    albumBitmap = bitmap,
                    accentColor = accent,
                    lyricsState = lyricsState,
                    currentLineIndex = currentLineIndex,
                    canRomanize = canRoma,
                    romanizationEnabled = romaEnabled,
                    romaji = romaji,
                    overlayEnabled = overlayEnabled,
                    darkMode = darkMode,
                    lyricsFontSize = fontSize,
                    controls = controls,
                    playerLabel = playerLabel,
                    sourceReport = sourceReport,
                    syncOffsets = syncOffsets,
                    lineSpacing = lineSpacing,
                    highContrast = highContrast,
                    smoothScroll = smoothScroll,
                    hapticEnabled = haptic,
                    isOnline = isOnline,
                    lyricEffects = lyricEffects,
                )
            } ?: UiState.Idle
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        // Dari izin yang sudah diketahui, supaya layar izin tidak berkedip
        // sesaat di setiap cold start untuk user yang sudah memberinya.
        initialValue = if (controller.hasAccess.value) UiState.Idle else UiState.NeedsAccess,
    )

    fun togglePlayPause() {
        val state = uiState.value
        if (state is UiState.Playing) {
            if (state.track.isPaused) controller.play() else controller.pause()
        }
    }
    fun next() = controller.skipNext()
    fun previous() = controller.skipPrevious()
    fun seekTo(positionMs: Long) = controller.seekTo(positionMs)

    /** Baca ulang izin notification access. Dipanggil di onResume. */
    fun refreshAccess() = controller.refreshAccess()

    fun toggleRomanization() {
        viewModelScope.launch {
            val current = (uiState.value as? UiState.Playing)?.romanizationEnabled ?: false
            preferencesRepository.setRomanizationEnabled(!current)
        }
    }

    fun setOverlayEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setOverlayEnabled(enabled)
        }
    }

    fun toggleDarkMode() {
        viewModelScope.launch {
            val current = (uiState.value as? UiState.Playing)?.darkMode ?: true
            preferencesRepository.setDarkMode(!current)
        }
    }

    fun bumpFontSize(delta: Int) {
        viewModelScope.launch {
            preferencesRepository.bumpLyricsFontSize(delta)
        }
    }

    /** Direct set font size — dipakai oleh slider di SettingsScreen */
    fun setFontSize(size: Int) {
        viewModelScope.launch {
            preferencesRepository.setLyricsFontSize(size)
        }
    }

    // ── Lyrics tuning + UX preferences (Improvement set) ──
    fun setLyricsOffsetMs(ms: Int) {
        viewModelScope.launch { preferencesRepository.setLyricsOffsetMs(ms) }
    }

    /** Koreksi sync khusus lagu yang sedang diputar. */
    fun setSongOffsetMs(ms: Int) {
        viewModelScope.launch { controller.setSongOffsetMs(ms) }
    }

    /** Koreksi sync khusus perangkat output aktif (mobil, earbud, speaker). */
    fun setDeviceOffsetMs(ms: Int) {
        viewModelScope.launch { controller.setDeviceOffsetMs(ms) }
    }

    fun setLineSpacing(dp: Int) {
        viewModelScope.launch { preferencesRepository.setLineSpacing(dp) }
    }

    fun toggleHighContrast() {
        viewModelScope.launch {
            val current = (uiState.value as? UiState.Playing)?.highContrast ?: false
            preferencesRepository.setHighContrast(!current)
        }
    }

    fun toggleSmoothScroll() {
        viewModelScope.launch {
            val current = (uiState.value as? UiState.Playing)?.smoothScroll ?: true
            preferencesRepository.setSmoothScroll(!current)
        }
    }

    /** Statistik lirik untuk ditampilkan di Settings. */
    val lyricsStats: StateFlow<com.tglabs.spotivibe.domain.LyricsStats> =
        preferencesRepository.lyricsStats.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = com.tglabs.spotivibe.domain.LyricsStats(),
        )

    fun resetLyricsStats() {
        viewModelScope.launch { preferencesRepository.resetLyricsStats() }
    }

    /** Setelan sumber komunitas, untuk Settings. */
    val communitySources: StateFlow<Boolean> = preferencesRepository.communitySources
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), true)

    fun toggleCommunitySources() {
        viewModelScope.launch {
            preferencesRepository.setCommunitySources(!communitySources.value)
        }
    }

    fun toggleLyricEffects() {
        viewModelScope.launch {
            val current = (uiState.value as? UiState.Playing)?.lyricEffects ?: true
            preferencesRepository.setLyricEffects(!current)
        }
    }

    fun toggleHaptic() {
        viewModelScope.launch {
            val current = (uiState.value as? UiState.Playing)?.hapticEnabled ?: true
            preferencesRepository.setHapticEnabled(!current)
        }
    }

    class Factory(
        private val controller: PlaybackController,
        private val preferencesRepository: PreferencesRepository,
        private val lyricsRepository: com.tglabs.spotivibe.data.LyricsRepository,
        private val overrideRepository: com.tglabs.spotivibe.data.LyricsOverrideRepository,
        private val rejectionRepository: com.tglabs.spotivibe.data.LyricRejectionRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SpotivibeViewModel(
                controller,
                preferencesRepository,
                lyricsRepository,
                overrideRepository,
                rejectionRepository,
            ) as T
        }
    }
}
