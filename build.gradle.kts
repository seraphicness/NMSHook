plugins {
    java
    id("com.gradleup.shadow") version "9.6.1" apply false
}

subprojects {
    apply(plugin = "java")

    group = "dev.seraphicness.nmshook"
    // gradle.properties holds the release version; -PreleaseVersion=x.y.z overrides it
    version = (rootProject.findProperty("releaseVersion") ?: rootProject.property("nmshookVersion")).toString()

    java {
        toolchain.languageVersion.set(JavaLanguageVersion.of(25))
    }

    repositories {
        mavenCentral()
        maven("https://repo.papermc.io/repository/maven-public/")
    }

    dependencies {
        testImplementation(platform("org.junit:junit-bom:5.10.0"))
        testImplementation("org.junit.jupiter:junit-jupiter")
        testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    }

    tasks.test {
        useJUnitPlatform()
    }
}

// ---------------------------------------------------------------------------------------------- Maven Central
// The published modules (nmshook-api, nmshook-processor) can also go to Maven Central through the Central
// Portal; .github/workflows/central.yml runs this and uploads the bundle. Locally:
//
//   ./gradlew centralBundle -PcentralGroup=io.github.seraphicness
//       -PsigningKey="$(cat key.asc)" -PsigningPassword=...      (or the ORG_GRADLE_PROJECT_signingKey / _signingPassword env vars)
//
// The groupId must be a namespace verified on central.sonatype.com: io.github.<user> is verified through
// GitHub; dev.seraphicness needs DNS verification of seraphicness.dev. Without -PcentralGroup the group
// stays dev.seraphicness.nmshook.
val centralStaging = layout.buildDirectory.dir("central-staging")
val cleanCentralStaging = tasks.register<Delete>("cleanCentralStaging") { delete(centralStaging) }

subprojects {
    plugins.withId("maven-publish") {
        apply(plugin = "signing")
        findProperty("centralGroup")?.let { group = it.toString() }

        extensions.configure<PublishingExtension> {
            repositories {
                maven {
                    name = "CentralStaging"
                    url = uri(centralStaging)
                }
            }
        }
        tasks.matching { it.name.endsWith("ToCentralStagingRepository") }
            .configureEach { dependsOn(cleanCentralStaging) }
        extensions.configure<SigningExtension> {
            val key = findProperty("signingKey")?.toString()
            if (key != null) {
                useInMemoryPgpKeys(key, findProperty("signingPassword")?.toString() ?: "")
                sign(extensions.getByType<PublishingExtension>().publications)
            }
        }
    }
}

tasks.register<Zip>("centralBundle") {
    group = "publishing"
    description = "Signs the published modules and zips them for the Central Portal (build/central-bundle.zip)"
    dependsOn(subprojects.mapNotNull { p ->
        p.tasks.findByName("publishAllPublicationsToCentralStagingRepository")
    })
    doFirst {
        check(subprojects.any { it.findProperty("signingKey") != null }) {
            "Maven Central needs signed artifacts: pass -PsigningKey=<armored private key> and -PsigningPassword"
        }
    }
    from(centralStaging) {
        exclude("**/maven-metadata*")
    }
    archiveFileName.set("central-bundle.zip")
    destinationDirectory.set(layout.buildDirectory)
}
