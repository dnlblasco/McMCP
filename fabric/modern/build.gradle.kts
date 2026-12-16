plugins {
    id("net.fabricmc.fabric-loom")
    kotlin("jvm")
}

val minecraftVersion = property("minecraft_version").toString()
// The source directory with the calls that differ between Minecraft versions.
val compatVersion = if (minecraftVersion.startsWith("26.1")) "26.1" else minecraftVersion

base.archivesName = "mcmcp-fabric-" + if (compatVersion == "26.1") "26.1.x" else minecraftVersion

val common = rootDir.resolve("../../common").normalize()
sourceSets {
    main {
        java.srcDir(common.resolve("src/main/java"))
        resources.srcDir(common.resolve("src/main/resources"))
    }
    test {
        java.srcDir(common.resolve("src/test/kotlin"))
    }
}
kotlin.sourceSets {
    main {
        kotlin.srcDir(common.resolve("src/main/kotlin"))
        kotlin.srcDir(common.resolve("src/main/java"))
        kotlin.srcDir(common.resolve("compat/$compatVersion/kotlin"))
        kotlin.srcDir("src/compat/$compatVersion/kotlin")
    }
    test {
        kotlin.srcDir(common.resolve("src/test/kotlin"))
    }
}

repositories {
    maven("https://repo.blueva.net/releases") { content { includeGroup("net.blueva") } }
}

dependencies {
    implementation("net.blueva:luak-core-jvm:26.14")
    include("net.blueva:luak-core-jvm:26.14")
    minecraft("com.mojang:minecraft:${property("minecraft_version")}")
    implementation("net.fabricmc:fabric-loader:${property("loader_version")}")
    implementation("net.fabricmc.fabric-api:fabric-api:${property("fabric_api_version")}")
    implementation("net.fabricmc:fabric-language-kotlin:${property("fabric_kotlin_version")}")

    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
    withSourcesJar()
}

tasks.processResources {
    val values = mapOf(
        "version" to project.version.toString(),
        "minecraft" to if (compatVersion == "26.1") "~26.1" else "~$minecraftVersion",
    )
    inputs.properties(values)
    filesMatching("fabric.mod.json") {
        expand(values)
    }
}

tasks.test {
    useJUnitPlatform()
}

fabricApi {
    configureTests {
        createSourceSet = true
        modId = "mcmcp-test"
        enableGameTests = false
    }
}

tasks.jar {
    from(rootDir.resolve("../../LICENSE"))
}

// -Psmoke runs the client in a throwaway directory of its own, one per Minecraft version.
if (hasProperty("smoke")) {
    loom.runs.named("client") {
        runDir = "build/smoke/$minecraftVersion"
    }
}

// -Pprod adds prodClient, which runs a packaged jar as a player would. -Pjar=<path> picks another jar.
if (hasProperty("prod")) {
    dependencies {
        "productionRuntimeMods"("net.fabricmc.fabric-api:fabric-api:${property("fabric_api_version")}")
        "productionRuntimeMods"("net.fabricmc:fabric-language-kotlin:${property("fabric_kotlin_version")}")
    }
    tasks.register<net.fabricmc.loom.task.prod.ClientProductionRunTask>("prodClient") {
        runDir = file("build/smoke/${project.property("minecraft_version")}")
        providers.gradleProperty("jar").orNull?.let { mods.setFrom(file(it), configurations.named("productionRuntimeMods")) }
    }
}
