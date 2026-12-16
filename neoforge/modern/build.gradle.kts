// NeoForge builds, from the same sources as the Fabric ones.
//
//   ./gradlew -p neoforge/modern build -Pmc=26.4
//
// The sources go through the same preprocessor as fabric/legacy, see there.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("net.neoforged.moddev") version "2.0.150"
    kotlin("jvm") version "2.5.0"
}

val mc = (findProperty("mc") ?: "26.4").toString()
val mcNumber = mc.split(".").map(String::toInt).let { it[0].let { major -> if (major == 1) 0 else major * 10000 } + it[1] * 100 + it.getOrElse(2) { 0 } }
    .let { if (mc.startsWith("1.")) 10000 + it else it }
val neoForgeVersions = file("neoforge.properties").readLines()
    .filter { "=" in it }
    .associate { it.substringBefore("=") to it.substringAfter("=") }
val neoForgeVersion = neoForgeVersions[mc] ?: error("No NeoForge version for $mc in neoforge.properties")
val javaVersion = when {
    mcNumber >= 260100 -> 25
    mcNumber >= 12005 -> 21
    else -> 17
}

version = (findProperty("modVersion") ?: "0.1.0").toString()
group = "io.github.dnlblasco"
base.archivesName = "mcmcp-neoforge-$mc"
layout.buildDirectory = file("build/$mc")

repositories {
    mavenCentral()
    maven("https://repo.blueva.net/releases") { content { includeGroup("net.blueva") } }
}

neoForge {
    version = neoForgeVersion
    runs {
        register("client") {
            client()
            // -Psmoke runs the client in a throwaway directory of its own, one per Minecraft version.
            if (hasProperty("smoke")) gameDirectory = file("build/smoke/$mc")
        }
    }
    if (!providers.gradleProperty("jar").isPresent) mods {
        register("mcmcp") {
            sourceSet(sourceSets.main.get())
        }
    }
}

dependencies {
    val libraries = listOf("net.blueva:luak-core-jvm:26.14", "org.jetbrains.kotlin:kotlin-stdlib:2.5.0")
    for (library in libraries) {
        implementation(library)
        jarJar(library)
        // Before 1.21.9, libraries that are not mods have to be put on the game classpath of dev runs explicitly.
        if (mcNumber < 12109 && !providers.gradleProperty("jar").isPresent) "additionalRuntimeClasspath"(library)
    }
}

// Plain renames between versions, applied to every source file for versions older than the number.
val renames = listOf(
    260100 to ("\"alignWithEntity\"" to "\"setup\""),
    11901 to ("import net.minecraft.client.gui.components.MultiLineEditBox\n" to ""),
    11901 to ("MultiLineEditBox" to "EditBox"),
    11903 to ("fun updateWidgetNarration(" to "fun updateNarration("),
    12100 to ("gui.screens.options.OptionsScreen" to "gui.screens.OptionsScreen"),
    12111 to ("resources.Identifier" to "resources.ResourceLocation"),
    12111 to ("Identifier.tryParse" to "ResourceLocation.tryParse"),
    12111 to ("Identifier.fromNamespaceAndPath" to "ResourceLocation.fromNamespaceAndPath"),
    12111 to (".identifier()" to ".location()"),
    260100 to ("GuiGraphicsExtractor" to "GuiGraphics"),
    260100 to ("graphics.text(" to "graphics.drawString("),
    260100 to ("handleContainerInput" to "handleInventoryMouseClick"),
    260100 to ("ContainerInput" to "ClickType"),
    12000 to ("net.minecraft.client.gui.GuiGraphics" to "io.github.dnlblasco.mcmcp.compat.GuiGraphics"),
    12000 to ("onGround()" to "isOnGround"),
    12000 to (".level()" to ".level"),
    11904 to ("net.minecraft.client.gui.components.StringWidget" to "io.github.dnlblasco.mcmcp.compat.StringWidget"),
    11904 to ("import net.minecraft.client.gui.layouts.LayoutElement\n" to ""),
    11904 to ("LayoutElement" to "AbstractWidget"),
    11903 to ("import net.minecraft.core.registries.Registries\n" to ""),
    11903 to ("net.minecraft.core.registries.BuiltInRegistries" to "net.minecraft.core.Registry"),
    11903 to ("BuiltInRegistries." to "Registry."),
    11903 to ("Registries.BLOCK" to "Registry.BLOCK_REGISTRY"),
    11903 to ("Button.builder(" to "io.github.dnlblasco.mcmcp.compat.buttonBuilder("),
    11903 to ("client.fps)" to "client.fpsString.substringBefore(' ').toIntOrNull() ?: 0)"),
).filter { mcNumber < it.first }.map { it.second }

fun rename(text: String): String = renames.fold(text) { result, (from, to) -> result.replace(from, to) }

