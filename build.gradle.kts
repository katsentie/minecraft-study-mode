subprojects {
    group = "dev.recall"
    version = providers.gradleProperty("mod_version").get()

    repositories {
        mavenCentral()
        maven("https://maven.fabricmc.net/") { name = "Fabric" }
    }
}
