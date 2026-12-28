package com.tglabs.spotivibe.ui.screen

import com.tglabs.spotivibe.ui.theme.svSafeContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tglabs.spotivibe.domain.UiState
import com.tglabs.spotivibe.domain.seekTargetMs
import com.tglabs.spotivibe.ui.component.AmbientBg
import com.tglabs.spotivibe.ui.component.CoverActions
import com.tglabs.spotivibe.ui.component.HeaderMenuActions
import com.tglabs.spotivibe.ui.component.LineInteraction
import com.tglabs.spotivibe.ui.component.LyricsContent
import com.tglabs.spotivibe.ui.component.LyricsList
import com.tglabs.spotivibe.ui.component.lyricsOptions
import com.tglabs.spotivibe.ui.component.NPHeader
import com.tglabs.spotivibe.ui.component.SeekActions
import com.tglabs.spotivibe.ui.component.SelectionActionBar
import com.tglabs.spotivibe.ui.component.SelectionHeader
import com.tglabs.spotivibe.ui.component.Transport
import com.tglabs.spotivibe.ui.component.TransportActions
import com.tglabs.spotivibe.ui.component.TransportState
import com.tglabs.spotivibe.ui.component.rememberPlaybackPosition
import com.tglabs.spotivibe.ui.theme.AccentDefault
import com.tglabs.spotivibe.ui.theme.LocalSvColors
import com.tglabs.spotivibe.ui.theme.SvSpace
import com.tglabs.spotivibe.ui.theme.SvType
import com.tglabs.spotivibe.ui.theme.SpotivibeTheme
import com.tglabs.spotivibe.ui.theme.AccentLock
import com.tglabs.spotivibe.util.LyricShareCard

/**
 * NowPlayingScreen — orchestrator. Layout per orientation:
 *
 * Portrait:
 *  ┌────────────────────────┐
 *  │ NPHeader / Selection   │
 *  │ ─── hairline ──────────│
 *  │                        │
 *  │ LyricsList             │
 *  │                        │
 *  │ ─── hairline ──────────│
 *  │ Transport / Selection  │
 *  └────────────────────────┘
 *
 * Landscape: see NowPlayingTabletScreen (TBD task 17).
 *
 * Background = AmbientBg di belakang semua. Theme di-wrap dengan accent
 * dinamis dari state.accentColor → AccentLock.lockedAccent() (sudah di
 * controller, jadi pass langsung).
 */
