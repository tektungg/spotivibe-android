package com.tglabs.spotivibe.data

import android.util.Log
import com.tglabs.spotivibe.domain.LyricsOverride
import com.tglabs.spotivibe.domain.LyricsOverrideStore
import com.tglabs.spotivibe.domain.LyricsResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * Pemegang override lirik. SATU peta di memori untuk pilihan sesi maupun
 * permanen; bedanya cuma apakah ikut ditulis ke disk.
 *
 * ```
 * overrides
 *    ├─ akses pertama : diisi dari store disk
 *    ├─ tanpa centang : memori saja, hilang saat proses mati
 *    └─ dengan centang: memori DAN disk
 * ```
 *
 * Satu lookup, satu konsep. Kalau pilihan sesi dan permanen jadi dua lapis
 * terpisah, keduanya harus dijaga tetap konsisten dan itu sumber bug yang tidak
 * perlu.
 *
 * Isi disk dimuat saat pertama dibutuhkan, bukan saat startup, supaya lookup
 * lirik pertama tidak bisa mendahuluinya.
 */
class LyricsOverrideRepository(
    private val store: LyricsOverrideStore,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {

    private val overrides = ConcurrentHashMap<String, LyricsResult>()

    /** Track mana yang override-nya ada di disk, bukan cuma sesi ini. */
    private val remembered = ConcurrentHashMap.newKeySet<String>()

    /**
     * Bertambah tiap kali isi override berubah. Dipakai UI untuk menyusun ulang
     * dirinya, karena ConcurrentHashMap sendiri tidak bisa diobservasi.
     */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    /** Menjaga pemuatan dan penulisan ke store supaya tidak saling menyalip. */
    private val storeMutex = Mutex()

    /** True hanya setelah pemuatan berhasil. Yang gagal dicoba lagi nanti. */
    @Volatile
    private var loaded = false

    /**
     * Muat yang permanen dari disk kalau belum. Panggil dengan [storeMutex]
     * terkunci.
     *
     * Kegagalan cukup dicatat. Pilihan yang sudah ada di memori dibiarkan,
     * karena lebih baru daripada isi disk.
     */
    private suspend fun restore() {
        if (loaded) return
        val saved = try {
            store.loadAll()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Gagal memuat override: ${e.message}")
            return
        }
        saved.forEach {
            overrides.putIfAbsent(it.trackId, it.result)
            remembered += it.trackId
        }
        loaded = true
        if (saved.isNotEmpty()) _revision.value++
        Log.d(TAG, "restore(): ${saved.size} override permanen dimuat")
    }

    /** Lirik pilihan user untuk [trackId]. Panggilan pertama menunggu isi disk dimuat. */
    suspend fun overrideFor(trackId: String): LyricsResult? {
        if (!loaded) storeMutex.withLock { restore() }
        return overrides[trackId]
    }

    /**
     * Apakah pilihan untuk [trackId] ada di disk. Tidak memicu pemuatan; amati
     * [revision] untuk tahu kapan jawabannya berubah.
     */
    fun isRemembered(trackId: String): Boolean = trackId in remembered

    /**
     * Terapkan lirik pilihan user.
     *
     * @param remember true berarti ikut ditulis ke disk dan bertahan setelah app
     *   ditutup. Kegagalan menulis TIDAK menjatuhkan penerapannya: pilihannya
     *   tetap berlaku di memori, dan itu jauh lebih baik daripada menolak
     *   perintah user gara-gara disk bermasalah.
     */
    suspend fun apply(
        trackId: String,
        result: LyricsResult,
        lrclibId: Long,
        remember: Boolean,
    ): Unit = storeMutex.withLock {
        restore()
        overrides[trackId] = result
        if (remember) {
            val ok = runCatching {
                store.save(
                    LyricsOverride(
                        trackId = trackId,
                        result = result,
                        lrclibId = lrclibId,
                        savedAtMs = nowMs(),
                    )
                )
            }.onFailure { Log.w(TAG, "Gagal menyimpan override $trackId: ${it.message}") }
                .isSuccess
            if (ok) remembered += trackId
        }
        _revision.value++
        Log.d(TAG, "Override diterapkan untuk $trackId (remember=$remember)")
    }

    /** Buang dari memori DAN disk sekaligus. */
    suspend fun forget(trackId: String): Unit = storeMutex.withLock {
        restore()
        overrides.remove(trackId)
        remembered -= trackId
        runCatching { store.delete(trackId) }
            .onFailure { Log.w(TAG, "Gagal menghapus override $trackId: ${it.message}") }
        _revision.value++
        Log.d(TAG, "Override dilupakan untuk $trackId")
    }

    companion object {
        private const val TAG = "LyricsOverrideRepo"
    }
}
