package com.tglabs.spotivibe.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.scale
import com.tglabs.spotivibe.MainActivity
import com.tglabs.spotivibe.R
import com.tglabs.spotivibe.SpotivibeApp
import com.tglabs.spotivibe.domain.CoverSize
import com.tglabs.spotivibe.domain.NotificationContent
import com.tglabs.spotivibe.domain.NotificationCover
import com.tglabs.spotivibe.domain.NotificationInput
import com.tglabs.spotivibe.domain.NotificationText
import com.tglabs.spotivibe.domain.coverTargetSize
import com.tglabs.spotivibe.domain.notificationContent
import com.tglabs.spotivibe.domain.toNotificationContents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Foreground service yang menampilkan notification dengan synced lyric line.
 *
 * Tujuan: tampil PARALEL dengan media notification milik player (HyperOS
 * Dynamic Island / lock screen). Kita TIDAK menerbitkan MediaSession + MediaStyle
 * sendiri karena itu akan "hijack" media indicator system dari player — user tap
 * dynamic island malah masuk ke kita, bukan ke player. Membaca sesi player lain
 * (lewat SessionAccessService) tidak menerbitkan apa pun.
 *
 * Strategi: pakai foregroundServiceType=specialUse (bukan mediaPlayback) supaya
 * tidak claim media playback role, dan pakai BigText style biasa untuk
 * notification — player tetap punya media indicator-nya sendiri.
 *
 * Lifecycle:
 * - start() dari MainActivity setelah connection Connected
 * - Service stopSelf() kalau connectionState turun ke Disconnected
 */
class SpotivibeNotificationService : Service() {

    private lateinit var app: SpotivibeApp
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null

    /** Yang terakhir tampil. startForeground butuh notifikasi sah sebelum aliran controller terbaca. */
    private var lastContent: NotificationContent<Bitmap> = notificationContent(NotificationInput(), cover = null)

    private val notificationCover = NotificationCover(shrink = ::shrinkCover, sameImage = Bitmap::sameAs)

    // Dibuat sekali per service, bukan per kiriman: tiap pembuatan PendingIntent
    // adalah satu panggilan Binder.
    private val notificationManager by lazy { getSystemService(NotificationManager::class.java) }
    private val previousIntent by lazy { actionPendingIntent(ActionReceiver.ACTION_PREVIOUS, REQ_PREV) }
    private val playPauseIntent by lazy { actionPendingIntent(ActionReceiver.ACTION_PLAY_PAUSE, REQ_PLAY_PAUSE) }
    private val nextIntent by lazy { actionPendingIntent(ActionReceiver.ACTION_NEXT, REQ_NEXT) }
    private val openAppIntent by lazy { openAppPendingIntent() }

    private val actionReceiver = ActionReceiver()

