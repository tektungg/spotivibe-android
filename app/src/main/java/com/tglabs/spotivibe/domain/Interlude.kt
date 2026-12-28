package com.tglabs.spotivibe.domain

import androidx.compose.runtime.Immutable

/**
 * Titik-titik saat jeda instrumental.
 *
 * File LRC menandai jeda dengan baris kosong bertimestamp. Dulu baris itu
 * tampil sebagai "♪" yang diam, jadi saat intro atau interlude panjang layar
 * tidak memberi tanda kapan lirik berikutnya mulai. Sekarang tiga titik menyala
 * bergantian selama jeda, lalu menyusut tepat sebelum baris berikutnya,
 * sehingga user bisa menebak kapan harus mulai bernyanyi lagi.
 *
 * Semua fungsi di sini murni supaya urutan dan waktunya bisa diuji di JVM.
 */

/**
 * Jeda terpendek yang diberi titik beranimasi. Di bawah tiga detik, tiga titik
 * yang menyala bergantian terlalu cepat untuk terbaca dan malah terlihat
 * seperti kedipan.
 */
const val INTERLUDE_MIN_GAP_MS = 3_000L

const val INTERLUDE_DOT_COUNT = 3

/** Waktu di akhir jeda yang tidak dibagi ke titik: titik terakhir sudah penuh lebih dulu. */
private const val DOTS_TAIL_MS = 550L

/** Durasi titik-titik menyusut sebelum baris berikutnya mulai. */
private const val DOTS_COLLAPSE_MS = 500L

/** Satu keadaan tampilan titik-titik. */
@Immutable
data class InterludeFrame(
    /** Tingkat nyala tiap titik, 0 (redup) sampai 1 (penuh), kiri ke kanan. */
    val dotLevels: List<Float>,
    /** Skala ketiganya: 1 normal, menuju 0 saat jeda hampir habis. */
    val scale: Float,
) {
    companion object {
        /** Titik diam: tidak sedang jeda, atau jedanya terlalu pendek untuk dianimasikan. */
        val Idle = InterludeFrame(List(INTERLUDE_DOT_COUNT) { 0f }, 1f)
    }
}

/**
 * Keadaan titik-titik [elapsedMs] setelah jeda sepanjang [gapMs] dimulai.
 *
 * Tiap titik mendapat jatah `(gap − 550) / 3` ms dan menyala dari kiri ke
 * kanan, jadi titik ketiga penuh 550 ms sebelum jeda habis. Lima ratus ms
 * terakhir dipakai untuk menyusut, sebagai aba-aba bahwa baris berikutnya
 * segera mulai.
 */
fun interludeFrame(elapsedMs: Long, gapMs: Long): InterludeFrame {
    if (gapMs < INTERLUDE_MIN_GAP_MS) return InterludeFrame.Idle
    val elapsed = elapsedMs.coerceIn(0L, gapMs)
    val perDot = (gapMs - DOTS_TAIL_MS) / INTERLUDE_DOT_COUNT
    val levels = List(INTERLUDE_DOT_COUNT) { i ->
        ((elapsed - i * perDot).toFloat() / perDot).coerceIn(0f, 1f)
    }
    val remaining = gapMs - elapsed
    val scale = if (remaining >= DOTS_COLLAPSE_MS) 1f else remaining.toFloat() / DOTS_COLLAPSE_MS
    return InterludeFrame(levels, scale)
}

/** Baris kosong adalah penanda jeda, bukan lirik. */
val SyncedLine.isInterlude: Boolean get() = text.isBlank()

/**
 * Panjang jeda yang dimulai baris ke-[index], atau null kalau baris itu bukan
 * penanda jeda, tidak punya baris sesudahnya, atau jedanya terlalu pendek.
 */
fun interludeGapMs(lines: List<SyncedLine>, index: Int): Long? {
    val line = lines.getOrNull(index) ?: return null
    if (!line.isInterlude) return null
    val next = lines.getOrNull(index + 1) ?: return null
    return (next.timeMs - line.timeMs).takeIf { it >= INTERLUDE_MIN_GAP_MS }
}

