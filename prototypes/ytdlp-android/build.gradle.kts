// PROTOTYPE JETABLE : répond à « un téléphone peut-il télécharger seul avec yt-dlp ? »
plugins { id("com.android.application") version "9.5.3" }

android {
    namespace = "proto"
    compileSdk = 36
    buildToolsVersion = "36.1.0"
    defaultConfig {
        applicationId = "io.github.pgii33.sillon.proto"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0"
    }
    splits.abi {
        isEnable = true
        reset()
        include("x86_64", "arm64-v8a")
        isUniversalApk = false
    }
    // Les exécutables (python, ffmpeg, qjs) doivent être extraits sur le disque.
    packaging.jniLibs.useLegacyPackaging = true
}

dependencies {
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
}
