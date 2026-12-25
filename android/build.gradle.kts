plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "sillon.android"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    buildToolsVersion = "37.0.0"
    defaultConfig {
        applicationId = "io.github.pgii33.sillon"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = version.toString()
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    // Python et ffmpeg pèsent lourd : un fichier par type de processeur (x86_64 : émulateur).
    splits.abi {
        isEnable = true
        reset()
        include("arm64-v8a", "x86_64")
        isUniversalApk = false
    }
    // Les programmes (python, ffmpeg, qjs) doivent être extraits sur le disque pour être lancés.
    packaging.jniLibs.useLegacyPackaging = true
}

dependencies {
    implementation(project(":ui"))
    implementation(libs.activity.compose)
    implementation(libs.ytdlp.android)
    implementation(libs.ffmpeg.android)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
}
