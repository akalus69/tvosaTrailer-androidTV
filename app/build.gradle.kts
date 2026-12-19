// Modulo app — TvosaTrailer
//
// Chiavi YouTube: lette da .youtube_key e .youtube_key2 (file locali,
// gitignored — D10/D19). Iniettate in BuildConfig.YOUTUBE_API_KEY /
// YOUTUBE_API_KEY2; le chiamate DEVONO usare l'header x-goog-api-key
// (MAI ?key=<valore> — Google lo depreca con "API key not valid",
// vedi spec §4 e STATE.md 13/12/2026). Due chiavi: su 429 (quota giornaliera
// 'Search Queries' esaurita — capitato il 13/12/2026 con la chiave A) il
// client passa alla chiave di riserva.

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val youtubeKeyFile = rootProject.file(".youtube_key")
val ytKey =
    if (youtubeKeyFile.exists()) youtubeKeyFile.readText().trim() else ""
val youtubeKey2File = rootProject.file(".youtube_key2")
val ytKey2 =
    if (youtubeKey2File.exists()) youtubeKey2File.readText().trim() else ""
// Chiave TMDB (A1): file locale .tmdb_key (gitignored — D10/D19), come YouTube.
val tmdbKeyFile = rootProject.file(".tmdb_key")
val tmdbKey =
    if (tmdbKeyFile.exists()) tmdbKeyFile.readText().trim() else ""

android {
    namespace = "com.tvosatrailer"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.tvosatrailer"
        minSdk = 30          // Android 12+ (TV target: Android 14, D15)
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "YOUTUBE_API_KEY", "\"$ytKey\"")
        buildConfigField("String", "YOUTUBE_API_KEY2", "\"$ytKey2\"")
        buildConfigField("String", "TMDB_API_KEY", "\"$tmdbKey\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    // Leanback classico (View-based, D-pad nativo) — shell TV dell'MVP
    implementation("androidx.leanback:leanback:1.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    // HTTP: client JustWatch GraphQL + YouTube Data API (header x-goog-api-key)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // RecyclerView: riga nastro titoli (T7)
    implementation("androidx.recyclerview:recyclerview:1.3.2")
}