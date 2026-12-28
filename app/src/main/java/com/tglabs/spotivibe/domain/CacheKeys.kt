package com.tglabs.spotivibe.domain

/**
 * Penamaan berkas cache dan masa berlakunya, murni.
 *
 * Keduanya sebelumnya terkubur sebagai method privat di `LyricsCache`, kelas
 * yang memegang `Context` dan menulis ke disk. Dua hal yang paling mudah salah
 * di sana justru tidak bisa disentuh test: nama berkas yang tidak sah membuat
 * cache diam-diam tidak pernah menyimpan apa pun, dan masa berlaku yang tertukar
 * membuat hasil "tidak ketemu" bertahan sebulan.
 */

private const val JAM_MS = 60L * 60L * 1000L
private const val HARI_MS = 24L * JAM_MS

/** Lirik yang ketemu jarang berubah, jadi boleh bertahan lama. */
const val POSITIVE_TTL_MS = 30L * HARI_MS

/**
 * "Tidak ketemu" yang dipastikan semua sumber bertahan enam jam.
 *
 * Dulu sehari penuh. LRCLIB terus bertambah isinya. Menyimpan hasil kosong selama sebulan berarti
 * lagu yang liriknya baru diunggah orang lain tetap tampak tidak punya lirik
 * sampai sebulan berlalu, dan tidak ada cara bagi user untuk memaksanya.
 */
const val NEGATIVE_TTL_MS = 6L * JAM_MS

/**
 * "Tidak ketemu" yang belum pasti: LRCLIB menjawab tidak ada, tapi sumber lain
 * gagal, dijeda, atau belum punya jawaban (404 LRCMux).
 *
 * Tidak di-cache sama sekali berarti lagu tanpa lirik ditanyakan ulang ke semua
 * sumber setiap kali diputar, karena LRCMux menjawab 404 untuk hampir semuanya.
 * Di-cache selama yang pasti berarti gangguan semenit menyembunyikan lirik
 * berjam-jam. Satu jam membatasi keduanya.
 */
const val UNCONFIRMED_TTL_MS = 1L * JAM_MS

/**
 * Berapa lama berkas lirik boleh menetap di disk sejak terakhir DIPAKAI.
 *
 * Ini bukan TTL. TTL ([POSITIVE_TTL_MS]) menentukan kapan lirik perlu ditanyakan
 * ulang ke LRCLIB; retensi menentukan kapan berkasnya benar-benar dibuang.
 * Dulu keduanya sama-sama 30 hari, dan akibatnya lirik yang sudah basi tidak
 * pernah tersedia sebagai cadangan saat offline. Batas 500 entri / 8 MB tetap
 * menjadi pengaman ukuran yang utama.
 */
const val STALE_RETENTION_MS = 180L * HARI_MS

fun cacheTtlMs(punyaIsi: Boolean, confirmed: Boolean = true): Long = when {
    punyaIsi -> POSITIVE_TTL_MS
    confirmed -> NEGATIVE_TTL_MS
    else -> UNCONFIRMED_TTL_MS
}

fun isCacheExpired(cachedAtMs: Long, nowMs: Long, punyaIsi: Boolean, confirmed: Boolean = true): Boolean =
    nowMs - cachedAtMs > cacheTtlMs(punyaIsi, confirmed)

/**
 * Nama berkas untuk sebuah track id.
 *
 * Track id Spotify berbentuk `spotify:track:xxxx`, dan titik dua tidak sah di
 * nama berkas pada penyimpanan eksternal maupun pada beberapa filesystem
 * Android. Kegagalannya senyap: berkas tidak pernah terbuat, cache tidak pernah
 * mengenai, dan setiap lagu dijemput ulang dari jaringan tanpa ada yang
 * menyadarinya.
 */
fun cacheFileName(trackId: String): String = "${sanitizeKeyPart(trackId)}.json"

/**
 * [raw] dengan semua karakter selain huruf, angka, `-`, dan `_` diganti `_`.
 * Dipakai untuk nama berkas cache dan untuk key DataStore per lagu.
 */
fun sanitizeKeyPart(raw: String): String = raw.map { c ->
    if (c.isLetterOrDigit() || c == '-' || c == '_') c else '_'
}.joinToString("")
