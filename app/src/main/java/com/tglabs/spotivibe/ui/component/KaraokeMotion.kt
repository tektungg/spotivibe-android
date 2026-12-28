package com.tglabs.spotivibe.ui.component

import androidx.compose.animation.core.AnimationConstants
import androidx.compose.animation.core.FloatSpringSpec
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import com.tglabs.spotivibe.domain.KaraokeGlyph
import com.tglabs.spotivibe.domain.WordMotion
import com.tglabs.spotivibe.domain.glyphProgress
import com.tglabs.spotivibe.domain.springFromFrequency
import com.tglabs.spotivibe.domain.wordMotion

/**
 * Gerak karaoke satu baris, dimajukan sekali per frame tanpa recomposition.
 *
 * Dulu tiap suku kata punya tiga `animateFloatAsState` yang targetnya berubah
 * tiap frame, jadi seluruh baris di-recompose dan teksnya diukur ulang 60 kali
 * sedetik. Di sini gerak yang sama dihitung di satu tempat dan ditulis ke state
 * yang hanya dibaca fase gambar. Tidak ada Composable di file ini, jadi semua
 * aturannya diuji di JVM.
 */

/**
 * Batas ekstrapolasi jam per frame di atas posisi terakhir. Posisi dari layar
 * diperbarui tiap 200 ms; lewat dari ini berarti pembaruannya macet (seek,
 * buffering), dan lebih jujur berhenti daripada menyapu kata yang belum
 * dinyanyikan.
 */
private const val MAX_EXTRAPOLATION_MS = 400L

/**
 * Langkah waktu terpanjang untuk pegas. Setelah layar mati atau app tersendat,
 * pegas melanjutkan dari keadaan terakhirnya, bukan melompati geraknya.
 */
private const val MAX_FRAME_GAP_MS = 100L

/** Langkah waktu untuk animasi sistem yang dimatikan: pegas langsung sampai. */
internal const val INSTANT_NANOS = Long.MAX_VALUE

private const val NANOS_PER_MS = 1_000_000L

/** Belum ada frame sebelumnya. */
private const val NO_FRAME = AnimationConstants.UnspecifiedTime

/** Selisih yang tidak terlihat; sama dengan bawaan `animateFloatAsState`. */
private const val VISIBILITY_THRESHOLD = 0.01f

/**
 * Pegas gaya spr.lua (frekuensi, redaman). Kekakuannya rendah, jadi kata
 * sedikit memantul setelah membesar, bukan berhenti kaku.
 */
private val SCALE_SPRING = glyphSpring(frequencyHz = 0.88f, damping = 0.64f)
private val LIFT_SPRING = glyphSpring(frequencyHz = 1.45f, damping = 0.4f)
private val GLOW_SPRING = glyphSpring(frequencyHz = 1.18f, damping = 0.56f)

internal fun glyphSpring(frequencyHz: Float, damping: Float): FloatSpringSpec {
    val params = springFromFrequency(frequencyHz, damping)
    return FloatSpringSpec(params.dampingRatio, params.stiffness, VISIBILITY_THRESHOLD)
}

/**
 * Pegas yang mengejar target bergerak, langkah demi langkah sama dengan
 * `animateFloatAsState`: target yang dipasang di satu frame baru menggerakkan
 * nilai di frame berikutnya, kecepatan terbawa saat target berganti, dan sisa
 * gerak yang tidak terlihat langsung diselesaikan.
 */
internal class SpringFollower(private val spec: FloatSpringSpec, initial: Float) {

    /** Nilai untuk digambar di frame ini. */
    var shown: Float = initial
        private set

    /** Tidak ada gerak tersisa, dan nilai terakhirnya sudah digambar. */
    val isResting: Boolean get() = isSettled && shown == value

    private var value = initial
    private var target = initial
    private var isSettled = true

    // Satu ruas gerak: dari [from] ke [target] sejak target terakhir dipasang.
    // Nilai selalu dihitung dari awal ruas supaya pembulatan tidak menumpuk.
    private var from = initial
    private var fromVelocity = 0f
    private var elapsedNanos = 0L
    private var durationNanos = 0L

    /** Baru berangkat dari diam: frame pertamanya adalah titik nol waktunya. */
    private var isDeparting = false

    /** Maju [stepNanos] menuju target lama, lalu kejar [newTarget] mulai frame berikutnya. */
    fun advance(stepNanos: Long, newTarget: Float): Float {
        step(stepNanos)
        shown = value
        chase(newTarget)
        return shown
    }

    private fun step(stepNanos: Long) {
        if (isSettled) return
        if (stepNanos == INSTANT_NANOS) return settle()
        if (isDeparting) {
            isDeparting = false
            return
        }
        elapsedNanos += stepNanos
        if (elapsedNanos >= durationNanos) return settle()
        value = spec.getValueFromNanos(elapsedNanos, from, target, fromVelocity)
    }

