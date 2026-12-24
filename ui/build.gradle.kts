// Interface Compose partagée entre Android et le bureau.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    jvm { compilerOptions.jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 }
    android {
        namespace = "sillon.ui"
        compileSdk { version = release(37) { minorApiLevel = 2 } }
        buildToolsVersion = "37.0.0"
        minSdk = 29
        compilerOptions.jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
    sourceSets.commonMain.dependencies {
        api(project(":coeur"))
        api(libs.compose.runtime)
        api(libs.compose.foundation)
        api(libs.compose.material3)
    }
}
