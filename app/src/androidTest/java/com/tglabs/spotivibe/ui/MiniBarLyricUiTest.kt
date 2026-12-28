package com.tglabs.spotivibe.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tglabs.spotivibe.domain.SyncedLine
import com.tglabs.spotivibe.domain.SyncedWord
import com.tglabs.spotivibe.ui.overlay.MarqueeClock
import com.tglabs.spotivibe.ui.overlay.MiniBarLyric
import com.tglabs.spotivibe.ui.overlay.MiniLyric
import com.tglabs.spotivibe.ui.theme.LocalSvColors
import com.tglabs.spotivibe.ui.theme.SpotivibeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Teks berjalan di mini bar, dengan layout teks sungguhan. Rumus geraknya diuji
 * di `LyricMarqueeTest`; di sini yang diuji: teks yang digambar memang ikut
 * rumus itu, dan pratinjau memang redup.
 */
@RunWith(AndroidJUnit4::class)
class MiniBarLyricUiTest {

    @get:Rule
    val compose = createComposeRule()

    private val kata = "alpha bravo charlie delta echo foxtrot golf hotel".split(" ")
    private val panjang = SyncedLine(
        id = 0,
        timeMs = 1_000,
        text = kata.joinToString(" "),
        words = kata.mapIndexed { i, w -> SyncedWord(1_000L + i * 1_000L, if (i == kata.lastIndex) w else "$w ") },
    )
    private val pendek = SyncedLine(id = 1, timeMs = 12_000, text = "ok")

    private var posisi by mutableLongStateOf(0L)
    private var aktif by mutableIntStateOf(0)

    private fun pasang(line: Int = 0, romaji: String? = null) {
        compose.setContent {
            SpotivibeTheme(darkTheme = true) {
                Box(Modifier.width(LEBAR).testTag("bar").background(LocalSvColors.current.bg0)) {
                    MiniBarLyric(
                        lyric = MiniLyric(listOf(panjang, pendek), line, upcoming = line > aktif, romaji = romaji, fallback = "Judul"),
                        clock = MarqueeClock({ posisi }, isPaused = true, version = posisi),
                    )
                }
            }
        }
    }

    private fun batas(teks: String) = compose.onNodeWithText(teks).getUnclippedBoundsInRoot()

    private fun gambar(nama: String): Bitmap {
        val bitmap = compose.onNodeWithTag("bar").captureToImage().asAndroidBitmap()
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.filesDir
        File(dir, "$nama.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bitmap
    }

    @Test
    fun barisPanjangBergeserMengikutiKataDanBerhentiDiUjung() {
        pasang(romaji = "satu dua tiga empat lima enam tujuh delapan sembilan sepuluh sebelas")
        assertEquals(0f, batas(panjang.text).left.value, TOLERANSI)
        gambar("awal")

        posisi = 7_000
        compose.waitForIdle()
        val tengah = batas(panjang.text)
        assertTrue("harus sudah bergeser: ${tengah.left}", tengah.left.value < -20f)
        gambar("tengah")

        posisi = 11_000
        compose.waitForIdle()
        assertEquals("ujung kanan teks di tepi tempatnya", LEBAR.value, batas(panjang.text).right.value, TOLERANSI)
        gambar("akhir")

        posisi = 1_000
        compose.waitForIdle()
        assertEquals("seek mundur mengembalikan teks", 0f, batas(panjang.text).left.value, TOLERANSI)
    }

    @Test
    fun barisPendekTidakBergerak() {
        pasang(line = 1)
        posisi = 14_000
        compose.waitForIdle()
        assertEquals(0f, batas("ok").left.value, TOLERANSI)
    }

    @Test
    fun pratinjauRedupLaluMenyala() {
        pasang(line = 1)
        val redup = gambar("pratinjau").palingTerang()
        aktif = 1
        compose.waitForIdle()
        val menyala = gambar("menyala").palingTerang()
        assertNotEquals(redup, menyala)
        assertTrue("$redup harus lebih gelap dari $menyala", redup < menyala)
    }

    private fun Bitmap.palingTerang(): Int {
        var max = 0
        for (x in 0 until width) for (y in 0 until height) max = maxOf(max, getPixel(x, y) shr 8 and 0xFF)
        return max
    }

    private companion object {
        val LEBAR = 200.dp
        const val TOLERANSI = 1f
    }
}
