package com.tglabs.spotivibe.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Versi bahasa dan kecocokan record LRCLIB. Vektor dari `LRCLIBMatchTests`
 * milik Tekno. Semua judul dan lirik buatan.
 */
class LyricsVersionTest {

    private val hangul = "[00:01.00]작은 배가 바다를 건너요\n[00:03.00]등불 하나 들고 밤길을 가요\n[00:05.00]바람이 부는 언덕 위에서"
    private val kana = "[00:01.00]小さな 船が 海を 渡る\n[00:03.00]灯りを ひとつ 持って 歩く\n[00:05.00]風の 吹く 丘の 上で"
    private val full = "[00:01.00]first invented line\n[00:03.00]second invented line\n[00:05.00]third invented line here"

    private fun record(
        id: Long,
        album: String = "Harbour",
        durasi: Double = 201.0,
        synced: String? = null,
        plain: String? = null,
        judul: String = "Paper Lanterns",
        artis: String = "Night Owls",
    ) = LyricsCandidate(
        LyricsResult("t", synced?.let(::parseLrc), plain, answerId = lrclibAnswerId(id)),
        durasi, ProbeSource.Search, judul, artis, album,
    )

    private fun target(judul: String = "Paper Lanterns", album: String = "", ditolak: Set<String> = emptySet()) =
        SelectionTarget(judul, "Night Owls", album, 201.0, ditolak)

    private fun List<LyricsCandidate>.pilih(t: SelectionTarget = target()) = pickBestCandidate(this, t)?.result?.answerId

    /** Bentuk kasus "Gee": satu record kana memegang album dan durasi yang pas. */
    private val campuran = listOf(
        record(10, "Second Album", 201.0, synced = kana),
        record(12, "Second Album Repackage", 204.0, synced = hangul),
        record(11, "Live Collection", 202.0, synced = hangul),
        record(13, "", 206.0, plain = "작은 배가 바다를 건너요\n등불 하나 들고 밤길을 가요"),
    )

    /** REGRESI: "Gee" (Korea) tampil dengan lirik Jepang. */
    @Test
    fun `tulisan terbanyak mengalahkan album dan durasi yang pas`() {
        assertEquals("lrclib:11", campuran.pilih(target(album = "Second Album")))
    }

    @Test
    fun `penanda versi di judul mengalahkan suara terbanyak`() {
        assertEquals("lrclib:10", campuran.pilih(target("Paper Lanterns (Japanese Ver.)")))
    }

    @Test
    fun `penanda di album dipakai kalau judul tidak punya`() {
        assertEquals("lrclib:10", campuran.pilih(target(album = "Harbour - Japanese Version")))
        assertEquals("lrclib:11", campuran.pilih(target("Paper Lanterns [Korean Ver.]", album = "X (Japanese Ver.)")))
    }

    @Test
    fun `penanda tanpa record yang sesuai tidak menyaring`() {
        assertEquals("lrclib:10", campuran.take(2).pilih(target("Paper Lanterns (English Ver.)", "Second Album")))
    }

    @Test
    fun `seri satu lawan satu tidak menyaring`() {
        assertEquals("lrclib:10", campuran.take(2).pilih(target(album = "Second Album")))
        assertEquals("lrclib:10", campuran.take(2).pilih())
    }

    /** Rekaman yang durasinya jauh bukan lagu ini, jadi tidak ikut menentukan bahasanya. */
    @Test
    fun `record di luar toleransi durasi tidak punya suara`() {
        val records = listOf(record(1, synced = hangul)) + (2L..5L).map { record(it, durasi = 260.0, synced = kana) }
        assertEquals("lrclib:1", records.pilih())
    }

    @Test
    fun `record tanpa huruf tidak memilih tapi tetap ikut`() {
        val netral = record(20, "Second Album", plain = "... 1 2 3 ...")
        val jp = record(21, "Second Album", plain = "小さな 船が 海を 渡る")
        val kr = record(22, "Other", 205.0, plain = "작은 배가 바다를 건너요")
        val t = target(album = "Second Album")
        assertEquals("lrclib:21", listOf(jp, netral, netral, kr).pilih(t))
        assertEquals("lrclib:20", listOf(jp, netral, kr, kr).pilih(t))
    }

    @Test
    fun `suara terbanyak butuh satu pemenang tunggal`() {
        val (h, j) = LyricScript.Hangul to LyricScript.Japanese
        assertEquals(h, majorityScript(listOf(h, h, j, null)))
        assertNull(majorityScript(listOf(h, j, null, null)))
        assertNull(majorityScript(listOf(null, null)))
        assertNull(majorityScript(emptyList()))
    }

