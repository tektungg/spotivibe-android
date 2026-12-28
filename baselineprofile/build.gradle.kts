plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.androidx.baselineprofile)
}

// Perekam Baseline Profile untuk :app. Tidak ikut masuk APK mana pun, dan hanya
// berjalan kalau diminta lewat perintah di BaselineProfileGenerator.
android {
    namespace = "com.tglabs.spotivibe.baselineprofile"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        // Merekam profil tanpa root butuh Android 13 (API 33).
        minSdk = 33
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Harus sama dengan :app, supaya tiap varian punya pasangannya.
    flavorDimensions += "romanization"
    productFlavors {
        create("full") { dimension = "romanization" }
        create("lite") { dimension = "romanization" }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    targetProjectPath = ":app"
}

dependencies {
    implementation(libs.androidx.benchmark.macro.junit4)
    implementation(libs.androidx.junit)
}
