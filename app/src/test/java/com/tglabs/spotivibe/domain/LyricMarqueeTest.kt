package com.tglabs.spotivibe.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Vektor dari Tekno (`LyricMarqueeTests.swift`): tempat 100 px, jarak aman 20, teks 300. */
class LyricMarqueeTest {

    private val box = MarqueeBox(textPx = 300f, visiblePx = 100f, leadPx = 20f)
    private val words = listOf(10, 11, 12, 15, 16, 17).mapIndexed { i, s -> MarqueeWord(50f * (i + 1), s * 1_000L) }
    private val perKata = marqueeKnots(box, 10_000, 18_000, words)
    private val perBaris = marqueeKnots(box, 10_000, 18_000, emptyList())

    private fun at(knots: List<MarqueeKnot>, ms: Long) = marqueeOffsetAt(knots, ms)

    private fun assertMonotonic(knots: List<MarqueeKnot>) {
        val samples = (0L..20_000L step 20).map { at(knots, it) }
        assertTrue(samples.zipWithNext().all { (a, b) -> a <= b })
        assertTrue(samples.all { it in 0f..200f })
    }

    @Test
    fun `teks yang muat tidak pernah bergerak`() {
        for (width in listOf(60f, 100f)) {
            val knots = marqueeKnots(box.copy(textPx = width), 1_000, 2_000, words)
            assertEquals(emptyList<MarqueeKnot>(), knots)
            assertEquals(0f, at(knots, 1_500))
            assertNull(msUntilMarqueeMoves(knots, 0))
        }
    }

    @Test
    fun `tiap kata terlihat penuh saat mulai dinyanyikan`() {
        val harapan = mapOf(
            0L to 0f, 10_000L to 0f, 10_500L to 10f, 11_000L to 20f, 11_500L to 45f, 12_000L to 70f,
            13_500L to 95f, 15_000L to 120f, 15_500L to 145f, 16_000L to 170f, 16_500L to 185f,
            17_000L to 200f, 25_000L to 200f,
        )
        assertEquals(harapan, harapan.mapValues { at(perKata, it.key) })
        words.forEach { w ->
            val offset = at(perKata, w.startMs)
            assertTrue(offset == 200f || w.trailingPx - offset <= 80f)
        }
    }

    @Test
    fun `tidak pernah mundur, juga untuk kata yang tumpang tindih atau terbalik`() {
        assertMonotonic(perKata)
        assertMonotonic(marqueeKnots(box, 0, 4_000, listOf(MarqueeWord(150f, 0), MarqueeWord(300f, 1_000))))
        val terbalik = marqueeKnots(box, 0, 2_000, listOf(MarqueeWord(250f, 0), MarqueeWord(50f, 1_000)))
        assertEquals(listOf(170f, 170f, 170f), listOf(1_000L, 1_500L, 3_000L).map { at(terbalik, it) })
        assertMonotonic(marqueeKnots(box, 0, 9_000, listOf(MarqueeWord(150f, 5_000), MarqueeWord(300f, 1_000))))
    }

    @Test
    fun `baris tanpa waktu kata selesai di tiga perempat rentangnya`() {
        val harapan = mapOf(9_000L to 0f, 10_000L to 0f, 11_500L to 50f, 13_000L to 100f, 16_000L to 200f, 30_000L to 200f)
        assertEquals(harapan, harapan.mapValues { at(perBaris, it.key) })
    }

    @Test
    fun `baris tanpa rentang langsung ke ujung`() {
        for (end in listOf(10_000L, 8_000L)) {
            val knots = marqueeKnots(box, 10_000, end, emptyList())
            assertEquals(0f, at(knots, 9_900))
            assertEquals(200f, at(knots, 10_000))
        }
    }

    @Test
    fun `frame hanya diminta saat bergerak`() {
        assertEquals("menunggu baris mulai", 10_000L, msUntilMarqueeMoves(perBaris, 0))
        assertEquals("sedang bergerak", 0L, msUntilMarqueeMoves(perBaris, 12_000))
        assertNull("sudah di ujung", msUntilMarqueeMoves(perBaris, 16_000))
        assertEquals(0L, msUntilMarqueeMoves(perKata, 13_000))
        assertNull(msUntilMarqueeMoves(perKata, 17_000))
    }

    @Test
    fun `akhir kata dihitung di dalam teks yang sudah dirapikan`() {
        val line = SyncedLine(0, 0, "Lorem ipsum", words = listOf(SyncedWord(0, " Lo"), SyncedWord(5, "rem "), SyncedWord(9, "ipsum ")))
        assertEquals(listOf(2 to 0L, 5 to 5L, 11 to 9L), wordEndOffsets(line))
        assertEquals(emptyList<Pair<Int, Long>>(), wordEndOffsets(line.copy(text = "lain")))
        assertEquals(emptyList<Pair<Int, Long>>(), wordEndOffsets(SyncedLine(0, 0, "a")))
    }

    @Test
    fun `baris terakhir ditaksir dari teksnya`() {
        val l = listOf(SyncedLine(0, 0, "ab"), SyncedLine(1, 5_000, "ab"))
        assertEquals(5_000L, lineSungEndMs(l, 0))
        assertEquals(9_000L, lineSungEndMs(l, 1))
        assertNull(lineSungEndMs(l, 2))
    }
}
