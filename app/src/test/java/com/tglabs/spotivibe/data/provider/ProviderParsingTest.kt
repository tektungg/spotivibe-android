package com.tglabs.spotivibe.data.provider

import com.tglabs.spotivibe.domain.LrclibProbe
import com.tglabs.spotivibe.domain.LyricsCandidate
import com.tglabs.spotivibe.domain.LyricsResult
import com.tglabs.spotivibe.domain.ProbeSource
import com.tglabs.spotivibe.domain.ProviderProbe
import com.tglabs.spotivibe.domain.SyncedLine
import com.tglabs.spotivibe.domain.combineProbes
import com.tglabs.spotivibe.domain.isInterlude
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Parsing respons tiap sumber. Fixture di `src/test/resources/providers/`
 * meniru bentuk respons asli yang direkam 2026-10-15, dengan teks buatan.
 */
class ProviderParsingTest {

    private fun fixture(name: String): String =
        requireNotNull(javaClass.getResource("/providers/$name")) { "fixture $name tidak ada" }.readText()

    private val query = TrackQuery(
        trackId = "spotify:track:0VjIjW4GlUZAMYd2vXMi3b",
        title = "Blinding Lights",
        artist = "The Weeknd",
        album = "After Hours",
        durationMs = 200_000,
    )

    // ── AMLL ─────────────────────────────────────────────────────

    /** REGRESI desain: pencarian AMLL fuzzy, item pertamanya lagu lain. */
    @Test
    fun `amll hanya menerima item yang mencantumkan ID Spotify lagunya`() {
        assertEquals(8269588720193923L, pickAmllId(fixture("amll_search.json"), query))
        assertNull(pickAmllId(fixture("amll_search.json"), query.copy(trackId = "spotify:track:1234567890123456789012")))
        assertNull(pickAmllId("bukan json", query))
    }

    /** Lagu YouTube Music tidak punya ID Spotify: dicocokkan lewat judul dan artis. */
    @Test
    fun `amll untuk player lain mencocokkan judul dan artis`() {
        val ytm = query.copy(trackId = "media:0123456789abcdef")
        assertNull(ytm.spotifyId)
        assertEquals(8269588720193923L, pickAmllId(fixture("amll_search.json"), ytm))
        assertNull(pickAmllId(fixture("amll_search.json"), ytm.copy(artist = "Artis Lain")))
        assertNull(pickAmllId(fixture("amll_search.json"), ytm.copy(title = "Lagu Lain")))
    }

    @Test
    fun `amll get jadi lirik per kata dengan durasi dari TTML`() {
        val probe = amllProbe(fixture("amll_get.json"), query, 42) as ProviderProbe.Content
        assertEquals(ProbeSource.Amll, probe.probe)
        assertEquals(200.0, probe.durationSec!!, 0.001)
        assertEquals("Baris satu", probe.result.synced?.single()?.text)
        assertEquals(query.trackId, probe.result.trackId)
        assertEquals("amll:42", probe.result.answerId)
    }

    @Test
    fun `amll hanya dianggap lagu persis kalau cocok lewat ID Spotify`() {
        fun persis(q: TrackQuery) = (amllProbe(fixture("amll_get.json"), q, 42) as ProviderProbe.Content).exactTrack
        assertTrue(persis(query))
        assertFalse(persis(query.copy(trackId = "media:0123456789abcdef")))
    }

    @Test
    fun `amll tanpa lirik atau TTML rusak berarti tidak ada`() {
        assertEquals(ProviderProbe.Absent, amllProbe("""{"status":200,"data":{}}""", query, 42))
        assertEquals(ProviderProbe.Absent, amllProbe("""{"data":{"lyrics":"<tt><p>"}}""", query, 42))
    }

    // ── lrc.red ──────────────────────────────────────────────────

    @Test
    fun `lrc red memilih versi per kata yang judul artis dan durasinya cocok`() {
        val pick = pickLrcRedResult(fixture("lrcred_search.json"), query)
        assertEquals("https://lrc.red/s/WORD.ttml", pick?.lyricsUrl)
    }

    @Test
    fun `lrc red tanpa durasi lagu tetap menyaring judul dan artis`() {
        val pick = pickLrcRedResult(fixture("lrcred_search.json"), query.copy(durationMs = 0))
        assertTrue(pick?.lyricsUrl in setOf("https://lrc.red/s/WORD.ttml", "https://lrc.red/s/FAR.ttml"))
    }

    @Test
    fun `lrc red tanpa hasil cocok null`() {
        assertNull(pickLrcRedResult("""{"results":[],"source":"MISS-LRC-RED","total":0}""", query))
        assertNull(pickLrcRedResult(fixture("lrcred_search.json"), query.copy(title = "Save Your Tears")))
    }

