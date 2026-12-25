pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "sillon"
include(":coeur", ":ui", ":bureau")
// Le paquet Nix ne construit que la version PC.
if (!providers.gradleProperty("sansAndroid").isPresent) include(":android")
