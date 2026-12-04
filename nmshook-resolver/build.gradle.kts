// Resolver domain — Minecraft version detection and the supported-version range.
// (Paper 26.x runs with Mojang names, so no class/method remapping is needed; renamed methods across
// versions are handled with name alternatives such as method("hurt|hurtServer").)
dependencies {
    implementation(project(":nmshook-api"))
}
