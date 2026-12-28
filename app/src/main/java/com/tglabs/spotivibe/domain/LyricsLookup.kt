package com.tglabs.spotivibe.domain

import androidx.compose.runtime.Immutable

/**
 * Kenapa lirik kosong itu penting, bukan detail.
 *
 * Sebelumnya `LyricsRepository` menelan semua exception jadi satu
 * `LyricsResult` kosong, lalu menyimpannya ke disk dengan TTL negatif 1 hari.
 * Akibatnya: satu lagu diputar saat sinyal hilang, dan lirik lagu itu hilang
 * 24 jam penuh walaupun jaringan sudah balik semenit kemudian. Kegagalan
 * transport disamakan dengan jawaban "memang tidak ada lirik", padahal dua hal
 * itu punya masa berlaku yang sangat berbeda.
 */
sealed interface LyricsState {
    /** Fetch sedang jalan, atau belum mulai. */
    data object Loading : LyricsState

    /** Ada lirik. Dijamin [LyricsResult.hasContent] true. */
    @Immutable
    data class Ready(val result: LyricsResult) : LyricsState

    /** LRCLIB menjawab dengan pasti bahwa lagu ini tidak punya lirik. */
    data object NotFound : LyricsState

    /** Tidak bisa ditanyakan sekarang: jaringan mati, timeout, 5xx, rate limit. */
    data class Unavailable(val reason: String) : LyricsState

    /**
     * Perangkat sedang offline dan lagu ini belum punya lirik tersimpan.
     *
     * Dipisah dari [Unavailable] karena penyebab dan obatnya beda. Unavailable
     * berarti kita SUDAH bertanya dan gagal; Offline berarti kita sengaja tidak
     * bertanya, dan lirik akan diambil sendiri begitu jaringan kembali.
     */
    data object Offline : LyricsState
}

/** Hasil satu kali lookup, sebelum diputuskan mau di-cache atau tidak. */
sealed interface LyricsLookup {
    /**
     * [probe] mencatat endpoint mana yang benar-benar menyediakan liriknya.
     * Dibawa di sini, bukan disimpulkan ulang di call site, supaya aturan
     * presedensi cuma hidup di satu tempat ([combineProviderAnswers]) dan tidak bisa
     * melenceng dari yang dicatat statistik.
     */
    data class Found(val result: LyricsResult, val probe: ProbeSource) : LyricsLookup

    /**
     * Boleh di-cache negatif: jawabannya stabil untuk beberapa waktu.
     *
     * [confirmed] true kalau SEMUA sumber sudah menjawab "tidak ada". False
     * kalau LRCLIB bilang tidak ada tapi sumber lain gagal atau belum punya
     * jawaban; tetap di-cache, dengan masa berlaku lebih pendek
     * ([UNCONFIRMED_TTL_MS]).
     */
    data class NotFound(val confirmed: Boolean = true) : LyricsLookup

    /** JANGAN di-cache dalam bentuk apapun. Percobaan berikutnya bisa berhasil. */
    data class Unavailable(val reason: String) : LyricsLookup
}

/** Hasil satu probe ke satu endpoint LRCLIB. */
sealed interface LrclibProbe {
    /**
     * Endpoint mengembalikan lirik yang benar-benar ada isinya. `/get` selalu
     * satu kandidat, `/search` bisa banyak; [pickBestCandidate] menilai semuanya
     * sekaligus.
     */
    data class Content(val candidates: List<LyricsCandidate>) : LrclibProbe

    /** Endpoint menjawab dengan sukses, dan jawabannya "tidak ada". */
    data object Absent : LrclibProbe

    /** Endpoint tidak bisa dijangkau atau membalas error yang bisa berubah. */
    data class Failed(val reason: String) : LrclibProbe
}

/**
 * Gabungkan hasil probe `/get` dan `/search` jadi satu keputusan.
 *
 * - Semua kandidat dari keduanya dinilai bersama oleh [pickBestCandidate].
 *   Record yang muncul di keduanya dihitung sekali, supaya tidak punya dua suara
 *   saat versi bahasa ditentukan.
 * - Tidak ada yang cocok judul dan artisnya: jawaban `/get` tetap dipakai
 *   (kecuali ditolak user), karena LRCLIB sendiri sudah mencocokkannya.
 * - [ProviderProbe.Absent] HANYA kalau KEDUA probe berhasil. Kalau salah satunya
 *   gagal, kita tidak benar-benar tahu: yang gagal itu mungkin punya liriknya.
 *   Menyimpannya sebagai "tidak ada" akan menyembunyikan lirik selama masa TTL
 *   negatif.
 */
