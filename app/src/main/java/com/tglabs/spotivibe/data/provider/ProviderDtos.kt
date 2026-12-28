package com.tglabs.spotivibe.data.provider

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.tglabs.spotivibe.data.AppJson
import com.tglabs.spotivibe.domain.LyricsResult
import com.tglabs.spotivibe.domain.ParsedTtml
import com.tglabs.spotivibe.domain.plainText

/**
 * Bentuk respons JSON sumber komunitas, direkam dari API aslinya 2026-10-15.
 *
 * Semua field nullable dengan default: API komunitas berubah tanpa versi, dan
 * field yang hilang harus berarti "tidak ada lirik", bukan crash parse.
 */
internal object ProviderJson {
    inline fun <reified T> parse(json: String): T? =
        runCatching { AppJson.moshi.adapter(T::class.java).fromJson(json) }.getOrNull()
}

// ── AMLL: api.amll.dev ──────────────────────────────────────────

@JsonClass(generateAdapter = true)
internal data class AmllSearchResponse(val data: AmllSearchData? = null)

@JsonClass(generateAdapter = true)
internal data class AmllSearchData(val items: List<AmllItem>? = null)

@JsonClass(generateAdapter = true)
internal data class AmllItem(
    val id: Long? = null,
    val spotifyIds: List<String>? = null,
    val musicNames: List<String>? = null,
    val artistNames: List<String>? = null,
)

@JsonClass(generateAdapter = true)
internal data class AmllGetResponse(val data: AmllLyricsData? = null)

@JsonClass(generateAdapter = true)
internal data class AmllLyricsData(val lyrics: String? = null)

// ── lrc.red: lrc.red/api/v1 ─────────────────────────────────────

@JsonClass(generateAdapter = true)
internal data class LrcRedSearchResponse(val results: List<LrcRedResult>? = null)

@JsonClass(generateAdapter = true)
internal data class LrcRedResult(
    @param:Json(name = "track_name") val trackName: String? = null,
    @param:Json(name = "artist_name") val artistName: String? = null,
    val duration: Double? = null,
    val lyricsUrl: String? = null,
    @param:Json(name = "timing_type") val timingType: String? = null,
)

// ── LRCMux: api.lrcmux.dev ──────────────────────────────────────

@JsonClass(generateAdapter = true)
internal data class LrcMuxResponse(
    val track: LrcMuxTrack? = null,
    val lines: List<LrcMuxLine>? = null,
)

@JsonClass(generateAdapter = true)
internal data class LrcMuxTrack(
    val isrc: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val duration: Double? = null,
)

@JsonClass(generateAdapter = true)
internal data class LrcMuxLine(
    val text: String? = null,
    val start: Long? = null,
    val end: Long? = null,
    val words: List<LrcMuxWord>? = null,
)

@JsonClass(generateAdapter = true)
internal data class LrcMuxWord(
    val text: String? = null,
    val start: Long? = null,
    val end: Long? = null,
)

/** TTML terparse jadi hasil lirik: synced kalau bertimer, teks polos kalau tidak. */
internal fun ParsedTtml.toLyricsResult(trackId: String): LyricsResult = LyricsResult(
    trackId = trackId,
    synced = lines.takeIf { isSynced && it.isNotEmpty() },
    plain = if (isSynced) null else plainText(),
)
