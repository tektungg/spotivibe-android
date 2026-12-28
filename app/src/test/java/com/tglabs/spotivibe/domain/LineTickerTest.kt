package com.tglabs.spotivibe.domain

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Jam engine dan `delay()` memakai waktu virtual yang sama, kecuali di test deep sleep. */
@OptIn(ExperimentalCoroutinesApi::class)
class LineTickerTest {

    private data class Tick(val atMs: Long, val active: Int, val display: Int)

    /** Ticker yang mencatat tiap penerbitan. [sleptMs] adalah waktu yang tidak dilihat `delay()`. */
    private class Rig(private val test: TestScope) {
        var sleptMs = 0L
        val engine = LyricsSyncEngine(nowMs = { test.currentTime + sleptMs })
        val ticks = mutableListOf<Tick>()
        lateinit var job: Job

        fun start(): Rig {
            job = test.launch { runLineTicker(engine, ::record) }
            return this
        }

        private fun record() {
            ticks += Tick(test.currentTime, engine.activeIndex(), engine.displayIndex())
        }

        fun play(atMs: Long) = engine.onPlayerState(atMs, test.currentTime + sleptMs, isPaused = false)
        fun pause(atMs: Long) = engine.onPlayerState(atMs, test.currentTime + sleptMs, isPaused = true)

        /** Maju sampai tidak ada timer tersisa. Ticker tanpa jadwal tidak memajukan jam sama sekali. */
        fun assertNoTimer() {
            test.runCurrent()
            val before = test.currentTime
            val published = ticks.size
            test.advanceUntilIdle()
            assertEquals("masih ada timer", before, test.currentTime)
            test.advanceTimeBy(DAY_MS)
            assertEquals("terbit tanpa sebab", published, ticks.size)
        }
    }

    private fun ticking(body: suspend TestScope.(Rig) -> Unit) = runTest {
        val rig = Rig(this).start()
        // Penerbitan pertama (belum ada lirik) bukan yang diuji.
        runCurrent()
        rig.ticks.clear()
        body(rig)
        rig.job.cancel()
    }

    private fun lines(vararg timesMs: Long): List<SyncedLine> =
        timesMs.mapIndexed { i, t -> SyncedLine(id = i, timeMs = t, text = "baris $i") }

    // ── Tidak ada timer ──────────────────────────────────────────

    @Test
    fun `tanpa lirik tidak pernah bangun`() = ticking { rig ->
        rig.play(0)
        rig.assertNoTimer()
    }

    @Test
    fun `selama pause tidak pernah bangun`() = ticking { rig ->
        rig.engine.onLyrics(lines(1_000, 2_000))
        rig.pause(1_200)
        rig.assertNoTimer()
        assertEquals(0, rig.ticks.last().active)
    }

    @Test
    fun `setelah baris terakhir tidak pernah bangun`() = ticking { rig ->
        rig.engine.onLyrics(lines(1_000, 2_000))
        rig.play(2_000)
        rig.assertNoTimer()
    }

    @Test
    fun `selama layar mati tidak pernah bangun dan tidak menerbitkan apa pun`() = ticking { rig ->
        rig.engine.onLyrics(lines(1_000, 2_000, 3_000))
        rig.play(0)
        rig.engine.onScreen(false)
        rig.assertNoTimer()

        val published = rig.ticks.size
        rig.play(2_500)
        rig.engine.onOffset(300)
        rig.engine.onLyrics(lines(0, 500))
        runCurrent()
        assertEquals("masukan saat layar mati ikut terbit", published, rig.ticks.size)
        rig.assertNoTimer()
    }

    // ── Tepat di batas ───────────────────────────────────────────

    @Test
    fun `baris terbit tepat di batasnya dengan satu kali bangun`() = ticking { rig ->
        rig.engine.onLyrics(lines(0, 800, 1_600))
        rig.play(0)
        advanceUntilIdle()
        assertEquals(listOf(0L, 800L, 1_600L), rig.ticks.map { it.atMs })
        assertEquals(listOf(0, 1, 2), rig.ticks.map { it.active })
    }

    /** Dibandingkan dengan pemindaian tiap milidetik: baris aktif, pratinjau, jeda, kata, dan offset. */
    @Test
    fun `tidak ada perubahan yang terlewat atau terlambat sepanjang lagu`() {
        val sung = SyncedLine(
            id = 0,
            timeMs = 1_000,
            text = "lorem ipsum",
            words = listOf(SyncedWord(1_000, "lorem ", 2_000), SyncedWord(2_000, "ipsum", 3_200)),
        )
        val song = insertInterludeMarkers(listOf(sung) + lines(4_000, 4_300, 4_300, 5_000, 16_000, 17_000))
        for (offset in listOf(-1_500, -20, 0, 700)) assertMatchesScan(song, offset)
    }

    private fun assertMatchesScan(song: List<SyncedLine>, offset: Int) = ticking { rig ->
        rig.engine.onOffset(offset)
        rig.engine.onLyrics(song)
        rig.play(0)
        advanceUntilIdle()

        val expected = (0L..SCAN_END_MS).map { ms ->
            val position = lyricsProgressMs(ms, offset)
            Tick(ms, findActiveLineIndex(song, position), displayLineIndex(song, position))
        }.distinctConsecutive()
        assertEquals("offset=$offset", expected, rig.ticks.distinctConsecutive())
        assertEquals("offset=$offset: ada bangun tanpa hasil", expected.size, rig.ticks.size)
    }

