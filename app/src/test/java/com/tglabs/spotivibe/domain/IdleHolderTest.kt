package com.tglabs.spotivibe.domain

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
class IdleHolderTest {

    private class Resource(val id: Int)

    private val loads = AtomicInteger()

    private fun TestScope.holder(loadMs: Long = 0) = IdleHolder(this, IDLE_MS) {
        delay(loadMs)
        Resource(loads.incrementAndGet())
    }

    // ── Pelepasan ────────────────────────────────────────────────

    @Test
    fun `dilepas tepat setelah menganggur, lalu dimuat lagi`() = runTest {
        val holder = holder()
        assertEquals(1, holder.use { it.id })
        advanceTimeBy(IDLE_MS)
        assertEquals("belum lewat batas", 1, holder.use { it.id })
        advanceTimeBy(IDLE_MS)
        runCurrent()
        assertEquals("sudah lewat batas", 2, holder.use { it.id })
    }

    @Test
    fun `tiap pemakaian mengulang hitungan dari nol`() = runTest {
        val holder = holder()
        repeat(5) {
            holder.use { }
            advanceTimeBy(IDLE_MS - 1)
        }
        holder.use { }
        assertEquals(1, loads.get())
    }

    @Test
    fun `tidak dilepas selama masih dipakai`() = runTest {
        val holder = holder()
        val long = launch { holder.use { delay(IDLE_MS * 3) } }
        runCurrent()
        holder.use { }
        advanceTimeBy(IDLE_MS * 2)
        assertEquals("pemakai lama masih memegangnya", 1, holder.use { it.id })
        long.join()
        advanceTimeBy(IDLE_MS - 1)
        assertEquals("hitungan mulai dari pemakai terakhir", 1, holder.use { it.id })
    }

    @Test
    fun `tidak ada timer sebelum dimuat dan sesudah dilepas`() = runTest {
        val holder = holder()
        advanceUntilIdle()
        assertEquals("belum dimuat, belum ada timer", 0L, currentTime)

        holder.use { }
        advanceUntilIdle()
        assertEquals("hanya satu timer, lalu berhenti", IDLE_MS, currentTime)
        assertEquals(1, loads.get())
    }

    @Test
    fun `objek yang dilepas benar-benar bisa dibuang GC`() = runTest {
        val holder = holder()
        // Coroutine sendiri: frame yang melanjutkan badan test ini masih memegang
        // hasil suspend terakhirnya, dan itu bukan acuan milik holder.
        val released = async { holder.use { WeakReference(it) } }.await()
        System.gc()
        assertTrue("masih dipegang sebelum batasnya", released.get() != null)
        advanceUntilIdle()
        assertCollected(released)
        // Pemakaian ini menjaga holder tetap hidup selama pemeriksaan di atas;
        // tanpa itu objeknya ikut terbuang bersama holder-nya.
        assertEquals(2, holder.use { it.id })
    }

    private fun assertCollected(reference: WeakReference<*>) {
        repeat(GC_ATTEMPTS) {
            System.gc()
            if (reference.get() == null) return
            Thread.sleep(GC_PAUSE_MS)
        }
        assertNull("masih ada acuan kuat", reference.get())
    }

    // ── Pemuatan ─────────────────────────────────────────────────

    @Test
    fun `yang datang bersamaan menunggu satu pemuatan`() = runTest {
        val holder = holder(loadMs = 1_000)
        val ids = List(60) { async { holder.use { it.id } } }.awaitAll()
        assertEquals(setOf(1), ids.toSet())
        assertEquals(1, loads.get())
    }

    @Test
    fun `pemuatan gagal dilaporkan ke semua yang menunggu lalu dicoba lagi`() = runTest {
        val attempts = AtomicInteger()
        val holder = IdleHolder(this, IDLE_MS) {
            delay(10)
            if (attempts.incrementAndGet() == 1) throw IOException("rusak")
            Resource(attempts.get())
        }
        val first = List(10) { async { runCatching { holder.use { it.id } } } }.awaitAll()
        assertTrue(first.all { it.exceptionOrNull() is IOException })
        assertEquals("satu kegagalan, bukan sepuluh", 1, attempts.get())
        assertEquals("tidak ada timer untuk yang gagal", 10L, currentTime)

        assertEquals(2, holder.use { it.id })
    }

    /** Scope dengan [Job] biasa batal seluruhnya kalau salah satu anaknya melempar. */
    @Test
    fun `pemuatan gagal tidak mematikan scope`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val attempts = AtomicInteger()
        val holder = IdleHolder(scope, IDLE_MS) {
            if (attempts.incrementAndGet() == 1) throw OutOfMemoryError("penuh")
            attempts.get()
        }
        assertTrue(runCatching { holder.use { it } }.exceptionOrNull() is OutOfMemoryError)
        assertEquals(2, holder.use { it })
        scope.cancel()
    }

    @Test
    fun `pemanggil yang batal tidak membatalkan pemuatan`() = runTest {
        val holder = holder(loadMs = 1_000)
        val skipped = launch { holder.use { error("tidak boleh sampai sini") } }
        val waiting = async { holder.use { it.id } }
        advanceTimeBy(500)
        skipped.cancelAndJoin()
        assertEquals(1, waiting.await())
        assertEquals(1_000L, currentTime)
    }

    @Test
    fun `semua pemanggil batal, hasilnya tetap dilepas nanti`() = runTest {
        val holder = holder(loadMs = 1_000)
        val skipped = launch { holder.use { } }
        advanceTimeBy(500)
        skipped.cancelAndJoin()
        advanceUntilIdle()
        assertEquals("hitungan mulai saat pemanggil terakhir pergi", 500 + IDLE_MS, currentTime)
        assertEquals(2, holder.use { it.id })
    }

    @Test
    fun `kegagalan saat dipakai tidak menahan objeknya`() = runTest {
        val holder = holder()
        assertTrue(runCatching { holder.use { error("gagal") } }.isFailure)
        advanceUntilIdle()
        assertEquals(2, holder.use { it.id })
    }

    // ── Konkurensi sungguhan ─────────────────────────────────────

    /** Batas 1 ms, jadi pelepasan dan pemakaian baru terus berpapasan. */
    @Test
    fun `tidak pernah ada dua objek hidup yang dipakai bersamaan`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO)
        val mixed = AtomicInteger()
        val holder = IdleHolder(scope, 1) { Resource(loads.incrementAndGet()) }
        coroutineScope {
            repeat(WORKERS) { seed ->
                launch(Dispatchers.IO) {
                    val random = Random(seed)
                    repeat(ROUNDS) {
                        holder.use { resource ->
                            if (random.nextInt(8) == 0) delay(random.nextLong(3))
                            if (loads.get() != resource.id) mixed.incrementAndGet()
                        }
                        delay(random.nextLong(4))
                    }
                }
            }
        }
        assertEquals("objek baru dimuat selagi yang lama dipakai", 0, mixed.get())
        assertTrue("pelepasan harus sempat terjadi, muat=${loads.get()}", loads.get() > 1)
        scope.cancel()
    }

    private companion object {
        const val IDLE_MS = 600_000L
        const val WORKERS = 8
        const val ROUNDS = 200
        const val GC_ATTEMPTS = 50
        const val GC_PAUSE_MS = 20L
    }
}
