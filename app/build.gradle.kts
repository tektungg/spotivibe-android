import java.util.Properties
import java.io.FileInputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.androidx.baselineprofile)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Read release signing config dari keystore.properties (gitignored).
// Kalau file tidak ada (mis. CI atau fresh clone), release build skip sign
// dan output unsigned APK — bisa di-sign manual dengan apksigner.
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) load(FileInputStream(keystorePropsFile))
}

android {
    namespace = "com.tglabs.spotivibe"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.tglabs.spotivibe"
        minSdk = 26
        targetSdk = 36
        versionCode = 25
        versionName = "0.9.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    }

    /**
     * Dua varian, dibedakan HANYA oleh dukungan Jepang.
     *
     * Kamus IPADIC milik kuromoji mengisi sekitar 8 dari 10,3 MB APK, bahkan
     * setelah dimampatkan dengan xz. Kanji tidak bisa diromanisasi tanpa kamus
     * morfologis, jadi tidak ada versi ringan dari kemampuan itu: pilihannya
     * memuat kamusnya atau tidak mendukung Jepang.
     *
     * Play Feature Delivery tidak dipakai karena distribusinya lewat GitHub
     * Releases, bukan Play Store, dan modul on-demand butuh Play.
     *
     * applicationId keduanya SAMA, jadi lite menimpa full dan sebaliknya. Itu
     * disengaja: dua app dengan nama sama yang terpasang berbarengan
     * membingungkan, dan izin notification access dipegang per paket.
     */
    flavorDimensions += "romanization"
    productFlavors {
        create("full") {
            dimension = "romanization"
            isDefault = true
        }
        create("lite") {
            dimension = "romanization"
            versionNameSuffix = "-lite"
        }
    }

    signingConfigs {
        create("release") {
            if (keystorePropsFile.exists()) {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // Pakai signing config kalau keystore.properties ada
            if (keystorePropsFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
            // R8 minify + resource shrinking — strip unused code, obfuscate names.
            // Keep rules khusus app ada di proguard-rules.pro; sisanya dibawa
            // tiap pustaka sendiri.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }

    // String app cuma ada dalam bahasa Inggris. Tanpa filter ini terjemahan
    // milik AndroidX untuk puluhan bahasa ikut masuk resources.arsc.
    androidResources {
        localeFilters += setOf("en", "in")
        // Kamus Jepang sudah termampatkan; deflate hanya menambah kerja saat dibaca.
        noCompress += "xz"
    }

    // android.util.Log punya implementasi stub di JVM yang melempar exception.
    // Gate test kita murni logika (parsing lirik, pemilihan sumber, sync)
    // tapi kelas yang diuji ikut menulis log, jadi stub-nya
    // dibikin mengembalikan default alih-alih melempar.
    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    // Resolve duplicate META-INF files dari multiple JARs (kuromoji-ipadic +
    // kuromoji-core sama-sama include CONTRIBUTORS.md, dll). Files ini hanya
    // metadata docs, tidak dibutuhkan saat runtime.
    //
    // Sisanya berkas yang tidak pernah dibuka app ini:
    // - kotlin_builtins dan kotlin_module hanya dibaca kotlin-reflect.
    // - publicsuffix hanya dibaca OkHttp saat menyimpan cookie; tidak ada CookieJar.
    // - pinyin_mapping dan pinyin_gwoyeu_mapping hanya untuk romanisasi selain
    //   Hanyu Pinyin (Wade-Giles, Yale, dst). toHanyuPinyinStringArray memakai
    //   dua berkas .txt di folder yang sama, dan keduanya tetap ikut.
    packaging {
        resources {
            excludes += setOf(
                "META-INF/*.md",
                "META-INF/*.markdown",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/DEPENDENCIES",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/{AL2.0,LGPL2.1}",
                "META-INF/**/LICENSE.txt",
                "META-INF/*.kotlin_module",
                "kotlin/**.kotlin_builtins",
                "okhttp3/internal/publicsuffix/*",
                "pinyindb/pinyin_mapping.xml",
                "pinyindb/pinyin_gwoyeu_mapping.xml",
            )
        }
    }
}

// Kamus kuromoji masuk APK sebagai .xz, bukan sebagai isi jar aslinya. Test JVM
// membaca berkas .xz yang sama karena bentuknya Java resource, bukan asset.
val ipadicJar = configurations.create("ipadicJar") {
    isCanBeConsumed = false
    isTransitive = false
}
val compressIpadic = tasks.register<CompressIpadicTask>("compressIpadic") {
    dictionaryJar.from(ipadicJar)
}
androidComponents {
    onVariants(selector().withFlavor("romanization" to "full")) { variant ->
        variant.sources.resources?.addGeneratedSourceDirectory(compressIpadic, CompressIpadicTask::outputDir)
        variant.packaging.resources.excludes.add("com/atilika/**/*.bin")
    }
}

// Hanya di rilis: Layout Inspector dan debugger coroutine di Android Studio
// membaca berkas ini dari APK debug.
androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        variant.packaging.resources.excludes.addAll("META-INF/*.version", "DebugProbesKt.bin")
    }
}

// Profil di-commit sebagai sumber dan dipakai kedua varian. Build biasa hanya
// membacanya, tidak pernah merekam ulang: runner CI tidak punya device.
// Cara merekam ulang ada di BaselineProfileGenerator.
baselineProfile {
    automaticGenerationDuringBuild = false
    saveInSrc = true
    mergeIntoMain = true
}

dependencies {
    // Compose UI
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)

    // Lifecycle + ViewModel + Compose state
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)

    // Palette API — extract dominant color from album art bitmap
    implementation(libs.androidx.palette.ktx)

    // Networking — semua sumber lirik. Adapter JSON dibuat saat compile lewat
    // KSP, bukan refleksi: kotlin-reflect sendiri mengisi hampir seperlima dex.
    implementation(libs.okhttp)
    implementation(libs.moshi)
    ksp(libs.moshi.kotlin.codegen)

    // Romanization — JA (kuromoji), ZH (pinyin4j), KO (manual port di RomanizationService)
    // kuromoji HANYA di varian full. Ini satu-satunya baris yang membuat APK
    // lite jadi sekitar 2,2 MB, bukan 10,3 MB. xz ikut di sini karena hanya
    // dipakai untuk membuka kamusnya.
    "fullImplementation"(libs.kuromoji.ipadic)
    "ipadicJar"(libs.kuromoji.ipadic)
    "fullImplementation"(libs.xz)
    // pinyin4j ada di KEDUA varian: cuma 0,21 MB, tidak layak dibuang.
    implementation(libs.pinyin4j)

    // DataStore — persist toggle preferences
    implementation(libs.androidx.datastore.preferences)

    // MediaStyle notification — lock screen + pull-down dengan synced lyric line
    implementation(libs.androidx.media)

    // Baseline Profile
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))

    // Tests
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
