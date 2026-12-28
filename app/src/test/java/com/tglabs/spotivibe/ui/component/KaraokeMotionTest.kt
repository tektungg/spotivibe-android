package com.tglabs.spotivibe.ui.component

import androidx.compose.runtime.snapshots.Snapshot
import com.tglabs.spotivibe.domain.KaraokeGlyph
import com.tglabs.spotivibe.domain.wordMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val MS = 1_000_000L
private const val FRAME_MS = 16L

class KaraokeMotionTest {

    private val glyphs = listOf(
        KaraokeGlyph("won", 1_000, 1_300, wordIndex = 0),
        KaraokeGlyph("der ", 1_300, 1_600, wordIndex = 0),
        KaraokeGlyph("ful", 1_600, 2_000, wordIndex = 1),
    )

    private class Player(glyphs: List<KaraokeGlyph>, startMs: Long) {
        val motion = KaraokeMotion(glyphs, startMs)
        val all = motion.words.flatten()
        private var frameMs = 5_000L

        fun frame(progressMs: Long, isPlaying: Boolean = false, scale: Float = 1f, stepMs: Long = FRAME_MS): Boolean {
            frameMs += stepMs
            return motion.onFrame(frameMs * MS, progressMs, isPlaying, scale)
        }

        fun runUntilIdle(progressMs: Long): Int {
            var frames = 0
            while (frame(progressMs)) check(++frames < 1_000) { "tidak pernah tenang" }
            return frames
        }

        fun state() = all.map { listOf(it.progress, it.scale, it.liftEm, it.glow) }
    }

    /** Jumlah state yang ditulis selama [block]. */
    private fun writesDuring(block: () -> Unit): Int {
        var writes = 0
        val snapshot = Snapshot.takeMutableSnapshot(writeObserver = { writes++ })
        try {
            snapshot.enter(block)
        } finally {
            snapshot.dispose()
        }
        return writes
    }

    @Test
    fun `dikelompokkan per kata sesuai urutan`() {
        val words = KaraokeMotion(glyphs, 0).words.map { word -> word.map { it.glyph.text } }
        assertEquals(listOf(listOf("won", "der "), listOf("ful")), words)
    }

    /** Baris yang baru aktif di tengah kata tidak boleh membesar dari nol. */
    @Test
    fun `mulai di keadaan posisi awal tanpa animasi`() {
        val player = Player(glyphs, startMs = 1_150)
        val target = wordMotion(0.5f)
        val first = player.all.first()
        assertEquals(0.5f, first.progress, 0f)
        assertEquals(target.scale, first.scale, 0f)
        assertEquals(target.liftEm, first.liftEm, 0f)
        assertEquals(target.glow, first.glow, 0f)
        assertFalse("pause di posisi awal: tidak ada yang perlu digerakkan", player.frame(1_150))
    }

    @Test
    fun `saat pause pegas tenang lalu frame tidak diminta lagi`() {
        val player = Player(glyphs, startMs = 0)
        assertTrue(player.frame(1_150))
        assertTrue("pegas butuh beberapa frame", player.runUntilIdle(1_150) > 5)
        assertEquals(wordMotion(0.5f).glow, player.all.first().glow, 0f)
    }

    @Test
    fun `tidak ada tulisan state saat diam`() {
        val player = Player(glyphs, startMs = 0)
        player.runUntilIdle(1_150)
        assertEquals(0, writesDuring { repeat(10) { player.frame(1_150) } })
    }

    /** Hanya potongan yang sedang bergerak yang digambar ulang, bukan seluruh baris. */
    @Test
    fun `potongan yang belum giliran tidak ditulis`() {
        val player = Player(glyphs, startMs = 1_000)
        val before = player.state().last()
        val writes = writesDuring { player.frame(1_100) }
        assertEquals("cuma progress suku pertama; pegasnya baru jalan di frame berikutnya", 1, writes)
        assertEquals(before, player.state().last())
    }

    @Test
    fun `posisi diekstrapolasi dari jam frame selama lagu jalan`() {
        val player = Player(glyphs, startMs = 1_000)
        player.frame(1_000, isPlaying = true)
        repeat(3) { player.frame(1_000, isPlaying = true) }
        assertEquals(3 * FRAME_MS / 300f, player.all.first().progress, 1e-4f)
    }

    @Test
    fun `ekstrapolasi berhenti 400 ms di atas posisi terakhir`() {
        val player = Player(listOf(KaraokeGlyph("a", 0, 10_000, 0)), startMs = 1_000)
        repeat(200) { player.frame(1_000, isPlaying = true) }
        assertEquals(1_400 / 10_000f, player.all.first().progress, 0f)
        assertFalse("posisi macet: tidur sampai ada laporan baru", player.frame(1_000, isPlaying = true))
        assertTrue("laporan baru menggerakkannya lagi", player.frame(2_000, isPlaying = true))
    }

    @Test
    fun `lagu jalan terus meminta frame sebelum kata berikutnya mulai`() {
        val player = Player(glyphs, startMs = 900)
        assertTrue(player.frame(900, isPlaying = true))
        assertTrue(player.frame(900, isPlaying = true))
    }

    @Test
    fun `baris yang sudah habis dinyanyikan berhenti meminta frame`() {
        val player = Player(glyphs, startMs = 3_000)
        assertFalse(player.frame(3_000, isPlaying = true))
    }

    @Test
    fun `seek mundur mengembalikan potongan ke belum dinyanyikan`() {
        val player = Player(glyphs, startMs = 3_000)
        player.runUntilIdle(500)
        val rest = wordMotion(0f)
        player.all.forEach {
            assertEquals(0f, it.progress, 0f)
            assertEquals(rest.scale, it.scale, 0f)
            assertEquals(rest.glow, it.glow, 0f)
        }
    }

    /** Kembali dari layar mati: pegas melanjutkan geraknya, tidak melompat ke akhir. */
    @Test
    fun `jeda frame panjang dijepit`() {
        fun glowAfter(gapMs: Long): Float {
            val player = Player(glyphs, startMs = 0)
            repeat(3) { player.frame(1_150) }
            player.frame(1_150, stepMs = gapMs)
            return player.all.first().glow
        }
        assertEquals(glowAfter(100), glowAfter(60_000), 0f)
        assertTrue(glowAfter(60_000) != wordMotion(0.5f).glow)
    }

    @Test
    fun `skala animasi sistem nol melewati pegas`() {
        val player = Player(glyphs, startMs = 0)
        player.frame(1_150, scale = 0f)
        player.frame(1_150, scale = 0f)
        assertEquals(wordMotion(0.5f).glow, player.all.first().glow, 0f)
        assertFalse(player.frame(1_150, scale = 0f))
    }

    @Test
    fun `baris tanpa potongan tidak meminta frame selamanya`() {
        val player = Player(emptyList(), startMs = 0)
        assertFalse(player.frame(1, isPlaying = true))
    }
}
