package com.tglabs.spotivibe.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackMatchTest {

    @Test
    fun `judul dinormalisasi tanpa kurung akhiran dan aksen`() {
        assertEquals("blinding lights", normalizeTitle("Blinding Lights (Mixed)"))
        assertEquals("blinding lights", normalizeTitle("Blinding Lights - Remastered 2020"))
        assertEquals("cafe", normalizeTitle("Café"))
        assertEquals("夜に駆ける", normalizeTitle("夜に駆ける"))
    }

    @Test
    fun `judul sama cocok`() {
        assertTrue(titlesMatch("Blinding Lights", "BLINDING LIGHTS"))
        assertTrue(titlesMatch("Blinding Lights", "Blinding Lights (Mixed)"))
    }

    @Test
    fun `remix live dan acoustic ditolak kalau lagunya bukan versi itu`() {
        assertFalse(titlesMatch("Blinding Lights", "Blinding Lights [Major Lazer Remix]"))
        assertFalse(titlesMatch("Blinding Lights", "Blinding Lights - Live"))
        assertTrue(titlesMatch("Blinding Lights - Live", "Blinding Lights (Live)"))
    }

    @Test
    fun `judul berbeda tidak cocok`() {
        assertFalse(titlesMatch("Blinding Lights", "Save Your Tears"))
    }

    @Test
    fun `artis utama cukup untuk kolaborasi`() {
        assertTrue(artistsMatch("The Weeknd", "The Weeknd"))
        assertTrue(artistsMatch("Daft Punk, Pharrell Williams", "Daft Punk feat. Pharrell Williams"))
        assertTrue(artistsMatch("Beyoncé", "Beyonce & JAY-Z"))
    }

    @Test
    fun `artis lain tidak cocok`() {
        assertFalse(artistsMatch("The Weeknd", "All Hail The Queen"))
        assertFalse(artistsMatch("", "The Weeknd"))
    }

    // ── Vektor dari Tekno ────────────────────────────────────────

    @Test
    fun `akhiran rilis dan feat diabaikan saat mencocokkan`() {
        listOf(
            "Paper Lanterns (feat. Someone Else)", "Paper Lanterns feat. Someone Else", "Paper Lanterns ft. Someone",
            "Paper Lanterns featuring Someone", "Paper Lanterns - 2011 Remaster", "Paper Lanterns - Radio Edit",
            "Paper Lanterns [Bonus Track]", "ＰＡＰＥＲ　Lanterns",
        ).forEach { assertTrue(it, titlesMatch("Paper Lanterns", it)) }
        assertTrue(titlesMatch("Feather Light", "feather light"))
        assertFalse(titlesMatch("Go", "Gold"))
    }

    /** Strip yang bukan akhiran versi adalah bagian judulnya. */
    @Test
    fun `strip di tengah judul tidak membuang nama lagunya`() {
        assertFalse(titlesMatch("Night - Day", "Night - Dawn"))
        assertTrue(titlesMatch("Paper Lanterns", "Paper Lanterns - From \"The Harbour\""))
        assertTrue(titlesMatch("Paper Lanterns - From \"The Harbour\"", "Paper Lanterns"))
        assertFalse(titlesMatch("[Intro]", "[Outro]"))
    }

    @Test
    fun `artis cocok lewat nama mana pun yang sama`() {
        assertTrue(artistsMatch("Alpha & Beta", "Beta"))
        assertTrue(artistsMatch("Beta", "Alpha feat. Beta"))
        assertTrue(artistsMatch("The Night Owls", "Night Owls"))
        assertTrue(artistsMatch("OW", "OW (오우)"))
        assertFalse(artistsMatch("Alpha & Beta", "Gamma"))
        assertFalse(artistsMatch("Ab", "Abba"))
    }

    /** ID lagu player non-Spotify dibangun dari fungsi ini; hasilnya tidak boleh berubah. */
    @Test
    fun `normalizeTitle tetap sama untuk ID lagu`() {
        assertEquals("night", normalizeTitle("Night - Day"))
        assertEquals("paper lanterns feat someone", normalizeTitle("Paper Lanterns feat. Someone"))
    }
}
