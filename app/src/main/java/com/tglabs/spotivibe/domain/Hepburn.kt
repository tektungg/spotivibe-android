package com.tglabs.spotivibe.domain

/**
 * Ejaan Hepburn untuk satu KATA Jepang. Semua aturan bekerja per kata, tidak
 * pernah melintasi batasnya, supaya この歌 "kono" + "uta" tidak jadi "konō ta".
 *
 * Batas yang diketahui: "ee" dan "ii" dari kana biasa tetap dua huruf, dan
 * vokal kembar di batas dua morfem (子牛 "koushi") tetap terbaca panjang.
 */

/** Partikel dibaca sesuai ucapannya, hanya kalau berdiri sendiri sebagai kata. */
private val PARTICLES = mapOf("は" to "wa", "を" to "o", "へ" to "e")

/** Kata tetap yang は di ujungnya adalah partikel. */
private val ENDING_IN_WA = mapOf(
    "こんにちは" to "konnichiwa",
    "こんばんは" to "konbanwa",
    "今晩は" to "konbanwa",
    "では" to "dewa",
    "それでは" to "soredewa",
    "または" to "matawa",
    "あるいは" to "aruiwa",
)

private val LONG_VOWELS = mapOf("ou" to 'ō', "oo" to 'ō', "uu" to 'ū', "aa" to 'ā')
private val MACRONS = mapOf('a' to 'ā', 'i' to 'ī', 'u' to 'ū', 'e' to 'ē', 'o' to 'ō')
private const val VOWELS = "aiueo"

/** ん sebelum huruf ini ditulis `n'`, supaya げんいん tidak terbaca "ge-ni-n". */
private const val AFTER_SYLLABIC_N = VOWELS + "y"

/** [surface] dengan bacaan [kana] (katakana atau hiragana) dalam ejaan Hepburn. */
fun hepburnWord(surface: String, kana: String): String =
    PARTICLES[surface] ?: ENDING_IN_WA[surface] ?: withMacrons(kanaToRomaji(kana), surface)

/**
 * Vokal panjang jadi makron. Pasangan "ou"/"uu" di UJUNG kata dibiarkan kalau
 * [surface] diakhiri う tepat sesudah kanji: う itu akhiran kata kerja, bukan
 * vokal panjang (思う "omou", 吸う "suu"; tapi 食べよう "tabeyō").
 */
internal fun withMacrons(reading: String, surface: String): String {
    val foldable = if (endsInVerbOkurigana(surface)) reading.length - 2 else reading.length
    val out = StringBuilder(reading.length)
    var i = 0
    while (i < reading.length) {
        val macron = if (i + 2 <= reading.length && i < foldable) LONG_VOWELS[reading.substring(i, i + 2)] else null
        out.append(macron ?: reading[i])
        i += if (macron != null) 2 else 1
    }
    return out.toString()
}

private fun endsInVerbOkurigana(surface: String): Boolean =
    surface.length >= 2 && surface.last() == 'う' && surface[surface.length - 2].isKanji()

internal fun Char.isKanji(): Boolean = this in '一'..'鿿' || this == '々'

internal fun Char.isKana(): Boolean = this in '぀'..'ゟ' || this in '゠'..'ヿ'

/** Kana jadi romaji tanpa makron, kecuali ー yang memang selalu vokal panjang. */
internal fun kanaToRomaji(kana: String): String {
    val s = kana.map(::toHiragana).joinToString("")
    val out = StringBuilder()
    var pendingSokuon = false
    var i = 0
    while (i < s.length) {
        val ch = s[i]
        when (ch) {
            'っ' -> pendingSokuon = true
            'ー' -> lengthenLast(out)
            else -> {
                val (romaji, consumed) = kanaAt(s, i)
                if (pendingSokuon) out.append(sokuonPrefix(romaji))
                pendingSokuon = false
                if (s.getOrNull(i - 1) == 'ん' && romaji.first() in AFTER_SYLLABIC_N) out.append('\'')
                out.append(romaji)
                i += consumed
                continue
            }
        }
        i++
    }
    return out.toString()
}

/** Katakana (U+30A1..U+30F6) ke hiragana lewat offset -0x60. */
private fun toHiragana(ch: Char): Char = if (ch in 'ァ'..'ヶ') ch - 0x60 else ch

private fun lengthenLast(out: StringBuilder) {
    val macron = MACRONS[out.lastOrNull()] ?: return
    out.setCharAt(out.length - 1, macron)
}

/** っ menggandakan konsonan berikutnya; "ch" jadi "tch" (Hepburn). */
private fun sokuonPrefix(romaji: String): String = when {
    romaji.first() in VOWELS || !romaji.first().isLetter() -> ""
    romaji.startsWith("ch") -> "t"
    else -> romaji.take(1)
}

/** Romaji di posisi [pos] beserta jumlah kana yang terpakai. Yang tidak dikenal diteruskan apa adanya. */
private fun kanaAt(s: String, pos: Int): Pair<String, Int> {
    if (pos + 1 < s.length) HIRAGANA_TO_ROMAJI[s.substring(pos, pos + 2)]?.let { return it to 2 }
    val one = s.substring(pos, pos + 1)
    return (HIRAGANA_TO_ROMAJI[one] ?: one) to 1
}

