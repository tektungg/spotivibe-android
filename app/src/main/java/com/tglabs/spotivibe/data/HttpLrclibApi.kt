package com.tglabs.spotivibe.data

import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.Types
import com.tglabs.spotivibe.data.provider.fetch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/** [LrclibApi] lewat jaringan, memakai [client] yang sama dengan sumber lirik lain. */
internal class HttpLrclibApi(
    private val client: OkHttpClient,
    private val baseUrl: HttpUrl = BASE_URL.toHttpUrl(),
) : LrclibApi {

    private val recordAdapter = AppJson.moshi.adapter(LrclibDto::class.java)
    private val listAdapter: JsonAdapter<List<LrclibDto>> =
        AppJson.moshi.adapter(Types.newParameterizedType(List::class.java, LrclibDto::class.java))

    override suspend fun get(
        trackName: String,
        artistName: String,
        albumName: String,
        duration: Int,
    ): LrclibResponse<LrclibDto> = request(
        baseUrl.newBuilder().addPathSegments("api/get")
            .addQueryParameter("track_name", trackName)
            .addQueryParameter("artist_name", artistName)
            .addQueryParameter("album_name", albumName)
            .addQueryParameter("duration", duration.toString())
            .build(),
        recordAdapter,
    )

    override suspend fun search(trackName: String, artistName: String): LrclibResponse<List<LrclibDto>> = request(
        baseUrl.newBuilder().addPathSegments("api/search")
            .addQueryParameter("track_name", trackName)
            .addQueryParameter("artist_name", artistName)
            .build(),
        listAdapter,
    )

    private suspend fun <T> request(url: HttpUrl, adapter: JsonAdapter<T>): LrclibResponse<T> {
        val fetched = client.fetch(url)
        if (!fetched.isSuccessful) return LrclibResponse.failure(fetched.code)
        return LrclibResponse.success(adapter.fromJson(fetched.body))
    }

    private companion object {
        const val BASE_URL = "https://lrclib.net/"
    }
}
