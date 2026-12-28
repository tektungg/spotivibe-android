package com.tglabs.spotivibe.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Vektor dari Tekno (`LyricPreviewTests.swift`), dalam milidetik. */
class LyricPreviewTest {

    private fun line(start: Long, text: String) = SyncedLine(id = 0, timeMs = start, text = text)

    /** Baris per kata yang kata terakhirnya selesai di [lastWordEnd]. */
    private fun worded(start: Long, lastWordEnd: Long) = line(start, "lorem ipsum").copy(
        words = listOf(
            SyncedWord(start, "lorem ", lastWordEnd - 500),
            SyncedWord(lastWordEnd - 500, "ipsum", lastWordEnd),
        ),
    )

    private fun song(vararg lines: SyncedLine) = insertInterludeMarkers(lines.toList())

    @Test
    fun `jeda dua detik, baris berikutnya tampil satu detik lebih dulu`() {
        val l = song(worded(1_000, 4_000), line(6_000, "dolor sit"))
        assertEquals(5_000L, previewStartMs(l, 1))
        assertEquals(0, displayLineIndex(l, 4_900))
        assertEquals(1, displayLineIndex(l, 5_000))
        assertEquals("baris aktif tidak berubah", 0, findActiveLineIndex(l, 5_000))
    }

    @Test
    fun `jeda pendek, tidak pernah menutupi kata yang masih dinyanyikan`() {
        val l = song(worded(1_000, 4_600), line(5_000, "dolor sit"))
        assertEquals(4_600L, previewStartMs(l, 1))
        assertEquals(0, displayLineIndex(l, 4_599))
        assertEquals(1, displayLineIndex(l, 4_600))
    }

    @Test
    fun `baris bertimer per baris yang rapat tidak punya pratinjau`() {
        val l = song(line(1_000, "a"), line(4_000, "b"))
        for (t in 1_000L..6_000L step 50) assertEquals(findActiveLineIndex(l, t), displayLineIndex(l, t))
    }

    @Test
    fun `setelah jeda barisnya tampil lebih dulu, titik jedanya tidak`() {
        val l = song(worded(1_000, 3_000), line(9_000, "dolor sit"))
        assertNull(previewStartMs(l, 1))
        assertEquals(0, displayLineIndex(l, 2_900))
        assertEquals(1, displayLineIndex(l, 3_500))
        assertEquals(1, displayLineIndex(l, 7_999))
        assertEquals(2, displayLineIndex(l, 8_000))
    }

    @Test
    fun `baris pertama tampil satu detik sebelum mulai`() {
        val l = song(line(2_000, "a"), line(5_000, "b"))
        assertEquals(-1, displayLineIndex(l, 999))
        assertEquals(0, displayLineIndex(l, 1_000))
    }

    @Test
    fun `daftar kosong dan index di luar daftar aman`() {
        assertEquals(-1, displayLineIndex(emptyList(), 1_000))
        assertNull(previewStartMs(song(line(2_000, "a")), 1))
        assertNull(nextDisplayChangeMs(song(line(2_000, "a")), 2_000))
    }

    @Test
    fun `perubahan berikutnya adalah pratinjau lalu awal baris`() {
        val l = song(worded(1_000, 4_000), line(6_000, "dolor sit"))
        assertEquals(5_000L, nextDisplayChangeMs(l, 4_000))
        assertEquals(6_000L, nextDisplayChangeMs(l, 5_000))
    }

    @Test
    fun `engine bangun tepat di pratinjau`() {
        var now = 0L
        val engine = LyricsSyncEngine(nowMs = { now })
        engine.onLyrics(song(worded(1_000, 4_000), line(6_000, "dolor sit")))
        engine.onPlayerState(progressMs = 4_900, capturedAtMs = 0, isPaused = false)
        assertEquals(100L, engine.nextDelayMs())
        now = 100
        assertEquals(1, engine.displayIndex())
        assertEquals(0, engine.activeIndex())
    }
}
