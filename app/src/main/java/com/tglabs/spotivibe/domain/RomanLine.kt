package com.tglabs.spotivibe.domain

/** Tanda baca CJK dan bentuk Latin-nya. */
private val CJK_MARKS = mapOf(
    '、' to ",", '。' to ".", '「' to "“", '」' to "”", '『' to "‘", '』' to "’",
    '・' to " ", '〜' to "~", '\u3000' to " ",
)

/** ASCII lebar penuh (！ ？ ， （ ） …) berjarak tetap dari ASCII biasa. */
private val FULLWIDTH_ASCII = '\uFF01'..'\uFF5E'
private const val FULLWIDTH_OFFSET = 0xFEE0

/** Pembuka kutip atau kurung: spasinya di depan, bukan di belakang. */
private const val OPENERS = "“‘(["

/** Tanda baca CJK dan lebar penuh di [text] jadi tanda baca Latin. */
fun latinPunctuation(text: String): String = buildString(text.length) {
    for (ch in text) {
        when (ch) {
            in CJK_MARKS -> append(CJK_MARKS[ch])
            in FULLWIDTH_ASCII -> append(ch - FULLWIDTH_OFFSET)
            else -> append(ch)
        }
    }
}

/**
 * [romanization] kalau memang layak jadi baris sendiri di bawah [text]. Null
 * kalau kosong atau sama dengan teksnya, supaya baris Latin tidak tampil dua kali.
 */
fun shownRomanization(romanization: String?, text: String): String? =
    romanization?.trim()?.takeIf { it.isNotEmpty() && !it.equals(text.trim(), ignoreCase = true) }

/**
 * Baris romanisasi yang sedang dirangkai: kata dipisah satu spasi, tanda baca
 * menempel ke kata sebelumnya, pembuka kutip menempel ke kata sesudahnya.
 */
class RomanLine {
    private val out = StringBuilder()
    private var afterWord = false

    /** Kata hasil romanisasi: selalu terpisah spasi dari yang sebelumnya. */
    fun appendWord(word: String) {
        if (word.isEmpty()) return
        separate()
        out.append(word)
        afterWord = true
    }

    /** Teks yang diteruskan apa adanya: huruf Latin, angka, tanda baca, spasi. */
    fun appendRaw(raw: String) {
        for (ch in latinPunctuation(raw)) {
            when {
                ch.isWhitespace() -> separate()
                ch in OPENERS || (afterWord && ch.isLetterOrDigit()) -> {
                    separate()
                    out.append(ch)
                }
                else -> out.append(ch)
            }
            afterWord = false
        }
    }

    private fun separate() {
        val last = out.lastOrNull() ?: return
        if (!last.isWhitespace() && last !in OPENERS) out.append(' ')
    }

    override fun toString(): String = out.toString().trim()
}
