package com.tglabs.spotivibe.domain

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest

/**
 * Isi notifikasi dan keputusan kapan ia perlu dikirim ulang, murni.
 *
 * Player melapor posisi jauh lebih sering daripada isi notifikasi berubah, dan
 * tiap kiriman membawa cover lewat Binder ke system server. Jadi yang
 * dibandingkan adalah apa yang TAMPIL, bukan apa yang datang.
 *
 * [C] adalah tipe cover: `Bitmap` di service, nilai biasa di test.
 */

/** Keadaan mentah dari controller. Nilai default berarti belum ada lagu. */
data class NotificationInput<C : Any>(
    val track: NowPlaying? = null,
    val cover: C? = null,
    val lines: List<SyncedLine>? = null,
    val lineIndex: Int = -1,
)

/**
 * Semua yang terlihat di notifikasi. Dua nilai yang sama berarti notifikasi
 * yang sama. `Bitmap` dibandingkan per instance, dan [NotificationCover]
 * menjaga gambar yang sama tetap satu instance.
 */
data class NotificationContent<C : Any>(
    val text: NotificationText,
    val isPaused: Boolean,
    val cover: C?,
)

/** Rakit isi yang tampil. [cover] sudah dikecilkan, jadi terpisah dari cover mentah di [input]. */
fun <C : Any> notificationContent(input: NotificationInput<C>, cover: C?): NotificationContent<C> =
    NotificationContent(
        text = notificationText(
            title = input.track?.title,
            artist = input.track?.artist,
            window = LyricWindow(
                prev = lineAt(input.lines, input.lineIndex - 1)?.text,
                current = lineAt(input.lines, input.lineIndex)?.text,
                next = lineAt(input.lines, input.lineIndex + 1)?.text,
            ),
        ),
        isPaused = input.track?.isPaused ?: true,
        cover = cover,
    )

/**
 * Aliran isi yang perlu dikirim: hanya saat yang tampil berubah, dan nilai
 * pertama selalu lolos supaya service yang baru dimulai ulang mengirim lagi.
 *
 * [prepareCover] boleh suspend. Masukan baru membatalkan persiapan yang masih
 * berjalan, jadi cover yang selesai belakangan tidak pernah menimpa isi yang
 * lebih baru.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun <C : Any> Flow<NotificationInput<C>>.toNotificationContents(
    prepareCover: suspend (C?) -> C?,
): Flow<NotificationContent<C>> =
    mapLatest { input -> notificationContent(input, prepareCover(input.cover)) }
        .distinctUntilChanged()
