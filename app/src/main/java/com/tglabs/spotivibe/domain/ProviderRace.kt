package com.tglabs.spotivibe.domain

import kotlin.math.abs

/**
 * Perlombaan beberapa sumber lirik untuk satu lagu.
 *
 * LRCLIB hanya punya LRC: per baris, kadang per kata tanpa waktu akhir. Sumber
 * komunitas lain (AMLL, lrc.red, LRCMux) sering punya timing per suku kata,
 * vokal latar, dan duet untuk lagu yang sama. Semua sumber ditanya bersamaan,
 * lalu dua aturan menentukan pemenangnya: jawaban yang cocok lewat ID lagu menang
 * atas yang cocok lewat judul, lalu timing paling halus menang. Peringkat tetap
 * hanya memecah seri.
 *
 * Semua aturan di sini murni supaya bisa diuji tanpa jaringan.
 */

/**
 * Satu sumber lirik. [rank] makin kecil makin dipercaya saat timing-nya setara.
 *
 * AMLL paling atas karena untuk lagu Spotify dicocokkan lewat ID Spotify yang
 * pasti; lagu dari player lain dicocokkan lewat judul dan artis, sama seperti
 * lrc.red dan LRCMux, dan durasinya tetap dinilai di sini. LRCLIB
 * paling bawah tapi tetap jadi jaring terakhir, dan satu-satunya yang jawaban
 * "tidak ada"-nya dipercaya untuk cache negatif.
 */
enum class ProviderId(val rank: Int) {
    Amll(10),
    LrcRed(20),
    LrcMux(30),
    Lrclib(100),
}

/** Sumber yang bisa mencocokkan lagu lewat ID-nya, bukan lewat judul. */
private val ProviderId.isIdKeyed: Boolean get() = this == ProviderId.Amll

/** Hasil satu sumber. */
sealed interface ProviderProbe {
    /**
     * [probe] mencatat siapa yang menyediakan lirik untuk statistik; untuk
     * LRCLIB juga endpoint mana (`/get` atau `/search`).
     */
    data class Content(
        val result: LyricsResult,
        val durationSec: Double?,
        val probe: ProbeSource,
        /** Dicocokkan lewat ID Spotify, jadi pasti rekaman ini dan bukan versi lain. */
        val exactTrack: Boolean = false,
    ) : ProviderProbe

    /** Sumber menjawab dengan sukses: lagu ini tidak ada di sana. */
    data object Absent : ProviderProbe

    /**
     * Sumber terjangkau tapi BELUM punya jawaban. 404 dari LRCMux artinya ini:
     * ia agregator yang baru mencari ke hulunya setelah ditanya, jadi lagu yang
     * sama bisa ketemu beberapa menit kemudian. Bukan [Absent] (tidak boleh
     * dianggap pasti) dan bukan [Failed] (sumbernya sehat, tidak perlu dijeda).
     */
    data object Unconfirmed : ProviderProbe

    /** Tidak terjangkau atau error sementara. [retryAfterMs] dari header server. */
    data class Failed(val reason: String, val retryAfterMs: Long? = null) : ProviderProbe
}

data class ProviderAnswer(
    val id: ProviderId,
    val probe: ProviderProbe,
    /** Lama menunggu jawabannya, untuk log. */
    val elapsedMs: Long? = null,
)

/** Kehalusan timing, makin kecil makin baik. */
enum class TimingTier { Word, Line, Plain }

fun timingTier(result: LyricsResult): TimingTier {
    val synced = result.synced
    return when {
        synced.isNullOrEmpty() -> TimingTier.Plain
        synced.any { it.words.isNotEmpty() } -> TimingTier.Word
        else -> TimingTier.Line
    }
}

private fun ProviderProbe.Content.withinTolerance(targetSec: Double?): Boolean {
    // ID-nya sudah pasti; `dur` di TTML kadang waktu baris terakhir, bukan lagu.
    if (exactTrack) return true
    val target = targetSec?.takeIf { it > 0.0 } ?: return true
    // Sumber yang tidak melaporkan durasi dipercaya: judul dan artisnya sudah
    // dicocokkan oleh sumbernya sendiri.
    val duration = durationSec ?: return true
    return abs(duration - target) <= SYNC_DURATION_TOLERANCE_SEC
}

/**
 * Lagu yang persis DAN minimal per baris. Teks polos tidak dapat keistimewaan
 * ini: lirik tanpa waktu dari lagu yang benar masih kalah berguna daripada lirik
 * bertimer yang judul, artis, dan durasinya cocok.
 */
private val ProviderProbe.Content.isExactAndTimed: Boolean
    get() = exactTrack && timingTier(result) != TimingTier.Plain

