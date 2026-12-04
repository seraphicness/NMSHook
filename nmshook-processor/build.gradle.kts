// Compile-time validation of @NMSMixin classes (annotation processor).
// Plugin developers add it with annotationProcessor("com.github.seraphicness.NMSHook:nmshook-processor:TAG").
// It reads the annotations by name, so it has no dependency on the API.
plugins {
    `maven-publish`
}

if (System.getenv("JITPACK") == "true") {
    group = "${System.getenv("GROUP")}.${System.getenv("ARTIFACT")}"
    version = System.getenv("VERSION")
}

java {
    withSourcesJar()
    withJavadocJar() // required by Maven Central
}

dependencies {
    testImplementation(project(":nmshook-api"))
}

publishing {
    publications {
        create<MavenPublication>("processor") {
            artifactId = "nmshook-processor"
            from(components["java"])
            pom {
                name.set("NMSHook annotation processor")
                description.set("Compile-time checks for NMSHook @NMSMixin classes.")
                url.set("https://github.com/seraphicness/NMSHook")
                licenses {
                    license {
                        name.set("MIT License")
                        url.set("https://opensource.org/licenses/MIT")
                    }
                }
                developers {
                    developer {
                        id.set("seraphicness")
                        name.set("seraphicness")
                        url.set("https://github.com/seraphicness")
                    }
                }
                scm {
                    url.set("https://github.com/seraphicness/NMSHook")
                    connection.set("scm:git:https://github.com/seraphicness/NMSHook.git")
                    developerConnection.set("scm:git:ssh://git@github.com/seraphicness/NMSHook.git")
                }
            }
        }
    }
}
