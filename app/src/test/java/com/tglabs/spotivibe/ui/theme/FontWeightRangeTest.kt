package com.tglabs.spotivibe.ui.theme

import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

/**
 * Axis font variable sudah dipotong oleh `scripts/limit_fonts.py`. Bobot di
 * luar rentang file tidak menimbulkan error di Android, hanya dijepit diam-diam
 * ke bobot terdekat, jadi yang menjaganya test ini.
 */
class FontWeightRangeTest {

    private data class Axis(val min: Float, val default: Float, val max: Float)

    private data class DeclaredFont(val resource: String, val weight: Int)

    private val root = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }

    private val source = File(root, "java/com/tglabs/spotivibe/ui/theme/Type.kt").readText()

    private val weights = mapOf(
        "Thin" to FontWeight.Thin,
        "ExtraLight" to FontWeight.ExtraLight,
        "Light" to FontWeight.Light,
        "Normal" to FontWeight.Normal,
        "Medium" to FontWeight.Medium,
        "SemiBold" to FontWeight.SemiBold,
        "Bold" to FontWeight.Bold,
        "ExtraBold" to FontWeight.ExtraBold,
        "Black" to FontWeight.Black,
    )

    private val declared = Regex("""\bFont\(\s*R\.font\.(\w+)\s*,\s*FontWeight\.(\w+)""")
        .findAll(source)
        .map { DeclaredFont(it.groupValues[1], weights.getValue(it.groupValues[2]).weight) }
        .toList()

    @Test
    fun `setiap Font di Type_kt terbaca oleh test ini`() {
        // Tanpa ini, cara tulis baru (mis. FontWeight(700)) lolos tanpa diperiksa.
        assertEquals(Regex("""\bR\.font\.\w+""").findAll(source).count(), declared.size)
    }

    @Test
    fun `setiap bobot yang dideklarasikan ada di rentang wght filenya`() {
        val variable = declared.filter { it.resource.endsWith("_variable") }
        assertTrue("tidak ada font variable di Type.kt", variable.isNotEmpty())
        variable.forEach { (resource, weight) ->
            val axis = wghtAxis(resource)
            assertTrue(
                "$resource dipakai di bobot $weight, tapi filenya hanya ${axis.min}..${axis.max}. " +
                    "Longgarkan LIMITS di scripts/limit_fonts.py dan jalankan dari font asli.",
                weight.toFloat() in axis.min..axis.max,
            )
        }
    }

    @Test
    fun `bobot bawaan font variable tetap 400`() {
        // Bobot bawaan dipakai setiap kali font dimuat tanpa variation settings.
        declared.map { it.resource }.filter { it.endsWith("_variable") }.distinct().forEach {
            assertEquals(it, 400f, wghtAxis(it).default)
        }
    }

    /** Baca axis wght dari tabel `fvar` file TTF (big-endian, sesuai spesifikasi OpenType). */
    private fun wghtAxis(resource: String): Axis {
        val font = ByteBuffer.wrap(File(root, "res/font/$resource.ttf").readBytes())
        val tableCount = font.getShort(4).toInt()
        val record = (0 until tableCount).map { 12 + it * 16 }.first { font.tag(it) == "fvar" }
        val fvar = font.getInt(record + 8)
        val firstAxis = fvar + font.getShort(fvar + 4)
        val axisCount = font.getShort(fvar + 8).toInt()
        val axisSize = font.getShort(fvar + 10).toInt()
        val wght = (0 until axisCount).map { firstAxis + it * axisSize }.first { font.tag(it) == "wght" }
        return Axis(font.fixed(wght + 4), font.fixed(wght + 8), font.fixed(wght + 12))
    }

    private fun ByteBuffer.tag(offset: Int): String =
        String(ByteArray(4) { get(offset + it) }, Charsets.US_ASCII)

    /** Angka 16.16 (Fixed) milik OpenType. */
    private fun ByteBuffer.fixed(offset: Int): Float = getInt(offset) / 65536f
}
