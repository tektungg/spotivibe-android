package com.tglabs.spotivibe.data

import com.tglabs.spotivibe.data.provider.HTTP_OK_RANGE

/**
 * LRCLIB public API. Implementasi sungguhannya [HttpLrclibApi].
 *
 * Dokumentasi: https://lrclib.net/docs
 *
 * Catatan:
 * - `/api/get` mengembalikan 404 saat track tidak ketemu. Itu jawaban, bukan
 *   kesalahan, jadi status HTTP dibawa di [LrclibResponse] dan tidak dilempar.
 * - `/api/search` selalu return 200 dengan array (bisa kosong).
 * - Jaringan putus dan body yang bukan JSON sah dilempar sebagai exception.
 */
interface LrclibApi {

    /**
     * Exact match lookup. Lebih cepat dan akurat kalau metadata lengkap.
     *
     * @param duration durasi lagu dalam detik (integer). LRCLIB pakai field ini
     *   untuk verifikasi match — kalau beda > beberapa detik bisa 404.
     */
    suspend fun get(
        trackName: String,
        artistName: String,
        albumName: String,
        duration: Int,
    ): LrclibResponse<LrclibDto>

    /**
     * Fuzzy search berdasarkan title + artist saja. Fallback kalau `/get` 404.
     * Return array — caller pilih item pertama yang punya syncedLyrics
     * (atau item pertama saja kalau tidak ada yang synced).
     */
    suspend fun search(trackName: String, artistName: String): LrclibResponse<List<LrclibDto>>
}

/** Status HTTP plus isi yang sudah di-parse. [body] selalu null kalau tidak [isSuccessful]. */
class LrclibResponse<out T> private constructor(val code: Int, val body: T?) {

    val isSuccessful: Boolean get() = code in HTTP_OK_RANGE

    companion object {
        /** [body] null berarti server menjawab `null` harfiah. */
        fun <T> success(body: T?): LrclibResponse<T> = LrclibResponse(HTTP_OK_RANGE.first, body)

        fun failure(code: Int): LrclibResponse<Nothing> = LrclibResponse(code, null)
    }
}
