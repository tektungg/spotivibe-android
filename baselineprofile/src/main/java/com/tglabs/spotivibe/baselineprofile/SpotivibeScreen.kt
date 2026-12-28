package com.tglabs.spotivibe.baselineprofile

import android.app.Instrumentation
import android.os.Build
import android.os.SystemClock
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import java.util.regex.Pattern

const val TARGET_PACKAGE = "com.tglabs.spotivibe"

private const val LISTENER = "$TARGET_PACKAGE/$TARGET_PACKAGE.service.SessionAccessService"
private const val UI_TIMEOUT_MS = 10_000L

/** Batas menunggu lirik dari jaringan, termasuk percobaan ulang app. */
private const val LYRICS_TIMEOUT_MS = 30_000L

/** Daftar yang baru tampil meluncur ke baris aktif. Itu belum bukti liriknya mengikuti lagu. */
private const val FIRST_SCROLL_MS = 1_500L

/** Cukup untuk beberapa baris lirik berganti. */
private const val ADVANCE_TIMEOUT_MS = 20_000L
private const val FULLSCREEN_HINT_TIMEOUT_MS = 3_000L
private const val POLL_MS = 250L

/** Lama satu geseran: `steps` milik [UiDevice.swipe], masing-masing 5 ms. */
private const val SWIPE_STEPS = 30

/** Tombol "Got it". Paketnya berpindah ke SystemUI di Android yang lebih baru. */
private val FULLSCREEN_HINT_OK = Pattern.compile("(android|com\\.android\\.systemui):id/ok")

/**
 * Tangan dan mata perekam di layar Spotivibe. Setiap langkah gagal keras kalau
 * layarnya tidak muncul: perjalanan yang tersesat tidak boleh menghasilkan
 * profil.
 */
class SpotivibeScreen(private val instrumentation: Instrumentation) {

    private val device = UiDevice.getInstance(instrumentation)

    fun setAccess(granted: Boolean) {
        val verb = if (granted) "allow_listener" else "disallow_listener"
        device.executeShellCommand("cmd notification $verb $LISTENER")
    }

    /** Dialog izin notifikasi menutupi layar pada pembukaan pertama. */
    fun allowNotifications() {
        device.executeShellCommand("pm grant $TARGET_PACKAGE android.permission.POST_NOTIFICATIONS")
    }

    fun awaitText(text: String): UiObject2 = await(By.pkg(TARGET_PACKAGE).text(text), UI_TIMEOUT_MS)

    fun awaitIcon(description: String): UiObject2 = await(By.pkg(TARGET_PACKAGE).desc(description), UI_TIMEOUT_MS)

    fun openMenu(item: String) {
        awaitIcon("Menu").click()
        awaitText(item).click()
    }

    /**
     * Tunggu [line] tampil di daftar lirik lalu pastikan daftarnya bergerak
     * mengikuti lagu. Lirik polos dan lirik yang macet sama-sama gagal di sini.
     */
    fun awaitSyncedLyrics(line: String) {
        val selector = lyric(line)
        await(selector, LYRICS_TIMEOUT_MS)
        Thread.sleep(FIRST_SCROLL_MS)
        val startTop = await(selector, UI_TIMEOUT_MS).visibleBounds.top
        val advanced = poll(ADVANCE_TIMEOUT_MS) {
            find(selector)?.takeIf { it.visibleBounds.top < startTop }
        }
        checkNotNull(advanced) { "Lirik tampil tapi tidak bergerak mengikuti lagu" }
    }

    fun goBack() {
        device.pressBack()
    }

    /**
     * Tutup keterangan "Viewing full screen" milik Android, yang menahan ketukan
     * dan Back. Muncul sampai pernah disetujui di device itu, jadi boleh absen.
     */
    fun dismissFullscreenHint() {
        poll(FULLSCREEN_HINT_TIMEOUT_MS) { find(By.res(FULLSCREEN_HINT_OK)) }?.click()
    }

    /**
     * Geser isi layar ke bawah lalu kembali ke atas. Koordinat, bukan
     * `UiObject2.fling`: daftar lirik bergerak sendiri mengikuti lagu, jadi
     * fling menunggu tanda "selesai" yang tidak pernah datang.
     */
    fun scrollDownAndUp() {
        val centerX = device.displayWidth / 2
        val low = device.displayHeight * 3 / 4
        val high = device.displayHeight / 3
        repeat(2) { check(device.swipe(centerX, low, centerX, high, SWIPE_STEPS)) { "Geseran ke bawah ditolak" } }
        repeat(2) { check(device.swipe(centerX, high, centerX, low, SWIPE_STEPS)) { "Geseran ke atas ditolak" } }
    }

    /** Peka huruf besar, jadi judul lagu di header tidak dikira baris lirik. */
    private fun lyric(line: String): BySelector =
        By.pkg(TARGET_PACKAGE).text(Pattern.compile(Pattern.quote(line) + "\\s*"))

    private fun await(selector: BySelector, timeoutMs: Long): UiObject2 =
        checkNotNull(poll(timeoutMs) { find(selector) }) { "Tidak muncul dalam $timeoutMs ms: $selector" }

    /**
     * Cache accessibility dibuang dulu. Lirik per kata mengubah layar terus, dan
     * UiAutomator bisa menahan isi lama: menu yang sudah terbuka tidak terlihat.
     */
    private fun find(selector: BySelector): UiObject2? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            instrumentation.getUiAutomation(Configurator.getInstance().uiAutomationFlags).clearCache()
        }
        return device.findObject(selector)
    }

    private fun <T : Any> poll(timeoutMs: Long, probe: () -> T?): T? {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            probe()?.let { return it }
            Thread.sleep(POLL_MS)
        }
        return null
    }
}
