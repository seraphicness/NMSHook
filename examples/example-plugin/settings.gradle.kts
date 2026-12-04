rootProject.name = "nmshook-example"

pluginManagement {
    repositories {
        gradlePluginPortal()
        maven("https://repo.papermc.io/repository/maven-public/")
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

// Builds against the NMSHook sources of this repository. In your own plugin, depend on the published
// artifacts instead (see build.gradle.kts).
includeBuild("../..")
