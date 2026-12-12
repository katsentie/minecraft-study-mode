plugins {
    java
}

base { archivesName = "recall-server" }

tasks.withType<JavaCompile>().configureEach { options.release = 21 }

dependencies {
    implementation(project(":core"))
    implementation(libs.gson)
    // Official Anthropic Java SDK, used only when an API key is found.
    implementation(libs.anthropic)
    // Reads Anki .apkg decks (they hold a SQLite database).
    implementation(libs.sqlite)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test { useJUnitPlatform() }

// One runnable jar with everything inside. The mod bundles it and starts it with the game's Java.
val fatJar by tasks.registering(Jar::class) {
    archiveClassifier = "all"
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    manifest { attributes("Main-Class" to "dev.recall.server.RecallServer") }
    from(sourceSets.main.get().output)
    dependsOn(configurations.runtimeClasspath)
    from({ configurations.runtimeClasspath.get().filter { it.name.endsWith(".jar") }.map { zipTree(it) } }) {
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/versions/*/module-info.class", "module-info.class")
        // Keep SQLite's native code only for the PCs Minecraft runs on (Windows, Mac, Linux; x86_64 and arm64).
        exclude("org/sqlite/native/FreeBSD/**", "org/sqlite/native/Linux-Musl/**", "org/sqlite/native/Linux-Android/**")
        exclude("org/sqlite/native/Linux/arm/**", "org/sqlite/native/Linux/armv6/**", "org/sqlite/native/Linux/armv7/**",
            "org/sqlite/native/Linux/ppc64/**", "org/sqlite/native/Linux/riscv64/**", "org/sqlite/native/Linux/x86/**")
        exclude("org/sqlite/native/Windows/armv7/**", "org/sqlite/native/Windows/x86/**")
    }
}

tasks.assemble { dependsOn(fatJar) }
