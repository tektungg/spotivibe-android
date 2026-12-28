package com.tglabs.spotivibe.data

import android.util.Log
import com.tglabs.spotivibe.domain.RomanLine
import com.tglabs.spotivibe.domain.Script
import com.tglabs.spotivibe.domain.SyncedLine
import com.tglabs.spotivibe.domain.detectDocumentScript
import com.tglabs.spotivibe.domain.detectScript
import com.tglabs.spotivibe.domain.latinPunctuation
import com.tglabs.spotivibe.domain.shownRomanization
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import net.sourceforge.pinyin4j.PinyinHelper
import net.sourceforge.pinyin4j.format.HanyuPinyinCaseType
import net.sourceforge.pinyin4j.format.HanyuPinyinOutputFormat
import net.sourceforge.pinyin4j.format.HanyuPinyinToneType
import net.sourceforge.pinyin4j.format.HanyuPinyinVCharType

/**
 * Romanization service untuk lirik non-Latin: JA (Hepburn), KO (Revised
 * Romanization), ZH (Hanyu Pinyin dengan tone mark).
 *
 * Semua heavy engine (kuromoji tokenizer, pinyin formatter, kana table)
 * di-lazy init — bayar cost hanya kalau benar-benar dipanggil. Kuromoji paling
 * mahal: kamusnya 33 MB di heap, jadi dilepas lagi setelah lama menganggur dan
 * dimuat ulang saat ada baris Jepang yang belum ada di cache.
 *
 * Thread-safe untuk dipanggil concurrent dari multiple coroutine — semua
 * heavy work otomatis di-shift ke [Dispatchers.IO]. Lazy init via Kotlin
 * `by lazy` default-nya synchronized.
 *
 * Limitations:
 * - JA: bacaan dari kamus, jadi kanji yang sengaja dibaca lain oleh penyanyi
 *   tetap keluar dengan bacaan umumnya. Romanisasi bawaan TTML menutup ini.
 * - KO: simplified Revised Romanization tanpa liaison rules antar-syllable
 *   (mis. 한국어 → "hangugeo" yang benar vs "hangukeo" yang kita produce).
 *   Tetap readable untuk K-pop lyrics.
 * - ZH: per-char lookup via pinyin4j. Heteronym (多音字) ambil reading pertama
 *   — kadang salah untuk konteks tertentu, tapi cukup untuk sing-along.
 */
class RomanizationService {

    // ---- Cache ------------------------------------------------------------------
    //
    // Romanisasi itu deterministik: teks yang sama dengan script yang sama selalu
    // menghasilkan keluaran yang sama. Sebelumnya tidak ada cache sama sekali,
    // jadi kuromoji dijalankan ulang setiap kali user mematikan lalu menyalakan
    // toggle romanisasi, dan setiap kali lagu yang sama diputar lagi, bahkan
    // saat liriknya sendiri datang dari disk cache.
    //
    // Key-nya (teks, script), BUKAN teks saja. Teks yang sama beda hasilnya
    // tergantung script: 運命 jadi "unmei" sebagai JA, "yun ming" sebagai ZH.
    //
    // Hasil null (baris kosong, baris Latin, atau gagal) SENGAJA tidak di-cache.
    // Ketiganya murah dideteksi ulang, dan tidak menyimpannya menghilangkan
    // ambiguitas antara "miss" dan "pernah dihitung, hasilnya null".

    private data class CacheKey(val text: String, val script: Script)

