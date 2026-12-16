// Forge builds for Minecraft 1.8 to 1.13.2, which have their own game layer under src/ and share
// everything that does not touch the game with the main build.
//
//   ./gradlew -p forge/classic build -Pmc=1.12.2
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

// The shared code is written for a newer Gson than the one most of these versions ship with.
configurations.configureEach {
    resolutionStrategy.force("com.google.code.gson:gson:2.8.9")
}

dependencies {
    shaded("com.google.code.gson:gson:2.8.9")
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

val mcNumber = mc.split(".").map(String::toInt).let { 10000 + it[1] * 100 + it.getOrElse(2) { 0 } }

// Lines between //#if MC >= N, //#else and //#endif are kept or dropped by version. Code for a branch that is not the
// default one is commented out with //$$.
fun preprocess(text: String, name: String): String {
    class Frame(var taken: Boolean, var active: Boolean)

    fun evaluate(condition: String): Boolean {
        val match = Regex("""^\s*MC\s*(>=|<)\s*(\d+)\s*$""").find(condition) ?: error("$name: cannot read condition '$condition'")
        val value = match.groupValues[2].toInt()
        return if (match.groupValues[1] == ">=") mcNumber >= value else mcNumber < value
    }

    val stack = ArrayDeque<Frame>()
    return text.replace("\r\n", "\n").split("\n").joinToString("\n") { line ->
        val trimmed = line.trimStart()
        val active = stack.all { it.active }
        when {
            trimmed.startsWith("//#if ") -> {
                val result = evaluate(trimmed.removePrefix("//#if "))
                stack.addLast(Frame(result, result))
                ""
            }
            trimmed.startsWith("//#elseif ") -> {
                val frame = stack.last()
                frame.active = !frame.taken && evaluate(trimmed.removePrefix("//#elseif "))
                frame.taken = frame.taken || frame.active
                ""
            }
            trimmed.startsWith("//#else") -> {
                val frame = stack.last()
                frame.active = !frame.taken
                frame.taken = true
                ""
            }
            trimmed.startsWith("//#endif") -> {
                stack.removeLast()
                ""
            }
            !active -> ""
            trimmed.startsWith("//$$") -> line.replaceFirst(Regex("""//\$\$ ?"""), "")
            else -> line
        }
    }
}

// Classes and constants that had another name before 1.9.
val oldNames = listOf(
    "net.minecraft.util.math.BlockPos" to "net.minecraft.util.BlockPos",
    "net.minecraft.util.math.Vec3d" to "net.minecraft.util.Vec3",
    "net.minecraft.util.math.RayTraceResult" to "net.minecraft.util.MovingObjectPosition",
    "net.minecraft.util.text.ITextComponent" to "net.minecraft.util.IChatComponent",
    "net.minecraft.util.text.TextComponentString" to "net.minecraft.util.ChatComponentText",
    "net.minecraft.util.text.TextComponentTranslation" to "net.minecraft.util.ChatComponentTranslation",
    "net.minecraft.inventory.ClickType" to "io.github.dnlblasco.mcmcp.game.ClickType",
    "Vec3d" to "Vec3",
    "RayTraceResult.Type" to "MovingObjectPosition.MovingObjectType",
    "RayTraceResult" to "MovingObjectPosition",
    "ITextComponent" to "IChatComponent",
    "TextComponentString" to "ChatComponentText",
    "TextComponentTranslation" to "ChatComponentTranslation",
    "Block.REGISTRY" to "Block.blockRegistry",
    "Blocks.AIR" to "Blocks.air",
    "Blocks.CACTUS" to "Blocks.cactus",
    "BlockMaterial.FIRE" to "BlockMaterial.fire",
).map { (from, to) -> Regex("""(?<![\w])""" + Regex.escape(from) + """(?!\w)""") to to }

fun renameOld(text: String): String =
    if (mcNumber >= 10900) text else oldNames.fold(text) { result, (from, to) -> from.replace(result, to) }

val preprocessSources by tasks.registering {
    // Later directories replace files with the same path in earlier ones.
    val inputDirs = listOfNotNull(file("src/kotlin"), file("src/kotlin-1.13").takeIf { mcNumber >= 11300 })
    val output = layout.buildDirectory.dir("preprocessed")
    inputDirs.forEach { inputs.dir(it) }
    inputs.property("mc", mcNumber)
    outputs.dir(output)
    doLast {
        val out = output.get().asFile
        out.deleteRecursively()
        for (input in inputDirs) {
            input.walkTopDown().filter { it.isFile }.forEach { source ->
                val target = out.resolve(source.relativeTo(input).path)
                target.parentFile.mkdirs()
                target.writeText(renameOld(preprocess(source.readText(), source.name)))
            }
        }
    }
}

val sharedSources by tasks.registering(Sync::class) {
    into(layout.buildDirectory.dir("shared"))
    from(root.resolve("common/src/main/kotlin")) {
        include("**/transport/**", "**/protocol/**", "**/bridge/**", "**/builder/**", "**/script/**", "**/tools/**", "**/game/path/**")
        exclude("**/tools/GameTools.kt", "**/tools/ScreenTools.kt")
    }
}

sourceSets.main {
    kotlin.setSrcDirs(listOf<Any>(preprocessSources, sharedSources))
    resources.setSrcDirs(listOf(file(if (mcNumber >= 11300) "src/resources-1.13" else "src/resources")))
}

tasks.processResources {
    val values = mapOf("version" to project.version.toString(), "minecraft" to mc)
    inputs.properties(values)
    filesMatching(listOf("mcmod.info", "META-INF/mods.toml")) { expand(values) }
}

tasks.shadowJar {
    archiveClassifier = "dev"
    destinationDirectory = layout.buildDirectory.dir("devlibs")
    configurations = listOf(shaded)
    listOf("kotlin", "net.blueva", "com.google.gson", "org.intellij.lang.annotations", "org.jetbrains.annotations").forEach {
        relocate(it, "io.github.dnlblasco.mcmcp.shadow.$it")
    }
    // The class scanner of these versions of Forge stops at anything newer than Java 8.
    exclude("META-INF/versions/**", "module-info.class", "**/module-info.class")
    from(root.resolve("LICENSE"))
    mergeServiceFiles()
    doLast {
        ZipFile(archiveFile.get().asFile).use { jar ->
            val required = listOf(if (mcNumber >= 11300) "META-INF/mods.toml" else "mcmod.info", "io/github/dnlblasco/mcmcp/platform/ForgeEntrypoint.class")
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
        // -Pjar=<path> loads that jar instead of these sources. It has to use the names of the development game.
        val underTest = providers.gradleProperty("jar").orNull?.let { file(it) }
        if (underTest != null) {
            doFirst {
                classpath = classpath.minus(sourceSets.main.get().output).plus(files(underTest))
            }
        } else if (providers.gradleProperty("publishedJar").isPresent) {
            doFirst {
                classpath = classpath.minus(sourceSets.main.get().output)
            }
        } else if (mcNumber < 10900) {
            // Forge for 1.8 cannot load a mod that is spread over several directories.
            dependsOn(tasks.shadowJar)
            doFirst {
                classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.shadowJar.get().archiveFile))
            }
        }
        javaLauncher.set(null as JavaLauncher?)
        setExecutable(
            System.getenv("MCMCP_JAVA8")
                ?: (System.getProperty("user.home") + "/AppData/Local/Packages/Microsoft.4297127D64EC6_8wekyb3d8bbwe/LocalCache/Local/runtime/jre-legacy/windows-x64/jre-legacy/bin/java.exe"),
        )
        if (project.hasProperty("smoke")) {
            workingDir = file("build/smoke/$mc").apply { mkdirs() }
            // The OpenAL of the oldest versions crashes with some current audio devices, and tests need no sound.
            environment("ALSOFT_DRIVERS", "null")
        }
    }
}

