package com.tglabs.spotivibe.baselineprofile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** Lagu yang diumumkan [FakePlayer]. */
data class FakeTrack(val title: String, val artist: String, val album: String, val durationMs: Long)

/**
 * Pemutar musik palsu: MediaSession tanpa suara di proses test. Spotivibe
 * mengikuti sesi dari paket mana pun, jadi baginya ini pemutar biasa.
 */
class FakePlayer(context: Context) {

    private val session = MediaSession(context, "SpotivibeFakePlayer")

    init {
        session.setCallback(
            object : MediaSession.Callback() {
                override fun onSeekTo(pos: Long) = playFrom(pos)
            },
            Handler(Looper.getMainLooper()),
        )
    }

    fun play(track: FakeTrack, fromMs: Long) {
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, track.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, track.artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, track.album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, track.durationMs)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover())
                .build(),
        )
        playFrom(fromMs)
        session.isActive = true
    }

    fun release() = session.release()

    private fun playFrom(positionMs: Long) = session.setPlaybackState(
        PlaybackState.Builder()
            .setState(PlaybackState.STATE_PLAYING, positionMs, 1f, SystemClock.elapsedRealtime())
            .setActions(ACTIONS)
            .build(),
    )

    /** Dua warna, supaya warna aksen dan latar blur ikut dihitung seperti cover asli. */
    private fun cover(): Bitmap {
        val size = COVER_PX.toFloat()
        val paint = Paint().apply {
            shader = LinearGradient(0f, 0f, size, size, Color.RED, Color.BLUE, Shader.TileMode.CLAMP)
        }
        return Bitmap.createBitmap(COVER_PX, COVER_PX, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawRect(0f, 0f, size, size, paint)
        }
    }

    private companion object {
        const val COVER_PX = 512
        const val ACTIONS = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS
    }
}
