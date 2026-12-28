package com.tglabs.spotivibe.domain

/**
 * Loop penerbit baris aktif. Tidak pernah polling: bangun tepat di batas baris
 * berikutnya, atau seketika saat masukan [engine] berubah (laporan player,
 * lirik, offset, layar). Selama pause, tanpa lirik, setelah baris terakhir,
 * atau layar mati, tidak ada timer sama sekali.
 *
 * Saat layar mati [publish] tidak dipanggil: tidak ada yang melihat hasilnya.
 * Begitu layar menyala engine memberi sinyal dan baris yang benar terbit
 * seketika. Sinyal itu juga yang mengoreksi tidur panjang: `delay()` memakai
 * uptime, yang berhenti selama deep sleep, sedangkan lagunya jalan terus.
 *
 * Berjalan sampai coroutine-nya dibatalkan. Panggil dari thread yang sama
 * dengan semua masukan engine, karena engine tidak thread-safe.
 */
suspend fun runLineTicker(engine: LyricsSyncEngine, publish: () -> Unit): Nothing {
    while (true) {
        if (engine.isScreenOn) publish()
        engine.awaitInput(engine.nextDelayMs())
    }
}
