package com.tglabs.spotivibe.data

import android.util.Log
import com.tglabs.spotivibe.BuildConfig
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Satu klien HTTP untuk semua sumber lirik.
 *
 * Dipakai bersama supaya semua sumber berbagi connection pool dan dispatcher
 * yang sama, dan semuanya mengirim User-Agent yang sama. API komunitas gratis
 * meminta klien memperkenalkan diri; request tanpa identitas lebih cepat
 * dibatasi.
 */
object HttpClients {

    /** Identitas app di setiap request ke sumber lirik. */
    const val USER_AGENT = "spotivibe-android (https://github.com/tektungg/spotivibe)"

    private const val TAG = "HttpClients"
    private const val CONNECT_TIMEOUT_S = 5L
    private const val READ_TIMEOUT_S = 10L

    val lyrics: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
            }
            // Konstanta, jadi R8 membuang pencatatnya dari rilis: URL-nya memuat
            // judul dan artis yang sedang diputar.
            .apply { if (BuildConfig.DEBUG) addInterceptor(::logRequest) }
            .connectTimeout(CONNECT_TIMEOUT_S, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_S, TimeUnit.SECONDS)
            .build()
    }

    /** Satu baris per request ke logcat: status, URL, dan lamanya. */
    private fun logRequest(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val startNs = System.nanoTime()
        fun elapsedMs() = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs)
        return try {
            chain.proceed(request).also { Log.i(TAG, "${it.code} ${request.url} (${elapsedMs()} ms)") }
        } catch (e: IOException) {
            Log.i(TAG, "gagal ${request.url} (${elapsedMs()} ms): $e")
            throw e
        }
    }
}
