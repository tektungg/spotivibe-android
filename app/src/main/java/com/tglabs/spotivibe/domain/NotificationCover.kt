package com.tglabs.spotivibe.domain

import kotlin.math.roundToInt

/** Ukuran cover dalam piksel. */
data class CoverSize(val width: Int, val height: Int)

/**
 * Ukuran [source] supaya muat di [bounds]: rasio dijaga, tidak pernah
 * diperbesar, dan tiap sisi minimal 1 px. Batas yang tidak masuk akal
 * (resource sistem kosong) mengembalikan ukuran asli.
 */
fun coverTargetSize(source: CoverSize, bounds: CoverSize): CoverSize {
    if (bounds.width <= 0 || bounds.height <= 0) return source
    if (source.width <= bounds.width && source.height <= bounds.height) return source
    val ratio = minOf(bounds.width.toFloat() / source.width, bounds.height.toFloat() / source.height)
    return CoverSize(
        width = (source.width * ratio).roundToInt().coerceAtLeast(1),
        height = (source.height * ratio).roundToInt().coerceAtLeast(1),
    )
}

/**
 * Cover siap kirim untuk notifikasi, dikecilkan sekali per gambar baru.
 *
 * Player sering mengirim ulang metadata lagu yang sama, dan Android
 * membungkusnya sebagai objek baru setiap kali. Hasil yang gambarnya sama
 * ([sameImage]) karena itu mengembalikan instance lama, supaya isi notifikasi
 * tetap dianggap sama.
 *
 * TIDAK thread-safe: [prepare] dipanggil dari satu coroutine. Kalau [shrink]
 * dibatalkan, tidak ada yang tersimpan.
 */
class NotificationCover<C : Any>(
    private val shrink: suspend (C) -> C,
    private val sameImage: (C, C) -> Boolean,
) {
    private var source: C? = null
    private var ready: C? = null

    suspend fun prepare(cover: C?): C? {
        if (cover === source) return ready
        val shrunk = cover?.let { shrink(it) }
        val previous = ready
        val isSameImage = shrunk != null && previous != null && sameImage(shrunk, previous)
        source = cover
        ready = if (isSameImage) previous else shrunk
        return ready
    }
}
