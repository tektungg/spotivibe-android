package com.tglabs.spotivibe.domain

/**
 * Sistem tulisan sebuah lirik, dan versi bahasa yang diminta judul lagu
 * ("Japanese Ver.").
 *
 * Satu lagu bisa punya beberapa rekaman bahasa dengan judul, album, dan durasi
 * yang nyaris sama. LRCLIB menyimpan semuanya di bawah judul yang sama, jadi
 * "Gee" (Korea) pernah tampil dengan lirik Jepang. Tulisannya yang membedakan.
 *
 * Beda dengan [Script], yang memilih mesin romanisasi: di sana kehadiran satu
 * kana sudah menentukan, di sini yang dihitung adalah tulisan TERBANYAK.
 *
 * Urutan enum adalah pemecah seri: yang lebih awal menang.
 */
enum class LyricScript { Hangul, Japanese, Han, Latin, Cyrillic, Greek }

/**
 * Tulisan terbanyak di [text], null kalau tidak ada huruf sama sekali.
 *
 * Ada kana berarti kanji dihitung sebagai Jepang; kanji tanpa kana adalah
 * [LyricScript.Han].
 */
fun dominantScript(text: String): LyricScript? {
    val weights = scriptWeights(text)
    fun weight(group: ScriptGroup) = weights[group.ordinal]
    val kana = weight(ScriptGroup.Kana)
    val han = weight(ScriptGroup.Han)
    val byScript = mapOf(
        LyricScript.Hangul to weight(ScriptGroup.Hangul),
        LyricScript.Japanese to if (kana > 0) kana + han else 0,
        LyricScript.Han to if (kana > 0) 0 else han,
        LyricScript.Latin to weight(ScriptGroup.Latin),
        LyricScript.Cyrillic to weight(ScriptGroup.Cyrillic),
        LyricScript.Greek to weight(ScriptGroup.Greek),
    )
    // maxByOrNull mengembalikan yang PERTAMA saat seri, sesuai urutan enum.
    return byScript.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.key
}

/** Tulisan terbanyak di lirik [result], dari baris synced atau teks polosnya. */
fun dominantScript(result: LyricsResult): LyricScript? {
    val synced = result.synced
    return if (synced.isNullOrEmpty()) dominantScript(result.plain.orEmpty())
    else dominantScript(synced.joinToString("\n") { it.text })
}

/**
 * Tulisan yang diminta penanda versi di judul atau album, null kalau tidak ada.
 *
 * Hanya dibaca di dalam kurung atau setelah " - " pertama, dan kata bahasanya
 * harus langsung diikuti "ver"/"version": "Lagu (Japanese Ver.)" adalah penanda,
 * "Japanese Ver Of X" dan "Lagu (Japanese)" bukan.
 */
fun versionMarkerScript(text: String): LyricScript? =
    markerSegments(text).firstNotNullOfOrNull(::markerIn)

private fun markerSegments(text: String): List<String> = buildList {
    val dash = text.indexOf(DASH_SEPARATOR)
    if (dash >= 0) add(text.substring(dash + DASH_SEPARATOR.length))
    BRACKETED_SEGMENT.findAll(text).forEach { add(it.value.drop(1).dropLast(1)) }
}

private fun markerIn(segment: String): LyricScript? =
    segment.lowercase().split(NON_LETTER).filter { it.isNotEmpty() }
        .zipWithNext()
        .firstNotNullOfOrNull { (language, next) -> MARKER_LANGUAGES[language].takeIf { next in MARKER_VERSION_WORDS } }

private enum class ScriptGroup { Hangul, Kana, Han, Latin, Cyrillic, Greek }

private class ScriptRange(val codePoints: IntRange, val group: ScriptGroup, val weight: Int)

/** Bobot per [ScriptGroup], diindeks dengan ordinal-nya. */
private fun scriptWeights(text: String): IntArray {
    val weights = IntArray(ScriptGroup.entries.size)
    text.codePoints().forEach { cp ->
        if (!Character.isLetter(cp)) return@forEach
        val range = SCRIPT_RANGES.firstOrNull { cp in it.codePoints } ?: return@forEach
        weights[range.group.ordinal] += range.weight
    }
    return weights
}

/**
 * Satu suku kata Hangul, kana, atau kanji setara beberapa huruf alfabet. Tanpa
 * bobot ini dua kata Inggris sudah mengalahkan satu baris Korea.
 */
private const val SYLLABLE_WEIGHT = 3
private const val LETTER_WEIGHT = 1

private val SCRIPT_RANGES = listOf(
    ScriptRange(0xAC00..0xD7A3, ScriptGroup.Hangul, SYLLABLE_WEIGHT),
    ScriptRange(0x1100..0x11FF, ScriptGroup.Hangul, LETTER_WEIGHT),
    ScriptRange(0x3130..0x318F, ScriptGroup.Hangul, LETTER_WEIGHT),
    ScriptRange(0xA960..0xA97F, ScriptGroup.Hangul, LETTER_WEIGHT),
    ScriptRange(0xD7B0..0xD7FF, ScriptGroup.Hangul, LETTER_WEIGHT),
    ScriptRange(0x3040..0x30FF, ScriptGroup.Kana, SYLLABLE_WEIGHT),
    ScriptRange(0x31F0..0x31FF, ScriptGroup.Kana, SYLLABLE_WEIGHT),
    ScriptRange(0xFF66..0xFF9F, ScriptGroup.Kana, SYLLABLE_WEIGHT),
    ScriptRange(0x4E00..0x9FFF, ScriptGroup.Han, SYLLABLE_WEIGHT),
    ScriptRange(0x3400..0x4DBF, ScriptGroup.Han, SYLLABLE_WEIGHT),
    ScriptRange(0xF900..0xFAFF, ScriptGroup.Han, SYLLABLE_WEIGHT),
    ScriptRange(0x0041..0x024F, ScriptGroup.Latin, LETTER_WEIGHT),
    ScriptRange(0x1E00..0x1EFF, ScriptGroup.Latin, LETTER_WEIGHT),
    ScriptRange(0x0400..0x052F, ScriptGroup.Cyrillic, LETTER_WEIGHT),
    ScriptRange(0x0370..0x03FF, ScriptGroup.Greek, LETTER_WEIGHT),
    ScriptRange(0x1F00..0x1FFF, ScriptGroup.Greek, LETTER_WEIGHT),
)

private const val DASH_SEPARATOR = " - "
private val BRACKETED_SEGMENT = Regex("""\([^)]*\)|\[[^\]]*]""")
private val NON_LETTER = Regex("""\P{L}+""")
private val MARKER_VERSION_WORDS = setOf("ver", "version")
private val MARKER_LANGUAGES = mapOf(
    "japanese" to LyricScript.Japanese,
    "jpn" to LyricScript.Japanese,
    "korean" to LyricScript.Hangul,
    "chinese" to LyricScript.Han,
    "mandarin" to LyricScript.Han,
    "english" to LyricScript.Latin,
)
