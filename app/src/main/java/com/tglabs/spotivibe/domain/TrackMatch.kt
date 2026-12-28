package com.tglabs.spotivibe.domain

import java.text.Normalizer

/**
 * Pencocokan judul dan artis untuk sumber yang dicari lewat teks.
 *
 * Pencarian lrc.red untuk "Blinding Lights" mengembalikan versi asli, versi
 * remix, versi "(Mixed)" dari kompilasi, dan cover oleh artis lain, semuanya
 * berdurasi mirip. Durasi saja tidak cukup membedakannya; judul dan artis harus
 * cocok juga.
 */

/**
 * Judul tanpa tanda kurung, akhiran " - ...", aksen, dan tanda baca, huruf
 * kecil. "Blinding Lights (Mixed)" dan "Blinding Lights - Remastered 2020"
 * sama-sama jadi "blinding lights".
 */
fun normalizeTitle(raw: String): String =
    foldText(raw.replace(BRACKETED, " ").substringBefore(" - "))

/** Artis dalam bentuk yang sama, tanpa membuang apa pun selain tanda baca. */
fun normalizeArtist(raw: String): String = foldText(raw)

private fun foldText(raw: String): String =
    Normalizer.normalize(raw, Normalizer.Form.NFKD)
        .replace(COMBINING_MARKS, "")
        .lowercase()
        .replace(NON_WORD, " ")
        .trim()
        .replace(SPACES, " ")

/**
 * Judul kandidat menunjuk lagu yang sama.
 *
 * Akhiran " - ..." hanya dibuang kalau menyebut versi rilis ("2011 Remaster",
 * "Radio Edit"), supaya "Night - Day" dan "Night - Dawn" tetap dua lagu. Kalau
 * cuma satu sisi yang berakhiran lain ("Lagu - From \"Film\""), bagian depannya
 * boleh dicocokkan dengan judul lengkap sisi satunya.
 *
 * Judul kandidat yang memuat kata versi lain ("remix", "live", "acoustic", ...)
 * yang tidak ada di judul lagunya ditolak walau sisanya sama: itu rekaman
 * berbeda dengan timing berbeda.
 *
 * SENGAJA tidak lewat [normalizeTitle]: hasil fungsi itu bagian dari ID lagu
 * player non-Spotify (`trackIdFor`), jadi mengubahnya menghilangkan offset dan
 * lirik pilihan yang sudah tersimpan.
 */
fun titlesMatch(trackTitle: String, candidateTitle: String): Boolean {
    val track = matchForm(trackTitle)
    val candidate = matchForm(candidateTitle)
    val sameSong = track == candidate ||
        matchForm(trackTitle.substringBefore(DASH)) == candidate ||
        track == matchForm(candidateTitle.substringBefore(DASH))
    if (!sameSong || track.isEmpty()) return false
    val trackWords = foldText(trackTitle).split(' ').toSet()
    val candidateWords = foldText(candidateTitle).split(' ').toSet()
    return VERSION_WORDS.none { it in candidateWords && it !in trackWords }
}

/** Judul dan artis cocok. Artis yang tidak dilaporkan player tidak bisa dibandingkan, jadi dilewati. */
fun tracksMatch(title: String, artist: String, candidateTitle: String, candidateArtist: String): Boolean =
    titlesMatch(title, candidateTitle) && (artist.isBlank() || artistsMatch(artist, candidateArtist))

/** Judul untuk dibandingkan: tanpa kurung, akhiran versi rilis, dan "feat. ...". */
private fun matchForm(raw: String): String {
    val stripped = raw.replace(BRACKETED, " ")
        .replace(VARIANT_SUFFIX, "")
        .replace(FEATURING, "")
    // Judul yang seluruhnya di dalam kurung tidak boleh jadi kosong lalu cocok
    // dengan judul kurung lain.
    return foldText(stripped).ifEmpty { foldText(raw) }
}

/**
 * Ada nama yang sama di kedua kredit artis. Kolaborasi ditulis berbeda di tiap
 * sumber ("A & B", "A, B", "A feat. B"), kadang hanya salah satu namanya.
 */
fun artistsMatch(trackArtist: String, candidateArtist: String): Boolean {
    val candidates = artistParts(candidateArtist)
    return artistParts(trackArtist).any { part -> candidates.any { namesMatch(part, it) } }
}

private fun artistParts(raw: String): List<String> =
    raw.split(ARTIST_SEPARATOR).map(::normalizeArtist).filter { it.isNotEmpty() }

/**
 * Sama, atau yang pendek termuat di yang panjang: sebagai kata utuh ("IU" di
 * "IU (아이유)"), atau sebagai potongan minimal [MIN_CONTAINED_LENGTH] huruf.
 * "Ab" tidak cocok dengan "Abba".
 */
private fun namesMatch(a: String, b: String): Boolean {
    val (short, long) = if (a.length <= b.length) a to b else b to a
    return " $long ".contains(" $short ") || (short.length >= MIN_CONTAINED_LENGTH && long.contains(short))
}

private const val DASH = " - "
private const val MIN_CONTAINED_LENGTH = 3
private val VARIANT_SUFFIX = Regex(
    """ - .*\b(?:remaster\w*|remix\w*|mix\w*|live|version|ver|edit|mono|stereo|feat|acoustic|demo|bonus)\b.*""",
    RegexOption.IGNORE_CASE,
)
private val FEATURING = Regex("""\s(?:feat|ft|featuring)[.\s].*""", RegexOption.IGNORE_CASE)
private val BRACKETED = Regex("""[(\[][^)\]]*[)\]]""")
private val COMBINING_MARKS = Regex("""\p{Mn}+""")
private val NON_WORD = Regex("""[^\p{L}\p{N}]+""")
private val SPACES = Regex(""" +""")
private val ARTIST_SEPARATOR =
    Regex(""",|&|\s(?:feat\.?|ft\.?|featuring|x|and)\s""", RegexOption.IGNORE_CASE)
private val VERSION_WORDS = setOf("remix", "live", "acoustic", "instrumental", "karaoke", "cover", "sped", "slowed")