    private val cache = object : LinkedHashMap<CacheKey, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<CacheKey, String>?): Boolean =
            size > CACHE_MAX
    }

    @Volatile private var hits = 0L
    @Volatile private var misses = 0L

    // Ukuran batch terakhir. Dicatat terpisah dari hits/misses karena hits dan
    // misses bergantung penjadwalan coroutine: tanpa dedup, baris kembar yang
    // dilempar bersamaan bisa kebetulan saling menunggu dan menghasilkan hit.
    // Dua angka ini menggambarkan dedup secara langsung dan deterministik.
    @Volatile private var lastBatchTotal = 0
    @Volatile private var lastBatchDistinct = 0

    /** Angka untuk melihat cache-nya benar-benar bekerja. Dipakai log dan test. */
    data class Stats(
        val hits: Long,
        val misses: Long,
        val size: Int,
        /** Jumlah baris di panggilan [romanizeLines] terakhir. */
        val lastBatchTotal: Int,
        /** Berapa di antaranya yang benar-benar dikirim ke mesin romanisasi. */
        val lastBatchDistinct: Int,
    )

    fun stats(): Stats = synchronized(cache) {
        Stats(hits, misses, cache.size, lastBatchTotal, lastBatchDistinct)
    }

    fun clearCache() = synchronized(cache) {
        cache.clear()
        hits = 0
        misses = 0
        lastBatchTotal = 0
        lastBatchDistinct = 0
    }

    private fun cacheGet(key: CacheKey): String? = synchronized(cache) {
        val v = cache[key]
        if (v != null) hits++ else misses++
        v
    }

    private fun cachePut(key: CacheKey, value: String) = synchronized(cache) {
        cache[key] = value
    }

    // ---- JA (kuromoji + Hepburn) -------------------------------------------------

    /**
     * null di varian `lite`, yang tidak membawa kamus Jepang.
     *
     * Sengaja tidak ada implementasi kosong sebagai gantinya. Dengan null,
     * lapisan di atasnya tahu Jepang tidak didukung dan tidak menawarkan
     * tombol romanisasi untuk lagu berbahasa Jepang; implementasi kosong akan
     * membuat tombolnya ada tapi tidak melakukan apa pun.
     */
    private val japanese: JapaneseTokenizer? by lazy { createJapaneseTokenizer() }

    // ---- ZH (pinyin4j) -----------------------------------------------------------

    private val pinyinFormat: HanyuPinyinOutputFormat by lazy {
        HanyuPinyinOutputFormat().apply {
            caseType = HanyuPinyinCaseType.LOWERCASE
            toneType = HanyuPinyinToneType.WITH_TONE_MARK
            vCharType = HanyuPinyinVCharType.WITH_U_UNICODE
        }
    }

    /**
     * Romanize satu baris memakai [script] yang sudah ditentukan untuk seluruh
     * lagu. Returns null kalau text kosong, barisnya murni Latin, atau ada
     * exception.
     *
     * [script] WAJIB datang dari [detectDocumentScript], bukan dari
     * `detectScript(text)` per baris. Baris Jepang yang isinya kanji saja akan
     * dinilai Mandarin kalau diputuskan per baris, dan keluar sebagai pinyin di
     * tengah lagu yang selebihnya romaji.
     *
     * Aman dipanggil dari main thread — internal sudah `withContext(IO)`.
     * Baris Jepang pertama menunggu kamusnya dimuat, bisa 1 detik lebih.
     */
    suspend fun romanize(text: String, script: Script): String? = withContext(Dispatchers.IO) {
        if (text.isBlank()) return@withContext null
        // Baris yang murni Latin tidak perlu diromanisasi, apa pun script lagunya.
        if (detectScript(text) == Script.LATIN) return@withContext null

        val key = CacheKey(text, script)
        cacheGet(key)?.let { return@withContext it }

        val result = try {
            when (script) {
                Script.JA -> romanizeJapanese(text)?.takeIf { it.isNotBlank() }
                Script.KO -> romanizeKorean(text).takeIf { it.isNotBlank() }
                Script.ZH -> romanizeChinese(text).takeIf { it.isNotBlank() }
                Script.LATIN -> null
            }?.let { shownRomanization(it, text) }
        } catch (e: CancellationException) {
            // Lagu diganti selagi kamus dimuat. Bukan kegagalan.
            throw e
        } catch (t: Throwable) {
            Log.w(TAG, "romanize() failed (${text.length} chars): ${t.message}", t)
            null
        }
        if (result != null) cachePut(key, result)
        result
    }

    /**
     * Batch romanize satu lagu. Script ditentukan SEKALI dari seluruh baris,
     * lalu dipakai konsisten untuk semuanya, supaya satu lagu tidak pernah
     * bercampur romaji dan pinyin.
     *
     * Baris kembar dihitung SEKALI. Reff yang berulang tiga kali dulu
     * memromanisasi teks yang sama tiga kali, dan karena semuanya dilempar ke
     * `async` bersamaan, cache pun tidak menolong: ketiganya miss sebelum ada
     * yang sempat menulis hasilnya. Dedup di depan menutup itu.
     *
     * Hasil list size sama persis dengan input (1:1 mapping, null untuk yang
     * gagal / Latin / blank).
     */
    suspend fun romanizeLines(texts: List<String>): List<String?> = coroutineScope {
        val script = detectDocumentScript(texts)
        if (script == Script.LATIN) return@coroutineScope texts.map { null }

        val before = stats()
        val unik = texts.distinct()
        lastBatchTotal = texts.size
        lastBatchDistinct = unik.size
        val hasil = unik.map { line ->
            async(Dispatchers.IO) { romanize(line, script) }
        }.awaitAll()
        val perTeks = unik.zip(hasil).toMap()

        val after = stats()
        Log.d(
            TAG,
            "Romaji $script: ${texts.size} baris, ${unik.size} unik, " +
                "${after.hits - before.hits} dari cache, " +
                "${after.misses - before.misses} dihitung (cache ${after.size})",
        )
        texts.map { perTeks[it] }
    }

    /**
     * Romanisasi satu lagu, per [SyncedLine.id]. Romanisasi bawaan sumber menang
     * atas hasil lokal: penulisnya mendengar lagunya, kamus tidak.
     */
    suspend fun romanizeSong(lines: List<SyncedLine>): Map<Int, String?> {
        val local = romanizeLines(lines.map { it.text })
        return lines.mapIndexed { i, line ->
            line.id to (shownRomanization(line.romanization, line.text) ?: local[i])
        }.toMap()
    }

    // ---- Japanese ----------------------------------------------------------------

    /** Null kalau varian ini tidak mendukung Jepang, beda dari kosong ("bisa, tapi tidak ada hasilnya"). */
    private suspend fun romanizeJapanese(text: String): String? =
        japanese?.let { transcribeJapanese(it.tokenize(text)) }

    // ---- Korean ------------------------------------------------------------------

    /**
     * Decompose Hangul syllable U+AC00..U+D7A3 → jamo, lookup Revised
     * Romanization arrays. Non-Hangul char (Latin, punctuation, spasi)
     * pass-through unchanged.
     */
    private fun romanizeKorean(text: String): String {
        val sb = StringBuilder()
        for (ch in text) {
            val code = ch.code
            if (code in 0xAC00..0xD7A3) {
                val idx = code - 0xAC00
                val cho = idx / (21 * 28)
                val jung = (idx % (21 * 28)) / 28
                val jong = idx % 28
                sb.append(CHOSEONG[cho])
                sb.append(JUNGSEONG[jung])
                sb.append(JONGSEONG[jong])
            } else {
                sb.append(ch)
            }
        }
        return latinPunctuation(sb.toString()).trim()
    }

    // ---- Chinese -----------------------------------------------------------------

    /**
     * Per-char pinyin lookup. Pinyin4j API per-char only (BUKAN per-string),
     * jadi kita iterasi manual. Heteronym ambil reading pertama dari array.
     */
    private fun romanizeChinese(text: String): String {
        val line = RomanLine()
        for (ch in text) {
            val pinyin = if (ch.code in 0x4E00..0x9FFF) pinyinOf(ch) else null
            if (pinyin != null) line.appendWord(pinyin) else line.appendRaw(ch.toString())
        }
        return line.toString()
    }

    private fun pinyinOf(ch: Char): String? =
        runCatching { PinyinHelper.toHanyuPinyinStringArray(ch, pinyinFormat) }.getOrNull()?.firstOrNull()
            ?.map { THIRD_TONE_FIX[it] ?: it }?.joinToString("")

    companion object {
        private const val TAG = "RomanizationService"

        /**
         * Baris lirik pendek, jadi entry-nya murah. 2000 baris kira-kira 25
         * lagu, cukup untuk satu playlist tanpa membuang hasil yang masih
         * mungkin dipakai lagi.
         */
        private const val CACHE_MAX = 2000

        /** pinyin4j menulis nada ketiga dengan breve; ejaan pinyin memakai caron. */
        private val THIRD_TONE_FIX = mapOf('ă' to 'ǎ', 'ĕ' to 'ě', 'ĭ' to 'ǐ', 'ŏ' to 'ǒ', 'ŭ' to 'ǔ')

        // ---- Korean Revised Romanization tables --------------------------------

        private val CHOSEONG = arrayOf(
            "g", "kk", "n", "d", "tt", "r", "m", "b", "pp", "s",
            "ss", "", "j", "jj", "ch", "k", "t", "p", "h"
        )
        private val JUNGSEONG = arrayOf(
            "a", "ae", "ya", "yae", "eo", "e", "yeo", "ye", "o", "wa",
            "wae", "oe", "yo", "u", "wo", "we", "wi", "yu", "eu", "ui", "i"
        )
        private val JONGSEONG = arrayOf(
            "", "k", "kk", "ks", "n", "nj", "nh", "t", "l", "lk",
            "lm", "lb", "ls", "lt", "lp", "lh", "m", "p", "ps", "s",
            "ss", "ng", "j", "ch", "k", "t", "p", "h"
        )
    }
}