    // ── Kecocokan dan ranking ────────────────────────────────────

    @Test
    fun `judul atau artis lain bukan kandidat`() {
        assertNull(listOf(record(1, synced = full, judul = "Stone Bridges")).pilih())
        assertNull(listOf(record(1, synced = full, artis = "Someone Else")).pilih())
        assertEquals("lrclib:1", listOf(record(1, synced = full, artis = "Night Owls & Friend")).pilih())
    }

    @Test
    fun `artis yang tidak dilaporkan player tidak menyaring`() {
        assertEquals("lrclib:1", listOf(record(1, synced = full)).pilih(target().copy(artist = "")))
    }

    @Test
    fun `album sama mengalahkan durasi lebih dekat`() {
        val records = listOf(record(1, "Greatest Hits", 201.0, full), record(2, "harbour", 204.0, full))
        assertEquals("lrclib:2", records.pilih(target(album = "Harbour")))
        assertEquals("lrclib:1", records.pilih())
    }

    @Test
    fun `lirik tipis kalah dari lirik lengkap tapi menang dari teks polos`() {
        val tipis = record(1, synced = "[00:01.00]thin stub")
        assertEquals("lrclib:2", listOf(tipis, record(2, "Other", 205.0, full)).pilih(target(album = "Harbour")))
        assertEquals("lrclib:1", listOf(record(3, plain = "p"), tipis).pilih())
    }

    @Test
    fun `tipis berarti kurang dari tiga baris atau delapan kata`() {
        fun lines(vararg teks: String) = LyricsResult("t", teks.mapIndexed { i, s -> SyncedLine(i, i * 1_000L, s) }, null)
        assertTrue(isThin(lines("one two three four", "five six seven eight")))
        assertTrue(isThin(lines("a b", "c d", "e f", "")))
        assertFalse(isThin(lines("a b c", "", "d e f", "g h")))
        assertFalse(isThin(LyricsResult("t", null, "x")))
    }

    @Test
    fun `jawaban yang ditolak dilewati`() {
        val records = listOf(record(7, synced = full), record(8, durasi = 203.0, synced = full))
        assertEquals("lrclib:7", records.pilih())
        assertEquals("lrclib:8", records.pilih(target(ditolak = setOf("lrclib:7"))))
        assertNull(records.pilih(target(ditolak = setOf("lrclib:7", "lrclib:8"))))
        assertEquals("lrclib:7", records.pilih(target(ditolak = setOf("amll:7"))))
    }

    // ── /get dinilai bersama /search ─────────────────────────────

    private fun gabung(get: LyricsCandidate, search: List<LyricsCandidate>, t: SelectionTarget = target()): String? {
        val probe = combineProbes(
            LrclibProbe.Content(listOf(get.copy(source = ProbeSource.Get))),
            if (search.isEmpty()) LrclibProbe.Absent else LrclibProbe.Content(search),
            t,
        )
        return (probe as? ProviderProbe.Content)?.result?.answerId
    }

    @Test
    fun `search lengkap mengalahkan get polos atau tipis`() {
        val lengkap = record(2, durasi = 202.0, synced = full)
        assertEquals("lrclib:2", gabung(record(1, plain = "words"), listOf(lengkap)))
        assertEquals("lrclib:2", gabung(record(1, synced = "[00:01.00]stub"), listOf(lengkap)))
        assertEquals("lrclib:1", gabung(record(1, synced = "[00:01.00]stub"), listOf(record(3, plain = "p"))))
    }

    @Test
    fun `get menang saat seri dan tidak memilih dua kali`() {
        val get = record(7, synced = full)
        assertEquals("lrclib:7", gabung(get, listOf(record(8, synced = full), get)))
        val jp = record(7, "Second Album", synced = kana)
        val kr = listOf(record(8, "Other", 203.0, hangul), record(9, "Other", 204.0, hangul))
        assertEquals("lrclib:8", gabung(jp, listOf(jp) + kr, target(album = "Second Album")))
    }

    @Test
    fun `get yang ditolak tidak kembali sebagai cadangan`() {
        val get = record(7, synced = full)
        val t = target(ditolak = setOf("lrclib:7"))
        assertEquals("lrclib:8", gabung(get, listOf(record(8, synced = full), get), t))
        assertNull(gabung(get, listOf(get), t))
        assertNull(gabung(record(7, plain = "x", artis = "Someone Else"), emptyList(), t))
    }

    @Test
    fun `tanpa kandidat cocok jawaban get tetap dipakai`() {
        assertEquals("lrclib:5", gabung(record(5, plain = "get words", artis = "Someone Else"), emptyList()))
    }
}
