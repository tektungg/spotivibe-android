package com.tglabs.spotivibe.data

import com.squareup.moshi.Moshi

/**
 * Satu [Moshi] untuk seluruh app, supaya cache adapternya dipakai bersama.
 *
 * Tanpa `KotlinJsonAdapterFactory`: setiap DTO wajib bertanda
 * `@JsonClass(generateAdapter = true)`, dan yang lupa langsung gagal saat
 * adapternya diminta.
 */
internal object AppJson {
    val moshi: Moshi = Moshi.Builder().build()
}
