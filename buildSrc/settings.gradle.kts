// Versi xz harus sama dengan yang dibawa APK, jadi keduanya membaca satu katalog.
dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
    versionCatalogs {
        create("libs") { from(files("../gradle/libs.versions.toml")) }
    }
}

rootProject.name = "buildSrc"
