package com.tglabs.spotivibe.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Merekam Baseline Profile: kelas dan metode yang dikompilasi ART lebih dulu,
 * supaya app terpasang dari APK tidak mulai dengan bytecode yang ditafsirkan.
 *
 * Rekam ulang setelah layar utama, daftar lirik, atau versi Compose berubah:
 *
 * ```
 * ANDROID_SERIAL=emulator-5554 ./gradlew :app:generateBaselineProfile
 * ```
 *
 * Isi ANDROID_SERIAL dengan emulator. Tanpa itu test berjalan di SEMUA device
 * yang tersambung, dan sesudahnya Spotivibe di sana dicopot beserta datanya.
 * Butuh Android 13 ke atas dan internet (liriknya dari jaringan). Commit
 * hasilnya: `app/src/main/generated/baselineProfiles/baseline-prof.txt`.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val screen = SpotivibeScreen(instrumentation)
    private val player = FakePlayer(instrumentation.context)

    @Before
    fun preparePermissions() {
        screen.allowNotifications()
        screen.setAccess(granted = true)
    }

    @After
    fun releasePlayer() = player.release()

    /** Pembukaan pertama: izin belum ada, jadi yang tampil layar Access. */
    @Test
    fun accessScreen() = record {
        screen.setAccess(granted = false)
        startActivityAndWait()
        screen.awaitText("ALLOW NOTIFICATION ACCESS")
    }

    @Test
    fun nowPlayingWithSyncedLyrics() = record {
        openLyrics()
        screen.scrollDownAndUp()
        screen.openMenu("Sync this song")
        screen.awaitText("DONE").click()
        screen.awaitIcon("Karaoke fullscreen").click()
        screen.dismissFullscreenHint()
        screen.awaitIcon("Exit fullscreen")
        screen.goBack()
        screen.openMenu("Search lyrics")
        screen.awaitText("SOURCES FOR THIS SONG")
        screen.awaitIcon("Close").click()
        screen.awaitIcon("Menu")
    }

    @Test
    fun settings() = record {
        openLyrics()
        screen.openMenu("Settings")
        screen.awaitText("Settings.")
        screen.scrollDownAndUp()
        screen.goBack()
        screen.awaitIcon("Menu")
    }

    private fun MacrobenchmarkScope.openLyrics() {
        player.play(TRACK, fromMs = START_MS)
        startActivityAndWait()
        screen.awaitSyncedLyrics(LYRIC_LINE)
    }

    private fun record(journey: MacrobenchmarkScope.() -> Unit) =
        rule.collect(packageName = TARGET_PACKAGE, profileBlock = journey)

    private companion object {
        /** Lirik sinkronnya ada di LRCLIB, dan judulnya sendiri jadi salah satu barisnya. */
        val TRACK = FakeTrack(
            title = "Never Gonna Give You Up",
            artist = "Rick Astley",
            album = "Whenever You Need Somebody",
            durationMs = 213_000L,
        )
        const val LYRIC_LINE = "Never gonna give you up"

        /** Sekitar sepuluh detik sebelum [LYRIC_LINE] dinyanyikan. */
        const val START_MS = 33_000L
    }
}
