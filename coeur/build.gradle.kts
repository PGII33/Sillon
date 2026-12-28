// Toute la logique. Bibliothèque JVM simple : Android et le bureau l'utilisent telle quelle.
plugins { alias(libs.plugins.kotlin.jvm) }

kotlin { compilerOptions.jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    api(libs.coroutines.core)
    implementation(libs.serialization.json)
    testImplementation(kotlin("test"))
}
tasks.test { useJUnitPlatform() }
// L'appli connaît sa version par cette ressource.
tasks.processResources { from(rootProject.file("version.txt")) { rename { "sillon-version.txt" } } }
