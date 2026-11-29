plugins {
    id("net.fabricmc.fabric-loom")
    kotlin("jvm")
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
    val version = project.version.toString()
    inputs.property("version", version)
    filesMatching("fabric.mod.json") {
        expand("version" to version)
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
    from("LICENSE")
}