// ---- Hiragana → Hepburn romaji table -----------------------------------
//
// Sumber: standard Hepburn revised. Termasuk gojuon + dakuten + handakuten
// + yoon (combined kana). ~110 entries. n+vowel handled via single ん entry.
private val HIRAGANA_TO_ROMAJI: Map<String, String> = buildMap {
    // Vowels
    put("あ", "a"); put("い", "i"); put("う", "u"); put("え", "e"); put("お", "o")

    // K row
    put("か", "ka"); put("き", "ki"); put("く", "ku"); put("け", "ke"); put("こ", "ko")
    // G row (dakuten)
    put("が", "ga"); put("ぎ", "gi"); put("ぐ", "gu"); put("げ", "ge"); put("ご", "go")

    // S row
    put("さ", "sa"); put("し", "shi"); put("す", "su"); put("せ", "se"); put("そ", "so")
    // Z row
    put("ざ", "za"); put("じ", "ji"); put("ず", "zu"); put("ぜ", "ze"); put("ぞ", "zo")

    // T row
    put("た", "ta"); put("ち", "chi"); put("つ", "tsu"); put("て", "te"); put("と", "to")
    // D row
    put("だ", "da"); put("ぢ", "ji"); put("づ", "zu"); put("で", "de"); put("ど", "do")

    // N row
    put("な", "na"); put("に", "ni"); put("ぬ", "nu"); put("ね", "ne"); put("の", "no")

    // H row
    put("は", "ha"); put("ひ", "hi"); put("ふ", "fu"); put("へ", "he"); put("ほ", "ho")
    // B row (dakuten)
    put("ば", "ba"); put("び", "bi"); put("ぶ", "bu"); put("べ", "be"); put("ぼ", "bo")
    // P row (handakuten)
    put("ぱ", "pa"); put("ぴ", "pi"); put("ぷ", "pu"); put("ぺ", "pe"); put("ぽ", "po")

    // M row
    put("ま", "ma"); put("み", "mi"); put("む", "mu"); put("め", "me"); put("も", "mo")

    // Y row
    put("や", "ya"); put("ゆ", "yu"); put("よ", "yo")

    // R row
    put("ら", "ra"); put("り", "ri"); put("る", "ru"); put("れ", "re"); put("ろ", "ro")

    // W row
    put("わ", "wa"); put("ゐ", "wi"); put("ゑ", "we"); put("を", "o")

    // N (syllabic)
    put("ん", "n")

    // Yoon — K/G
    put("きゃ", "kya"); put("きゅ", "kyu"); put("きょ", "kyo")
    put("ぎゃ", "gya"); put("ぎゅ", "gyu"); put("ぎょ", "gyo")
    // Yoon — S/Z (sh / j)
    put("しゃ", "sha"); put("しゅ", "shu"); put("しょ", "sho"); put("しぇ", "she")
    put("じゃ", "ja"); put("じゅ", "ju"); put("じょ", "jo"); put("じぇ", "je")
    // Yoon — T/D (ch)
    put("ちゃ", "cha"); put("ちゅ", "chu"); put("ちょ", "cho"); put("ちぇ", "che")
    put("ぢゃ", "ja"); put("ぢゅ", "ju"); put("ぢょ", "jo")
    // Yoon — N
    put("にゃ", "nya"); put("にゅ", "nyu"); put("にょ", "nyo")
    // Yoon — H/B/P
    put("ひゃ", "hya"); put("ひゅ", "hyu"); put("ひょ", "hyo")
    put("びゃ", "bya"); put("びゅ", "byu"); put("びょ", "byo")
    put("ぴゃ", "pya"); put("ぴゅ", "pyu"); put("ぴょ", "pyo")
    // Yoon — M
    put("みゃ", "mya"); put("みゅ", "myu"); put("みょ", "myo")
    // Yoon — R
    put("りゃ", "rya"); put("りゅ", "ryu"); put("りょ", "ryo")

    // Foreign-sound combos (common in modern lyrics) — katakana-origin
    // tapi tetap masuk lewat path hiragana setelah conversion.
    put("ふぁ", "fa"); put("ふぃ", "fi"); put("ふぇ", "fe"); put("ふぉ", "fo")
    put("うぃ", "wi"); put("うぇ", "we"); put("うぉ", "wo")
    put("ゔぁ", "va"); put("ゔぃ", "vi"); put("ゔ", "vu"); put("ゔぇ", "ve"); put("ゔぉ", "vo")
    put("てぃ", "ti"); put("でぃ", "di"); put("とぅ", "tu"); put("どぅ", "du")

    // Small kana standalone (kalau muncul tanpa pair) — fallback
    put("ぁ", "a"); put("ぃ", "i"); put("ぅ", "u"); put("ぇ", "e"); put("ぉ", "o")
    put("ゃ", "ya"); put("ゅ", "yu"); put("ょ", "yo")
}
