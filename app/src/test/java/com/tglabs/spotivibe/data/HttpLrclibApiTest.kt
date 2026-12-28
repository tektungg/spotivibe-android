package com.tglabs.spotivibe.data

import com.tglabs.spotivibe.data.provider.LrclibProvider
import com.tglabs.spotivibe.data.provider.TrackQuery
import com.tglabs.spotivibe.domain.ProviderProbe
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Permintaan dan jawaban [HttpLrclibApi] lewat OkHttp sungguhan. Interceptor
 * menjawab sebelum jaringan disentuh, jadi URL yang diperiksa persis yang akan
 * dikirim.
 */
class HttpLrclibApiTest {

    private val urls = CopyOnWriteArrayList<String>()

    private fun api(code: Int, body: String) = HttpLrclibApi(
        OkHttpClient.Builder().addInterceptor { chain ->
            urls += chain.request().url.toString()
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("")
                .body(body.toResponseBody(null))
                .build()
        }.build(),
    )

    private val query = TrackQuery("t", "Lagu", "Artis", "Album", 200_000)

    private fun probe(code: Int, body: String): ProviderProbe =
        runBlocking { LrclibProvider(api(code, body)).lookup(query) }

    // ── URL ──────────────────────────────────────────────────────

    /** Encoding-nya disalin dari keluaran Retrofit 2.11, yang dipakai sampai 0.9.1. */
    @Test
    fun `get mengirim empat parameter ter-encode`() {
        runBlocking { api(404, "").get("Q&A = 100%?", "AC/DC + Björk", "夜に駆ける", 201) }
        assertEquals(
            "https://lrclib.net/api/get?track_name=Q%26A%20%3D%20100%25%3F&artist_name=AC%2FDC%20%2B%20Bj%C3%B6rk" +
                "&album_name=%E5%A4%9C%E3%81%AB%E9%A7%86%E3%81%91%E3%82%8B&duration=201",
            urls.single(),
        )
    }

    @Test
    fun `search hanya mengirim judul dan artis, termasuk yang kosong`() {
        runBlocking { api(200, "[]").search("Gee", "") }
        assertEquals("https://lrclib.net/api/search?track_name=Gee&artist_name=", urls.single())
    }

    // ── Pemetaan respons ─────────────────────────────────────────

    private val recordJson = """{"id":7,"name":"Lagu","trackName":"Lagu","artistName":"Artis","albumName":null,""" +
        """"duration":200.5,"instrumental":false,"plainLyrics":"teks","syncedLyrics":"[00:01.00] teks","baru":{}}"""

    private val record = LrclibDto(
        id = 7, name = "Lagu", trackName = "Lagu", artistName = "Artis", duration = 200.5,
        instrumental = false, plainLyrics = "teks", syncedLyrics = "[00:01.00] teks",
    )

    @Test
    fun `get yang sukses membawa record`() {
        val resp = runBlocking { api(200, recordJson).get("Lagu", "Artis", "", 200) }
        assertTrue(resp.isSuccessful)
        assertEquals(record, resp.body)
    }

    @Test
    fun `search yang sukses membawa semua record`() {
        val resp = runBlocking { api(200, "[$recordJson,{}]").search("Lagu", "Artis") }
        assertEquals(listOf(record, LrclibDto()), resp.body)
    }

    @Test
    fun `status gagal dibawa apa adanya tanpa membaca body-nya sebagai record`() {
        val resp = runBlocking { api(404, """{"code":404,"name":"TrackNotFound"}""").get("a", "b", "c", 1) }
        assertEquals(404, resp.code)
        assertNull(resp.body)
    }

    // ── Sampai ke probe ──────────────────────────────────────────

    @Test
    fun `404 di kedua endpoint berarti tidak ada`() = assertEquals(ProviderProbe.Absent, probe(404, ""))

    @Test
    fun `status lain berarti gagal dengan kodenya`() =
        assertEquals("http_503", (probe(503, "sibuk") as ProviderProbe.Failed).reason)

    @Test
    fun `body yang bukan JSON sah berakhir gagal, bukan crash`() {
        listOf("<html>", "", "{\"id\":", "\"teks\"", "$recordJson sisa").forEach { body ->
            assertTrue("body: $body", probe(200, body) is ProviderProbe.Failed)
        }
    }
}
