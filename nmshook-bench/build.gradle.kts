// JMH benchmarks of the dispatch hot path. Not part of the plugin.
//   ./gradlew :nmshook-bench:jmh                       all benchmarks
//   ./gradlew :nmshook-bench:jmh -PjmhInclude="lambda.*"      a subset (JMH regex)
dependencies {
    implementation(project(":nmshook-api"))
    implementation(project(":nmshook-core"))
    implementation("net.bytebuddy:byte-buddy-agent:1.18.16")
    implementation("org.openjdk.jmh:jmh-core:1.37")
    annotationProcessor("org.openjdk.jmh:jmh-generator-annprocess:1.37")
}

tasks.register<JavaExec>("jmh") {
    group = "benchmark"
    description = "Runs the JMH benchmarks"
    dependsOn(tasks.classes)
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("org.openjdk.jmh.Main")
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) })
    val filter = (project.findProperty("jmhInclude") ?: "").toString()
    val resultFile = layout.buildDirectory.file("jmh/results.txt").get().asFile
    args = listOf(filter.ifEmpty { "DispatchBenchmark" }, "-rf", "text", "-rff", resultFile.path)
    doFirst { resultFile.parentFile.mkdirs() }
}
