package com.tglabs.spotivibe.data.provider

import com.tglabs.spotivibe.data.LrclibApi
import com.tglabs.spotivibe.data.LrclibDto
import com.tglabs.spotivibe.data.LrclibResponse
import com.tglabs.spotivibe.domain.ProviderProbe
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Berapa lama `/search` ditunggu, dengan waktu virtual. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class LrclibProviderTest {

    private val query = TrackQuery("t", "Lagu", "Artis", "Album", 200_000)
    private val penuh = "[00:01.00]satu dua tiga\n[00:02.00]empat lima enam\n[00:03.00]tujuh delapan"

    private fun dto(id: Long, synced: String?, plain: String? = null) = LrclibDto(
        id = id, trackName = "Lagu", artistName = "Artis", albumName = "Album",
        duration = 200.0, syncedLyrics = synced, plainLyrics = plain,
    )

    private class SlowSearch(val get: LrclibDto, val search: LrclibDto, val searchMs: Long) : LrclibApi {
        override suspend fun get(trackName: String, artistName: String, albumName: String, duration: Int) =
            LrclibResponse.success(get)

        override suspend fun search(trackName: String, artistName: String): LrclibResponse<List<LrclibDto>> {
            delay(searchMs)
            return LrclibResponse.success(listOf(search))
        }
    }

    private suspend fun jawaban(api: LrclibApi) =
        (LrclibProvider(api, searchBudgetMs = 2_000).lookup(query) as ProviderProbe.Content).result.answerId

    @Test
    fun `get yang kuat tidak ditahan search yang lambat`() = runTest {
        assertEquals("lrclib:1", jawaban(SlowSearch(dto(1, penuh), dto(2, penuh), searchMs = 30_000)))
        assertEquals(2_000L, currentTime)
    }

    @Test
    fun `get yang lemah menunggu search sampai selesai`() = runTest {
        assertEquals("lrclib:2", jawaban(SlowSearch(dto(1, null, "polos"), dto(2, penuh), searchMs = 5_000)))
        assertEquals(5_000L, currentTime)
    }
}
