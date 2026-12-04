// Example Paper plugin using NMSHook — also the integration test run against real Paper servers in CI
// (start the server with -Dnmshook.selftest=true).
plugins {
    java
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.24"
}

group = "dev.seraphicness.nmshook.example"
version = "1.0.0"

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

repositories {
    maven("https://repo.papermc.io/repository/maven-public/")
    mavenCentral()
    maven("https://jitpack.io")
}

dependencies {
    // Mojang-named server classes (ServerPlayer, MinecraftServer...) at compile time; Paper 26.x runs with
    // Mojang names, so there is no reobf step.
    paperweight.paperDevBundle("26.1.2.build.+")

    // In your plugin: compileOnly("com.github.seraphicness.NMSHook:nmshook-api:TAG")
    //                 annotationProcessor("com.github.seraphicness.NMSHook:nmshook-processor:TAG")
    compileOnly("dev.seraphicness.nmshook:nmshook-api")
    annotationProcessor("dev.seraphicness.nmshook:nmshook-processor")
}

tasks.processResources {
    val v = project.version.toString()
    inputs.property("version", v)
    filesMatching("paper-plugin.yml") { expand("version" to v) }
}
