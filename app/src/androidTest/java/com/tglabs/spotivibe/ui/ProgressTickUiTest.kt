package com.tglabs.spotivibe.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tglabs.spotivibe.domain.LyricsResult
import com.tglabs.spotivibe.domain.LyricsState
import com.tglabs.spotivibe.domain.NowPlaying
import com.tglabs.spotivibe.domain.SyncedLine
import com.tglabs.spotivibe.domain.SyncedWord
import com.tglabs.spotivibe.domain.UiState
import com.tglabs.spotivibe.ui.component.HeaderMenuActions
import com.tglabs.spotivibe.ui.component.LyricsContent
import com.tglabs.spotivibe.ui.component.LyricsList
import com.tglabs.spotivibe.ui.component.LyricsListOptions
import com.tglabs.spotivibe.ui.component.PendingSeek
import com.tglabs.spotivibe.ui.component.SeekActions
import com.tglabs.spotivibe.ui.component.Transport
import com.tglabs.spotivibe.ui.component.TransportActions
import com.tglabs.spotivibe.ui.component.TransportState
import com.tglabs.spotivibe.ui.component.rememberPlaybackProgress
import com.tglabs.spotivibe.ui.screen.NowPlayingScreen
import com.tglabs.spotivibe.ui.theme.SpotivibeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Cukup untuk animasi warna baris, scroll, dan pegas tenang. */
private const val SETTLE_MS = 2_000L

/**
 * Tick posisi tidak boleh meng-compose ulang apa pun selain yang angkanya
 * berubah. Dulu seluruh layar dan semua baris lirik yang terlihat ikut lima
 * kali sedetik, dan karaoke di setiap frame.
 *
 * Yang dihitung adalah komposisi yang diterapkan Recomposer, bukan penghitung
 * di satu composable: recomposition di mana pun dalam pohon ikut tertangkap.
 */
@RunWith(AndroidJUnit4::class)
class ProgressTickUiTest {

    @get:Rule
    val compose = createComposeRule()

    private var progressMs by mutableLongStateOf(12_050L)

    private val words = listOf(
        SyncedWord(12_000, "Halo ", 12_400),
        SyncedWord(12_400, "du", 12_700),
        SyncedWord(12_700, "nia", 13_000),
    )
    private val lyrics = LyricsState.Ready(
        LyricsResult(
            trackId = "uji",
            synced = listOf(
                SyncedLine(0, 10_000, "Baris satu"),
                SyncedLine(1, 12_000, "Halo dunia", words),
                SyncedLine(2, 14_000, "Baris tiga"),
            ),
            plain = null,
        ),
    )

    private fun pasang(content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent { SpotivibeTheme(content = content) }
        compose.mainClock.advanceTimeBy(SETTLE_MS)
    }

    @Composable
    private fun Lirik(isPlaying: Boolean = false, effects: Boolean = true) = LyricsList(
        content = LyricsContent(lyrics, activeIndex = 1, progressMs = { progressMs }),
        options = LyricsListOptions(isPlaying = isPlaying, lyricEffects = effects, hapticEnabled = false),
    )

    private fun komposisi(): Long = Recomposer.runningRecomposers.value.sumOf { it.changeCount }

    private fun komposisiSelama(block: () -> Unit): Long {
        val before = komposisi()
        block()
        return komposisi() - before
    }

    private fun tickKe(ms: Long) {
        compose.runOnUiThread { progressMs = ms }
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
    }

    private fun piksel() = compose.onRoot().captureToImage().asAndroidBitmap()

    // ── Transport ────────────────────────────────────────────────

    @Composable
    private fun PasangTransport() = Transport(
        state = TransportState({ progressMs }, durationMs = 20_000L, isPaused = false),
        seek = SeekActions({}, {}, {}),
        actions = TransportActions({}, {}, {}),
    )

    @Test
    fun tickMenggeserSliderTanpaRecomposition() {
        pasang { Column { PasangTransport() } }
        val before = piksel()
        val count = komposisiSelama { for (ms in 12_250L..12_850L step 200) tickKe(ms) }

        assertEquals(0L, count)
        assertFalse("slider harus tetap bergerak", before.sameAs(piksel()))
    }

    @Test
    fun labelWaktuBerubahSekaliSedetik() {
        pasang { Column { PasangTransport() } }
        val count = komposisiSelama { for (ms in 12_250L..13_850L step 200) tickKe(ms) }

        assertEquals(1L, count)
        compose.onNodeWithText("0:13").assertIsDisplayed()
    }