if (providers.gradleProperty("jar").isPresent) {
    sourceSets.main {
        java.setSrcDirs(emptyList<File>())
        resources.setSrcDirs(emptyList<File>())
    }
    kotlin.sourceSets.main { kotlin.setSrcDirs(emptyList<File>()) }
}

// -PpublishedJar=<path> runs a jar as it is published, with the names of the real game, remapped to the development ones.
providers.gradleProperty("publishedJar").orNull?.let { jar ->
    sourceSets.main {
        java.setSrcDirs(emptyList<File>())
        resources.setSrcDirs(emptyList<File>())
    }
    kotlin.sourceSets.main { kotlin.setSrcDirs(emptyList<File>()) }
    val source = file(jar)
    // The remapped jar is cached by name, and it differs for every version of the game.
    val version = source.lastModified().toString() + "-" + mc.replace(".", "")
    val repository = file("build/jar-under-test")
    val published = repository.resolve("test/mcmcp/$version")
    published.mkdirs()
    source.copyTo(published.resolve("mcmcp-$version.jar"), overwrite = true)
    published.resolve("mcmcp-$version.pom").writeText("<project><modelVersion>4.0.0</modelVersion><groupId>test</groupId><artifactId>mcmcp</artifactId><version>$version</version></project>")
    repositories.maven(repository)
    dependencies { add("modImplementation", "test:mcmcp:$version") }
}
