package com.tglabs.spotivibe.domain

/**
 * Baris yang ditampilkan permukaan SATU baris (overlay mini).
 *
 * Daftar lirik di layar utama tidak butuh ini: baris berikutnya sudah terlihat.
 * Di permukaan satu baris, teks yang baru muncul tepat saat dinyanyikan selalu
 * terlambat dibaca. Jadi teksnya muncul lebih dulu, redup, lalu menyala di
 * waktu aslinya.
 */

/** Baris berikutnya muncul paling cepat sekian sebelum dinyanyikan. */
const val PREVIEW_LEAD_MS = 1_000L

/**
 * Kapan baris ke-[index] boleh tampil: [PREVIEW_LEAD_MS] sebelum mulai, tapi
 * tidak sebelum kata terakhir baris sebelumnya selesai. Null untuk penanda jeda
 * dan index di luar daftar.
 */
fun previewStartMs(lines: List<SyncedLine>, index: Int): Long? {
    val line = lines.getOrNull(index)?.takeIf { !it.isInterlude } ?: return null
    val previous = lines.getOrNull(index - 1)?.takeIf { !it.isInterlude }
    val previousEnd = previous?.let { sungEndMs(it, line.timeMs) } ?: Long.MIN_VALUE
    return minOf(line.timeMs, maxOf(line.timeMs - PREVIEW_LEAD_MS, previousEnd))
}

/** Index baris yang ditampilkan di [ms]: yang aktif, atau berikutnya kalau sudah waktunya pratinjau. */
fun displayLineIndex(lines: List<SyncedLine>, ms: Long): Int {
    val active = findActiveLineIndex(lines, ms)
    val preview = previewStartMs(lines, active + 1) ?: return active
    return if (ms >= preview) active + 1 else active
}

/** Saat berikutnya tampilan berubah setelah [ms]: pratinjau atau awal baris. Null di baris terakhir. */
fun nextDisplayChangeMs(lines: List<SyncedLine>, ms: Long): Long? {
    val next = findActiveLineIndex(lines, ms) + 1
    val start = lines.getOrNull(next)?.timeMs ?: return null
    return previewStartMs(lines, next)?.takeIf { it > ms } ?: start
}
