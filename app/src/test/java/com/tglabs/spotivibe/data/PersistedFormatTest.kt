package com.tglabs.spotivibe.data

import com.tglabs.spotivibe.domain.BackgroundVocal
import com.tglabs.spotivibe.domain.LYRICS_SELECTION_VERSION
import com.tglabs.spotivibe.domain.LyricsOverride
import com.tglabs.spotivibe.domain.LyricsResult
import com.tglabs.spotivibe.domain.SyncedLine
import com.tglabs.spotivibe.domain.SyncedWord
import com.tglabs.spotivibe.domain.cacheFileName
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Kontrak berkas yang sudah ada di perangkat user: cache lirik, override, dan
 * penolakan.
 *
 * JSON di sini LITERAL, bukan hasil `toJson`, dan persis keluaran versi 0.9.1
 * (adapter Moshi berbasis refleksi). Test bolak-balik tidak menangkap nama
 * field yang berubah, karena penulis dan pembacanya berubah bersamaan; akibatnya
 * di perangkat adalah lirik pilihan user yang dibuang sebagai berkas rusak.
 */
class PersistedFormatTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val id = "spotify:track:a"

    private val barisJson = """[{"timeMs":1000,"text":"halo dunia",""" +
        """"words":[{"timeMs":1000,"text":"halo","endMs":1400},{"timeMs":1500,"text":" dunia"}],""" +
        """"endMs":2000,"oppositeAligned":true,""" +
        """"background":{"text":"ooh","words":[{"timeMs":1200,"text":"ooh","endMs":1300}]},""" +
        """"romanization":"harō"},{"timeMs":2000,"text":"baris polos","oppositeAligned":false}]"""

    private val baris = listOf(
        SyncedLine(
            id = 0,
            timeMs = 1_000,
            text = "halo dunia",
            words = listOf(SyncedWord(1_000, "halo", 1_400), SyncedWord(1_500, " dunia")),
            endMs = 2_000,
            oppositeAligned = true,
            background = BackgroundVocal("ooh", listOf(SyncedWord(1_200, "ooh", 1_300))),
            romanization = "harō",
        ),
        SyncedLine(id = 1, timeMs = 2_000, text = "baris polos"),
    )

    private val cacheDir get() = tmp.root.resolve("cache").apply { mkdirs() }
    private val overrideDir get() = tmp.root.resolve("override").apply { mkdirs() }
    private val cacheFile: File get() = cacheDir.resolve(cacheFileName(id))
    private val overrideFile: File get() = overrideDir.resolve(cacheFileName(id))
    private val rejectionFile: File get() = tmp.root.resolve("penolakan.json")

    private fun cache() = LyricsCache(cacheDir, legacyDir = null, nowMs = { SEKARANG })

    private fun bacaCache(json: String): LyricsResult? {
        cacheFile.writeText(json)
        return cache().getStale(id)
    }

    private fun bacaOverride(json: String): LyricsOverride? {
        overrideFile.writeText(json)
        return runBlocking { FileLyricsOverrideStore(overrideDir).loadAll() }.singleOrNull()
    }

    private fun bacaPenolakan(json: String): Set<String> {
        rejectionFile.writeText(json)
        return LyricRejectionRepository(rejectionFile).idsFor(id)
    }

    // ── Cache lirik ──────────────────────────────────────────────

    private val cacheJson = """{"synced":$barisJson,"plain":"teks","hasContent":true,"cachedAt":$SEKARANG,""" +
        """"selectionVersion":$LYRICS_SELECTION_VERSION,"answerId":"amll:9","confirmed":true}"""

    @Test
    fun `cache lengkap dari versi lama terbaca utuh`() =
        assertEquals(LyricsResult(id, baris, "teks", "amll:9"), bacaCache(cacheJson))

    @Test
    fun `cache ditulis dengan bentuk yang sama seperti versi lama`() {
        cache().put(LyricsResult(id, baris, "teks", "amll:9"), confirmed = true)
        assertEquals(cacheJson, cacheFile.readText())
    }

    @Test
    fun `cache generasi pertama tanpa field baru memakai nilai bawaan`() = assertEquals(
        LyricsResult(id, listOf(SyncedLine(id = 0, timeMs = 1_000, text = "halo")), plain = null),
        bacaCache("""{"synced":[{"timeMs":1000,"text":"halo"}],"hasContent":true,"cachedAt":1}"""),
    )

    @Test
    fun `null eksplisit dan field yang tidak dikenal tidak merusak cache`() = assertEquals(
        LyricsResult(id, listOf(SyncedLine(id = 0, timeMs = 1_000, text = "halo")), plain = null),
        bacaCache(
            """{"synced":[{"timeMs":1000,"text":"halo","words":null,"endMs":null,"background":null,""" +
                """"romanization":null,"dariMasaDepan":{"x":[1]}}],"plain":null,"hasContent":true,"cachedAt":1,""" +
                """"answerId":null,"lagi":true}""",
        ),
    )

    @Test
    fun `cache tanpa field wajib atau dengan null di sana dianggap miss`() {
        assertNull(bacaCache("""{"synced":[{"timeMs":1000}],"hasContent":true,"cachedAt":1}"""))
        assertNull(bacaCache("""{"plain":"teks","hasContent":null,"cachedAt":1}"""))
        assertNull(bacaCache("""{"plain":"teks","hasContent":true,"cachedAt":1,"confirmed":null}"""))
    }

    // ── Override ─────────────────────────────────────────────────

    private val overrideJson = """{"trackId":"$id","lrclibId":7,"savedAtMs":5,"synced":$barisJson,""" +
        """"plain":"teks","answerId":"lrclib:7"}"""

    private val override = LyricsOverride(id, lrclibId = 7, result = LyricsResult(id, baris, "teks", "lrclib:7"), savedAtMs = 5)

    @Test
    fun `override lengkap dari versi lama terbaca utuh`() = assertEquals(override, bacaOverride(overrideJson))

    @Test
    fun `override ditulis dengan bentuk yang sama seperti versi lama`() {
        runBlocking { FileLyricsOverrideStore(overrideDir).save(override) }
        assertEquals(overrideJson, overrideFile.readText())
    }

    /** Penulis lama menghilangkan field null, jadi `synced` bisa tidak ada sama sekali. */
    @Test
    fun `override tanpa synced maupun answerId terbaca sebagai lirik polos`() = assertEquals(
        LyricsOverride(id, lrclibId = 7, result = LyricsResult(id, synced = null, plain = "teks"), savedAtMs = 5),
        bacaOverride("""{"trackId":"$id","lrclibId":7,"savedAtMs":5,"plain":"teks"}"""),
    )

    // ── Penolakan ────────────────────────────────────────────────

    private val rejectionJson = """{"songs":[{"trackId":"$id","ids":["lrclib:7","amll:9"]}]}"""

    @Test
    fun `penolakan dari versi lama terbaca`() =
        assertEquals(setOf("lrclib:7", "amll:9"), bacaPenolakan(rejectionJson))

    @Test
    fun `penolakan ditulis dengan bentuk yang sama seperti versi lama`() {
        runBlocking {
            val repo = LyricRejectionRepository(rejectionFile)
            repo.reject(id, "lrclib:7")
            repo.reject(id, "amll:9")
        }
        assertEquals(rejectionJson, rejectionFile.readText())
    }

    @Test
    fun `penolakan tanpa field wajib dianggap kosong`() =
        assertTrue(bacaPenolakan("""{"songs":[{"trackId":"$id"}]}""").isEmpty())

    private companion object {
        const val SEKARANG = 1_700_000_000_000L
    }
}
