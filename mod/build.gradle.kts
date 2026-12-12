plugins {
    alias(libs.plugins.loom)
}

// The server jar is bundled into the mod, so the server project must be set up first.
evaluationDependsOn(":server")

base { archivesName = "minecraft-study-mode" }

java {
    toolchain { languageVersion = JavaLanguageVersion.of(libs.versions.java.get().toInt()) }
}

// Two ModMenu interfaces, compiled against but never shipped, so the build doesn't need
// ModMenu's maven. ModMenu supplies the real ones at runtime.
val modmenuStubs by sourceSets.creating {
    compileClasspath += configurations["compileClasspath"]
}
sourceSets.main { compileClasspath += modmenuStubs.output }

dependencies {
    // 26.x is unobfuscated: no mappings line, nothing is remapped.
    minecraft("com.mojang:minecraft:${libs.versions.minecraft.get()}")
    implementation(libs.fabric.loader)
    implementation(libs.fabric.api)

    // Study logic shared with the server. Bundled inside the mod jar (jar-in-jar).
    implementation(project(":core"))
    include(project(":core"))
}

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("fabric.mod.json") {
        expand("version" to project.version)
    }
    // The local server ships inside the mod; the mod copies it out and starts it.
    from(project(":server").tasks.named("fatJar")) {
        into("recall")
        rename { "recall-server.jar" }
    }
}
