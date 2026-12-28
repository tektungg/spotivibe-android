package com.tglabs.spotivibe.domain

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationContentTest {

    /** Pengganti Bitmap: dibandingkan per instance, sama seperti Bitmap. */
    private class Cover(val pixels: String)

    private val lines = listOf("satu", "dua", "tiga").mapIndexed { i, text ->
        SyncedLine(id = i, timeMs = i * 1_000L, text = text)
    }

    private fun track(title: String = "Lagu", progressMs: Long = 0, isPaused: Boolean = false) = NowPlaying(
        id = title,
        title = title,
        artist = "Artis",
        album = "Album",
        imageUri = null,
        durationMs = 200_000,
        progressMs = progressMs,
        isPaused = isPaused,
        capturedAtMs = progressMs,
    )

    private fun input(track: NowPlaying? = track(), cover: Cover? = null, lineIndex: Int = 1) =
        NotificationInput(track, cover, lines, lineIndex)

    /** Isi yang dikirim untuk urutan [inputs], masing-masing sempat selesai diproses. */
    private fun TestScope.posted(
        inputs: List<NotificationInput<Cover>>,
        prepareCover: suspend (Cover?) -> Cover? = { it },
    ): List<NotificationContent<Cover>> {
        val source = MutableStateFlow(inputs.first())
        val posts = mutableListOf<NotificationContent<Cover>>()
        val job = launch { source.toNotificationContents(prepareCover).collect(posts::add) }
        inputs.forEach {
            source.value = it
            advanceUntilIdle()
        }
        job.cancel()
        return posts
    }

    // ── Isi ──────────────────────────────────────────────────────

    @Test
    fun `isi memuat baris sebelum, aktif, dan sesudah`() {
        val content = notificationContent(input(), cover = null)
        assertEquals("satu", content.text.prev)
        assertEquals(NOTIF_ACTIVE_MARK + "dua", content.text.current)
        assertEquals("tiga", content.text.next)
        assertEquals("Lagu", content.text.title)
        assertEquals("Artis", content.text.subtitle)
    }

    @Test
    fun `tanpa lagu tetap menghasilkan isi yang sah`() {
        val content = notificationContent(NotificationInput<Cover>(), cover = null)
        assertEquals(NOTIF_FALLBACK_TITLE, content.text.title)
        assertTrue("tombolnya harus Play", content.isPaused)
        assertNull(content.cover)
    }

    // ── Kapan dikirim ────────────────────────────────────────────

    @Test
    fun `laporan posisi saja tidak mengirim ulang`() = runTest {
        val cover = Cover("a")
        val posts = posted((0L..10L).map { input(track(progressMs = it * 1_000), cover) })
        assertEquals(1, posts.size)
    }

    @Test
    fun `tiap perubahan yang tampil mengirim sekali`() = runTest {
        val cover = Cover("a")
        val posts = posted(
            listOf(
                input(cover = cover),
                input(cover = cover, lineIndex = 2),
                input(track(isPaused = true), cover, lineIndex = 2),
                input(track(title = "Lagu lain"), cover, lineIndex = 2),
                input(track(title = "Lagu lain"), Cover("b"), lineIndex = 2),
                input(track(title = "Lagu lain"), cover = null, lineIndex = 2),
            ),
        )
        assertEquals(6, posts.size)
    }

    @Test
    fun `pengamat baru selalu mengirim isi pertamanya`() = runTest {
        val inputs = listOf(input())
        assertEquals(1, posted(inputs).size)
        assertEquals("service dimulai ulang harus mengirim lagi", 1, posted(inputs).size)
    }

    @Test
    fun `cover lambat dari lagu lama tidak menimpa lagu baru`() = runTest {
        val slow = Cover("lama")
        val fast = Cover("baru")
        val source = MutableStateFlow(input(track(title = "Lama"), slow))
        val posts = mutableListOf<NotificationContent<Cover>>()
        val job = launch {
            source.toNotificationContents { cover ->
                delay(if (cover === slow) 1_000 else 10)
                cover
            }.collect(posts::add)
        }
        testScheduler.advanceTimeBy(500)
        source.value = input(track(title = "Baru"), fast)
        advanceUntilIdle()
        assertEquals(listOf("Baru"), posts.map { it.text.title })
        assertSame(fast, posts.single().cover)
        job.cancel()
    }

    // ── Cover sekali per gambar ──────────────────────────────────

    private class CountingCover {
        var shrinks = 0
        val cover = NotificationCover<Cover>(
            shrink = {
                shrinks++
                Cover("kecil ${it.pixels}")
            },
            sameImage = { a, b -> a.pixels == b.pixels },
        )
    }

    @Test
    fun `cover yang sama dikecilkan sekali saja`() = runTest {
        val rig = CountingCover()
        val source = Cover("a")
        val posts = posted((0..2).map { input(cover = source, lineIndex = it) }, rig.cover::prepare)
        assertEquals(1, rig.shrinks)
        assertEquals(3, posts.size)
        assertTrue(posts.all { it.cover === posts.first().cover })
    }

    @Test
    fun `metadata terkirim ulang dengan gambar yang sama tidak mengirim ulang`() = runTest {
        val rig = CountingCover()
        val posts = posted(listOf(input(cover = Cover("a")), input(cover = Cover("a"))), rig.cover::prepare)
        assertEquals(1, posts.size)
    }

    @Test
    fun `cover hilang lalu kembali`() = runTest {
        val rig = CountingCover()
        val source = Cover("a")
        assertNull(rig.cover.prepare(null))
        val first = rig.cover.prepare(source)
        assertNull(rig.cover.prepare(null))
        assertNotEquals(null, rig.cover.prepare(source))
        assertEquals("kecil a", first?.pixels)
    }

    // ── Ukuran cover ─────────────────────────────────────────────

    private val bounds = CoverSize(168, 168)

    @Test
    fun `cover besar dikecilkan sesuai rasio`() {
        assertEquals(CoverSize(168, 168), coverTargetSize(CoverSize(512, 512), bounds))
        assertEquals(CoverSize(168, 95), coverTargetSize(CoverSize(512, 288), bounds))
        assertEquals(CoverSize(95, 168), coverTargetSize(CoverSize(288, 512), bounds))
    }

    @Test
    fun `cover kecil tidak pernah diperbesar`() {
        assertEquals(CoverSize(64, 64), coverTargetSize(CoverSize(64, 64), bounds))
        assertEquals(bounds, coverTargetSize(bounds, bounds))
    }

    @Test
    fun `ukuran ekstrem tetap sah`() {
        assertEquals(CoverSize(168, 1), coverTargetSize(CoverSize(5_000, 2), bounds))
        assertEquals(CoverSize(512, 512), coverTargetSize(CoverSize(512, 512), CoverSize(0, 0)))
    }
}
