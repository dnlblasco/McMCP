// Forge builds for 1.20.2 and newer, from the same sources as the Fabric ones.
//
//   ./gradlew -p versions/forge build -Pmc=26.4
//
// The sources go through the same preprocessor as versions/fabric-remap, see there.
import java.util.zip.GZIPInputStream
import java.util.zip.ZipFile
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("net.minecraftforge.gradle") version "[7.0.17,8)"
    kotlin("jvm") version "2.5.0"
    id("com.gradleup.shadow") version "9.6.1"
    id("net.minecraftforge.renamer") version "1.2.0" apply false
}

val mc = (findProperty("mc") ?: "26.4").toString()
val mcNumber = mc.split(".").map(String::toInt).let { it[0].let { major -> if (major == 1) 0 else major * 10000 } + it[1] * 100 + it.getOrElse(2) { 0 } }
    .let { if (mc.startsWith("1.")) 10000 + it else it }
val forgeVersions = file("forge.properties").readLines()
    .filter { "=" in it }
    .associate { it.substringBefore("=") to it.substringAfter("=") }
val forgeVersion = forgeVersions[mc] ?: error("No Forge version for $mc in forge.properties")
// Until 1.20.6 the game runs on SRG member names, so the jar has to be translated to them.
val usesSrg = mcNumber < 12006
if (usesSrg) {
    apply(plugin = "net.minecraftforge.renamer")
}
val javaVersion = when {
    mcNumber >= 260100 -> 25
    mcNumber >= 12005 -> 21
    else -> 17
}

version = (findProperty("modVersion") ?: "0.1.0").toString()
group = "io.github.dnlblasco"
base.archivesName = "mcmcp-forge-$mc"
layout.buildDirectory = file("build/$mc")

minecraft {
    runs {
        register("client") {
            // -Psmoke runs the client in a throwaway directory of its own, one per Minecraft version.
            workingDir = layout.projectDirectory.dir(if (hasProperty("smoke")) "build/smoke/$mc" else "run")
            if (mc == "1.20.2") {
                // The launcher of Forge 48 has to be told where the mod is, libraries included.
                val libraries = configurations.detachedConfiguration(
                    dependencies.create("net.blueva:luak-core-jvm:26.14"),
                    dependencies.create("org.jetbrains.kotlin:kotlin-stdlib:2.5.0"),
                ).files.filter { it.name.startsWith("kotlin-stdlib-") || it.name.startsWith("luak-core-jvm-") }
                val paths = listOf(layout.buildDirectory.dir("sourceSets/main").get().asFile) + libraries
                environment("MOD_CLASSES", paths.joinToString(File.pathSeparator) { "mcmcp%%" + it.absolutePath })
            }
        }
    }
}

repositories {
    minecraft.mavenizer(this)
    maven(fg.forgeMaven)
    maven(fg.minecraftLibsMaven)
    mavenCentral()
    maven("https://repo.blueva.net/releases") { content { includeGroup("net.blueva") } }
}

