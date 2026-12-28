package com.tglabs.spotivibe.data

import android.util.Log
import com.atilika.kuromoji.ipadic.Token
import com.tglabs.spotivibe.domain.IdleHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlin.time.Duration.Companion.minutes
import kotlin.time.measureTimedValue

/**
 * Varian `full`: Jepang didukung lewat kuromoji IPADIC.
 *
 * Hanya `src/full/` yang boleh menyebut `com.atilika.kuromoji`. Satu import di
 * `main` membuat varian `lite` gagal compile, dan itu memang yang diinginkan:
 * kegagalannya jelas dan langsung, bukan APK `lite` yang diam-diam tetap
 * membawa kamus sekitar 8 MB.
 */
const val SUPPORTS_JAPANESE = true

fun createJapaneseTokenizer(): JapaneseTokenizer? = KuromojiTokenizer()

private class KuromojiTokenizer : JapaneseTokenizer {

    /**
     * Dimuat saat pertama dipakai, bukan saat dibuat: lagu berbahasa Inggris
     * tidak boleh membayarnya. Dilepas setelah menganggur, karena kamusnya
     * memakan 33 MB heap dan romaji lagu yang sedang jalan sudah tersimpan di
     * cache [RomanizationService].
     */
    private val dictionary = IdleHolder(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        idleMs = IDLE_LIMIT.inWholeMilliseconds,
    ) {
        val classLoader = checkNotNull(KuromojiTokenizer::class.java.classLoader)
        val loaded = measureTimedValue { loadIpadicTokenizer(XzResources(classLoader)) }
        Log.d(TAG, "kuromoji siap dalam ${loaded.duration.inWholeMilliseconds} ms")
        loaded.value
    }

    override suspend fun tokenize(text: String): List<JapaneseTokenizer.Token> =
        dictionary.use { tokenizer -> tokenizer.tokenize(text).map(::toToken) }

    /** Disalin jadi teks biasa: [Token] milik kuromoji memegang seluruh kamusnya. */
    private fun toToken(token: Token) = JapaneseTokenizer.Token(
        surface = token.surface,
        // Kuromoji memakai "*" untuk menandai bacaan yang tidak ada.
        // Meneruskannya apa adanya akan memunculkan tanda bintang di
        // tengah romaji.
        readingKatakana = token.reading?.takeIf { it.isNotBlank() && it != "*" },
        attached = token.isAttached(),
    )

    private companion object {
        const val TAG = "KuromojiTokenizer"
        val IDLE_LIMIT = 10.minutes
    }
}

/**
 * Morfem yang dalam romaji ditulis menyambung dengan kata kerja di depannya:
 * た, ます, ない, う; て/で/ば; れる, せる; serta bentuk lisan てる, ちゃう. Kopula
 * だ dan です tetap kata sendiri ("gakusei desu").
 */
private fun Token.isAttached(): Boolean = when (partOfSpeechLevel1) {
    "助動詞" -> baseForm !in COPULAS
    "助詞" -> partOfSpeechLevel2 == "接続助詞" && surface in ATTACHED_PARTICLES
    "動詞" -> partOfSpeechLevel2 == "接尾" || (partOfSpeechLevel2 == "非自立" && baseForm in CONTRACTED_VERBS)
    else -> false
}

private val COPULAS = setOf("だ", "です", "らしい")
private val ATTACHED_PARTICLES = setOf("て", "で", "ば", "ちゃ", "じゃ")
private val CONTRACTED_VERBS = setOf("てる", "でる", "ちゃう", "じゃう", "とく", "どく")

/** Semua script didukung di varian ini. */
fun supportedScripts(): Set<com.tglabs.spotivibe.domain.Script> =
    com.tglabs.spotivibe.domain.ROMANIZABLE_ALL
