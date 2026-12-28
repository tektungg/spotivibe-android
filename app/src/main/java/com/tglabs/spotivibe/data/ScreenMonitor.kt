package com.tglabs.spotivibe.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Layar menyala atau mati, sebagai aliran, supaya [PlaybackController] bisa
 * berhenti menghitung baris aktif saat tidak ada yang melihatnya.
 */
interface ScreenStateSource {
    val isOn: StateFlow<Boolean>

    /** Untuk konstruksi tanpa monitor, misalnya di test: layar selalu menyala. */
    object AlwaysOn : ScreenStateSource {
        override val isOn: StateFlow<Boolean> = MutableStateFlow(true).asStateFlow()
    }
}

/**
 * Mengikuti `ACTION_SCREEN_ON` dan `ACTION_SCREEN_OFF`. Keduanya hanya dikirim
 * ke receiver yang didaftarkan saat runtime, bukan lewat manifest.
 *
 * Receiver didaftarkan sekali seumur proses dan tidak pernah dilepas, sama
 * seperti [AndroidNetworkMonitor]. Broadcast-nya datang di main thread.
 *
 * Kalau pendaftaran atau pembacaan awal gagal, layar dianggap menyala. Salah
 * mengira menyala hanya membuang sedikit baterai; salah mengira mati membuat
 * lirik berhenti selamanya.
 */
class AndroidScreenMonitor(context: Context) : ScreenStateSource {

    private val _isOn = MutableStateFlow(true)
    override val isOn: StateFlow<Boolean> = _isOn.asStateFlow()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> publish(true)
                Intent.ACTION_SCREEN_OFF -> publish(false)
            }
        }
    }

    init {
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            // Dibaca SETELAH mendaftar: perubahan di antara keduanya tidak
            // hilang, dan kegagalan mendaftar tidak pernah sampai ke sini.
            publish(context.getSystemService(PowerManager::class.java)?.isInteractive ?: true)
        }.onFailure { Log.w(TAG, "Gagal mengikuti status layar, dianggap menyala: ${it.message}") }
        Log.d(TAG, "layar menyala=${_isOn.value} (awal)")
    }

    private fun publish(on: Boolean) {
        if (_isOn.value == on) return
        _isOn.value = on
        Log.d(TAG, "layar menyala=$on")
    }

    private companion object {
        const val TAG = "ScreenMonitor"
    }
}
