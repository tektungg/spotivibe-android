package com.tglabs.spotivibe.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Vektor dari `LyricRejectionsTests` milik Tekno. */
class LyricRejectionsTest {

    @Test
    fun `tambah dan hapus per lagu`() {
        val r = LyricRejections().add("a", "lrclib:7").add("a", "amll:1").add("a", "lrclib:7").add("b", "lrclib:9")
        assertEquals(setOf("lrclib:7", "amll:1"), r.idsFor("a"))
        assertEquals(setOf("lrclib:9"), r.idsFor("b"))
        assertEquals(emptySet<String>(), r.clear("a").idsFor("a"))
        assertEquals(setOf("lrclib:9"), r.clear("a").idsFor("b"))
        assertEquals(LyricRejections(), r.clear("a").clear("b"))
    }

    @Test
    fun `lewat batas membuang lagu terlama`() {
        val r = (0..LyricRejections.MAX_SONGS).fold(LyricRejections()) { acc, i -> acc.add("lagu $i", "lrclib:$i") }
        assertEquals(LyricRejections.MAX_SONGS, r.songs.size)
        assertTrue(r.idsFor("lagu 0").isEmpty())
        assertEquals(setOf("lrclib:1"), r.idsFor("lagu 1"))
    }

    @Test
    fun `penolakan baru menjadikan lagunya terbaru`() {
        val penuh = (0 until LyricRejections.MAX_SONGS).fold(LyricRejections()) { acc, i -> acc.add("lagu $i", "lrclib:$i") }
        val r = penuh.add("lagu 0", "amll:0").add("lagu baru", "lrclib:x")
        assertEquals(setOf("lrclib:0", "amll:0"), r.idsFor("lagu 0"))
        assertTrue(r.idsFor("lagu 1").isEmpty())
    }

    @Test
    fun `lirik tanpa id tidak pernah dianggap ditolak`() {
        assertFalse(LyricsResult("t", null, "x").isRejectedIn(setOf("lrclib:1")))
        assertTrue(LyricsResult("t", null, "x", answerId = "lrclib:1").isRejectedIn(setOf("lrclib:1")))
    }
}