fun preprocess(text: String, name: String): String {
    class Frame(val parentActive: Boolean, var taken: Boolean, var active: Boolean)

    fun evaluate(condition: String): Boolean = condition.split("||").any { alternative ->
        alternative.split("&&").all { term ->
            val match = Regex("""^\s*MC\s*(>=|<=|==|!=|<|>)\s*(\d+)\s*$""").find(term) ?: error("$name: cannot read condition '$condition'")
            val value = match.groupValues[2].toInt()
            when (match.groupValues[1]) {
                ">=" -> mcNumber >= value
                "<=" -> mcNumber <= value
                "==" -> mcNumber == value
                "!=" -> mcNumber != value
                "<" -> mcNumber < value
                else -> mcNumber > value
            }
        }
    }

    val stack = ArrayDeque<Frame>()
    return text.replace("\r\n", "\n").split("\n").joinToString("\n") { line ->
        val trimmed = line.trimStart()
        val active = stack.all { it.active }
        when {
            trimmed.startsWith("//#if ") -> {
                val result = evaluate(trimmed.removePrefix("//#if "))
                stack.addLast(Frame(active, result, result))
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
    }.also { check(stack.isEmpty()) { "$name: //#if without //#endif" } }
}

val root = rootDir.resolve("../..").normalize()
val compatSources = if (mcNumber >= 260100) {
    root.resolve("common/compat/" + if (mc.startsWith("26.1")) "26.1" else mc)
} else {
    root.resolve("common/older/src")
}
val preprocessSources by tasks.registering {
    // Later directories replace files with the same path in earlier ones.
    val inputDirs = listOf(root.resolve("common/src/main"), compatSources, file("src"))
    val own = file("src")
    val output = layout.buildDirectory.dir("preprocessed")
    val number = mcNumber
    inputDirs.forEach { inputs.dir(it) }
    inputs.property("mc", number)
    outputs.dir(output)
    doLast {
        val out = output.get().asFile
        out.deleteRecursively()
        for (dir in inputDirs) {
            dir.walkTopDown().filter { it.isFile }.forEach { source ->
                val path = source.relativeTo(dir).invariantSeparatorsPath
                val fabricOnly = dir != own && ("/mcmcp/platform/" in path || path == "resources/fabric.mod.json")
                if (!fabricOnly) {
                    val target = out.resolve(path)
                    target.parentFile.mkdirs()
                    if (source.extension in setOf("kt", "java", "json")) {
                        target.writeText(rename(preprocess(source.readText(), source.name)))
                    } else {
                        source.copyTo(target, overwrite = true)
                    }
                }
            }
        }
    }
}

val preprocessed = layout.buildDirectory.dir("preprocessed")
sourceSets.main {
    java.setSrcDirs(listOf(preprocessed.map { it.dir("java") }))
    resources.setSrcDirs(listOf(preprocessed.map { it.dir("resources") }))
}
kotlin.sourceSets.main {
    kotlin.setSrcDirs(listOf(preprocessed.map { it.dir("kotlin") }, preprocessed.map { it.dir("java") }))
}
tasks.matching { it.name in setOf("compileKotlin", "compileJava", "processResources", "sourcesJar") }.configureEach {
    dependsOn(preprocessSources)
}

java {
    // Older NeoForge releases cannot run on a newer Java than their own.
    toolchain.languageVersion = JavaLanguageVersion.of(javaVersion)
}
kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.fromTarget(javaVersion.toString())
        freeCompilerArgs.add("-Xjdk-release=$javaVersion")
    }
}
tasks.withType<JavaCompile>().configureEach {
    options.release = javaVersion
}

tasks.processResources {
    val values = mapOf("version" to project.version.toString(), "minecraft" to mc)
    val java = javaVersion
    val mixins = listOf("MinecraftMixin") + if (mcNumber < 260100) listOf("GameRendererMixin") else emptyList()
    inputs.property("mixins", mixins)
    inputs.properties(values)
    inputs.property("java", java)
    // NeoForge read the same file as Forge, with its older syntax, until 20.5.
    val legacyToml = mcNumber < 12005
    inputs.property("legacyToml", legacyToml)
    filesMatching("META-INF/*mods.toml") {
        expand(values)
        if (legacyToml) {
            name = "mods.toml"
        }
    }
    filesMatching("mcmcp.mixins.json") {
        filter { line: String -> line.replace("JAVA_25", "JAVA_$java").replace("\"MinecraftMixin\"", mixins.joinToString { "\"$it\"" }) }
    }
}

tasks.jar {
    from(root.resolve("LICENSE"))
}

// -Pjar=<path> makes runClient load that jar from the mods directory, as a player would, instead of these sources.
providers.gradleProperty("jar").orNull?.let { jar ->
    sourceSets.main {
        java.setSrcDirs(emptyList<File>())
        resources.setSrcDirs(emptyList<File>())
    }
    kotlin.sourceSets.main { kotlin.setSrcDirs(emptyList<File>()) }
    tasks.matching { it.name == "runClient" }.configureEach {
        doFirst {
            val mods = file("build/smoke/$mc/mods")
            mods.deleteRecursively()
            mods.mkdirs()
            file(jar).copyTo(mods.resolve(file(jar).name))
        }
    }
}
