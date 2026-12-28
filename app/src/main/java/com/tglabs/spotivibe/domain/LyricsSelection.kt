package com.tglabs.spotivibe.domain

import kotlin.math.abs

/**
 * Memilih lirik terbaik dari semua kandidat LRCLIB, `/get` maupun `/search`.
 *
 * 1. Kandidat harus lagu yang sama: judul dan artis cocok, dan belum ditolak user.
 * 2. Versi bahasanya disaring ([keepExpectedScript]).
 * 3. Sisanya diurutkan: synced dalam toleransi durasi dulu, lalu yang isinya
 *    lengkap, album yang sama, dan durasi paling mirip.
 */

/**
 * Selisih durasi terbesar yang masih dianggap "lagu yang sama" untuk lirik synced.
 *
 * Synced dari versi lain (radio edit, live, extended) punya timestamp yang
 * meleset di sepanjang lagu, jadi plain yang durasinya pas lebih jujur daripada
 * synced yang salah waktu. `/api/get` LRCLIB sendiri hanya menoleransi ±2 s,
 * dan beda rilis album vs single biasanya ≤ 3 s; 5 s memberi ruang sedikit di
 * atas itu tanpa menerima edit yang berbeda.
 */
const val SYNC_DURATION_TOLERANCE_SEC = 5.0

/** Lagu yang sedang dicari, sejauh yang dibutuhkan pemilihan. */
data class SelectionTarget(
    val title: String,
    val artist: String,
    val album: String = "",
    /** Null atau <= 0 berarti durasinya tidak diketahui. */
    val durationSec: Double? = null,
    /** [LyricsResult.answerId] yang sudah ditolak user untuk lagu ini. */
    val rejectedIds: Set<String> = emptySet(),
)

/** Satu kandidat lirik beserta asal dan metadata versinya menurut LRCLIB. */
data class LyricsCandidate(
    val result: LyricsResult,
    /** Durasi versi ini menurut LRCLIB, detik. Null kalau tidak dilaporkan. */
    val durationSec: Double?,
    val source: ProbeSource,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
)

/** Identitas jawaban LRCLIB. Null kalau record-nya tidak punya id. */
fun lrclibAnswerId(id: Long?): String? = id?.takeIf { it > 0 }?.let { "lrclib:$it" }

private val LyricsCandidate.isSynced: Boolean get() = !result.synced.isNullOrEmpty()

fun LyricsCandidate.isRejectedBy(target: SelectionTarget): Boolean =
    result.answerId != null && result.answerId in target.rejectedIds

/** Artis yang tidak dilaporkan player tidak bisa dibandingkan, jadi hanya judulnya yang dituntut. */
private fun LyricsCandidate.isSameTrack(target: SelectionTarget): Boolean =
    titlesMatch(target.title, title) && (target.artist.isBlank() || artistsMatch(target.artist, artist))

private fun LyricsCandidate.durationDelta(target: SelectionTarget): Double {
    val wanted = target.durationSec?.takeIf { it > 0.0 } ?: return 0.0
    return durationSec?.let { abs(it - wanted) } ?: Double.MAX_VALUE
}

private fun LyricsCandidate.withinTolerance(target: SelectionTarget): Boolean =
    durationDelta(target) <= SYNC_DURATION_TOLERANCE_SEC

/** Synced dalam toleransi (0), plain dalam toleransi (1), synced di luar (2), plain di luar (3). */
private fun LyricsCandidate.tier(target: SelectionTarget): Int = when {
    isSynced && withinTolerance(target) -> 0
    withinTolerance(target) -> 1
    isSynced -> 2
    else -> 3
}

/**
 * Kandidat terbaik untuk [target], atau null kalau tidak ada yang berisi, cocok,
 * dan belum ditolak.
 *
 * Kunci urutan, makin kecil makin baik: [tier], lirik tipis belakangan
 * ([isThin]), album yang sama, selisih durasi, `/get` sebelum `/search`, lalu
 * urutan asli LRCLIB (`sortedWith` stabil).
 *
 * Durasi kandidat yang tidak dilaporkan dianggap di luar toleransi: kita tidak
 * bisa menjamin timing-nya. Kalau durasi LAGU yang tidak diketahui, durasi
 * tidak bisa dibandingkan sama sekali, jadi semua dianggap dalam toleransi.
 */
fun pickBestCandidate(candidates: List<LyricsCandidate>, target: SelectionTarget): LyricsCandidate? {
    val usable = candidates.filter { it.result.hasContent && !it.isRejectedBy(target) && it.isSameTrack(target) }
    return keepExpectedScript(usable, target)
        .sortedWith(
            compareBy(
                { it.tier(target) },
                { isThin(it.result) },
                { !sameAlbum(it.album, target.album) },
                { it.durationDelta(target) },
                { it.source.ordinal },
            ),
        )
        .firstOrNull()
}