@Composable
fun NowPlayingScreen(
    state: UiState.Playing,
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
    // Theme wrapping dipindahkan ke MainActivity — di sini cukup baca SvColors
    val sv = LocalSvColors.current
    val track = state.track
    val context = LocalContext.current

    // rawMs = posisi playback sebenarnya, untuk slider transport.
    // lyricsMs = posisi setelah koreksi offset, untuk highlight per-kata. Baris
    // aktif TIDAK dihitung di sini lagi; datang dari state.currentLineIndex
    // supaya sama persis dengan notification + overlay. Keduanya diteruskan
    // sebagai lambda dan tidak dibaca di sini: tick 200 ms yang dibaca di badan
    // layar meng-compose ulang seluruh layar.
    val position = rememberPlaybackPosition(track, state.syncOffsets.totalMs)
    val lyricsContent = LyricsContent(state.lyricsState, state.currentLineIndex, position.lyricsMs, state.romaji)

    // ── Karaoke fullscreen state ──
    var karaokeMode by remember { mutableStateOf(false) }
    if (karaokeMode) {
        KaraokeView(
            content = lyricsContent,
            track = KaraokeTrackInfo(artist = track.artist, durationMs = track.durationMs),
            fontSize = state.lyricsFontSize,
            onExit = { karaokeMode = false },
        )
        return
    }

    // ── Selection mode state ──
    // Diidentifikasi lewat SyncedLine.id, bukan timeMs. Dengan timeMs, memilih
    // satu baris ikut memilih kembarannya yang timestamp-nya sama.
    var selectedIds by remember(track.id) { mutableStateOf<Set<Int>>(emptySet()) }
    val isSelecting = selectedIds.isNotEmpty()
    val maxSelect = 5
    BackHandler(enabled = isSelecting) { selectedIds = emptySet() }

    val toggleSelect: (Int) -> Unit = { id ->
        selectedIds = when {
            selectedIds.contains(id)     -> selectedIds - id
            selectedIds.size < maxSelect -> selectedIds + id
            else                         -> selectedIds
        }
    }
    val handleLineTap: (com.tglabs.spotivibe.domain.SyncedLine) -> Unit = { line ->
        // Seek dikompensasi offset. Tanpa ini, dengan offset non-nol tap baris
        // mendarat di posisi yang justru membuat baris BERIKUTNYA yang aktif,
        // karena progress lirik = posisi + offset.
        if (isSelecting) toggleSelect(line.id)
        else onSeek(seekTargetMs(line.timeMs, state.syncOffsets.totalMs))
    }
    val handleLineLongPress: (com.tglabs.spotivibe.domain.SyncedLine) -> Unit = { line ->
        if (isSelecting) toggleSelect(line.id)
        else selectedIds = setOf(line.id)
    }

    val handleShareSelected: () -> Unit = handleShare@{
        val synced = state.lyrics?.synced ?: return@handleShare
        val ordered = synced
            .filter { it.id in selectedIds }
            .sortedBy { it.id }
            .map { line ->
                LyricShareCard.Entry(
                    text = line.text,
                    romaji = state.romaji[line.id],
                )
            }
        if (ordered.isEmpty()) return@handleShare
        LyricShareCard.shareLines(
            context = context,
            entries = ordered,
            title = track.title,
            artist = track.artist,
            accentArgb = (state.accentColor ?: AccentDefault).toArgb(),
        )
        selectedIds = emptySet()
    }

    Box(modifier = modifier.fillMaxSize()) {
        // ── AmbientBg ──
        AmbientBg(
            bitmap = state.albumBitmap,
            highContrast = state.highContrast,
        )

        // ── Header scrim ──
        // Solid-ish gradient di belakang header supaya teks (terutama mono
        // eyebrow album) tetap legible di atas album art terang + halftone
        // noise. Tinggi ~180dp menutup status bar + header + hairline rule.
        // bg0 strong di top, fade transparan ke bawah supaya lyrics tidak
        // ketutupan.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to sv.bg0.copy(alpha = 0.92f),
                            0.6f to sv.bg0.copy(alpha = 0.78f),
                            1.0f to sv.bg0.copy(alpha = 0f),
                        ),
                    )
                ),
        )

        // ── Control scrim (mirror header) ──
        // Bottom-anchored gradient supaya transport/banner legible di atas
        // album art terang. Transparan di atas, bg0 strong di bawah.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
                .align(Alignment.BottomCenter)
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to sv.bg0.copy(alpha = 0f),
                            0.4f to sv.bg0.copy(alpha = 0.78f),
                            1.0f to sv.bg0.copy(alpha = 0.92f),
                        ),
                    )
                ),
        )

        // ── Content stack ──
        // Clearance dari bar sistem datang dari insets, bukan angka tetap.
        // Dulu 16/32 dp di sini, cukup untuk status bar HP tapi tidak untuk
        // head unit yang barnya lebih tebal atau berada di samping. Latar dan
        // scrim di atas sengaja tetap full-bleed.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .svSafeContent()
                .padding(top = SvSpace.s2),
        ) {
            // Header: switches to selection mode header when selecting
            if (isSelecting) {
                SelectionHeader(
                    count = selectedIds.size,
                    max = maxSelect,
                    onCancel = { selectedIds = emptySet() },
                )
            } else {
                NPHeader(
                    albumBitmap = state.albumBitmap,
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    showRomajiIcon = state.canRomanize,
                    romajiEnabled = state.romanizationEnabled,
                    overlayEnabled = state.overlayEnabled,
                    onRomajiClick = onToggleRomanization,
                    onOverlayClick = onToggleOverlay,
                    onEnterKaraoke = { karaokeMode = true },
                    menu = menu,
                    coverActions = CoverActions(onNext, onPrevious, onTogglePlayPause, state.controls),
                    offline = !state.isOnline,
                )
            }

            com.tglabs.spotivibe.ui.component.HairlineRule()

            // Lyrics list (mask via padding handles edge fade)
            Box(modifier = Modifier.weight(1f, fill = true).fillMaxWidth()) {
                LyricsList(
                    content = lyricsContent,
                    options = state.lyricsOptions(
                        fontSize = state.lyricsFontSize,
                        lineSpacing = (state.lineSpacing + 14).coerceAtLeast(10), // base 7 → ~21dp gap target
                    ),
                    interaction = LineInteraction(handleLineTap, handleLineLongPress, selectedIds, isSelecting),
                )
            }

            // ── Bottom: selection bar / premium banner / transport ──
            when {
                isSelecting -> {
                    SelectionActionBar(
                        count = selectedIds.size,
                        onShare = handleShareSelected,
                        onCancel = { selectedIds = emptySet() },
                    )
                }
                else -> {
                    // Tombol mengikuti izin player itu sendiri (PlaybackState.actions),
                    // bukan status akun: tidak ada lagi banner Premium.
                    Transport(
                        state = TransportState(position.rawMs, track.durationMs, track.isPaused, state.controls),
                        seek = SeekActions(
                            onDrag = position::dragTo,
                            onSeek = { positionMs ->
                                position.stopDragging()
                                onSeek(positionMs)
                            },
                        ),
                        actions = TransportActions(onTogglePlayPause, onNext, onPrevious),
                    )
                }
            }
        }
    }
}
