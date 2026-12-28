# Spotivibe ProGuard / R8 rules for release build.
# Enabled via isMinifyEnabled = true in app/build.gradle.kts.

# Keep source file + line numbers untuk crash stacktrace readable
-keepattributes SourceFile,LineNumberTable

# ── Kuromoji ─────────────────────────────────────────────────────
# Kuromoji pakai reflection untuk load dict dari embedded resources.
-keep class com.atilika.kuromoji.** { *; }
-keep class com.atilika.** { *; }
-dontwarn com.atilika.**
# Dict resources jangan di-process
-keep class com.atilika.kuromoji.ipadic.compile.** { *; }

# ── OkHttp ───────────────────────────────────────────────────────
-dontwarn okhttp3.**
-dontwarn okio.**

# ── Kotlin coroutines ───────────────────────────────────────────
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}

# ── Nama kelas yang dibaca user ──────────────────────────────────
# Laporan debug mencatat `state::class.simpleName` dari LyricsState. Kelasnya
# tetap boleh dibuang kalau tidak dipakai; hanya namanya yang dipertahankan.
-keepnames class com.tglabs.spotivibe.domain.LyricsState
-keepnames class * implements com.tglabs.spotivibe.domain.LyricsState
# Alasan gagal sumber lirik memuat nama exception (HttpFetch.probeCatching), dan
# describeFailure menggolongkannya dari kata di nama itu.
-keepnames class okhttp3.** extends java.lang.Throwable

# ── R8 strict checks ─────────────────────────────────────────────
-dontwarn org.slf4j.**
-dontwarn javax.annotation.**
