package com.tglabs.spotivibe.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.tukaani.xz.SeekableInputStream
import org.tukaani.xz.SeekableXZInputStream
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.FileNotFoundException
import java.io.InputStream

/**
 * Pembaca kamus `.xz` yang ditulis `CompressIpadicTask` di buildSrc.
 *
 * Tiap berkas berisi blok yang berdiri sendiri, dan tiap blok jadi satu
 * coroutine di [decodeDispatcher]. Pemanggilnya jangan ikut di sana: antreannya
 * urut, jadi berkas yang sudah selesai dibuka akan menunggu blok semua berkas
 * lain sebelum isinya dipakai lalu dibuang.
 */
internal class XzResources(private val classLoader: ClassLoader) {

    /**
     * Seluruh isi [name] setelah dibuka. Melempar kalau berkasnya hilang,
     * terpotong, atau CRC-nya tidak cocok.
     *
     * Sengaja [ByteArrayInputStream], bukan dekoder xz langsung. Kuromoji mengisi
     * tiap buffer dengan satu `channel.read()`, yang berhenti begitu
     * `available()` bernilai 0. Dekoder xz melakukannya di tengah berkas, dan
     * kamusnya akan terpotong tanpa error.
     */
    suspend fun open(name: String): InputStream = coroutineScope {
        val packed = readPacked(name)
        val index = SeekableXZInputStream(ByteArraySource(packed))
        // Baru dialokasikan saat blok pertamanya dapat giliran, supaya berkas
        // yang masih antre tidak ikut menambah puncak memori.
        val raw = lazy { ByteArray(Math.toIntExact(index.length())) }
        val blocks = List(index.blockCount) { block ->
            launch(decodeDispatcher) { decodeBlock(packed, block, raw.value) }
        }
        blocks.forEach { it.join() }
        ByteArrayInputStream(raw.value)
    }

    private fun readPacked(name: String): ByteArray {
        val path = "$RESOURCE_DIR/$name$XZ_SUFFIX"
        val stream = classLoader.getResourceAsStream(path)
            ?: throw FileNotFoundException("Kamus tidak ada di APK: $path")
        return stream.use { it.readBytes() }
    }

    /** Membaca satu blok penuh, yang sekaligus memeriksa CRC-nya. */
    private fun decodeBlock(packed: ByteArray, block: Int, target: ByteArray) {
        val xz = SeekableXZInputStream(ByteArraySource(packed))
        var at = Math.toIntExact(xz.getBlockPos(block))
        val end = at + Math.toIntExact(xz.getBlockSize(block))
        xz.seekToBlock(block)
        while (at < end) {
            val read = xz.read(target, at, end - at)
            if (read < 0) throw EOFException("Blok $block berakhir di $at, seharusnya $end")
            at += read
        }
    }

    private companion object {
        const val MIN_DECODERS = 2
        const val MAX_DECODERS = 6

        /**
         * Membuka LZMA murni kerja CPU, jadi dibatasi jumlah core dan disisakan
         * untuk UI di perangkat ber-core banyak. Menumpang thread
         * [Dispatchers.IO], yang daemon dan bisa bertambah, supaya
         * [Dispatchers.Default] tidak ikut tersita.
         */
        val decodeDispatcher = Dispatchers.IO.limitedParallelism(
            Runtime.getRuntime().availableProcessors().coerceIn(MIN_DECODERS, MAX_DECODERS),
        )

        /** Ditulis `CompressIpadicTask`; ubah keduanya bersamaan. */
        const val RESOURCE_DIR = "kamus/ipadic"
        const val XZ_SUFFIX = ".xz"
    }
}

/** Sumber yang bisa lompat, dibutuhkan xz untuk membaca indeks bloknya. */
private class ByteArraySource(private val bytes: ByteArray) : SeekableInputStream() {
    private var at = 0

    override fun length(): Long = bytes.size.toLong()

    override fun position(): Long = at.toLong()

    override fun seek(position: Long) {
        at = Math.toIntExact(position)
    }

    override fun read(): Int =
        if (at < bytes.size) bytes[at++].toInt() and BYTE_MASK else END_OF_STREAM

    override fun read(target: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (at >= bytes.size) return END_OF_STREAM
        val count = minOf(length, bytes.size - at)
        bytes.copyInto(target, offset, at, at + count)
        at += count
        return count
    }

    private companion object {
        const val BYTE_MASK = 0xFF
        const val END_OF_STREAM = -1
    }
}
