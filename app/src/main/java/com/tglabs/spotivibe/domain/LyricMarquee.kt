package com.tglabs.spotivibe.domain

/**
 * Gerak teks berjalan untuk baris yang lebih lebar dari tempatnya.
 *
 * Offset (seberapa jauh teks digeser ke kiri) adalah garis patah terhadap waktu
 * lirik, jadi seek dan pause tidak butuh penanganan khusus: posisinya selalu
 * bisa dihitung ulang dari waktu.
 *
 * - **Bertimer per kata**: tiap kata sudah terlihat penuh SAAT mulai dinyanyikan.
 *   Gesernya berjalan dari awal kata sebelumnya sampai awal kata ini. Tidak
 *   pernah mundur.
 * - **Bertimer per baris**: bergeser rata dari awal sampai [LINE_FINISH_SHARE]
 *   rentangnya, karena nyanyian biasanya selesai sebelum baris berikutnya.
 */

/** Ujung kanan satu kata dalam px dari awal baris, dan kapan kata itu mulai. */
data class MarqueeWord(val trailingPx: Float, val startMs: Long)

/** Satu sudut garis patah: di [timeMs] offset-nya [offsetPx]. */
data class MarqueeKnot(val timeMs: Long, val offsetPx: Float)

/** Lebar teks, lebar tempatnya, dan jarak aman di tepi kanan. */
data class MarqueeBox(val textPx: Float, val visiblePx: Float, val leadPx: Float) {
    val maxOffsetPx: Float get() = (textPx - visiblePx).coerceAtLeast(0f)
}

/** Porsi rentang baris yang dipakai untuk bergeser sampai ujung. Diukur di Tekno. */
private const val LINE_FINISH_SHARE = 0.75

/** Garis patah untuk baris yang dinyanyikan [startMs]..[endMs]. Kosong kalau teksnya muat. */
fun marqueeKnots(box: MarqueeBox, startMs: Long, endMs: Long, words: List<MarqueeWord>): List<MarqueeKnot> {
    if (box.maxOffsetPx <= 0f) return emptyList()
    if (words.isNotEmpty()) return wordKnots(box, words)
    val finish = startMs + ((endMs - startMs).coerceAtLeast(0L) * LINE_FINISH_SHARE).toLong()
    return listOf(MarqueeKnot(startMs, 0f), MarqueeKnot(finish, box.maxOffsetPx))
}

private fun wordKnots(box: MarqueeBox, words: List<MarqueeWord>): List<MarqueeKnot> {
    val knots = ArrayList<MarqueeKnot>(words.size * 2)
    var offset = 0f
    var clock = Long.MIN_VALUE
    words.forEachIndexed { i, word ->
        val from = maxOf(clock, words.getOrNull(i - 1)?.startMs ?: word.startMs)
        clock = maxOf(from, word.startMs)
        knots += MarqueeKnot(from, offset)
        val reveal = (word.trailingPx + box.leadPx - box.visiblePx).coerceIn(0f, box.maxOffsetPx)
        offset = maxOf(offset, reveal)
        knots += MarqueeKnot(clock, offset)
    }
    return knots
}

/** Offset di [ms]: 0 sebelum sudut pertama, nilai terakhir sesudah sudut terakhir. */
fun marqueeOffsetAt(knots: List<MarqueeKnot>, ms: Long): Float {
    val last = knots.indexOfLast { it.timeMs <= ms }
    if (last < 0) return 0f
    val from = knots[last]
    val to = knots.getOrNull(last + 1) ?: return from.offsetPx
    val progress = (ms - from.timeMs).toFloat() / (to.timeMs - from.timeMs)
    return from.offsetPx + (to.offsetPx - from.offsetPx) * progress
}

/**
 * Berapa ms lagi teks mulai bergerak: 0 kalau sedang bergerak, null kalau tidak
 * akan bergerak lagi. Dipakai supaya frame hanya diminta saat ada yang berubah.
 */
fun msUntilMarqueeMoves(knots: List<MarqueeKnot>, ms: Long): Long? {
    val now = marqueeOffsetAt(knots, ms)
    val next = knots.indices.firstOrNull { knots[it].timeMs > ms && knots[it].offsetPx != now } ?: return null
    return (knots[(next - 1).coerceAtLeast(0)].timeMs - ms).coerceAtLeast(0L)
}

/** Kapan baris ke-[index] selesai dinyanyikan; baris terakhir ditaksir dari panjang teksnya. */
fun lineSungEndMs(lines: List<SyncedLine>, index: Int): Long? {
    val line = lines.getOrNull(index) ?: return null
    return sungEndMs(line, lines.getOrNull(index + 1)?.timeMs ?: (line.timeMs + LAST_LINE_SPAN_MS))
}

private const val LAST_LINE_SPAN_MS = 12_000L

/**
 * Posisi akhir tiap kata di dalam [SyncedLine.text] (eksklusif, tanpa spasi
 * penutup) beserta waktu mulainya. Kosong kalau kata-katanya tidak menyusun
 * teks itu persis: geser rata per baris lebih baik daripada geser yang salah.
 */
fun wordEndOffsets(line: SyncedLine): List<Pair<Int, Long>> {
    val joined = line.words.joinToString("") { it.text }
    if (line.words.isEmpty() || joined.trim() != line.text) return emptyList()
    var cursor = -(joined.length - joined.trimStart().length)
    return line.words.map { word ->
        val end = cursor + word.text.trimEnd().length
        cursor += word.text.length
        end.coerceIn(0, line.text.length) to word.timeMs
    }
}
