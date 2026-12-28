package com.tglabs.spotivibe.data

import android.content.Context
import android.util.Log
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.tglabs.spotivibe.domain.LyricRejectionSource
import com.tglabs.spotivibe.domain.LyricRejections
import com.tglabs.spotivibe.domain.RejectedSong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Penolakan lirik ("Wrong lyrics?") di satu berkas JSON.
 *
 * Di `filesDir`, sama seperti override: ini keputusan user, bukan cache. Dimuat
 * malas di pembacaan pertama, bukan saat startup, supaya lookup pertama setelah
 * app dibuka tidak bisa mendahului pemuatannya dan menampilkan lagi lirik yang
 * sudah ditolak. Berkas rusak dianggap kosong: akibat terburuknya user perlu
 * menolak sekali lagi.
 */
class LyricRejectionRepository(private val file: File) : LyricRejectionSource {

    constructor(context: Context) : this(File(context.filesDir, FILE_NAME))

    private val adapter = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
        .adapter(StoredRejections::class.java)

    private var loaded: LyricRejections? = null

    @Synchronized
    private fun current(): LyricRejections = loaded ?: read().also { loaded = it }

    /** Dipanggil dari `Dispatchers.IO` oleh [LyricsRepository]. */
    override fun idsFor(trackId: String): Set<String> = current().idsFor(trackId)

    suspend fun reject(trackId: String, answerId: String) = update { it.add(trackId, answerId) }

    suspend fun clear(trackId: String) = update { it.clear(trackId) }

    private suspend fun update(change: (LyricRejections) -> LyricRejections) = withContext(Dispatchers.IO) {
        synchronized(this@LyricRejectionRepository) {
            val before = current()
            val after = change(before)
            if (after != before) {
                loaded = after
                write(after)
            }
        }
    }

    private fun read(): LyricRejections = try {
        if (!file.isFile) LyricRejections() else adapter.fromJson(file.readText())?.toDomain() ?: LyricRejections()
    } catch (t: Throwable) {
        Log.w(TAG, "Penolakan lirik tidak terbaca, mulai dari kosong: ${t.message}")
        LyricRejections()
    }

    /** Lewat berkas sementara, supaya proses yang mati di tengah tidak merusak isinya. */
    private fun write(rejections: LyricRejections) {
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.path + ".tmp")
            temp.writeText(adapter.toJson(StoredRejections(rejections.songs.map { StoredSong(it.trackId, it.ids) })))
            check(temp.renameTo(file)) { "rename gagal" }
        }.onFailure { Log.w(TAG, "Gagal menyimpan penolakan lirik: ${it.message}") }
    }

    @JsonClass(generateAdapter = false)
    internal data class StoredRejections(val songs: List<StoredSong>) {
        fun toDomain() = LyricRejections(songs.map { RejectedSong(it.trackId, it.ids) })
    }

    @JsonClass(generateAdapter = false)
    internal data class StoredSong(val trackId: String, val ids: List<String>)

    private companion object {
        const val TAG = "LyricRejections"
        const val FILE_NAME = "lyric-rejections.json"
    }
}
