package com.tglabs.spotivibe.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tglabs.spotivibe.domain.LyricsState
import com.tglabs.spotivibe.domain.NowPlaying
import com.tglabs.spotivibe.domain.SeekVerifier
import com.tglabs.spotivibe.domain.UiState
import com.tglabs.spotivibe.ui.component.HeaderMenuActions
import com.tglabs.spotivibe.ui.component.formatPlaybackTime
import com.tglabs.spotivibe.ui.screen.NowPlayingScreen
import com.tglabs.spotivibe.ui.screen.NowPlayingTabletScreen
import com.tglabs.spotivibe.ui.theme.SpotivibeTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Slider di layar sungguhan: dari jari sampai `onSeek` [NowPlayingScreen], dan
 * apa yang tampil sebelum player melapor. Lagunya sedang pause supaya label
 * waktunya hanya berubah karena geseran.
 */
@RunWith(AndroidJUnit4::class)
class SliderSeekUiTest {

    @get:Rule
    val compose = createComposeRule()

    private val seeks = mutableListOf<Long>()
    private var track by mutableStateOf(
        NowPlaying(
            id = "uji", title = "Judul", artist = "Artis", album = "Album", imageUri = null,
            durationMs = 200_000L, progressMs = 60_000L, isPaused = true,
        ),
    )
    private val state get() = UiState.Playing(track = track, lyricsState = LyricsState.NotFound)
    private val menu = HeaderMenuActions(onSearchLyrics = {}, onOpenSettings = {})

    private fun pasangPortrait() = compose.setContent {
        SpotivibeTheme {
            NowPlayingScreen(
                state = state,
                onTogglePlayPause = {}, onNext = {}, onPrevious = {}, onSeek = { seeks += it },
                onToggleRomanization = {}, onToggleOverlay = {},
                onToggleDarkMode = {}, onBumpFontSize = {}, menu = menu,
            )
        }
    }

    /** Ukuran landscape sungguhan: di jendela portrait panel kirinya hanya menyisakan slider beberapa dp. */
    private fun pasangLandscape() = compose.setContent {
        DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(1_000.dp, 600.dp))) {
            SpotivibeTheme {
                NowPlayingTabletScreen(
                    state = state,
                    onTogglePlayPause = {}, onNext = {}, onPrevious = {}, onSeek = { seeks += it },
                    onToggleRomanization = {}, onToggleOverlay = {}, menu = menu,
                )
            }
        }
    }

    private fun geserSlider() {
        val mulai = compose.onNodeWithText("1:00").fetchSemanticsNode().boundsInRoot
        val akhir = compose.onNodeWithText("3:20").fetchSemanticsNode().boundsInRoot
        fun titik(fraction: Float) = Offset(mulai.right + (akhir.left - mulai.right) * fraction, mulai.center.y)
        compose.onRoot().performTouchInput {
            down(titik(0.4f))
            moveTo(titik(0.6f))
            moveTo(titik(0.8f))
            up()
        }
    }

    private fun assertWaktu(ms: Long) = compose.onNodeWithText(formatPlaybackTime(ms)).assertIsDisplayed()

    @Test
    fun portraitMengirimSatuSeekDanTidakMelompatBalik() {
        pasangPortrait()
        geserSlider()
        assertEquals(1, seeks.size)
        assertWaktu(seeks.single())
    }

    @Test
    fun landscapeMengirimSatuSeekDanTidakMelompatBalik() {
        pasangLandscape()
        geserSlider()
        assertEquals(1, seeks.size)
        assertWaktu(seeks.single())
    }

    @Test
    fun laporanPlayerMenggantikanTargetSeek() {
        pasangPortrait()
        geserSlider()
        track = track.copy(progressMs = 101_000L)
        assertWaktu(101_000L)
    }

    /** Spotify Free mengabaikan seek tanpa melapor. Slider tidak boleh terus berbohong. */
    @Test
    fun seekYangDitolakMengembalikanSlider() {
        pasangPortrait()
        geserSlider()
        Thread.sleep(SeekVerifier.CONFIRM_WINDOW_MS)
        compose.mainClock.advanceTimeBy(400)
        assertWaktu(60_000L)
    }
}