dependencies {
    val forgeDependency = minecraft.dependency("net.minecraftforge:forge:$forgeVersion")
    implementation(forgeDependency)
    if (usesSrg) {
        project.extra["srgFile"] = (forgeDependency as net.minecraftforge.gradle.MavenizerInstance).toSrgFile
        annotationProcessor("org.spongepowered:mixin:0.8.5:processor")
    }
    implementation("net.blueva:luak-core-jvm:26.14")
    implementation("org.jetbrains.kotlin:kotlin-stdlib:2.5.0")
    if (mc == "1.21") {
        // The launcher of Forge 51 needs this version, and something in development asks for a newer one.
        configurations.all { resolutionStrategy.force("net.sf.jopt-simple:jopt-simple:5.0.4") }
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

// Forge only ships MixinExtras since 1.21.10. Before that the same hooks are plain redirects.
val withoutMixinExtras = listOf(
    "com.llamalad7.mixinextras.injector.ModifyExpressionValue" to "org.spongepowered.asm.mixin.injection.Redirect",
    "@ModifyExpressionValue(" to "@Redirect(",
    "pauseOnLostFocus(boolean original)" to "pauseOnLostFocus(net.minecraft.client.Options options)",
    "return original && !" to "return options.pauseOnLostFocus && !",
    "isMouseGrabbed(boolean original)" to "isMouseGrabbed(net.minecraft.client.MouseHandler handler)",
    "return original || " to "return handler.isMouseGrabbed() || ",
).takeIf { mcNumber < 12110 }.orEmpty()

fun rename(text: String): String =
    (renames + withoutMixinExtras).fold(text) { result, (from, to) -> result.replace(from, to) }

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
    root.resolve("src/compat/" + if (mc.startsWith("26.1")) "26.1" else mc)
} else {
    root.resolve("versions/fabric-remap/src")
}
val preprocessSources by tasks.registering {
    // Later directories replace files with the same path in earlier ones.
    val inputDirs = listOf(root.resolve("src/main"), compatSources, file("src"))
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
// Forge loads a mod in development from a single directory, so classes and resources all go to the same one.
val modOutput = layout.buildDirectory.dir("sourceSets/main")
sourceSets.main {
    output.setResourcesDir(modOutput)
    java.destinationDirectory.set(modOutput)
}
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().matching { it.name == "compileKotlin" }.configureEach {
    destinationDirectory.set(modOutput)
}
// Three tasks share that directory. The compilers clear it when they start from scratch, so resources go in last.
tasks.matching { it.name == "compileJava" }.configureEach { dependsOn(tasks.matching { it.name == "compileKotlin" }) }
tasks.processResources { dependsOn(tasks.matching { it.name in setOf("compileKotlin", "compileJava") }) }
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
    filesMatching("META-INF/*mods.toml") {
        expand(values)
    }
    filesMatching("mcmcp.mixins.json") {
        filter { line: String -> line.replace("JAVA_25", "JAVA_$java").replace("\"MinecraftMixin\"", mixins.joinToString { "\"$it\"" }) }
    }
}

// Forge wants every mod to describe its resource pack.
val packMeta = layout.buildDirectory.file("pack/pack.mcmeta")
val writePackMeta by tasks.registering {
    val format = if (mcNumber >= 12109) """"min_format": 65, "max_format": 9999""" else """"pack_format": 15"""
    inputs.property("format", format)
    outputs.file(packMeta)
    doLast { packMeta.get().asFile.writeText("""{"pack": {"description": "McMCP", $format}}""") }
}
tasks.processResources { from(writePackMeta) }

tasks.jar {
    manifest.attributes("MixinConfigs" to "mcmcp.mixins.json")
    from(root.resolve("LICENSE"))
}

// Forge has no good way to share libraries between mods, so ours travel inside the jar under our own package.
tasks.jar {
    archiveClassifier = "slim"
}
tasks.shadowJar {
    archiveClassifier = ""
    configurations = emptyList()
    from({
        project.configurations.runtimeClasspath.get()
            .filter { file -> listOf("kotlin-stdlib-", "luak-core-jvm-").any { file.name.startsWith(it) } }
            .map { zipTree(it) }
    })
    exclude("META-INF/versions/**", "META-INF/maven/**", "META-INF/*.kotlin_module", "module-info.class", "META-INF/services/**")
    relocate("kotlin", "io.github.dnlblasco.mcmcp.shadow.kotlin")
    relocate("net.blueva.luak", "io.github.dnlblasco.mcmcp.shadow.luak")
    manifest.attributes("MixinConfigs" to "mcmcp.mixins.json")
    from(root.resolve("LICENSE"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}
if (usesSrg) {
    @Suppress("UNCHECKED_CAST")
    val srgFile = extra["srgFile"] as Provider<File>
    val renamer = the<net.minecraftforge.renamer.gradle.RenamerExtension>()
    renamer.mappings(srgFile)
    renamer.enableMixinRefmaps {
        config("mcmcp.mixins.json")
        source(sourceSets.main.get(), "mcmcp.refmap.json")
    }
    // The few things the mod looks up by name need a table.
    val generateNames by tasks.registering {
        val output = layout.buildDirectory.dir("names")
        inputs.files(srgFile)
        outputs.dir(output)
        doLast {
            val fieldOwners = setOf(
                "net/minecraft/client/gui/screens/DisconnectedScreen",
                "net/minecraft/client/gui/screens/ConnectScreen",
                "net/minecraft/client/gui/components/AbstractWidget",
            )
            val file = srgFile.get()
            val stream = file.inputStream().let { if (file.name.endsWith(".gz")) GZIPInputStream(it) else it }
            val table = StringBuilder()
            var owner = ""
            var fields = 0
            for (line in stream.bufferedReader().readLines().drop(1)) {
                if (!line.startsWith("\t")) {
                    owner = line.substringBefore(" ")
                    continue
                }
                if (line.startsWith("\t\t")) continue
                val parts = line.trim().split(" ")
                when {
                    parts.size >= 2 && parts[1].startsWith("f_") && owner in fieldOwners -> {
                        table.appendLine("f\t${owner.replace('/', '.')}\t${parts[0]}\t${parts[1]}")
                        fields++
                    }
                    parts.size >= 3 && parts[2].startsWith("m_") && owner == "net/minecraft/client/Options" ->
                        table.appendLine("m\t${parts[2]}\t${parts[0]}")
                }
            }
            check(fields > 0 && table.contains("m\t")) { "Could not read SRG names from $file" }
            output.get().asFile.resolve("mcmcp-names.tsv").writeText(table.toString())
        }
    }
    tasks.processResources {
        from(generateNames)
        filesMatching("mcmcp.mixins.json") {
            filter { line: String -> line.replace("\"required\": true,", "\"required\": true,\n  \"refmap\": \"mcmcp.refmap.json\",") }
        }
    }
    tasks.shadowJar {
        dependsOn(tasks.compileJava)
        from(layout.buildDirectory.file("tmp/compileJava/compileJava-refmap.json")) { rename { "mcmcp.refmap.json" } }
        archiveClassifier = "dev"
    }
    val renamed = renamer.classes("renameShadowJar", tasks.shadowJar) {
        archiveClassifier = ""
    }
    tasks.assemble {
        dependsOn(renamed)
    }
} else {
    tasks.assemble {
        dependsOn(tasks.shadowJar)
    }
}

// A jar without these loads as nothing at all, and nothing else would notice.
tasks.shadowJar {
    doLast {
        ZipFile(archiveFile.get().asFile).use { jar ->
            val required = listOf("META-INF/mods.toml", "pack.mcmeta", "mcmcp.mixins.json")
            val missing = required.filter { jar.getEntry(it) == null }
            check(missing.isEmpty()) { "The jar is missing $missing" }
        }
    }
}