/**
 * Panjang intro sebelum baris pertama, atau null kalau terlalu pendek.
 *
 * Intro tidak punya baris penanda di kebanyakan file LRC: baris pertama
 * langsung berisi lirik di detik ke-15. Tanpa ini, intro panjang adalah layar
 * diam yang paling lama.
 */
fun introGapMs(lines: List<SyncedLine>): Long? {
    val first = lines.firstOrNull() ?: return null
    if (first.isInterlude) return null
    return first.timeMs.takeIf { it >= INTERLUDE_MIN_GAP_MS }
}

/** Rentang baris (awal ke awal berikutnya) di atas ini tidak mungkin dinyanyikan penuh. */
private const val LONG_SPAN_MS = 8_000L

/** Taksiran lama menyanyikan satu huruf, dipakai hanya untuk baris berentang panjang. */
private const val SUNG_MS_PER_CHAR = 350L
private const val SUNG_MIN_MS = 4_000L
private const val SUNG_MAX_MS = 12_000L

/** Kata terakhir tanpa waktu akhir (enhanced LRC) dianggap selesai paling lama sekian. */
private const val OPEN_WORD_MAX_MS = 2_000L

/**
 * Kapan [line] selesai dinyanyikan, paling lambat [nextStartMs].
 *
 * Berurutan: kata utama terakhir, lalu waktu akhir baris dari sumber, lalu
 * taksiran dari panjang teks. Kata didahulukan karena sebagian TTML menulis
 * `end` baris sampai awal baris berikutnya, jadi jedanya tidak terlihat.
 * Taksiran hanya untuk rentang di atas [LONG_SPAN_MS]; di bawah itu barisnya
 * dianggap dinyanyikan sampai baris berikutnya.
 */
fun sungEndMs(line: SyncedLine, nextStartMs: Long): Long {
    val lastWord = line.words.lastOrNull()
    val end = when {
        lastWord != null -> lastWord.endMs ?: (lastWord.timeMs + OPEN_WORD_MAX_MS)
        line.endMs != null -> line.endMs
        nextStartMs - line.timeMs > LONG_SPAN_MS -> line.timeMs + estimatedSungMs(line.text)
        else -> nextStartMs
    }
    return end.coerceIn(line.timeMs, maxOf(line.timeMs, nextStartMs))
}

private fun estimatedSungMs(text: String): Long =
    (text.count { !it.isWhitespace() } * SUNG_MS_PER_CHAR).coerceIn(SUNG_MIN_MS, SUNG_MAX_MS)

/**
 * Sisipkan baris kosong di setiap jeda >= [INTERLUDE_MIN_GAP_MS] antara AKHIR
 * satu baris ([sungEndMs]) dan awal baris berikutnya.
 *
 * LRC kadang menandai jeda dengan baris kosong, kadang tidak; TTML dan JSON per
 * kata tidak pernah. Mengubah jeda jadi baris kosong membuat satu jalur
 * tampilan ([interludeGapMs]) berlaku untuk semua sumber, termasuk notification
 * yang tidak tahu apa-apa soal waktu akhir.
 *
 * Penanda bawaan sumber yang datang terlambat (baris selesai jauh sebelum baris
 * kosongnya) dilebur dengan penanda sisipan, jadi tidak pernah ada dua jeda
 * berurutan. Id ditetapkan ulang sesuai posisi. Idempoten, jadi aman dipanggil
 * lagi saat memuat lirik dari cache.
 */
fun insertInterludeMarkers(lines: List<SyncedLine>): List<SyncedLine> {
    val out = ArrayList<SyncedLine>(lines.size)
    lines.forEachIndexed { i, line ->
        if (line.isInterlude) {
            if (out.lastOrNull()?.isInterlude != true) out += line
            return@forEachIndexed
        }
        out += line
        val restEnd = lines.subList(i + 1, lines.size).firstOrNull { !it.isInterlude }?.timeMs ?: return@forEachIndexed
        val end = sungEndMs(line, restEnd)
        val markerStart = lines[i + 1].takeIf { it.isInterlude }?.timeMs ?: restEnd
        if (restEnd - end >= INTERLUDE_MIN_GAP_MS && end < markerStart) {
            out += SyncedLine(id = 0, timeMs = end, text = "")
        }
    }
    return out.withPositionalIds()
}
