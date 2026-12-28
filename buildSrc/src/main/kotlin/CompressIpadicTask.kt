import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZ
import org.tukaani.xz.XZOutputStream
import java.io.File
import java.util.zip.ZipFile

/**
 * Menulis ulang tiap `*.bin` kamus IPADIC di dalam jar kuromoji menjadi `.xz`.
 *
 * Deflate di APK menyusutkan kamusnya jadi 13,2 MB, LZMA2 jadi sekitar 8 MB.
 *
 * Tiap berkas dipecah jadi blok yang berdiri sendiri. Dekoder LZMA di ART
 * lambat dan satu berkas utuh hanya bisa dibaca satu thread; dengan blok,
 * semua core ikut bekerja. Hasilnya tetap `.xz` biasa yang bisa dibuka `xz -d`.
 *
 * Keluarannya deterministik: hanya bergantung pada isi jar dan versi xz.
 */
@CacheableTask
abstract class CompressIpadicTask : DefaultTask() {

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val dictionaryJar: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun compress() {
        val target = outputDir.get().asFile.resolve(RESOURCE_DIR)
        target.deleteRecursively()
        target.mkdirs()
        ZipFile(dictionaryJar.singleFile).use { jar ->
            val bins = jar.entries().toList().filter { it.name.endsWith(BIN_SUFFIX) }
            check(bins.isNotEmpty()) { "Tidak ada *$BIN_SUFFIX di ${jar.name}" }
            bins.parallelStream().forEach { entry ->
                val raw = jar.getInputStream(entry).use { it.readBytes() }
                writeXz(raw, target.resolve(entry.name.substringAfterLast('/') + XZ_SUFFIX))
            }
        }
    }

    private fun writeXz(raw: ByteArray, target: File) {
        // CRC32 dihitung native di Android; CRC64 bawaan xz dihitung di Java.
        XZOutputStream(target.outputStream().buffered(), optionsFor(raw.size), XZ.CHECK_CRC32).use { xz ->
            for (start in raw.indices step BLOCK_BYTES) {
                xz.write(raw, start, minOf(BLOCK_BYTES, raw.size - start))
                xz.endBlock()
            }
        }
    }

    /** Dekoder mengalokasikan sebesar kamus LZMA, jadi jangan lebih besar dari bloknya. */
    private fun optionsFor(size: Int) = LZMA2Options(PRESET).apply {
        setLcLp(LITERAL_CONTEXT_BITS, ALIGNMENT_BITS)
        pb = ALIGNMENT_BITS
        dictSize = size.coerceIn(LZMA2Options.DICT_SIZE_MIN, BLOCK_BYTES)
    }

    private companion object {
        /** Dibaca lagi oleh `XzResources` di src/full; ubah keduanya bersamaan. */
        const val RESOURCE_DIR = "kamus/ipadic"
        const val XZ_SUFFIX = ".xz"
        const val BIN_SUFFIX = ".bin"

        /** Preset 9 hanya 0,02% lebih kecil. */
        const val PRESET = 6

        /** Isi kamus adalah int 32-bit, jadi polanya berulang tiap 4 byte (2 bit). */
        const val ALIGNMENT_BITS = 2
        const val LITERAL_CONTEXT_BITS = 0

        /**
         * Diukur di emulator 6 core: sama cepat dengan 512 KB dan 2 MB. Satu blok
         * per berkas 0,25 MB lebih kecil, tapi memuatnya butuh 40 MB lebih banyak.
         */
        const val BLOCK_BYTES = 1 shl 20
    }
}
