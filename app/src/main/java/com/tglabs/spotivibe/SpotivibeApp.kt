package com.tglabs.spotivibe

import android.app.Application
import android.util.Log
import com.tglabs.spotivibe.data.AndroidAudioOutputMonitor
import com.tglabs.spotivibe.data.AndroidMediaSessionSource
import com.tglabs.spotivibe.data.DebugReportCollector
import com.tglabs.spotivibe.data.AndroidNetworkMonitor
import com.tglabs.spotivibe.data.AndroidScreenMonitor
import com.tglabs.spotivibe.data.AudioOutputSource
import com.tglabs.spotivibe.data.FileLyricsOverrideStore
import com.tglabs.spotivibe.data.HttpClients
import com.tglabs.spotivibe.data.LyricRejectionRepository
import com.tglabs.spotivibe.data.LyricsCache
import com.tglabs.spotivibe.data.LyricsOverrideRepository
import com.tglabs.spotivibe.data.LyricsRepository
import com.tglabs.spotivibe.data.NetworkStatusSource
import com.tglabs.spotivibe.data.PlaybackController
import com.tglabs.spotivibe.data.PlaybackSource
import com.tglabs.spotivibe.data.PreferencesRepository
import com.tglabs.spotivibe.data.RomanizationService
import com.tglabs.spotivibe.data.ScreenStateSource
import com.tglabs.spotivibe.data.provider.AmllProvider
import com.tglabs.spotivibe.data.provider.LrcMuxProvider
import com.tglabs.spotivibe.data.provider.LrcRedProvider
import com.tglabs.spotivibe.domain.SyncTrace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/**
 * Application-scoped container. Singletons di sini supaya survive Activity
 * recreation tanpa re-init dependencies berat (Retrofit, kuromoji dict, dll).
 *
 * applicationScope adalah CoroutineScope yang hidup selama proses Android hidup —
 * cocok untuk PlaybackController yang harus terus emit ke ViewModel dan
 * NotificationService secara paralel.
 */
class SpotivibeApp : Application() {

    val applicationScope: CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate
    )

    val preferencesRepository: PreferencesRepository by lazy { PreferencesRepository(this) }

    override fun onCreate() {
        super.onCreate()
        // Sisa token login Spotify dari versi 0.8.x tidak boleh tertinggal.
        applicationScope.launch(Dispatchers.IO) {
            runCatching { preferencesRepository.purgeLegacySpotifyCredentials() }
                .onSuccess { n -> if (n > 0) Log.i(TAG, "Kredensial Spotify lama dihapus: $n key") }
                .onFailure { Log.w(TAG, "Gagal menghapus kredensial Spotify lama: ${it.message}") }
        }
    }

    /** Status jaringan untuk mode offline. Satu callback seumur proses. */
    val networkMonitor: NetworkStatusSource by lazy { AndroidNetworkMonitor(this) }

    /** Perangkat output aktif, untuk offset sync per perangkat. Satu callback seumur proses. */
    val audioOutputMonitor: AudioOutputSource by lazy { AndroidAudioOutputMonitor(this) }

    /** Layar menyala atau mati, untuk ticker baris. Satu receiver seumur proses. */
    val screenMonitor: ScreenStateSource by lazy { AndroidScreenMonitor(this) }

    /** Lirik pilihan user. Disimpan di filesDir, bukan cacheDir. */
    val lyricsOverrideRepository: LyricsOverrideRepository by lazy {
        LyricsOverrideRepository(FileLyricsOverrideStore(this))
    }

    /** Jawaban lirik yang ditolak user lewat "Wrong lyrics?". */
    val lyricRejectionRepository: LyricRejectionRepository by lazy { LyricRejectionRepository(this) }

    /** Setelan sumber komunitas, dicerminkan ke StateFlow supaya repository bisa membacanya sinkron. */
    private val communitySources: StateFlow<Boolean> by lazy {
        preferencesRepository.communitySources.stateIn(applicationScope, SharingStarted.Eagerly, true)
    }

    val lyricsRepository: LyricsRepository by lazy {
        LyricsRepository(
            diskCache = LyricsCache(this),
            statsRecorder = { event -> preferencesRepository.recordLyricsLookup(event) },
            overrides = { trackId -> lyricsOverrideRepository.overrideFor(trackId) },
            rejections = lyricRejectionRepository,
            network = networkMonitor,
            providers = listOf(
                AmllProvider(HttpClients.lyrics),
                LrcRedProvider(HttpClients.lyrics),
                LrcMuxProvider(HttpClients.lyrics),
            ),
            communitySources = { communitySources.value },
        )
    }
    val romanizationService: RomanizationService by lazy { RomanizationService() }

    /**
     * Lagu yang sedang diputar app mana pun, lewat MediaSession sistem. Satu
     * listener seumur proses; butuh izin notification access dari user.
     */
    val playbackSource: PlaybackSource by lazy { AndroidMediaSessionSource(this, syncTrace) }

    /** Kejadian terakhir di jalur playback dan lirik, untuk debug report. Hanya di memori. */
    val syncTrace: SyncTrace = SyncTrace()

    val debugReportCollector: DebugReportCollector by lazy {
        DebugReportCollector(
            context = this,
            controller = playbackController,
            source = playbackSource,
            trace = syncTrace,
            communitySources = { communitySources.value },
        )
    }

    val playbackController: PlaybackController by lazy {
        PlaybackController(
            source = playbackSource,
            lyricsRepository = lyricsRepository,
            romanizationService = romanizationService,
            preferencesRepository = preferencesRepository,
            scope = applicationScope,
            network = networkMonitor,
            audioOutput = audioOutputMonitor,
            trace = syncTrace,
            screen = screenMonitor,
        )
    }

    private companion object {
        const val TAG = "SpotivibeApp"
    }
}
