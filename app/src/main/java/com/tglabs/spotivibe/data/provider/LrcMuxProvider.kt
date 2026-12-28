package com.tglabs.spotivibe.data.provider

import com.tglabs.spotivibe.domain.LyricsResult
import com.tglabs.spotivibe.domain.ProbeSource
import com.tglabs.spotivibe.domain.ProviderId
import com.tglabs.spotivibe.domain.ProviderProbe
import com.tglabs.spotivibe.domain.SyncedLine
import com.tglabs.spotivibe.domain.SyncedWord
import com.tglabs.spotivibe.domain.insertInterludeMarkers
import com.tglabs.spotivibe.domain.tracksMatch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * LRCMux (api.lrcmux.dev): agregator yang mengembalikan JSON per baris dengan
 * kata bertimer mulai DAN akhir. Servernya mencocokkan artis, judul, dan durasi,
 * tapi kadang mengembalikan lagu lain, jadi judul dan artis jawabannya diperiksa
 * lagi di sini. 404-nya berarti "belum ada", lihat [ProviderProbe.Unconfirmed].
 */
class LrcMuxProvider(
    private val client: OkHttpClient,
    private val baseUrl: HttpUrl = BASE_URL.toHttpUrl(),
) : LyricsProvider {

    override val id = ProviderId.LrcMux

    override suspend fun lookup(query: TrackQuery): ProviderProbe = probeCatching("lrcmux") {
        val res = client.fetch(
            baseUrl.newBuilder().addPathSegment("get")
                .addQueryParameter("artist", query.artist)
                .addQueryParameter("title", query.title)
                .addQueryParameter("duration", query.durationWholeSec.toString())
                .addQueryParameter("format", "json")
                .addQueryParameter("level", "word")
                .build(),
        )
        lrcMuxAnswer(res, query)
    }

    private companion object {
        const val BASE_URL = "https://api.lrcmux.dev/"
    }
}

internal fun lrcMuxAnswer(res: Fetched, query: TrackQuery): ProviderProbe = when {
    res.isSuccessful -> lrcMuxProbe(res.body, query)
    res.code == HTTP_NOT_FOUND -> ProviderProbe.Unconfirmed
    else -> res.failureProbe()
}

/** Respons `/get` jadi probe. Metadata yang hilang tidak bisa diperiksa, jadi dipercaya. */
internal fun lrcMuxProbe(json: String, query: TrackQuery): ProviderProbe {
    val response = ProviderJson.parse<LrcMuxResponse>(json) ?: return ProviderProbe.Absent
    val track = response.track
    if (track?.title != null && !tracksMatch(query.title, query.artist, track.title, track.artist ?: query.artist)) {
        return ProviderProbe.Absent
    }
    val lines = response.lines.orEmpty().mapNotNull { it.toSyncedLine() }.sortedBy { it.timeMs }
    if (lines.isEmpty()) return ProviderProbe.Absent
    val result = LyricsResult(
        trackId = query.trackId,
        synced = insertInterludeMarkers(lines),
        plain = null,
        answerId = "lrcmux:${track?.isrc ?: query.trackId}",
    )
    return ProviderProbe.Content(result, track?.duration, ProbeSource.LrcMux)
}

/**
 * Teks kata LRCMux sudah membawa spasinya sendiri ("I've ", "been "), sama
 * dengan bentuk [SyncedWord]. Kata tanpa waktu mulai dibuang; baris tanpa
 * waktu mulai atau tanpa teks tidak bisa ditampilkan dan ikut dibuang.
 */
private fun LrcMuxLine.toSyncedLine(): SyncedLine? {
    val start = start ?: return null
    val words = words.orEmpty().mapNotNull { w ->
        val wordStart = w.start ?: return@mapNotNull null
        w.text?.takeIf { it.isNotEmpty() }?.let { SyncedWord(wordStart, it, w.end) }
    }
    val text = text?.trim().orEmpty().ifEmpty { words.joinToString("") { it.text }.trim() }
    if (text.isEmpty()) return null
    return SyncedLine(id = 0, timeMs = start, text = text, words = words, endMs = end)
}
