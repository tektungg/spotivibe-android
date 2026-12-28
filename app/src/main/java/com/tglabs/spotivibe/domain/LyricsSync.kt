package com.tglabs.spotivibe.domain

/**
 * Satu-satunya implementasi pencocokan posisi playback ke baris lirik.
 *
 * Sebelumnya logika ini ada DUA kali, identik tapi terpisah: di
 * `PlaybackController` (dipakai notification + overlay, tick 500 ms) dan di
 * `LyricsList` (dipakai layar utama, tick 200 ms). Dua salinan berarti dua
 * clock, dan lebih buruk lagi: `lyricsOffsetMs` hanya diterapkan di salinan
 * milik UI. Jadi setting offset yang dikira global sebenarnya cuma mengubah
 * satu dari tiga permukaan, dan notification bisa menampilkan baris yang
 * berbeda dari layar.
 *
 * Semua fungsi di sini murni supaya bisa diuji langsung di JVM.
 */

/**
 * Index baris terakhir yang `timeMs <= ms`, atau -1 kalau [ms] masih sebelum
 * baris pertama (intro instrumental).
 *
 * [lines] WAJIB terurut naik menurut `timeMs`. `parseLrc` sudah menjamin itu.
 *
 * Kalau ada beberapa baris dengan timestamp identik, yang dipilih adalah yang
 * TERAKHIR. Deterministik, dan cocok dengan urutan baca: baris belakangan di
 * file muncul belakangan di layar.
 */
fun findActiveLineIndex(lines: List<SyncedLine>, ms: Long): Int {
    if (lines.isEmpty()) return -1
    var lo = 0
    var hi = lines.size - 1
    var ans = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (lines[mid].timeMs <= ms) {
            ans = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    return ans
}

/**
 * Posisi yang dipakai untuk mencocokkan lirik, setelah koreksi manual user.
 *
 * Offset positif berarti lirik dipercepat (kompensasi file LRC yang telat):
 * kita berpura-pura lagu sudah lebih maju dari posisi sebenarnya.
 *
 * Ini BUKAN posisi untuk slider transport. Slider harus menampilkan posisi
 * playback yang sebenarnya, bukan yang sudah digeser.
 */
fun lyricsProgressMs(rawProgressMs: Long, offsetMs: Int): Long =
    (rawProgressMs + offsetMs).coerceAtLeast(0L)

/**
 * Posisi seek saat user tap sebuah baris.
 *
 * Kebalikan dari [lyricsProgressMs]. Tanpa kompensasi ini, tap baris dengan
 * offset non-nol akan mendarat di posisi yang justru membuat baris LAIN yang
 * aktif: seek ke `t` membuat progress lirik jadi `t + offset`, yang bisa sudah
 * melewati baris yang barusan ditap.
 *
 * Invarian yang dijaga:
 * `lyricsProgressMs(seekTargetMs(t, offset), offset) == t` untuk setiap
 * `t - offset >= 0`.
 */
fun seekTargetMs(lineTimeMs: Long, offsetMs: Int): Long =
    (lineTimeMs - offsetMs).coerceAtLeast(0L)

/** Tidur terpendek ticker, supaya batas yang sudah lewat tidak jadi busy loop. */
const val MIN_TICK_MS = 16L

/**
 * Berapa lama boleh tidur sebelum tampilan berikutnya berubah, atau null kalau
 * hanya kejadian dari luar yang bisa mengubahnya: lagu sedang pause, atau tidak
 * ada lagi baris setelah ini.
 *
 * Tidurnya tepat sampai batas, tanpa batas atas. Seek, ganti offset, dan lirik
 * baru membangunkan ticker lewat [LyricsSyncEngine.awaitInput], jadi tidak ada
 * yang perlu diperiksa berkala.
 *
 * @param nextLineTimeMs waktu tampilan berikutnya berubah, atau null kalau sudah
 *   di baris terakhir.
 * @param lyricsNowMs posisi lirik saat ini (sudah termasuk offset), BELUM
 *   dijepit ke nol: dengan offset negatif di awal lagu, posisi yang dijepit
 *   membuat tidurnya terlalu pendek.
 */
fun nextTickDelayMs(
    nextLineTimeMs: Long?,
    lyricsNowMs: Long,
    isPaused: Boolean,
): Long? {
    if (isPaused || nextLineTimeMs == null) return null
    return (nextLineTimeMs - lyricsNowMs).coerceAtLeast(MIN_TICK_MS)
}