/**
 * Jawaban berisi terbaik, atau null kalau belum ada satu pun.
 *
 * Kunci urutan: lagu yang persis ([isExactAndTimed]), dalam toleransi durasi
 * (versi lain lagunya punya timing yang meleset), kehalusan timing, lalu
 * peringkat sumber.
 */
fun pickProviderWinner(answers: List<ProviderAnswer>, targetSec: Double?): ProviderAnswer? =
    answers
        .filter { (it.probe as? ProviderProbe.Content)?.result?.hasContent == true }
        .sortedWith(
            compareBy(
                { !(it.probe as ProviderProbe.Content).isExactAndTimed },
                { if ((it.probe as ProviderProbe.Content).withinTolerance(targetSec)) 0 else 1 },
                { timingTier((it.probe as ProviderProbe.Content).result).ordinal },
                { it.id.rank },
            ),
        )
        .firstOrNull()

/**
 * Perlombaan boleh berhenti sekarang: semua sudah menjawab, atau tidak ada
 * sumber yang masih berjalan yang bisa mengalahkan pemenang sementara.
 *
 * - Pemenang cocok lewat ID lagu: hanya sumber ber-ID lain yang bisa menyaingi,
 *   jadi per baris pun sudah cukup untuk berhenti.
 * - Pemenang cocok lewat judul: harus per kata dalam toleransi, dan tidak ada
 *   sumber berperingkat lebih tinggi yang masih berjalan. Sumber ber-ID ada di
 *   peringkat teratas, jadi ia ikut ditunggu oleh aturan ini.
 */
fun isRaceSettled(answers: List<ProviderAnswer>, pending: Set<ProviderId>, targetSec: Double?): Boolean {
    if (pending.isEmpty()) return true
    val winner = pickProviderWinner(answers, targetSec) ?: return false
    val content = winner.probe as ProviderProbe.Content
    if (content.isExactAndTimed) return pending.none { it.isIdKeyed }
    if (!content.withinTolerance(targetSec) || timingTier(content.result) != TimingTier.Word) return false
    return pending.none { it.rank < winner.id.rank }
}

/**
 * Satu keputusan dari semua jawaban yang terkumpul.
 *
 * - Ada konten: pemenang [pickProviderWinner].
 * - Tidak ada konten, LRCLIB menjawab "tidak ada": [LyricsLookup.NotFound],
 *   boleh di-cache negatif. Kegagalan sumber komunitas TIDAK membatalkan ini:
 *   mereka sering tidak terjangkau, dan menganggap itu "belum tahu" berarti
 *   lagu tanpa lirik ditanyakan ulang setiap kali diputar. Yang berubah hanya
 *   masa berlakunya: `confirmed` false kalau ada sumber yang gagal, dijeda
 *   ([skipped]), atau belum punya jawaban, dan cache-nya jauh lebih pendek.
 * - Tanpa LRCLIB di perlombaan, NotFound hanya kalau semuanya Absent.
 * - Selebihnya [LyricsLookup.Unavailable], tidak di-cache.
 */
fun combineProviderAnswers(
    answers: List<ProviderAnswer>,
    targetSec: Double?,
    skipped: Collection<ProviderId> = emptyList(),
): LyricsLookup {
    pickProviderWinner(answers, targetSec)?.let { winner ->
        val content = winner.probe as ProviderProbe.Content
        return LyricsLookup.Found(content.result, content.probe)
    }
    val lrclib = answers.firstOrNull { it.id == ProviderId.Lrclib }?.probe
    val allAbsent = answers.isNotEmpty() && answers.all { it.probe is ProviderProbe.Absent }
    if (allAbsent || lrclib is ProviderProbe.Absent) {
        return LyricsLookup.NotFound(confirmed = allAbsent && skipped.isEmpty())
    }
    val reason = (lrclib as? ProviderProbe.Failed)?.reason
        ?: answers.firstNotNullOfOrNull { (it.probe as? ProviderProbe.Failed)?.reason }
        ?: "no_answer"
    return LyricsLookup.Unavailable(reason)
}

/** Kenapa sebuah jawaban menang, untuk log dan debug report. */
enum class WinReason(val label: String) {
    ExactTrack("exact track"),
    BestTiming("best timing, then source order"),
    OtherVersion("no version of this length"),
}

fun winReason(winner: ProviderAnswer, targetSec: Double?): WinReason {
    val content = winner.probe as ProviderProbe.Content
    return when {
        content.isExactAndTimed -> WinReason.ExactTrack
        content.withinTolerance(targetSec) -> WinReason.BestTiming
        else -> WinReason.OtherVersion
    }
}
