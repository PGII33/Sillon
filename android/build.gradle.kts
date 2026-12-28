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
        // Doit grandir à chaque version : « 1.2.3 » donne 1002003.
        versionCode = version.toString().split(".").fold(0) { n, p -> n * 1000 + p.toInt() }
        versionName = version.toString()
    }
    // La même clé pour toutes les versions publiées, sinon Android refuse la mise à jour. Elle reste hors du dépôt.
    val cle = providers.environmentVariable("SILLON_CLE").orNull
    if (cle != null) signingConfigs.create("publiee") {
        storeFile = file(cle); keyAlias = "sillon"
        storePassword = providers.environmentVariable("SILLON_CLE_MOT_DE_PASSE").get(); keyPassword = storePassword
    }
    buildTypes { release { signingConfig = signingConfigs.findByName("publiee") } }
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
