package com.tglabs.spotivibe.domain

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/**
 * Memegang satu objek mahal selama masih dipakai, lalu melepasnya setelah
 * [idleMs] tanpa pemakaian. Pemakaian berikutnya memuatnya lagi lewat [load].
 *
 * Aman dipanggil dari banyak coroutine sekaligus:
 * - Pemanggil yang datang bersamaan menunggu satu [load] yang sama.
 * - Objek tidak pernah dilepas selama ada [use] yang berjalan.
 * - [load] yang gagal dilaporkan ke semua yang menunggunya lalu dilupakan, jadi
 *   pemakaian berikutnya mencoba dari awal.
 * - Pemanggil yang batal tidak membatalkan [load]; pemakai lain mungkin menunggu.
 *
 * Tidak ada timer selama objek dipakai atau belum dimuat. Waktunya mengikuti
 * `delay()` milik [scope], yang di Android berhenti selama deep sleep, jadi
 * pelepasannya bisa mundur tapi tidak pernah membangunkan perangkat.
 */
class IdleHolder<T : Any>(
    private val scope: CoroutineScope,
    private val idleMs: Long,
    private val load: suspend () -> T,
) {
    init {
        require(idleMs > 0) { "idleMs harus positif: $idleMs" }
    }

    private val lock = Any()

    /** Satu-satunya acuan ke objek yang dipegang. Null berarti belum dimuat atau sudah dilepas. */
    private var slot: Deferred<Result<T>>? = null
    private var users = 0
    private var expiry: Job? = null

    /** Jangan simpan argumen [block] di luar [block], supaya memorinya benar-benar bisa dilepas. */
    suspend fun <R> use(block: suspend (T) -> R): R {
        val held = acquire()
        try {
            return block(held.await().getOrThrow())
        } finally {
            release()
        }
    }

    private fun acquire(): Deferred<Result<T>> = synchronized(lock) {
        users++
        expiry?.cancel()
        expiry = null
        slot ?: newSlot().also { slot = it }
    }

    /**
     * Baru mulai saat ditunggu, supaya [slot] sudah terisi sebelum [load] sempat
     * gagal. Kegagalannya dibungkus [Result]; kalau dilempar dari `async`,
     * seluruh [scope] ikut batal dan tidak ada pemuatan berikutnya.
     */
    private fun newSlot(): Deferred<Result<T>> = scope.async(start = CoroutineStart.LAZY) {
        runCatching { load() }.onFailure { forget(currentCoroutineContext().job) }
    }

    private fun release() = synchronized(lock) {
        users--
        if (users == 0 && slot != null) {
            expiry = scope.launch {
                delay(idleMs)
                expire(currentCoroutineContext().job)
            }
        }
    }

    private fun forget(failed: Job) = synchronized(lock) {
        if (slot === failed) slot = null
    }

    /** [timer] yang sudah diganti pemakaian baru tidak boleh melepas apa pun. */
    private fun expire(timer: Job) = synchronized(lock) {
        if (expiry === timer) {
            slot?.cancel()
            slot = null
            expiry = null
        }
    }
}