    // Floating overlay (Phase 7) — di-show/hide reactive berdasarkan preference
    private var overlayManager: OverlayManager? = null
    private var overlayPositionJob: Job? = null
    private var pendingOverlayX = 0
    private var pendingOverlayY = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "onCreate()")
        app = application as SpotivibeApp
        createChannel()
        registerActionReceiver()
        observeOverlayPreference()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "onStartCommand()")
        try {
            // Android 14+ wajib pass foregroundServiceType di startForeground call.
            // FOREGROUND_SERVICE_TYPE_SPECIAL_USE — kita bukan media player, ini app
            // companion yang nampilin info dari app lain (player musik).
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIF_ID,
                    buildNotification(lastContent),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(NOTIF_ID, buildNotification(lastContent))
            }
            Log.d(TAG, "startForeground OK")
        } catch (t: Throwable) {
            Log.e(TAG, "startForeground FAILED", t)
            stopSelf()
            return START_NOT_STICKY
        }

        // Semua collector jadi ANAK dari observeJob. Versi lama memanggil
        // serviceScope.launch{} dari dalam observeControllerFlows(), jadi
        // collector itu anak serviceScope, bukan anak observeJob. Akibatnya
        // observeJob?.cancel() tidak membatalkannya, dan tiap onStartCommand
        // (termasuk kebangkitan START_STICKY) menambah satu collector permanen.
        observeJob?.cancel()
        observeJob = serviceScope.launch { observeControllerFlows() }
        return START_STICKY
    }

    private suspend fun observeControllerFlows() = coroutineScope {
        val controller = app.playbackController

        // Companion berhenti HANYA kalau izin notification access dicabut.
        // Player yang berhenti atau ditutup bukan alasan: lagu berikutnya dari
        // app mana pun harus langsung tampil lagi tanpa membuka Spotivibe.
        launch {
            controller.hasAccess.collect { granted ->
                if (!granted) {
                    Log.d(TAG, "Izin notification access dicabut — stopSelf()")
                    stopSelf()
                }
            }
        }

        // Hanya dikirim kalau yang tampil berubah; laporan posisi player saja
        // tidak. Isi pertama selalu dikirim, jadi service yang dimulai ulang
        // langsung memperbarui notifikasinya.
        launch {
            combine(
                controller.track,
                controller.albumBitmap,
                controller.lyrics,
                controller.currentLineIndex,
            ) { track, cover, lyrics, lineIndex ->
                NotificationInput(track, cover, lyrics?.synced, lineIndex)
            }.toNotificationContents(notificationCover::prepare).collect { content ->
                lastContent = content
                notificationManager.notify(NOTIF_ID, buildNotification(content))
            }
        }
    }

    /**
     * Kecilkan cover ke ukuran ikon besar sistem, di luar main thread. Yang
     * lebih besar dari itu hanya menambah beban Binder di tiap kiriman.
     */
    private suspend fun shrinkCover(cover: Bitmap): Bitmap {
        val source = CoverSize(cover.width, cover.height)
        val target = coverTargetSize(
            source = source,
            bounds = CoverSize(
                width = resources.getDimensionPixelSize(android.R.dimen.notification_large_icon_width),
                height = resources.getDimensionPixelSize(android.R.dimen.notification_large_icon_height),
            ),
        )
        if (target == source) return cover
        return withContext(Dispatchers.Default) {
            try {
                cover.scale(target.width, target.height)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Cover notifikasi gagal dikecilkan, pakai ukuran asli: ${e.message}")
                cover
            }
        }
    }

    /**
     * Reactive observer untuk overlay preference. Combine flag enabled + initial
     * position dari DataStore. Saat enabled berubah ON → create + show.
     * Saat OFF → hide + destroy.
     *
     * Position saat user drag persisted lewat schedulePersistOverlayPosition()
     * (debounce 500ms biar gak spam DataStore).
     */
    private fun observeOverlayPreference() {
        val prefs = app.preferencesRepository
        serviceScope.launch {
            try {
                combine(
                    prefs.overlayEnabled,
                    prefs.overlayPosition,
                ) { enabled, pos -> enabled to pos }
                    .collect { (enabled, pos) ->
                        try {
                            handleOverlayState(enabled, pos)
                        } catch (t: Throwable) {
                            Log.e(TAG, "Overlay state handler crashed — disabling", t)
                            disableOverlayInPrefs()
                        }
                    }
            } catch (t: Throwable) {
                Log.e(TAG, "Overlay observer crashed — disabling", t)
                disableOverlayInPrefs()
            }
        }
    }

    private fun handleOverlayState(enabled: Boolean, pos: Pair<Int, Int>) {
        when (com.tglabs.spotivibe.domain.overlayAction(enabled, overlayManager != null)) {
            com.tglabs.spotivibe.domain.OverlayAction.DiamSaja -> return
            com.tglabs.spotivibe.domain.OverlayAction.Sembunyikan -> {
                Log.d(TAG, "Hiding overlay")
                overlayManager?.hide()
                overlayManager = null
                return
            }
            com.tglabs.spotivibe.domain.OverlayAction.Buat -> Unit
        }
        if (enabled) {
            if (overlayManager == null) {
                Log.d(TAG, "Showing overlay at (${pos.first}, ${pos.second})")
                val manager = OverlayManager(
                    context = this@SpotivibeNotificationService,
                    controller = app.playbackController,
                    onPositionChange = { x, y -> schedulePersistOverlayPosition(x, y) },
                    onCloseRequested = {
                        // User tap X di overlay → set preference OFF. Observer
                        // di service ini akan re-fire dengan enabled=false dan
                        // call overlayManager.hide() + clear ref.
                        serviceScope.launch {
                            app.preferencesRepository.setOverlayEnabled(false)
                        }
                    },
                    initialX = pos.first,
                    initialY = pos.second,
                )
                val ok = manager.show()
                if (!com.tglabs.spotivibe.domain.shouldDisableOverlayAfterFailure(ok)) {
                    overlayManager = manager
                } else {
                    Log.w(TAG, "Overlay show returned false — auto-disable")
                    disableOverlayInPrefs()
                }
            }
        } else {
            overlayManager?.let {
                Log.d(TAG, "Hiding overlay")
                it.hide()
            }
            overlayManager = null
        }
    }

    /**
     * Safety net — kalau overlay gagal show karena alasan apapun (Compose
     * error, MIUI permission quirk, dll), set state OFF di DataStore biar
     * tidak crash loop saat user reconnect.
     */
    private fun disableOverlayInPrefs() {
        serviceScope.launch {
            runCatching { app.preferencesRepository.setOverlayEnabled(false) }
        }
    }

    private fun schedulePersistOverlayPosition(x: Int, y: Int) {
        pendingOverlayX = x
        pendingOverlayY = y
        overlayPositionJob?.cancel()
        overlayPositionJob = serviceScope.launch {
            delay(500)
            app.preferencesRepository.setOverlayPosition(pendingOverlayX, pendingOverlayY)
        }
    }

    private fun buildNotification(content: NotificationContent<Bitmap>): android.app.Notification {
        val text = content.text
        val playPauseIcon = if (content.isPaused) {
            android.R.drawable.ic_media_play
        } else {
            android.R.drawable.ic_media_pause
        }
        val playPauseLabel = if (content.isPaused) "Play" else "Pause"

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(text.title)
            .setContentText(text.current)
            .setSubText(text.subtitle)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setColor(ACCENT_COLOR)
            .setStyle(karaokeStyle(text))
            .addAction(android.R.drawable.ic_media_previous, "Previous", previousIntent)
            .addAction(playPauseIcon, playPauseLabel, playPauseIntent)
            .addAction(android.R.drawable.ic_media_next, "Next", nextIntent)

        content.cover?.let { builder.setLargeIcon(it) }

        return builder.build()
    }

    /**
     * 3 baris karaoke: prev (dim) / current (highlighted ▸) / next (dim).
     * InboxStyle memuat sampai 7 baris di expanded, biasanya 5 di lock screen.
     */
    private fun karaokeStyle(text: NotificationText): NotificationCompat.InboxStyle =
        NotificationCompat.InboxStyle()
            .setBigContentTitle(text.title)
            .setSummaryText(text.subtitle)
            .addLine(text.prev)
            .addLine(text.current)
            .addLine(text.next)

    private fun openAppPendingIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            this,
            REQ_CONTENT,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun actionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(action).apply {
            setPackage(packageName)
        }
        return PendingIntent.getBroadcast(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = notificationManager

        // Cleanup channel lama (jaga2 user upgrade dari versi lama)
        listOf("spotivibe_media", "spotivibe_lyrics").forEach { oldId ->
            runCatching { nm.deleteNotificationChannel(oldId) }
        }

        if (nm.getNotificationChannel(CHANNEL_ID) != null) return

        // IMPORTANCE_DEFAULT: muncul di lock screen, tapi tetap silent
        // karena setSound + enableVibration di-disable.
        // IMPORTANCE_LOW dulu di-filter HyperOS dari lock screen.
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Lyrics",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Synced lyrics in the status bar and on the lock screen"
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(channel)
    }

    private fun registerActionReceiver() {
        val filter = IntentFilter().apply {
            addAction(ActionReceiver.ACTION_PLAY_PAUSE)
            addAction(ActionReceiver.ACTION_NEXT)
            addAction(ActionReceiver.ACTION_PREVIOUS)
        }
        ContextCompat.registerReceiver(
            this,
            actionReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onDestroy() {
        Log.d(TAG, "onDestroy()")
        overlayPositionJob?.cancel()
        overlayManager?.hide()
        overlayManager = null
        try {
            unregisterReceiver(actionReceiver)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Receiver already unregistered: ${e.message}")
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    class ActionReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val app = context.applicationContext as? SpotivibeApp ?: return
            when (intent.action) {
                ACTION_PLAY_PAUSE -> {
                    val isPaused = app.playbackController.track.value?.isPaused ?: true
                    if (isPaused) app.playbackController.play() else app.playbackController.pause()
                }
                ACTION_NEXT -> app.playbackController.skipNext()
                ACTION_PREVIOUS -> app.playbackController.skipPrevious()
            }
        }

        companion object {
            const val ACTION_PLAY_PAUSE = "com.tglabs.spotivibe.PLAY_PAUSE"
            const val ACTION_NEXT = "com.tglabs.spotivibe.NEXT"
            const val ACTION_PREVIOUS = "com.tglabs.spotivibe.PREVIOUS"
        }
    }

    companion object {
        private const val TAG = "SpotivibeNotifService"

        const val NOTIF_ID = 1001
        // V2 — bumped dari "spotivibe_lyrics" untuk force fresh channel creation
        // dengan IMPORTANCE_DEFAULT (channel importance sticky setelah dibuat,
        // tidak bisa di-update programmatic).
        const val CHANNEL_ID = "spotivibe_lyrics_v2"

        private const val REQ_CONTENT = 0
        private const val REQ_PREV = 1
        private const val REQ_PLAY_PAUSE = 2
        private const val REQ_NEXT = 3

        // Editorial coral accent — matches AccentCoralDark in ui/theme/Color.kt.
        // Notif chrome ditint dengan ini (icon ring, sub-text emphasis).
        // Idealnya dynamic per-track tapi RemoteViews API tidak support live
        // recolor easily — biarkan static brand accent saja.
        private const val ACCENT_COLOR: Int = 0xFFEC6A5C.toInt()

        fun start(context: Context) {
            val intent = Intent(context, SpotivibeNotificationService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, SpotivibeNotificationService::class.java)
            context.stopService(intent)
        }
    }
}