    @Test
    fun `url lirik lrc red hanya https milik lrc red`() {
        assertEquals("lrc.red", allowedLrcRedUrl("https://lrc.red/s/X.ttml")?.host)
        assertNull(allowedLrcRedUrl("http://lrc.red/s/X.ttml"))
        assertNull(allowedLrcRedUrl("https://evil.example/s/X.ttml"))
        assertNull(allowedLrcRedUrl("https://lrc.red.evil.example/x"))
        assertNull(allowedLrcRedUrl("bukan url"))
    }

    @Test
    fun `jawaban yang ditolak dilewati saat memilih`() {
        val amll = query.copy(rejectedIds = setOf("amll:8269588720193923"))
        assertNull(pickAmllId(fixture("amll_search.json"), amll))
        val red = query.copy(rejectedIds = setOf("lrcred:WORD.ttml"))
        assertNotEquals("https://lrc.red/s/WORD.ttml", pickLrcRedResult(fixture("lrcred_search.json"), red)?.lyricsUrl)
    }

    // ── LRCMux ───────────────────────────────────────────────────

    @Test
    fun `lrcmux jadi baris per kata dengan penanda jeda`() {
        val probe = lrcMuxProbe(fixture("lrcmux.json"), query) as ProviderProbe.Content
        val lines = probe.result.synced!!
        assertEquals(ProbeSource.LrcMux, probe.probe)
        assertEquals(200.0, probe.durationSec!!, 0.001)
        assertEquals(listOf("Yeah", "", "I've been tryna call", "", "Tanpa kata"), lines.map { it.text })
        assertTrue(lines[1].isInterlude)
        assertEquals(listOf("I've ", "been ", "tryna ", "call"), lines[2].words.map { it.text })
        assertEquals(28_824L, lines[2].words.last().endMs)
        assertEquals("jeda mulai saat kata terakhir selesai", 28_824L, lines[3].timeMs)
        assertTrue(lines[4].words.isEmpty())
        assertEquals(lines.indices.toList(), lines.map { it.id })
    }

    @Test
    fun `lrcmux kosong atau rusak berarti tidak ada`() {
        assertEquals(ProviderProbe.Absent, lrcMuxProbe("""{"lines":[]}""", query))
        assertEquals(ProviderProbe.Absent, lrcMuxProbe("""{"title":"Not Found","status":404}""", query))
        assertEquals(ProviderProbe.Absent, lrcMuxProbe("<html>", query))
    }

    /** REGRESI: dulu hanya durasinya yang dinilai, jadi lagu lain bisa menang. */
    @Test
    fun `lrcmux yang mengembalikan lagu lain ditolak`() {
        val json = fixture("lrcmux.json")
        assertEquals(ProviderProbe.Absent, lrcMuxProbe(json, query.copy(title = "Save Your Tears")))
        assertEquals(ProviderProbe.Absent, lrcMuxProbe(json, query.copy(artist = "Artis Lain")))
        assertTrue(lrcMuxProbe(json, query.copy(artist = "")) is ProviderProbe.Content)
    }

    @Test
    fun `lrcmux 404 berarti belum ada dan bukan kegagalan`() {
        assertEquals(ProviderProbe.Unconfirmed, lrcMuxAnswer(Fetched(404, "", null), query))
        assertEquals(ProviderProbe.Failed("http_500"), lrcMuxAnswer(Fetched(500, "", null), query))
    }

    @Test
    fun `id jawaban lrcmux dari ISRC lalu dari lagunya`() {
        fun id(json: String) = (lrcMuxProbe(json, query) as ProviderProbe.Content).result.answerId
        assertEquals("lrcmux:USUG11904206", id(fixture("lrcmux.json")))
        assertEquals("lrcmux:${query.trackId}", id("""{"lines":[{"text":"teks buatan","start":1000}]}"""))
    }

    // ── LRCLIB ───────────────────────────────────────────────────

    private fun candidate(result: LyricsResult, durasi: Double, source: ProbeSource) =
        LyricsCandidate(result, durasi, source, query.title, query.artist, query.album)

    @Test
    fun `lrclib membawa durasi versi yang menang`() {
        val synced = LyricsResult("t", listOf(SyncedLine(0, 1_000, "dari search")), null)
        val probe = combineProbes(
            get = LrclibProbe.Content(listOf(candidate(LyricsResult("t", null, "plain"), 200.0, ProbeSource.Get))),
            search = LrclibProbe.Content(listOf(candidate(synced, 201.0, ProbeSource.Search))),
            target = query.selectionTarget,
        ) as ProviderProbe.Content
        assertEquals(ProbeSource.Search, probe.probe)
        assertEquals(201.0, probe.durationSec!!, 0.001)
    }

    @Test
    fun `lrclib tidak ada dan gagal diterjemahkan`() {
        val target = query.selectionTarget
        assertEquals(ProviderProbe.Absent, combineProbes(LrclibProbe.Absent, LrclibProbe.Absent, target))
        assertEquals(
            ProviderProbe.Failed("http_503"),
            combineProbes(LrclibProbe.Failed("http_503"), LrclibProbe.Absent, target),
        )
    }
}
