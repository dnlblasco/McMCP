// Forge builds for the versions of Minecraft before 1.13, which have their own game layer under src/ and share
// everything that does not touch the game with the main build.
//
//   ./gradlew -p versions/forge-classic build -Pmc=1.12.2
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.zip.ZipFile

plugins {
    kotlin("jvm") version "2.5.0"
    id("xyz.wagyourtail.unimined") version "1.4.1"
    id("com.gradleup.shadow") version "9.6.1"
}

val mc = (findProperty("mc") ?: "1.12.2").toString()
val entry = file("versions.properties").readLines()
    .firstOrNull { it.startsWith("$mc=") }?.substringAfter("=")?.split(" ")
    ?: error("No Forge version for $mc in versions.properties")
val (forgeVersion, mappingChannel, mappingVersion) = entry

version = (findProperty("modVersion") ?: "0.1.0").toString()
group = "io.github.dnlblasco"
base.archivesName = "mcmcp-forge-$mc"
layout.buildDirectory = file("build/$mc")

java {
    toolchain.languageVersion = JavaLanguageVersion.of(17)
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 8
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_1_8
        freeCompilerArgs.add("-Xjdk-release=1.8")
    }
}

repositories {
    maven("https://repo.blueva.net/releases") { content { includeGroup("net.blueva") } }
    mavenCentral()
}

val shaded: Configuration by configurations.creating
configurations.implementation { extendsFrom(shaded) }

dependencies {
    shaded("org.jetbrains.kotlin:kotlin-stdlib:2.5.0")
    shaded("net.blueva:luak-core-jvm:26.14") { exclude(group = "com.google.code.gson") }
}

unimined.minecraft {
    version(mc)
    side("combined")
    mappings {
        searge()
        mcp(mappingChannel, mappingVersion)
    }
    minecraftForge {
        loader(forgeVersion)
    }
    defaultRemapJar = false
    remap(tasks.shadowJar.get()) {
        asJar { archiveClassifier.set("") }
    }
}

val root = rootDir.resolve("../..").normalize()

val sharedSources by tasks.registering(Sync::class) {
    into(layout.buildDirectory.dir("shared"))
    from(root.resolve("src/main/kotlin")) {
        include("**/transport/**", "**/protocol/**", "**/bridge/**", "**/builder/**", "**/script/**", "**/tools/**", "**/game/path/**")
        exclude("**/tools/GameTools.kt", "**/tools/ScreenTools.kt")
    }
}

sourceSets.main {
    kotlin.setSrcDirs(listOf<Any>(file("src/kotlin"), sharedSources))
    resources.setSrcDirs(listOf(file("src/resources")))
}

tasks.processResources {
    val values = mapOf("version" to project.version.toString(), "minecraft" to mc)
    inputs.properties(values)
    filesMatching("mcmod.info") { expand(values) }
}

tasks.shadowJar {
    archiveClassifier = "dev"
    destinationDirectory = layout.buildDirectory.dir("devlibs")
    configurations = listOf(shaded)
    listOf("kotlin", "net.blueva", "org.intellij.lang.annotations", "org.jetbrains.annotations").forEach {
        relocate(it, "io.github.dnlblasco.mcmcp.shadow.$it")
    }
    // The class scanner of these versions of Forge stops at anything newer than Java 8.
    exclude("META-INF/versions/**", "module-info.class", "**/module-info.class")
    from(root.resolve("LICENSE"))
    mergeServiceFiles()
    doLast {
        ZipFile(archiveFile.get().asFile).use { jar ->
            val required = listOf("mcmod.info", "io/github/dnlblasco/mcmcp/platform/ForgeEntrypoint.class")
            val missing = required.filter { jar.getEntry(it) == null }
            check(missing.isEmpty()) { "The jar is missing $missing" }
        }
    }
}

tasks.jar {
    archiveClassifier = "slim"
    destinationDirectory = layout.buildDirectory.dir("devlibs")
}

tasks.assemble {
    dependsOn("remapShadowJar")
}

// These versions only run on Java 8. MCMCP_JAVA8 points at its java executable; without it the one that comes
// with the Minecraft launcher is used.
tasks.withType<JavaExec>().configureEach {
    if (name.startsWith("runClient")) {
        javaLauncher.set(null as JavaLauncher?)
        setExecutable(
            System.getenv("MCMCP_JAVA8")
                ?: (System.getProperty("user.home") + "/AppData/Local/Packages/Microsoft.4297127D64EC6_8wekyb3d8bbwe/LocalCache/Local/runtime/jre-legacy/windows-x64/jre-legacy/bin/java.exe"),
        )
        if (project.hasProperty("smoke")) workingDir = file("build/smoke/$mc").apply { mkdirs() }
    }
}
