pluginManagement {
    repositories {
        maven("https://maven.fabricmc.net/") { name = "Fabric" }
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("net.fabricmc.fabric-loom") version providers.gradleProperty("loom_version").get() apply false
    id("org.jetbrains.kotlin.jvm") version providers.gradleProperty("kotlin_version").get() apply false
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "mcmcp"
