package com.tglabs.spotivibe.data

import android.util.Log
import com.atilika.kuromoji.ipadic.Token
import com.atilika.kuromoji.ipadic.Tokenizer

/**
 * Varian `full`: Jepang didukung lewat kuromoji IPADIC.
 *
 * Ini SATU-SATUNYA berkas di seluruh project yang menyebut
 * `com.atilika.kuromoji`. Kalau ada yang kedua, varian `lite` gagal compile,
 * dan itu memang yang diinginkan: kegagalannya jelas dan langsung, bukan APK
 * `lite` yang diam-diam tetap membawa kamus 12,71 MB.
 */
const val SUPPORTS_JAPANESE = true

fun createJapaneseTokenizer(): JapaneseTokenizer? = KuromojiTokenizer()

private class KuromojiTokenizer : JapaneseTokenizer {

    /**
     * Dimuat saat pertama dipakai, bukan saat dibuat. Memuat IPADIC makan 1-2
     * detik, dan lagu berbahasa Inggris tidak boleh membayarnya.
     */
    private val tokenizer: Tokenizer by lazy {
        Log.d(TAG, "Memuat kuromoji IPADIC (sekali, ~1-2 detik)…")
        Tokenizer.Builder().build().also { Log.d(TAG, "kuromoji siap") }
    }

    override fun tokenize(text: String): List<JapaneseTokenizer.Token> =
        tokenizer.tokenize(text).map { tok ->
            JapaneseTokenizer.Token(
                surface = tok.surface,
                // Kuromoji memakai "*" untuk menandai bacaan yang tidak ada.
                // Meneruskannya apa adanya akan memunculkan tanda bintang di
                // tengah romaji.
                readingKatakana = tok.reading?.takeIf { it.isNotBlank() && it != "*" },
                attached = tok.isAttached(),
            )
        }

    private companion object {
        const val TAG = "KuromojiTokenizer"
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