    private fun List<Tick>.distinctConsecutive(): List<Tick> =
        filterIndexed { i, t -> i == 0 || t.active != this[i - 1].active || t.display != this[i - 1].display }

    // ── Masukan membangunkan seketika ────────────────────────────

    /** Tidur panjang di tengah lagu, lalu [input] harus terbit di milidetik yang sama. */
    private fun wakesAtOnce(expectedActive: Int, input: (Rig) -> Unit) = ticking { rig ->
        rig.engine.onLyrics(lines(0, 60_000, 120_000))
        rig.play(0)
        advanceTimeBy(5_000)
        runCurrent()
        val published = rig.ticks.size
        input(rig)
        runCurrent()
        assertEquals(published + 1, rig.ticks.size)
        assertEquals(Tick(5_000, expectedActive, expectedActive), rig.ticks.last())
    }

    @Test
    fun `seek saat tidur langsung terbit`() = wakesAtOnce(1) { it.play(60_500) }

    @Test
    fun `offset saat tidur langsung terbit`() = wakesAtOnce(1) { it.engine.onOffset(56_000) }

    @Test
    fun `lirik baru saat tidur langsung terbit`() = wakesAtOnce(2) { it.engine.onLyrics(lines(0, 1_000, 4_000)) }

    @Test
    fun `seek selama pause langsung terbit`() = wakesAtOnce(2) { it.pause(120_000) }

    @Test
    fun `resume dari pause melanjutkan jadwal dari posisinya`() = ticking { rig ->
        rig.engine.onLyrics(lines(0, 1_000))
        rig.pause(900)
        rig.assertNoTimer()

        val resumedAt = currentTime
        rig.play(900)
        advanceUntilIdle()
        assertEquals(Tick(resumedAt + 100, 1, 1), rig.ticks.last())
    }

    @Test
    fun `seek mundur membuang jadwal lama`() = ticking { rig ->
        rig.engine.onLyrics(lines(0, 1_000, 2_000))
        rig.play(900)
        advanceTimeBy(50)
        rig.play(0)
        advanceUntilIdle()
        assertEquals(listOf(0L, 50L, 1_050L, 2_050L), rig.ticks.map { it.atMs })
    }

    // ── Layar menyala lagi ───────────────────────────────────────

    @Test
    fun `layar menyala langsung menerbitkan baris yang benar`() = ticking { rig ->
        rig.engine.onLyrics(lines(0, 800, 1_600, 2_400))
        rig.play(0)
        runCurrent()
        rig.engine.onScreen(false)
        advanceTimeBy(1_700)
        rig.engine.onScreen(true)
        runCurrent()
        assertEquals(Tick(1_700, 2, 2), rig.ticks.last())
        advanceUntilIdle()
        assertEquals(Tick(2_400, 3, 3), rig.ticks.last())
    }

    /** `delay()` memakai uptime yang berhenti saat deep sleep; lagunya jalan terus. */
    @Test
    fun `deep sleep dikoreksi saat layar menyala`() = ticking { rig ->
        rig.engine.onLyrics(lines(0, 60_000, 120_000))
        rig.play(0)
        runCurrent()
        rig.engine.onScreen(false)
        runCurrent()
        rig.sleptMs = 119_000
        rig.engine.onScreen(true)
        runCurrent()
        assertEquals(1, rig.ticks.last().active)
        advanceUntilIdle()
        assertEquals("sisa tidurnya dihitung ulang", Tick(1_000, 2, 2), rig.ticks.last())
    }

    // ── Sinyal ───────────────────────────────────────────────────

    @Test
    fun `sinyal bersamaan digabung dan keadaan terakhir yang terbit`() = ticking { rig ->
        runCurrent()
        val published = rig.ticks.size
        rig.engine.onScreen(false)
        rig.engine.onLyrics(lines(0, 1_000, 2_000))
        rig.play(500)
        rig.engine.onOffset(600)
        rig.engine.onScreen(true)
        runCurrent()
        assertEquals(1, rig.ticks.last().active)
        assertEquals("satu kejadian, satu bangun", published + 1, rig.ticks.size)
    }

    @Test
    fun `sinyal tepat di batas waktu tidak hilang`() = ticking { rig ->
        rig.engine.onLyrics(lines(0, 1_000, 50_000))
        rig.play(0)
        // Dijadwalkan di milidetik yang sama dengan timer ticker.
        launch {
            delay(1_000)
            rig.pause(50_000)
        }
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(Tick(1_000, 2, 2), rig.ticks.last())
        rig.assertNoTimer()
    }

    /** Main.immediate melanjutkan ticker di tempat. Masukan dari DALAM penerbitan tetap harus terbaca. */
    @Test
    fun `masukan saat menerbitkan tidak hilang`() = runTest(UnconfinedTestDispatcher()) {
        val engine = LyricsSyncEngine(nowMs = { currentTime })
        val seen = mutableListOf<Int>()
        engine.onLyrics(lines(0, 1_000))
        engine.onPlayerState(progressMs = 0, capturedAtMs = 0, isPaused = true)
        val job = launch {
            runLineTicker(engine) {
                seen += engine.activeIndex()
                if (seen.size == 1) engine.onOffset(1_000)
            }
        }
        assertEquals(1, seen.last())
        assertTrue("busy loop: $seen", seen.size <= 2)
        job.cancel()
    }

    private companion object {
        const val DAY_MS = 86_400_000L
        const val SCAN_END_MS = 20_000L
    }
}
