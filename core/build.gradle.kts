plugins {
    `java-library`
}

base { archivesName = "recall-core" }

// Compiled for Java 21 so it builds on any recent JDK; it runs fine inside Minecraft's Java 25.
tasks.withType<JavaCompile>().configureEach { options.release = 21 }

dependencies {
    // Minecraft already ships Gson, so the mod doesn't bundle it.
    compileOnly(libs.gson)
    testImplementation(libs.gson)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test { useJUnitPlatform() }
