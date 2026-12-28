package com.tglabs.spotivibe.ui.component

import com.tglabs.spotivibe.domain.SyncedWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WordHighlightTest {

    private val words = listOf(SyncedWord(1_000, "satu "), SyncedWord(1_500, "dua "), SyncedWord(2_000, "tiga"))

    @Test
    fun `kata terhitung tepat saat waktunya mulai`() {
        assertEquals(0, sungWordCount(words, 999))
        assertEquals(1, sungWordCount(words, 1_000))
        assertEquals(1, sungWordCount(words, 1_499))
        assertEquals(3, sungWordCount(words, 9_000))
        assertEquals(0, sungWordCount(emptyList(), 9_000))
    }

    @Test
    fun `belum ada kata yang dinyanyikan berarti tanpa batas`() {
        assertNull(lastSungStartMs(words, 0))
        assertEquals(1_500L, lastSungStartMs(words, 2))
    }

    /** Aturan lama menilai tiap kata dari waktunya sendiri, bukan dari urutannya di baris. */
    @Test
    fun `kata tidak berurutan tetap dinilai menurut waktunya`() {
        val shuffled = listOf(SyncedWord(2_000, "c"), SyncedWord(1_000, "a"), SyncedWord(1_500, "b"), SyncedWord(1_500, "b2"))
        for (now in 0L..2_500L step 250) {
            val until = lastSungStartMs(shuffled, sungWordCount(shuffled, now))
            val sung = shuffled.map { until != null && it.timeMs <= until }
            assertEquals("pada $now", shuffled.map { it.timeMs <= now }, sung)
        }
    }
}