    // ── Lirik ────────────────────────────────────────────────────

    @Test
    fun tickMenyapuKaraokeTanpaRecomposition() {
        pasang { Lirik() }
        val before = piksel()
        val count = komposisiSelama { for (ms in 12_250L..12_850L step 200) tickKe(ms) }

        assertEquals(0L, count)
        assertFalse("sapuan harus tetap bergerak", before.sameAs(piksel()))
    }

    @Test
    fun karaokeBerjalanTiapFrameTanpaRecomposition() {
        pasang { Lirik(isPlaying = true) }
        tickKe(12_450L)
        val before = piksel()
        val count = komposisiSelama { repeat(15) { compose.mainClock.advanceTimeByFrame() } }

        assertEquals(0L, count)
        assertFalse("posisi diekstrapolasi di antara tick", before.sameAs(piksel()))
    }

    /** Efek mati: recomposition hanya saat ada kata baru. */
    @Test
    fun highlightSederhanaHanyaBerubahSaatKataBaru() {
        pasang { Lirik(effects = false) }
        assertEquals("masih kata pertama", 0L, komposisiSelama { tickKe(12_250L) })
        assertEquals("kata kedua mulai", 1L, komposisiSelama { tickKe(12_450L) })
    }

    @Test
    fun teksKaraokeTampilDanTerbacaPerSukuKata() {
        pasang { Lirik() }
        compose.onNodeWithText("Halo ").assertIsDisplayed()
        compose.onNodeWithText("du").assertIsDisplayed()
        compose.onNodeWithText("nia").assertIsDisplayed()
    }

    // ── Tick di layar sungguhan ──────────────────────────────────

    private fun lagu(isPaused: Boolean = false) = NowPlaying(
        id = "uji", title = "Judul", artist = "Artis", album = "Album", imageUri = null,
        durationMs = 200_000L, progressMs = 60_000L, isPaused = isPaused,
    )

    @Test
    fun layarHanyaMengomposeUlangLabelWaktu() {
        val state = UiState.Playing(track = lagu(), lyricsState = lyrics, currentLineIndex = 2)
        pasang {
            NowPlayingScreen(
                state = state,
                onTogglePlayPause = {}, onNext = {}, onPrevious = {}, onSeek = {},
                onToggleRomanization = {}, onToggleOverlay = {},
                onToggleDarkMode = {}, onBumpFontSize = {},
                menu = HeaderMenuActions(onSearchLyrics = {}, onOpenSettings = {}),
            )
        }
        val startedAt = SystemClock.elapsedRealtime()
        val count = komposisiSelama {
            tunggu(1_500L)
        }
        val seconds = (SystemClock.elapsedRealtime() - startedAt) / 1_000L
        assertTrue("$count komposisi dalam $seconds detik", count in 1L..seconds + 1)
    }

    /**
     * Tick memakai jam test untuk jedanya, tapi posisinya dihitung dari jam
     * dinding. Keduanya dimajukan bersama.
     */
    private fun tunggu(ms: Long) = repeat((ms / 100).toInt()) {
        Thread.sleep(100)
        compose.mainClock.advanceTimeBy(100)
    }

    // ── Lifecycle ────────────────────────────────────────────────

    private class Owner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }

    /** Di belakang layar tidak ada yang melihat posisi, jadi tidak boleh ada yang membangunkan CPU. */
    @Test
    fun tickBerhentiDiBelakangLayarDanLangsungSegarSaatKembali() {
        val owner = Owner()
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.STARTED }
        lateinit var progress: State<Long>
        val track = lagu()
        val noSeek = mutableStateOf<PendingSeek?>(null)
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) { progress = rememberPlaybackProgress(track, noSeek) }
        }
        fun posisi() = compose.runOnUiThread { progress.value }
        val first = posisi()
        tunggu(500)
        assertTrue("harus maju selama STARTED", posisi() > first)

        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.CREATED }
        val stopped = posisi()
        tunggu(700)
        assertEquals("tidak boleh ada tick di belakang layar", stopped, posisi())

        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.STARTED }
        compose.mainClock.advanceTimeByFrame()
        val refreshed = posisi()
        assertTrue("langsung segar tanpa menunggu tick: $stopped → $refreshed", refreshed >= stopped + 700)
    }
}
