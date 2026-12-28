package com.tglabs.spotivibe.domain

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

/**
 * State machine posisi lirik. Memegang baseline playback, offset user, daftar
 * baris, dan status layar, lalu menjawab dua pertanyaan: baris mana yang aktif
 * sekarang, dan kapan jawabannya berubah lagi.
 *
 * Diekstrak keluar dari `PlaybackController` supaya perilakunya bisa diuji.
 * Controller-nya sendiri terikat ke MediaSession, DataStore, dan Context, jadi
 * kalau logika ini tinggal di sana, yang bisa diuji cuma fungsi-fungsi murni
 * lepasannya, bukan hal yang sebenarnya penting: bahwa mengubah offset benar-
 * benar menggeser baris yang dipakai notification dan overlay.
 *
 * Jam di-inject lewat [nowMs] supaya test bisa memajukan waktu tanpa menunggu.
 *
 * Setiap masukan (`on...`) memberi sinyal ke [awaitInput], jadi [runLineTicker]
 * tidak mungkin melewatkan perubahan karena pemanggilnya lupa membangunkan.
 *
 * TIDAK thread-safe. Dipakai hanya dari scope tunggal `PlaybackController`
 * (Main.immediate), dan hasilnya dipublikasikan lewat StateFlow.
 */
class LyricsSyncEngine(
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private var baselineProgressMs: Long = 0L
    private var baselineTimestampMs: Long = 0L
    private var paused: Boolean = true
    private var offsetMs: Int = 0
    private var lines: List<SyncedLine> = emptyList()

    /** Conflated: sinyal yang datang saat ticker sibuk disimpan satu, dan satu sudah cukup. */
    private val inputChanged = Channel<Unit>(Channel.CONFLATED)

    /** Layar mati berarti tidak ada yang melihat lirik, jadi tidak ada yang perlu dijadwalkan. */
    var isScreenOn: Boolean = true
        private set

    val isPaused: Boolean get() = paused
    val hasLines: Boolean get() = lines.isNotEmpty()

    /**
     * Snapshot dari player. [capturedAtMs] adalah wall clock saat snapshot
     * diambil di callback, bukan saat fungsi ini dipanggil, supaya
     * extrapolasi tetap akurat walau collector telat sedikit.
     */
    fun onPlayerState(progressMs: Long, capturedAtMs: Long, isPaused: Boolean) {
        baselineProgressMs = progressMs
        baselineTimestampMs = capturedAtMs
        paused = isPaused
        inputChanged.trySend(Unit)
    }

    fun onLyrics(newLines: List<SyncedLine>?) {
        lines = newLines ?: emptyList()
        inputChanged.trySend(Unit)
    }

    fun onOffset(ms: Int) {
        offsetMs = ms
        inputChanged.trySend(Unit)
    }

    fun onScreen(isOn: Boolean) {
        isScreenOn = isOn
        inputChanged.trySend(Unit)
    }

    /** Posisi playback sebenarnya, hasil extrapolasi dari baseline. */
    fun rawPositionMs(): Long =
        if (paused) baselineProgressMs
        else baselineProgressMs + (nowMs() - baselineTimestampMs)

    /** Posisi untuk mencocokkan lirik, sudah termasuk koreksi offset user. */
    fun lyricsPositionMs(): Long = lyricsProgressMs(rawPositionMs(), offsetMs)

    /** Baris aktif, atau -1 kalau belum ada lirik atau masih di intro. */
    fun activeIndex(): Int = findActiveLineIndex(lines, lyricsPositionMs())

    /** Baris untuk permukaan satu baris: seperti [activeIndex], tapi baris berikutnya boleh tampil lebih dulu. */
    fun displayIndex(): Int = displayLineIndex(lines, lyricsPositionMs())

    /**
     * Berapa lama boleh tidur sebelum perlu mengevaluasi ulang. Null berarti
     * hanya masukan baru yang bisa mengubah tampilan: layar mati, pause, tanpa
     * lirik synced, atau sudah di baris terakhir.
     */
    fun nextDelayMs(): Long? {
        if (!isScreenOn) return null
        return nextTickDelayMs(
            nextLineTimeMs = nextDisplayChangeMs(lines, lyricsPositionMs()),
            lyricsNowMs = rawPositionMs() + offsetMs,
            isPaused = paused,
        )
    }

    /**
     * Tidur sampai masukan berikutnya, paling lama [timeoutMs]; null berarti
     * tanpa batas waktu dan tanpa timer. Masukan yang datang sebelum fungsi ini
     * dipanggil tetap membangunkannya.
     *
     * Beberapa masukan sekaligus membangunkan sekali saja. Membuang sinyal
     * sisanya aman, begitu juga sinyal yang tiba bersamaan dengan habisnya
     * waktu: keadaan selalu diubah sebelum sinyalnya dikirim, dan pemanggil
     * membaca keadaan terbaru setelah fungsi ini kembali.
     */
    suspend fun awaitInput(timeoutMs: Long?) {
        if (timeoutMs == null) inputChanged.receive()
        else withTimeoutOrNull(timeoutMs) { inputChanged.receive() }
        inputChanged.tryReceive()
    }
}
