package com.tglabs.spotivibe.domain

/** Jawaban yang ditolak untuk satu lagu, sebagai [LyricsResult.answerId]. */
data class RejectedSong(val trackId: String, val ids: List<String>)

/**
 * Jawaban lirik yang dinyatakan salah oleh user, per lagu.
 *
 * Yang diingat adalah ID jawabannya, bukan liriknya dan bukan sumbernya: sumber
 * yang sama masih boleh memberi jawaban lain untuk lagu itu, dan jawaban yang
 * sama tetap sah untuk lagu lain.
 *
 * [songs] urut dari yang paling lama ditolak. Lewat dari [MAX_SONGS], yang
 * terlama dibuang.
 */
data class LyricRejections(val songs: List<RejectedSong> = emptyList()) {

    fun idsFor(trackId: String): Set<String> =
        songs.firstOrNull { it.trackId == trackId }?.ids.orEmpty().toSet()

    /** Tambah satu penolakan dan jadikan lagunya yang terbaru. */
    fun add(trackId: String, answerId: String): LyricRejections {
        val ids = (idsFor(trackId) + answerId).toList()
        return LyricRejections((clear(trackId).songs + RejectedSong(trackId, ids)).takeLast(MAX_SONGS))
    }

    fun clear(trackId: String): LyricRejections = LyricRejections(songs.filterNot { it.trackId == trackId })

    companion object {
        const val MAX_SONGS = 200
    }
}

/** Yang dibutuhkan lookup lirik dari penyimpanan penolakan. */
fun interface LyricRejectionSource {
    fun idsFor(trackId: String): Set<String>

    companion object {
        val None = LyricRejectionSource { emptySet() }
    }
}

/** Jawaban ini sudah ditolak user, jadi harus dianggap tidak ada. */
fun LyricsResult.isRejectedIn(rejectedIds: Set<String>): Boolean = answerId != null && answerId in rejectedIds
