package com.tglabs.spotivibe.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Vektor dari Tekno (`RomanizerTests.swift`). Kata umum, bukan lirik. */
class HepburnTest {

    @Test
    fun `ou oo uu aa jadi makron, ei dan ii tidak`() {
        assertEquals("tōkyō", withMacrons("toukyou", "東京"))
        assertEquals("ōsaka", withMacrons("oosaka", "大阪"))
        assertEquals("yūki", withMacrons("yuuki", "ゆうき"))
        assertEquals("okāsan", withMacrons("okaasan", "おかあさん"))
        assertEquals("sensei", withMacrons("sensei", "先生"))
        assertEquals("atarashii", withMacrons("atarashii", "新しい"))
    }

    @Test
    fun `akhiran kata kerja setelah kanji bukan vokal panjang`() {
        assertEquals("omou", hepburnWord("思う", "オモウ"))
        assertEquals("suu", hepburnWord("吸う", "スウ"))
        assertEquals("tabeyō", hepburnWord("食べよう", "タベヨウ"))
    }

    @Test
    fun `partikel dibaca sesuai ucapan hanya kalau berdiri sendiri`() {
        assertEquals("wa", hepburnWord("は", "ハ"))
        assertEquals("o", hepburnWord("を", "ヲ"))
        assertEquals("e", hepburnWord("へ", "ヘ"))
        assertEquals("hana", hepburnWord("はな", "ハナ"))
    }

    @Test
    fun `salam berakhiran partikel dibaca wa`() {
        assertEquals("konnichiwa", hepburnWord("こんにちは", "コンニチハ"))
        assertEquals("konbanwa", hepburnWord("こんばんは", "コンバンハ"))
        assertEquals("konbanwa", hepburnWord("今晩は", "コンバンハ"))
    }

    @Test
    fun `apostrof setelah n hanya sebelum vokal atau y`() {
        assertEquals("konnichi", kanaToRomaji("こんにち"))
        assertEquals("gen'in", kanaToRomaji("げんいん"))
        assertEquals("hon'ya", kanaToRomaji("ほんや"))
    }

    @Test
    fun `sokuon menggandakan konsonan dan tch untuk ch`() {
        assertEquals("kitte", kanaToRomaji("きって"))
        assertEquals("matcha", kanaToRomaji("まっちゃ"))
        assertEquals("a", kanaToRomaji("あっ"))
    }

    @Test
    fun `tanda panjang katakana jadi makron`() {
        assertEquals("rāmen", kanaToRomaji("ラーメン"))
        assertEquals("kēki", kanaToRomaji("ケーキ"))
        assertEquals("", kanaToRomaji("ー"))
    }

    @Test
    fun `tanda baca CJK dan lebar penuh jadi Latin`() {
        assertEquals("“a”, b!?", latinPunctuation("「a」, b！？"))
        assertEquals(",.", latinPunctuation("、。"))
    }

    @Test
    fun `kata dipisah satu spasi dan tanda baca menempel`() {
        val line = RomanLine()
        line.appendWord("tōkyō")
        line.appendRaw("、")
        line.appendRaw("「")
        line.appendWord("ōsaka")
        line.appendRaw("」 ")
        line.appendRaw("OK")
        line.appendRaw(" ")
        line.appendRaw("don't")
        assertEquals("tōkyō, “ōsaka” OK don't", line.toString())
    }

    @Test
    fun `romanisasi yang sama dengan teksnya tidak ditampilkan`() {
        assertNull(shownRomanization(" oh YEAH ", "Oh yeah"))
        assertNull(shownRomanization("  ", "바다"))
        assertNull(shownRomanization(null, "바다"))
        assertEquals("bada", shownRomanization(" bada ", "바다"))
    }

    @Test
    fun `tombol romanisasi muncul untuk romanisasi bawaan walau scriptnya tidak didukung`() {
        val tanpa = listOf(SyncedLine(0, 0, "東京の空"))
        assertEquals(false, canRomanize(tanpa, setOf(Script.KO)))
        assertEquals(true, canRomanize(tanpa.map { it.copy(romanization = "tōkyō no sora") }, setOf(Script.KO)))
        assertEquals(false, canRomanize(listOf(SyncedLine(0, 0, "oh", romanization = "Oh")), ROMANIZABLE_ALL))
    }
}
