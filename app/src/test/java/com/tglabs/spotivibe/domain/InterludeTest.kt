package com.tglabs.spotivibe.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InterludeTest {

    private fun lines(vararg pairs: Pair<Long, String>): List<SyncedLine> =
        pairs.mapIndexed { i, (t, text) -> SyncedLine(id = i, timeMs = t, text = text) }

    // ── Frame titik ──────────────────────────────────────────────

    @Test
    fun `awal jeda semua titik redup dan ukuran penuh`() {
        val f = interludeFrame(elapsedMs = 0, gapMs = 6_550)
        assertEquals(listOf(0f, 0f, 0f), f.dotLevels)
        assertEquals(1f, f.scale)
    }

    @Test
    fun `titik menyala berurutan dari kiri`() {
        // gap 6550: jatah per titik (6550 - 550) / 3 = 2000 ms.
        val f = interludeFrame(elapsedMs = 3_000, gapMs = 6_550)
        assertEquals(1f, f.dotLevels[0], 0.001f)
        assertEquals(0.5f, f.dotLevels[1], 0.001f)
        assertEquals(0f, f.dotLevels[2], 0.001f)
    }

    @Test
    fun `titik ketiga penuh sebelum jeda habis`() {
        val f = interludeFrame(elapsedMs = 6_000, gapMs = 6_550)
        assertEquals(listOf(1f, 1f, 1f), f.dotLevels)
        assertEquals(1f, f.scale)
    }

    @Test
    fun `menyusut di lima ratus ms terakhir`() {
        assertEquals(0.5f, interludeFrame(elapsedMs = 6_300, gapMs = 6_550).scale, 0.001f)
        assertEquals(0f, interludeFrame(elapsedMs = 6_550, gapMs = 6_550).scale, 0.001f)
    }

    @Test
    fun `posisi di luar jeda dijepit`() {
        assertEquals(interludeFrame(0, 6_550), interludeFrame(-500, 6_550))
        assertEquals(interludeFrame(6_550, 6_550), interludeFrame(99_000, 6_550))
    }

    @Test
    fun `jeda pendek tidak dianimasikan`() {
        assertEquals(InterludeFrame.Idle, interludeFrame(elapsedMs = 1_000, gapMs = 2_999))
    }

    @Test
    fun `tingkat nyala selalu di antara nol dan satu`() {
        for (t in 0L..10_000L step 137L) {
            val f = interludeFrame(t, 10_000)
            assertTrue(f.dotLevels.all { it in 0f..1f })
            assertTrue(f.scale in 0f..1f)
        }
    }

    // ── Deteksi jeda ─────────────────────────────────────────────

    @Test
    fun `baris kosong dengan jeda panjang adalah interlude`() {
        val l = lines(1_000L to "a", 5_000L to "", 12_000L to "b")
        assertEquals(7_000L, interludeGapMs(l, 1))
    }

    @Test
    fun `baris berisi bukan interlude`() {
        val l = lines(1_000L to "a", 12_000L to "b")
        assertNull(interludeGapMs(l, 0))
    }

    @Test
    fun `baris kosong terakhir tidak punya jeda yang diketahui`() {
        val l = lines(1_000L to "a", 5_000L to " ")
        assertNull(interludeGapMs(l, 1))
    }

    @Test
    fun `baris kosong dengan jeda pendek tidak dianimasikan`() {
        val l = lines(1_000L to "", 2_500L to "b")
        assertNull(interludeGapMs(l, 0))
    }

    @Test
    fun `index di luar daftar aman`() {
        assertNull(interludeGapMs(emptyList(), 0))
        assertNull(interludeGapMs(lines(0L to ""), 5))
    }

    @Test
    fun `intro panjang memberi jeda sampai baris pertama`() {
        assertEquals(15_000L, introGapMs(lines(15_000L to "a", 18_000L to "b")))
    }

    @Test
    fun `intro pendek dan lirik kosong tidak memberi jeda`() {
        assertNull(introGapMs(lines(2_000L to "a")))
        assertNull(introGapMs(emptyList()))
    }

    @Test
    fun `intro yang sudah ditandai baris kosong tidak digandakan`() {
        // Baris kosong pertama sudah menampilkan titiknya sendiri.
        assertNull(introGapMs(lines(0L to "", 15_000L to "a")))
    }

    // ── Penanda jeda dari waktu akhir ────────────────────────────

    private fun timed(start: Long, end: Long?, text: String = "x") =
        SyncedLine(id = 0, timeMs = start, text = text, endMs = end)

    @Test
    fun `jeda panjang antara akhir dan awal disisipi baris kosong`() {
        val hasil = insertInterludeMarkers(listOf(timed(1_000, 2_000), timed(9_000, 10_000)))
        assertEquals(listOf(1_000L, 2_000L, 9_000L), hasil.map { it.timeMs })
        assertTrue(hasil[1].isInterlude)
        assertEquals(listOf(0, 1, 2), hasil.map { it.id })
        assertEquals(7_000L, interludeGapMs(hasil, 1))
    }

    @Test
    fun `jeda pendek dan baris tanpa waktu akhir tidak disisipi`() {
        assertEquals(2, insertInterludeMarkers(listOf(timed(1_000, 2_000), timed(4_000, 5_000))).size)
        assertEquals(2, insertInterludeMarkers(listOf(timed(1_000, null), timed(9_000, 10_000))).size)
    }

    @Test
    fun `penanda yang sudah ada tidak digandakan`() {
        val l = listOf(timed(1_000, 2_000), timed(2_000, null, text = ""), timed(9_000, 10_000))
        assertEquals(3, insertInterludeMarkers(l).size)
    }

    // ── Taksiran akhir baris bertimer per baris ──────────────────

    /** (waktu, isInterlude) tiap baris hasil, cukup untuk membaca bentuknya. */
    private fun bentuk(vararg pairs: Pair<Long, String>) =
        insertInterludeMarkers(lines(*pairs)).map { it.timeMs to it.isInterlude }

    @Test
    fun `baris pendek berentang panjang dianggap selesai setelah empat detik`() {
        assertEquals(
            listOf(0L to false, 4_000L to true, 20_000L to false),
            bentuk(0L to "ab", 20_000L to "c"),
        )
    }

    @Test
    fun `taksiran mengikuti jumlah huruf tanpa spasi`() {
        val duaPuluhHuruf = "abcd ".repeat(5).trim()
        assertEquals(7_000L, bentuk(0L to duaPuluhHuruf, 20_000L to "c")[1].first)
    }

    @Test
    fun `taksiran dibatasi dua belas detik`() {
        val panjang = "a".repeat(100)
        assertEquals(12_000L, bentuk(0L to panjang, 20_000L to "c")[1].first)
        // Sisa dua detik bukan jeda.
        assertEquals(2, bentuk(0L to panjang, 14_000L to "c").size)
    }

    @Test
    fun `rentang delapan detik atau kurang tidak ditaksir`() {
        assertEquals(2, bentuk(0L to "ab", 8_000L to "c").size)
        assertEquals(3, bentuk(0L to "ab", 8_001L to "c").size)
        assertEquals(8_000L, sungEndMs(lines(0L to "ab")[0], 8_000L))
    }

    @Test
    fun `penanda bawaan yang telat dilebur dengan sisipan`() {
        assertEquals(
            listOf(0L to false, 4_000L to true, 30_000L to false),
            bentuk(0L to "ab", 20_000L to "", 30_000L to "c"),
        )
    }

    @Test
    fun `penanda bawaan yang tepat waktu dipertahankan`() {
        assertEquals(
            listOf(0L to false, 3_000L to true, 30_000L to false),
            bentuk(0L to "ab", 3_000L to "", 30_000L to "c"),
        )
    }

    @Test
    fun `baris kosong berurutan jadi satu jeda`() {
        assertEquals(
            listOf(0L to false, 2_000L to true, 9_000L to false),
            bentuk(0L to "ab", 2_000L to "", 4_000L to "", 9_000L to "c"),
        )
    }

    @Test
    fun `baris terakhir dan daftar kosong tidak ditambahi apa pun`() {
        assertEquals(1, bentuk(0L to "ab").size)
        assertEquals(emptyList<SyncedLine>(), insertInterludeMarkers(emptyList()))
    }

    @Test
    fun `baris per kata berakhir di kata terakhir walau end baris lebih jauh`() {
        val kata = listOf(SyncedWord(0, "la ", 500), SyncedWord(500, "la", 1_500))
        val hasil = insertInterludeMarkers(
            listOf(timed(0, 9_000).copy(words = kata), timed(9_000, 10_000)),
        )
        assertEquals(listOf(0L, 1_500L, 9_000L), hasil.map { it.timeMs })
    }

    @Test
    fun `kata terakhir tanpa waktu akhir dianggap dua detik`() {
        val line = timed(0, null).copy(words = listOf(SyncedWord(0, "la "), SyncedWord(1_000, "la")))
        assertEquals(3_000L, sungEndMs(line, 20_000))
        assertEquals("tidak melewati baris berikutnya", 2_000L, sungEndMs(line, 2_000))
    }

    @Test
    fun `menyisipkan dua kali memberi hasil yang sama`() {
        val sekali = insertInterludeMarkers(lines(0L to "ab", 20_000L to "", 30_000L to "c"))
        assertEquals(sekali, insertInterludeMarkers(sekali))
    }
}
