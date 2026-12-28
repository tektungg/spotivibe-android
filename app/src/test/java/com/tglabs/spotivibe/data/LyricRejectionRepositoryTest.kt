package com.tglabs.spotivibe.data

import com.tglabs.spotivibe.data.provider.LyricsProvider
import com.tglabs.spotivibe.data.provider.TrackQuery
import com.tglabs.spotivibe.domain.LyricsResult
import com.tglabs.spotivibe.domain.LyricsState
import com.tglabs.spotivibe.domain.ProbeSource
import com.tglabs.spotivibe.domain.ProviderId
import com.tglabs.spotivibe.domain.ProviderProbe
import com.tglabs.spotivibe.domain.SyncedLine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.Response

/** "Wrong lyrics?" dari penyimpanan sampai lookup. Semua lirik buatan. */
class LyricRejectionRepositoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val berkas get() = tmp.root.resolve("rejections.json")

    // ── Penyimpanan ──────────────────────────────────────────────

    @Test
    fun `penolakan bertahan setelah app ditutup`() = runTest {
        LyricRejectionRepository(berkas).reject("t1", "lrclib:7")
        val dibukaLagi = LyricRejectionRepository(berkas)
        assertEquals(setOf("lrclib:7"), dibukaLagi.idsFor("t1"))
        dibukaLagi.clear("t1")
        assertEquals(emptySet<String>(), LyricRejectionRepository(berkas).idsFor("t1"))
    }

    @Test
    fun `berkas rusak dianggap kosong dan bisa ditulis lagi`() = runTest {
        berkas.writeText("{bukan json")
        val repo = LyricRejectionRepository(berkas)
        assertEquals(emptySet<String>(), repo.idsFor("t1"))
        repo.reject("t1", "amll:1")
        assertEquals(setOf("amll:1"), LyricRejectionRepository(berkas).idsFor("t1"))
    }

    // ── Lookup ───────────────────────────────────────────────────

    private class KosongApi : LrclibApi {
        override suspend fun get(trackName: String, artistName: String, albumName: String, duration: Int): Response<LrclibDto> =
            Response.error(404, "".toResponseBody(null))

        override suspend fun search(trackName: String, artistName: String): Response<List<LrclibDto>> =
            Response.success(emptyList())
    }

    private fun lirik(teks: String, id: String) =
        LyricsResult("t1", listOf(SyncedLine(0, 0, teks)), null, answerId = id)

    /** Tidak bisa memilih jawaban lain, seperti LRCMux: selalu memberi yang sama. */
    private inner class Tetap(override val id: ProviderId, private val teks: String) : LyricsProvider {
        override suspend fun lookup(query: TrackQuery): ProviderProbe =
            ProviderProbe.Content(lirik(teks, "$id:1"), 200.0, ProbeSource.LrcMux)
    }

    private class Disk(var isi: LyricsResult?) : LyricsDiskCache {
        override fun get(trackId: String) = isi
        override fun getStale(trackId: String) = isi?.takeIf { it.hasContent }
        override fun put(result: LyricsResult, confirmed: Boolean) { isi = result }
    }

    private class Jaringan(online: Boolean) : NetworkStatusSource {
        override val isOnline = MutableStateFlow(online)
    }

    private val penolakan by lazy { LyricRejectionRepository(berkas) }

    private fun repo(disk: Disk, online: Boolean = true) = LyricsRepository(
        diskCache = disk,
        rejections = penolakan,
        network = Jaringan(online),
        lrclibApi = KosongApi(),
        providers = listOf(Tetap(ProviderId.LrcRed, "dari lrc.red"), Tetap(ProviderId.LrcMux, "dari lrcmux")),
        contentGraceMs = 100,
    )

    private suspend fun LyricsRepository.ambil() = fetchLyrics("t1", "Lagu", "Artis", "Album", 200_000, allowRetry = false)

    private fun teks(state: LyricsState) = (state as? LyricsState.Ready)?.result?.synced?.first()?.text

    @Test
    fun `jawaban yang ditolak dilewati dan sumber berikutnya menang`() = runTest {
        val r = repo(Disk(null))
        assertEquals("dari lrc.red", teks(r.ambil()))
        penolakan.reject("t1", "LrcRed:1")
        // Mem cache masih memegang jawaban yang ditolak; ia harus dianggap miss.
        assertEquals("dari lrcmux", teks(r.ambil()))
        penolakan.reject("t1", "LrcMux:1")
        assertEquals(LyricsState.NotFound, r.ambil())
    }

    @Test
    fun `cache disk berisi jawaban yang ditolak dianggap tidak ada`() = runTest {
        penolakan.reject("t1", "lrclib:7")
        assertEquals("dari lrc.red", teks(repo(Disk(lirik("lama", "lrclib:7"))).ambil()))
    }

    @Test
    fun `offline tidak menampilkan lagi jawaban yang ditolak`() = runTest {
        assertEquals("lama", teks(repo(Disk(lirik("lama", "lrclib:7")), online = false).ambil()))
        penolakan.reject("t1", "lrclib:7")
        assertEquals(LyricsState.Offline, repo(Disk(lirik("lama", "lrclib:7")), online = false).ambil())
    }
}
