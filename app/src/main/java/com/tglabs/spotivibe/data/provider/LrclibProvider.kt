package com.tglabs.spotivibe.data.provider

import android.util.Log
import com.tglabs.spotivibe.data.LrclibApi
import com.tglabs.spotivibe.data.LrclibDto
import com.tglabs.spotivibe.domain.LrclibProbe
import com.tglabs.spotivibe.domain.LyricsCandidate
import com.tglabs.spotivibe.domain.LyricsResult
import com.tglabs.spotivibe.domain.ProbeSource
import com.tglabs.spotivibe.domain.ProviderId
import com.tglabs.spotivibe.domain.ProviderProbe
import com.tglabs.spotivibe.domain.combineProbes
import com.tglabs.spotivibe.domain.isStrongGet
import com.tglabs.spotivibe.domain.lrclibAnswerId
import com.tglabs.spotivibe.domain.insertInterludeMarkers
import com.tglabs.spotivibe.domain.parseLrc
import com.tglabs.spotivibe.domain.probeFromHttpFailure
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.cancellation.CancellationException

/**
 * LRCLIB (lrclib.net) sebagai satu peserta perlombaan.
 *
 * `/get` dan `/search` ditembak paralel dan SELALU dinilai bersama oleh
 * [combineProbes]: satu record dari `/get` tidak cukup untuk tahu apakah versi
 * bahasanya benar. Kalau `/get` sudah kuat ([isStrongGet]), `/search` hanya
 * ditunggu [SEARCH_BUDGET_MS] lagi supaya pencarian yang lambat tidak menahan
 * lirik yang sudah ada di tangan.
 */
class LrclibProvider(
    private val api: LrclibApi,
    /** Seam untuk test. */
    private val searchBudgetMs: Long = SEARCH_BUDGET_MS,
) : LyricsProvider {

    override val id = ProviderId.Lrclib

    override suspend fun lookup(query: TrackQuery): ProviderProbe = coroutineScope {
        val target = query.selectionTarget
        val getDeferred = async { probeGet(query) }
        val searchDeferred = async { probeSearch(query) }

        val getProbe = getDeferred.await()
        val isStrong = (getProbe as? LrclibProbe.Content)?.candidates?.any { isStrongGet(it, target) } == true
        val searchProbe =
            if (isStrong) withTimeoutOrNull(searchBudgetMs) { searchDeferred.await() } ?: SEARCH_TOO_SLOW
            else searchDeferred.await()
        searchDeferred.cancel()
        combineProbes(getProbe, searchProbe, target)
    }

    /**
     * Hit `/api/get`. 404 berarti kombinasi judul + artis + album + durasi
     * memang tidak ada di database, jadi [LrclibProbe.Absent]. Status lain yang
     * tidak sukses bisa berubah, jadi [LrclibProbe.Failed].
     */
    private suspend fun probeGet(query: TrackQuery): LrclibProbe = lrclibCatching("get") {
        val resp = api.get(
            trackName = query.title,
            artistName = query.artist,
            albumName = query.album,
            duration = query.durationWholeSec,
        )
        if (!resp.isSuccessful) return@lrclibCatching probeFromHttpFailure(resp.code())
        listOfNotNull(resp.body()).asProbe(query.trackId, ProbeSource.Get)
    }

    /** Hit `/api/search`. Array kosong adalah jawaban sungguhan "tidak ada". */
    private suspend fun probeSearch(query: TrackQuery): LrclibProbe = lrclibCatching("search") {
        val resp = api.search(trackName = query.title, artistName = query.artist)
        if (!resp.isSuccessful) return@lrclibCatching probeFromHttpFailure(resp.code())
        resp.body().orEmpty().asProbe(query.trackId, ProbeSource.Search)
    }

    private companion object {
        /** Berapa lama `/search` masih ditunggu setelah `/get` yang kuat datang. */
        const val SEARCH_BUDGET_MS = 2_500L
        val SEARCH_TOO_SLOW = LrclibProbe.Failed("search timeout")
    }
}

/** IOException, timeout, parse error: semuanya sementara. Pembatalan dilempar ulang. */
private suspend fun lrclibCatching(label: String, block: suspend () -> LrclibProbe): LrclibProbe =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        Log.w("LrclibProvider", "/$label error: ${t.message}")
        LrclibProbe.Failed(t.message ?: "$label gagal")
    }

/** Record tanpa isi (instrumental, metadata saja) sama artinya dengan "tidak ada". */
private fun List<LrclibDto>.asProbe(trackId: String, source: ProbeSource): LrclibProbe {
    val candidates = map { it.toCandidate(trackId, source) }.filter { it.result.hasContent }
    return if (candidates.isEmpty()) LrclibProbe.Absent else LrclibProbe.Content(candidates)
}

private fun LrclibDto.toCandidate(trackId: String, source: ProbeSource) = LyricsCandidate(
    result = toLyricsResult(trackId),
    durationSec = duration,
    source = source,
    title = (trackName ?: name).orEmpty(),
    artist = artistName.orEmpty(),
    album = albumName.orEmpty(),
)

internal fun LrclibDto.toLyricsResult(trackId: String): LyricsResult {
    val synced = syncedLyrics?.takeIf { it.isNotBlank() }?.let { insertInterludeMarkers(parseLrc(it)) }
    val plain = plainLyrics?.takeIf { it.isNotBlank() }
    return LyricsResult(
        trackId = trackId,
        synced = synced?.takeIf { it.isNotEmpty() },
        plain = plain,
        answerId = lrclibAnswerId(id),
    )
}
