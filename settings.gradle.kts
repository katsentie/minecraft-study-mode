pluginManagement {
    repositories {
        maven("https://maven.fabricmc.net/") { name = "Fabric" }
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    // Fetches the Java 25 toolchain when the machine doesn't have one.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "minecraft-study-mode"

// core: plain Java study logic (FSRS, card picking, import, grading). Unit tested, no Minecraft.
include(":core")
// server: the local helper on 127.0.0.1 (decks, imports, AI). Plain Java, unit tested.
include(":server")
// mod: the Fabric client mod. Skip it with -PcoreOnly to build without Fabric's maven.
if (!providers.gradleProperty("coreOnly").isPresent) {
    include(":mod")
}