fun combineProbes(get: LrclibProbe, search: LrclibProbe, target: SelectionTarget): ProviderProbe {
    val fromGet = (get as? LrclibProbe.Content)?.candidates.orEmpty()
    val fromSearch = (search as? LrclibProbe.Content)?.candidates.orEmpty()
    val seen = fromGet.mapNotNull { it.result.answerId }.toSet()
    val all = fromGet + fromSearch.filterNot { it.result.answerId in seen }

    val winner = pickBestCandidate(all, target) ?: fromGet.firstOrNull { !it.isRejectedBy(target) }
    if (winner != null) return ProviderProbe.Content(winner.result, winner.durationSec, winner.source)
    val failure = get as? LrclibProbe.Failed ?: search as? LrclibProbe.Failed
    return failure?.let { ProviderProbe.Failed(it.reason) } ?: ProviderProbe.Absent
}

/**
 * Terjemahkan status HTTP LRCLIB jadi probe, untuk response yang TIDAK sukses.
 *
 * 404 dari `/api/get` adalah jawaban sungguhan: kombinasi judul, artis, album,
 * dan durasi itu tidak ada di database. Itu boleh di-cache negatif.
 *
 * Sisanya (429 rate limit, 5xx, 403, apapun) bisa berubah beberapa detik lagi,
 * jadi diperlakukan sebagai kegagalan sementara.
 */
fun probeFromHttpFailure(httpCode: Int): LrclibProbe =
    if (httpCode == 404) LrclibProbe.Absent else LrclibProbe.Failed("http_$httpCode")

/**
 * Apa yang harus ditulis ke cache untuk sebuah [lookup]. null berarti JANGAN
 * tulis apa-apa, tidak ke memory maupun disk.
 *
 * Keputusan ini sengaja jadi fungsi murni tersendiri, karena di sinilah bug
 * aslinya hidup: dulu repository memanggil `diskCache.put(result)` tanpa syarat
 * apapun, jadi kegagalan jaringan ikut tersimpan sebagai "tidak ada lirik"
 * dengan TTL 1 hari. Sekarang aturannya bisa diuji langsung, termasuk kasus
 * "jangan tulis" yang justru paling penting.
 *
 * [LyricsLookup.NotFound] ditulis sebagai hasil kosong; itulah penanda negatif
 * yang bikin `LyricsCache` memilih TTL pendek.
 */
fun cacheEntryFor(trackId: String, lookup: LyricsLookup): LyricsResult? = when (lookup) {
    is LyricsLookup.Found -> lookup.result
    is LyricsLookup.NotFound -> LyricsResult(trackId = trackId, synced = null, plain = null)
    is LyricsLookup.Unavailable -> null
}

/**
 * Jeda sebelum percobaan ulang ke-[attempt] (1 = retry pertama).
 *
 * Backoff eksponensial dari 400 ms, dipotong di 3 detik. Sengaja pendek: user
 * sedang menatap layar menunggu lirik, jadi ini untuk menutup gangguan sesaat,
 * bukan untuk menunggu jaringan pulih total.
 */
fun retryBackoffMs(attempt: Int): Long {
    require(attempt >= 1) { "attempt mulai dari 1, dapat $attempt" }
    val exponent = (attempt - 1).coerceAtMost(8)
    return (400L shl exponent).coerceAtMost(3_000L)
}

/**
 * Pakai lirik basi kalau jawaban segar tidak bisa didapat.
 *
 * Stale-if-error: lirik lagu jarang berubah, jadi lirik berumur dua bulan jauh
 * lebih berguna daripada layar "tidak bisa dimuat". Sebelumnya `LyricsCache`
 * menghapus entri yang lewat TTL saat dibaca, sehingga lagu yang sudah lama
 * tersimpan justru kehilangan liriknya tepat saat offline.
 *
 * Aturannya:
 * - Hanya [LyricsState.Unavailable] dan [LyricsState.Offline] yang boleh
 *   digantikan. [LyricsState.NotFound] adalah jawaban PASTI dari LRCLIB, dan
 *   [LyricsState.Ready] sudah segar; keduanya tidak boleh ditimpa data lama.
 * - Hanya entri BERISI yang dipakai. Entri negatif basi ("dulu tidak ada")
 *   tidak menjelaskan apa pun tentang sekarang, jadi lebih jujur tetap
 *   menampilkan alasan aslinya.
 */
fun resolveWithStale(fresh: LyricsState, stale: LyricsResult?): LyricsState = when (fresh) {
    is LyricsState.Unavailable, LyricsState.Offline ->
        if (stale != null && stale.hasContent) LyricsState.Ready(stale) else fresh
    else -> fresh
}
