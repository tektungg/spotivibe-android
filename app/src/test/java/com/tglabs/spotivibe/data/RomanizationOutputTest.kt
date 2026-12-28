package com.tglabs.spotivibe.data

import com.tglabs.spotivibe.domain.Script
import com.tglabs.spotivibe.domain.SyncedLine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Keluaran akhir [RomanizationService] dengan kamus sungguhan. Kata umum, bukan lirik. */
class RomanizationOutputTest {

    private suspend fun ja(text: String) = service.romanize(text, Script.JA)

    @Test
    fun `Jepang memakai ejaan Hepburn`() = runTest {
        assumeTrue(SUPPORTS_JAPANESE)
        val harapan = mapOf(
            "東京" to "tōkyō",
            "ありがとう" to "arigatō",
            "空港" to "kūkō",
            "思う" to "omou",
            "この歌" to "kono uta",
            "東京へ行く" to "tōkyō e iku",
            "猫を見る" to "neko o miru",
            "私は学生です" to "watashi wa gakusei desu",
            "東京 too good" to "tōkyō too good",
            "東京、大阪" to "tōkyō, ōsaka",
            "「東京」" to "“tōkyō”",
            "こんにちは" to "konnichiwa",
            "こんばんは" to "konbanwa",
        )
        assertEquals(harapan, harapan.mapValues { ja(it.key) })
    }

    @Test
    fun `akhiran kata kerja menyambung dan kata di luar kamus tetap terbaca`() = runTest {
        assumeTrue(SUPPORTS_JAPANESE)
        val harapan = mapOf(
            "行った" to "itta",
            "食べよう" to "tabeyō",
            "食べました" to "tabemashita",
            "行きません" to "ikimasen",
            "見ている" to "mite iru",
            "忘れないで" to "wasurenaide",
            "ラーメン" to "rāmen",
            "スポチバイブ" to "supochibaibu",
        )
        assertEquals(harapan, harapan.mapValues { ja(it.key) })
    }

    @Test
    fun `Mandarin dan Korea memakai tanda baca Latin`() = runTest {
        assertEquals("nǐ hǎo, shì jiè", service.romanize("你好，世界", Script.ZH))
        assertEquals("nǐ hǎo OK", service.romanize("你好 OK", Script.ZH))
        assertEquals("annyeonghaseyo!", service.romanize("안녕하세요！", Script.KO))
        assertEquals("bada oh yeah", service.romanize("바다 oh yeah", Script.KO))
    }

    @Test
    fun `romanisasi bawaan menang, yang sama dengan teks dibuang`() = runTest {
        val lines = listOf(
            SyncedLine(0, 0, "바다", romanization = "ba da"),
            SyncedLine(1, 1_000, "바다"),
            SyncedLine(2, 2_000, "oh yeah", romanization = "Oh yeah"),
            SyncedLine(3, 3_000, ""),
        )
        assertEquals(mapOf(0 to "ba da", 1 to "bada", 2 to null, 3 to null), service.romanizeSong(lines))
    }

    private companion object {
        /** Satu instance: memuat IPADIC makan 1-2 detik. */
        val service = RomanizationService()
    }
}
