package com.tglabs.spotivibe.data

import com.tglabs.spotivibe.domain.RomanLine
import com.tglabs.spotivibe.domain.hepburnWord
import com.tglabs.spotivibe.domain.isKana
import com.tglabs.spotivibe.domain.isKanji

/**
 * Token Jepang jadi satu baris romaji.
 *
 * Kuromoji memecah kata kerja per morfem (行っ + た, 食べ + ませ + ん). Dibaca per
 * token hasilnya "i ta" dan "tabe mase n", jadi token yang menempel digabung
 * dulu menjadi satu kata, baru dieja.
 */
internal fun transcribeJapanese(tokens: List<JapaneseTokenizer.Token>): String {
    val line = RomanLine()
    for (word in mergeAttached(tokens)) {
        val kana = word.readingKatakana
        if (kana != null) line.appendWord(hepburnWord(word.surface, kana)) else line.appendRaw(word.surface)
    }
    return line.toString()
}

private fun mergeAttached(tokens: List<JapaneseTokenizer.Token>): List<JapaneseTokenizer.Token> {
    val words = ArrayList<JapaneseTokenizer.Token>(tokens.size)
    for (token in tokens) {
        val kana = kanaOf(token)
        val previous = words.lastOrNull()
        val previousKana = previous?.readingKatakana
        if (kana != null && previousKana != null && (token.attached || previousKana.last() in SOKUON)) {
            words[words.lastIndex] = previous.copy(
                surface = previous.surface + token.surface,
                readingKatakana = previousKana + kana,
            )
        } else {
            words += token.copy(readingKatakana = kana)
        }
    }
    return words
}

/**
 * Bacaan token, atau null kalau bukan kata Jepang. Kata kana yang tidak ada di
 * kamus (nama, seruan) dibaca dari hurufnya sendiri; tanda baca dan huruf Latin
 * yang kebetulan punya "bacaan" di kamus tidak dianggap kata.
 */
private fun kanaOf(token: JapaneseTokenizer.Token): String? {
    val surface = token.surface
    return when {
        surface.none { (it.isKana() && it != MIDDLE_DOT) || it.isKanji() } -> null
        !token.readingKatakana.isNullOrEmpty() -> token.readingKatakana
        else -> surface.takeIf { s -> s.none { it.isKanji() } }
    }
}

private const val SOKUON = "ッっ"

/** ・ ada di blok katakana tapi fungsinya pemisah. */
private const val MIDDLE_DOT = '・'
