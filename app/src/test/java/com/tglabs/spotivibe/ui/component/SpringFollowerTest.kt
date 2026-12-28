package com.tglabs.spotivibe.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FloatSpringSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.runtime.BroadcastFrameClock
import com.tglabs.spotivibe.domain.wordMotion
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val FRAME_60HZ = 16_666_667L
private const val FRAME_120HZ = 8_333_333L
private const val FRAME_8MS = 8_000_000L
private const val EPS = 1e-5f

/**
 * Gerak terjauh dalam 1 ms. Compose membagi waktu sebagai Float, jadi
 * 24.999.999 ns dibulatkan jadi 25 ms di sana dan dipotong jadi 24 ms di sini.
 */
private const val ONE_MS_OF_MOTION = 0.01f

/**
 * [SpringFollower] menggantikan `animateFloatAsState` di karaoke. Patokannya
 * bukan angka yang ditulis tangan, tapi `Animatable` Compose sungguhan yang
 * digerakkan persis seperti `animateFloatAsState`: target dikirim setelah
 * frame, dan tiap target baru memulai `animateTo` baru.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SpringFollowerTest {

    private val scale = glyphSpring(0.88f, 0.64f)
    private val lift = glyphSpring(1.45f, 0.4f)
    private val glow = glyphSpring(1.18f, 0.56f)

    /** Nilai `animateFloatAsState` di tiap frame untuk deret [targets]. */
    private fun composeValues(spec: FloatSpringSpec, targets: List<Float>, frameNanos: Long): List<Float> {
        val out = mutableListOf<Float>()
        runTest {
            val clock = BroadcastFrameClock()
            val value = Animatable(targets.first(), Float.VectorConverter, 0.01f)
            val animation = spring(spec.dampingRatio, spec.stiffness, 0.01f)
            targets.forEachIndexed { i, target ->
                clock.sendFrame(i * frameNanos)
                runCurrent()
                out += value.value
                if (target != value.targetValue) backgroundScope.launch(clock) { value.animateTo(target, animation) }
                runCurrent()
            }
        }
        return out
    }

    private fun followerValues(spec: FloatSpringSpec, targets: List<Float>, frameNanos: Long): List<Float> {
        val follower = SpringFollower(spec, targets.first())
        return targets.map { follower.advance(frameNanos, it) }
    }

    private fun assertMatchesCompose(name: String, spec: FloatSpringSpec, targets: List<Float>, frameNanos: Long) {
        val tolerance = if (frameNanos == FRAME_120HZ) ONE_MS_OF_MOTION else EPS
        val expected = composeValues(spec, targets, frameNanos)
        val actual = followerValues(spec, targets, frameNanos)
        expected.indices.forEach { i -> assertEquals("$name frame $i", expected[i], actual[i], tolerance) }
    }

    /** Progress satu suku kata: diam, dinyanyikan [durationMs], lalu diam sampai pegas tenang. */
    private fun syllable(durationMs: Long, frameNanos: Long): List<Float> {
        val lead = List(5) { 0f }
        val sung = generateSequence(1) { it + 1 }
            .map { it * frameNanos / 1_000_000f / durationMs }
            .takeWhile { it < 1f }.toList()
        return lead + sung + List(300) { 1f }
    }

    @Test
    fun `gerak suku kata sama dengan animateFloatAsState di semua tempo`() {
        for (frameNanos in listOf(FRAME_60HZ, FRAME_8MS, FRAME_120HZ)) {
            for (durationMs in listOf(60L, 150L, 300L, 900L, 2_500L)) {
                val motion = syllable(durationMs, frameNanos).map(::wordMotion)
                val name = "$durationMs ms @ $frameNanos"
                assertMatchesCompose("scale $name", scale, motion.map { it.scale }, frameNanos)
                assertMatchesCompose("lift $name", lift, motion.map { it.liftEm }, frameNanos)
                assertMatchesCompose("glow $name", glow, motion.map { it.glow }, frameNanos)
            }
        }
    }

    /** Seek di tengah kata: target melompat mundur saat pegas masih punya kecepatan. */
    @Test
    fun `target yang melompat membawa kecepatan seperti Compose`() {
        val targets = List(3) { 0f } + List(9) { 1f } + List(7) { 0.2f } + List(4) { 0.9f } + List(200) { 0f }
        assertMatchesCompose("lompat", glow, targets, FRAME_60HZ)
    }

    @Test
    fun `mulai di target pertama tanpa animasi`() {
        val follower = SpringFollower(glow, 0.7f)
        assertTrue(follower.isResting)
        assertEquals(0.7f, follower.advance(FRAME_60HZ, 0.7f), 0f)
        assertTrue(follower.isResting)
    }

    @Test
    fun `tenang tepat di target`() {
        val follower = SpringFollower(glow, 0f)
        follower.advance(FRAME_60HZ, 1f)
        assertFalse(follower.isResting)
        var frames = 0
        while (!follower.isResting && frames < 600) {
            follower.advance(FRAME_60HZ, 1f)
            frames++
        }
        assertTrue("harus tenang, sudah $frames frame", follower.isResting)
        assertEquals(1f, follower.shown, 0f)
    }

    /** Selisih di bawah ambang diselesaikan langsung, tapi tetap perlu satu frame untuk tergambar. */
    @Test
    fun `lompatan tak terlihat selesai di frame berikutnya`() {
        val follower = SpringFollower(scale, 1f)
        assertEquals(1f, follower.advance(FRAME_60HZ, 1.004f), 0f)
        assertFalse("nilai barunya belum tergambar", follower.isResting)
        assertEquals(1.004f, follower.advance(FRAME_60HZ, 1.004f), 0f)
        assertTrue(follower.isResting)
    }

    @Test
    fun `animasi sistem mati berarti langsung sampai`() {
        val follower = SpringFollower(glow, 0f)
        follower.advance(INSTANT_NANOS, 1f)
        assertEquals(1f, follower.advance(INSTANT_NANOS, 1f), 0f)
        assertTrue(follower.isResting)
    }
}
