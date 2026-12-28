package com.tglabs.spotivibe.data

import com.atilika.kuromoji.ipadic.Token
import com.atilika.kuromoji.ipadic.Tokenizer
import com.tglabs.spotivibe.domain.IdleHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.tukaani.xz.XZInputStream
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

/** Kamus `.xz` buatan `compressIpadic` harus tidak bisa dibedakan dari bawaan kuromoji. */
class IpadicLoaderTest {

    private val classLoader: ClassLoader = checkNotNull(javaClass.classLoader)

    private fun load(from: ClassLoader = classLoader): Tokenizer =
        runBlocking { loadIpadicTokenizer(XzResources(from)) }

    private fun describe(token: Token): List<Any?> = listOf(
        token.surface, token.reading, token.pronunciation, token.baseForm,
        token.partOfSpeechLevel1, token.partOfSpeechLevel2, token.partOfSpeechLevel3, token.partOfSpeechLevel4,
        token.conjugationType, token.conjugationForm, token.isKnown, token.position,
    )

    /**
     * Isi buffer yang terpotong tidak melempar apa pun, hanya mengubah hasil
     * pemenggalan. Karena itu yang dibandingkan token demi token.
     */
    @Test
    fun `hasil tokenisasi sama persis dengan kamus bawaan`() {
        val original = Tokenizer.Builder().build()
        val compressed = load()
        for (line in LINES) {
            assertEquals(line, original.tokenize(line).map(::describe), compressed.tokenize(line).map(::describe))
        }
        val tokens = LINES.flatMap(compressed::tokenize)
        assertTrue("harus menguji kata di luar kamus juga", tokens.any { !it.isKnown })
        assertTrue("dan cukup banyak token, dapat ${tokens.size}", tokens.size > LINES.size * 3)
    }

    @Test
    fun `berkas xz berisi byte yang sama dengan jar kuromoji`() {
        for (name in BIN_NAMES) {
            val original = checkNotNull(Tokenizer::class.java.getResourceAsStream(name)) { name }.use { it.readBytes() }
            val standard = XZInputStream(classLoader.getResourceAsStream(xzPath(name))).use { it.readBytes() }
            assertArrayEquals("$name dibuka dekoder xz biasa", original, standard)
            val parallel = runBlocking { XzResources(classLoader).open(name) }.readBytes()
            assertArrayEquals("$name dibuka per blok", original, parallel)
        }
    }

    // ── Kegagalan ────────────────────────────────────────────────

    /** Mengganti satu berkas kamus dengan [content] selama [broken] bernilai true. */
    private inner class FaultyLoader(
        private val name: String,
        private val content: (ByteArray) -> ByteArray?,
    ) : ClassLoader(classLoader) {
        val broken = AtomicBoolean(true)

        override fun getResourceAsStream(path: String): InputStream? {
            val real = super.getResourceAsStream(path)
            if (path != xzPath(name) || !broken.get()) return real
            return content(checkNotNull(real).use { it.readBytes() })?.let(::ByteArrayInputStream)
        }
    }

    @Test
    fun `berkas hilang, terpotong, atau rusak selalu melempar`() {
        val faults = mapOf<String, (ByteArray) -> ByteArray?>(
            "hilang" to { null },
            "terpotong" to { it.copyOf(it.size / 2) },
            "satu bit berubah" to { it.apply { this[size / 2] = (this[size / 2].toInt() xor 1).toByte() } },
        )
        for (name in BIN_NAMES) for ((label, fault) in faults) {
            assertThrows("$name $label", IOException::class.java) { load(FaultyLoader(name, fault)) }
        }
    }

    @Test
    fun `pemuatan yang gagal bisa dicoba lagi`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO)
        val loader = FaultyLoader("doubleArrayTrie.bin") { null }
        val holder = IdleHolder(scope, IDLE_MS) { loadIpadicTokenizer(XzResources(loader)) }
        assertTrue(runCatching { holder.use { it.tokenize("東京") } }.exceptionOrNull() is IOException)

        loader.broken.set(false)
        assertEquals(listOf("トウキョウ"), holder.use { tokenizer -> tokenizer.tokenize("東京").map { it.reading } })
        scope.cancel()
    }

    private companion object {
        const val IDLE_MS = 60_000L

        fun xzPath(name: String) = "kamus/ipadic/$name.xz"

        val BIN_NAMES = listOf(
            "characterDefinitions.bin", "connectionCosts.bin", "doubleArrayTrie.bin", "tokenInfoDictionary.bin",
            "tokenInfoFeaturesMap.bin", "tokenInfoPartOfSpeechMap.bin", "tokenInfoTargetMap.bin", "unknownDictionary.bin",
        )

        /** Kalimat umum, bukan lirik: kanji, kana, serapan, angka, simbol, dan kata di luar kamus. */
        val LINES = listOf(
            "東京へ行った", "私は学生です", "昨日は雨が降っていました", "食べられなかったので残念だ",
            "すもももももももものうち", "ありがとうございます", "コーヒーを飲みながら本を読む", "明日の朝八時に駅で会おう",
            "行きませんか", "忘れないでください", "笑っちゃった", "見てる", "国際連合教育科学文化機関",
            "関西国際空港限定トートバッグ", "スポチバイブ", "ﾊﾝｶｸｶﾅ", "１２３４円", "2026年12月28日",
            "OK、それでいいよ！", "「はい」と答えた…", "東京 too good", "♪〜", "々", "𠮷野家", "ゞヽヾ", "ー", "。",
            "髙島屋で買い物をする", "静かな海辺の町に住んでいる", "お母さんに電話しなくちゃ", "走れば間に合うはずだった",
            "これはとても長い文章で、途中に読点があり、いくつもの助詞や助動詞を含んでいるので、分割の結果を比べるのに向いている。",
        )
    }
}