    private fun chase(newTarget: Float) {
        if (newTarget == target) return
        val velocity = if (isSettled) 0f else spec.getVelocityFromNanos(elapsedNanos, from, target, fromVelocity)
        from = value
        fromVelocity = velocity
        target = newTarget
        elapsedNanos = 0L
        durationNanos = spec.getDurationNanos(from, target, fromVelocity)
        if (durationNanos <= 0L) return settle()
        isDeparting = isSettled
        isSettled = false
    }

    private fun settle() {
        value = target
        isSettled = true
    }
}

/**
 * Keadaan gambar satu potongan teks. Tiap nilai hanya memberi tahu pembacanya
 * saat benar-benar berubah, jadi potongan yang diam tidak digambar ulang.
 * Mulai tepat di keadaan pada [startMs], tanpa animasi masuk.
 */
@Stable
internal class GlyphMotion(val glyph: KaraokeGlyph, startMs: Long) {

    var progress by mutableFloatStateOf(glyphProgress(glyph, startMs))
        private set

    private var target: WordMotion = wordMotion(progress)
    private val scaleSpring = SpringFollower(SCALE_SPRING, target.scale)
    private val liftSpring = SpringFollower(LIFT_SPRING, target.liftEm)
    private val glowSpring = SpringFollower(GLOW_SPRING, target.glow)

    var scale by mutableFloatStateOf(target.scale)
        private set

    /** Angkat dalam em; negatif berarti naik. */
    var liftEm by mutableFloatStateOf(target.liftEm)
        private set
    var glow by mutableFloatStateOf(target.glow)
        private set

    private val isResting get() = scaleSpring.isResting && liftSpring.isResting && glowSpring.isResting

    /** Majukan ke [nowMs]. Mengembalikan true selama masih ada gerak yang belum tergambar. */
    fun advance(nowMs: Long, stepNanos: Long): Boolean {
        val now = glyphProgress(glyph, nowMs)
        if (now != progress) {
            progress = now
            target = wordMotion(now)
        } else if (isResting) {
            return false
        }
        scale = scaleSpring.advance(stepNanos, target.scale)
        liftEm = liftSpring.advance(stepNanos, target.liftEm)
        glow = glowSpring.advance(stepNanos, target.glow)
        return !isResting
    }
}

/**
 * Posisi lirik per frame. Posisi dari layar hanya datang tiap 200 ms; di
 * antaranya diekstrapolasi dari jam frame selama lagu jalan, supaya sapuan
 * bergerak mulus, bukan melompat lima kali sedetik.
 */
internal class FramePosition {
    private var progressMs = -1L
    private var isPlaying = false
    private var baseNanos = 0L

    /** Posisi tidak akan maju lagi sebelum ada laporan baru. */
    var isFrozen = false
        private set

    fun at(frameNanos: Long, progressMs: Long, isPlaying: Boolean): Long {
        if (progressMs != this.progressMs || isPlaying != this.isPlaying) {
            this.progressMs = progressMs
            this.isPlaying = isPlaying
            baseNanos = frameNanos
        }
        val aheadMs = (frameNanos - baseNanos) / NANOS_PER_MS
        isFrozen = !isPlaying || aheadMs >= MAX_EXTRAPOLATION_MS
        return if (isPlaying) progressMs + aheadMs.coerceAtMost(MAX_EXTRAPOLATION_MS) else progressMs
    }
}

/** Gerak semua potongan satu baris, digerakkan satu loop frame. */
@Stable
internal class KaraokeMotion(glyphs: List<KaraokeGlyph>, startMs: Long) {

    private val motions = glyphs.map { GlyphMotion(it, startMs) }

    /** Potongan per kata, sesuai urutan. Satu kata tidak boleh terpisah baris. */
    val words: List<List<GlyphMotion>> = motions.groupBy { it.glyph.wordIndex }.values.toList()

    private val endMs = glyphs.maxOfOrNull { maxOf(it.startMs, it.endMs) } ?: 0L
    private val position = FramePosition()
    private var lastFrameNanos = NO_FRAME

    /**
     * Majukan ke satu frame. [durationScale] adalah skala animasi sistem.
     *
     * Mengembalikan false kalau frame berikutnya pasti sama persis: semua pegas
     * diam, dan posisinya berhenti atau seluruh baris sudah dinyanyikan. Baru
     * laporan posisi berikutnya yang bisa mengubahnya.
     */
    fun onFrame(frameNanos: Long, progressMs: Long, isPlaying: Boolean, durationScale: Float): Boolean {
        val stepNanos = stepTo(frameNanos, durationScale)
        val nowMs = position.at(frameNanos, progressMs, isPlaying)
        var isMoving = false
        for (i in motions.indices) {
            if (motions[i].advance(nowMs, stepNanos)) isMoving = true
        }
        return isMoving || (!position.isFrozen && nowMs <= endMs)
    }

    private fun stepTo(frameNanos: Long, durationScale: Float): Long {
        val sinceLast = if (lastFrameNanos == NO_FRAME) 0L else frameNanos - lastFrameNanos
        lastFrameNanos = frameNanos
        if (durationScale == 0f) return INSTANT_NANOS
        val gap = sinceLast.coerceIn(0L, MAX_FRAME_GAP_MS * NANOS_PER_MS)
        return (gap / durationScale).toLong()
    }
}
