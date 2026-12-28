package com.tglabs.spotivibe.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Vektor dari `LyricScriptTests` milik Tekno. Semua teks buatan. */
class LyricScriptTest {

    @Test
    fun `tulisan terbanyak menang walau ada kata Inggris`() {
        assertEquals(LyricScript.Hangul, dominantScript("바다 노래 oh yeah"))
        assertEquals(LyricScript.Latin, dominantScript("walking by the quiet morning sea, 바다"))
    }

    @Test
    fun `kana membuat kanji terbaca Jepang`() {
        assertEquals(LyricScript.Japanese, dominantScript("海の歌 うみ"))
        assertEquals(LyricScript.Japanese, dominantScript("ウミ ソング"))
        assertEquals(LyricScript.Han, dominantScript("海上明月"))
    }

    @Test
    fun `Latin Kiril dan Yunani dibedakan`() {
        assertEquals(LyricScript.Latin, dominantScript("the sea sings softly"))
        assertEquals(LyricScript.Cyrillic, dominantScript("море поёт тихо"))
        assertEquals(LyricScript.Greek, dominantScript("η θάλασσα τραγουδά"))
    }

    @Test
    fun `teks tanpa huruf tidak punya tulisan`() {
        assertNull(dominantScript("... 123 !"))
        assertNull(dominantScript(""))
    }

    @Test
    fun `penanda versi di kurung atau setelah strip`() {
        assertEquals(LyricScript.Japanese, versionMarkerScript("Sea Song (Japanese Ver.)"))
        assertEquals(LyricScript.Japanese, versionMarkerScript("Sea Song [JPN VER]"))
        assertEquals(LyricScript.Japanese, versionMarkerScript("Sea Song (japanese version)"))
        assertEquals(LyricScript.Hangul, versionMarkerScript("Sea Song - Korean Version"))
        assertEquals(LyricScript.Han, versionMarkerScript("Sea Song (Chinese Ver.)"))
        assertEquals(LyricScript.Han, versionMarkerScript("Sea Song - Mandarin Version"))
        assertEquals(LyricScript.Latin, versionMarkerScript("Sea Song [English Ver.]"))
    }

    @Test
    fun `kata bahasa di luar kurung atau tanpa ver bukan penanda`() {
        assertNull(versionMarkerScript("Sea Song"))
        assertNull(versionMarkerScript("Japanese Ver Of The Sea"))
        assertNull(versionMarkerScript("Sea Song (Live)"))
        assertNull(versionMarkerScript("Sea Song (Japanese)"))
    }

    @Test
    fun `hasil lirik dinilai dari baris synced atau teks polos`() {
        val synced = listOf(SyncedLine(0, 0, "바다 노래"), SyncedLine(1, 2_000, "푸른 하늘"))
        assertEquals(LyricScript.Hangul, dominantScript(LyricsResult("t", synced, plain = "english words here")))
        assertEquals(LyricScript.Japanese, dominantScript(LyricsResult("t", null, "海の歌\nうみ")))
        assertNull(dominantScript(LyricsResult("t", null, null)))
    }
}