private fun sameAlbum(candidate: String, wanted: String): Boolean {
    val album = normalizeTitle(wanted)
    return album.isNotEmpty() && normalizeTitle(candidate) == album
}

/**
 * Sisakan kandidat dengan versi bahasa yang benar.
 *
 * - Judul (lalu album) dengan penanda versi: hanya tulisan yang diminta, atau
 *   semuanya kalau tidak ada satu pun.
 * - Tanpa penanda: tulisan terbanyak menang, seri tidak menyaring apa pun.
 *   Kandidat tanpa huruf tidak ikut memilih tapi tetap lolos. Yang memilih hanya
 *   kandidat berdurasi pas, kalau ada: rekaman lain tidak punya hak suara.
 */
private fun keepExpectedScript(candidates: List<LyricsCandidate>, target: SelectionTarget): List<LyricsCandidate> {
    val scripts = candidates.associateWith { dominantScript(it.result) }
    val marked = versionMarkerScript(target.title) ?: versionMarkerScript(target.album)
    if (marked != null) return candidates.filter { scripts[it] == marked }.ifEmpty { candidates }
    val voters = candidates.filter { it.withinTolerance(target) }.ifEmpty { candidates }
    val majority = majorityScript(voters.map { scripts[it] }) ?: return candidates
    return candidates.filter { scripts[it] == null || scripts[it] == majority }
}

/** Tulisan dengan suara terbanyak, null kalau seri atau tidak ada yang memilih. */
fun majorityScript(scripts: List<LyricScript?>): LyricScript? {
    val votes = scripts.filterNotNull().groupingBy { it }.eachCount()
    val top = votes.values.maxOrNull() ?: return null
    return votes.filterValues { it == top }.keys.singleOrNull()
}

/** Lirik synced yang terlalu pendek untuk dipercaya: potongan, atau cuma satu baris kredit. */
fun isThin(result: LyricsResult): Boolean {
    val lines = result.synced.orEmpty().map { it.text }.filter { it.isNotBlank() }
    if (result.synced.isNullOrEmpty()) return false
    val words = lines.sumOf { line -> line.trim().split(WHITESPACE).size }
    return lines.size < THIN_MIN_LINES || words < THIN_MIN_WORDS
}

/**
 * `/get` yang sudah cukup baik untuk dipakai kalau `/search` terlalu lama:
 * lagunya cocok, synced, tidak tipis, dan durasinya nyaris persis.
 *
 * Ini BUKAN alasan melewati `/search`. Dulu begitu, dan "Gee" tampil dengan
 * lirik Jepang: `/get` memberi satu record saja, jadi versi bahasa yang salah
 * tidak bisa dikenali tanpa melihat record lainnya.
 */
fun isStrongGet(candidate: LyricsCandidate, target: SelectionTarget): Boolean =
    pickBestCandidate(listOf(candidate), target) != null &&
        candidate.isSynced && !isThin(candidate.result) &&
        (target.durationSec ?: 0.0) > 0.0 &&
        candidate.durationDelta(target) <= STRONG_GET_DELTA_SEC

private const val STRONG_GET_DELTA_SEC = 1.0
private const val THIN_MIN_LINES = 3
private const val THIN_MIN_WORDS = 8
private val WHITESPACE = Regex("""\s+""")

/**
 * Versi aturan pemilihan lirik yang tercatat di setiap entri cache disk.
 *
 * Naikkan setiap kali [pickBestCandidate] berubah. Entri dengan versi lebih
 * lama diperlakukan basi oleh `LyricsCache.get`: saat online lagunya dipilih
 * ulang dengan aturan baru, saat offline entri lama tetap tersaji sebagai
 * cadangan. Tanpa ini, lirik pilihan aturan lama bertahan sampai 30 hari.
 *
 * 1 = synced dulu, durasi paling mirip (0.8.1). Entri tanpa field ini (0)
 * dipilih dengan aturan lama: konten `/get` selalu menang.
 * 2 = sumber komunitas ikut berlomba, timing paling halus menang
 * (`pickProviderWinner`). Entri versi 1 hanya pernah melihat LRCLIB.
 * 3 = kandidat LRCLIB harus cocok judul dan artis, versi bahasanya disaring,
 * dan jawaban yang cocok lewat ID lagu menang atas yang cocok lewat judul.
 */
const val LYRICS_SELECTION_VERSION = 3

fun isSelectionOutdated(selectionVersion: Int): Boolean = selectionVersion < LYRICS_SELECTION_VERSION
