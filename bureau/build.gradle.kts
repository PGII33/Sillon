// Commande `sillon` et fenêtre pour NixOS.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose)
    alias(libs.plugins.compose.compiler)
    application
}

kotlin { compilerOptions.jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    implementation(libs.coroutines.swing)
    implementation(project(":ui"))
    implementation(compose.desktop.currentOs)
    implementation(libs.clikt)
    testImplementation(kotlin("test"))
}

// `./gradlew :bureau:test -Pcaptures` : une image de chaque écran dans bureau/build/captures.
tasks.test {
    useJUnitPlatform()
    if (providers.gradleProperty("captures").isPresent) systemProperty("captures", layout.buildDirectory.dir("captures").get().asFile.path)
}

application {
    applicationName = "sillon"
    mainClass = "sillon.bureau.MainKt"
    // Démarrage plus court pour la commande.
    applicationDefaultJvmArgs = listOf("-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1", "-Xshare:auto")
}

// AndroidX et JetBrains publient des jars différents sous le même nom (runtime-desktop…) :
// on préfixe les seconds pour garder les deux, et le lanceur charge tout le dossier lib.
distributions.main {
    contents { eachFile { if ("/org.jetbrains.compose" in file.path) name = "jb-$name" } }
}
tasks.startScripts { classpath = files("*") }
