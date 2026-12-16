// Forge builds for the versions that run on SRG names, from the same sources as the Fabric ones.
//
//   ./gradlew -p forge/legacy build -Pmc=1.20.1
//
// The sources go through the same preprocessor as fabric/legacy, see there.
import java.util.zip.ZipFile
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("net.neoforged.moddev.legacyforge") version "2.0.150"
    kotlin("jvm") version "2.5.0"
    id("com.gradleup.shadow") version "9.6.1"
}

val mc = (findProperty("mc") ?: "1.20.1").toString()
val mcNumber = mc.split(".").map(String::toInt).let { it[0].let { major -> if (major == 1) 0 else major * 10000 } + it[1] * 100 + it.getOrElse(2) { 0 } }
    .let { if (mc.startsWith("1.")) 10000 + it else it }
// NeoForge 1.20.1 is still a drop-in fork of Forge, built the same way: -Ploader=neoforge.
val loaderName = (findProperty("loader") ?: "forge").toString()
val forgeVersions = file("forge.properties").readLines()
    .filter { "=" in it }
    .associate { it.substringBefore("=") to it.substringAfter("=") }
val forgeVersion = forgeVersions[mc] ?: error("No Forge version for $mc in forge.properties")
val javaVersion = when {
    mcNumber >= 260100 -> 25
    mcNumber >= 12005 -> 21
    mcNumber >= 11800 -> 17
    else -> 16
}

version = (findProperty("modVersion") ?: "0.1.0").toString()
group = "io.github.dnlblasco"
base.archivesName = "mcmcp-$loaderName-$mc"
layout.buildDirectory = file("build/$mc")

legacyForge {
    if (loaderName == "neoforge") {
        enable {
            neoForgeVersion = "1.20.1-47.1.106"
        }
    } else {
        version = forgeVersion
    }
    runs {
        register("client") {
            client()
            if (mc == "1.18.1" || mc == "1.17.1") {
                // Forge 39 predates the Java 17 updates that closed this.
                jvmArgument("--add-opens=java.base/java.lang.invoke=cpw.mods.securejarhandler")
            }
            // -Psmoke runs the client in a throwaway directory of its own, one per Minecraft version.
            gameDirectory = file(if (hasProperty("smoke")) "build/smoke/$mc" else "run")
        }
    }
    if (!providers.gradleProperty("jar").isPresent) mods {
        register("mcmcp") {
            sourceSet(sourceSets.main.get())
        }
    }
}

mixin {
    add(sourceSets.main.get(), "mcmcp.refmap.json")
    config("mcmcp.mixins.json")
}

repositories {
    mavenCentral()
    maven("https://repo.blueva.net/releases") { content { includeGroup("net.blueva") } }
}

dependencies {
    annotationProcessor("org.spongepowered:mixin:0.8.5:processor")
    for (library in listOf("net.blueva:luak-core-jvm:26.14", "org.jetbrains.kotlin:kotlin-stdlib:2.5.0")) {
        implementation(library)
        if (!providers.gradleProperty("jar").isPresent) "additionalRuntimeClasspath"(library)
    }
}

// Plain renames between versions, applied to every source file for versions older than the number.
val renames = listOf(
    260100 to ("\"alignWithEntity\"" to "\"setup\""),
    11900 to ("Component.literal(" to "net.minecraft.network.chat.TextComponent("),
    11900 to ("Component.translatable(" to "net.minecraft.network.chat.TranslatableComponent("),
    11900 to ("rebuildWidgets()" to "init(minecraft!!, width, height)"),
    11900 to ("import net.minecraft.network.chat.contents.TranslatableContents\n" to ""),
    11900 to ("(message.contents as? TranslatableContents)" to "(message as? net.minecraft.network.chat.TranslatableComponent)"),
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
    root.resolve("common/compat/" + if (mc.startsWith("26.1")) "26.1" else mc)
} else {
    root.resolve("common/older/src")
}
val preprocessSources by tasks.registering {
    // Later directories replace files with the same path in earlier ones.
    val pre119 = mcNumber < 11900
    val inputDirs = listOfNotNull(
        root.resolve("common/src/main"),
        compatSources,
        root.resolve("common/older/src-pre119").takeIf { pre119 },
        file("src"),
        file("src-pre119").takeIf { pre119 },
    )
    val own = setOf(file("src"), file("src-pre119"))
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
                val fabricOnly = dir !in own && ("/mcmcp/platform/" in path || path == "resources/fabric.mod.json")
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
    // Java 16 is no longer published, so 1.17 is compiled for it and run on 17.
    toolchain.languageVersion = JavaLanguageVersion.of(maxOf(javaVersion, 17))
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

// The game runs on SRG member names, so the few things the mod looks up by name need a table.
val generateNames by tasks.registering {
    val output = layout.buildDirectory.dir("names")
    val mappings = layout.buildDirectory.file("moddev/artifacts/namedToIntermediate.tsrg")
    dependsOn("createMinecraftArtifacts")
    inputs.file(mappings)
    outputs.dir(output)
    doLast {
        val fieldOwners = setOf(
            "net/minecraft/client/gui/screens/DisconnectedScreen",
            "net/minecraft/client/gui/screens/ConnectScreen",
            "net/minecraft/client/gui/components/AbstractWidget",
        )
        val table = StringBuilder()
        var owner = ""
        for (line in mappings.get().asFile.readLines()) {
            if (!line.startsWith("\t")) {
                owner = line.substringBefore(" ")
                continue
            }
            if (line.startsWith("\t\t")) continue
            val parts = line.trim().split(" ")
            when {
                parts.size == 2 && owner in fieldOwners ->
                    table.appendLine("f\t${owner.replace('/', '.')}\t${parts[0]}\t${parts[1]}")
                parts.size == 3 && owner == "net/minecraft/client/Options" && parts[2].startsWith("m_") ->
                    table.appendLine("m\t${parts[2]}\t${parts[0]}")
            }
        }
        output.get().asFile.resolve("mcmcp-names.tsv").writeText(table.toString())
    }
}

tasks.processResources {
    from(generateNames)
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
        filter { line: String -> line.replace("JAVA_25", "JAVA_$java").replace("\"required\": true,", "\"required\": true,\n  \"refmap\": \"mcmcp.refmap.json\",").replace("\"MinecraftMixin\"", mixins.joinToString { "\"$it\"" }) }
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
    dependsOn(tasks.compileJava)
    from(layout.buildDirectory.file("mixin/mcmcp.refmap.json"))
    archiveClassifier = "dev"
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
val reobfShadowJar = obfuscation.reobfuscate(tasks.shadowJar, sourceSets.main.get()) {
    archiveClassifier = ""
}
tasks.assemble {
    dependsOn(reobfShadowJar)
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

// -Pjar=<path> makes runClient load that jar, remapped to the names of the development game, instead of these sources.
providers.gradleProperty("jar").orNull?.let { jar ->
    sourceSets.main {
        java.setSrcDirs(emptyList<File>())
        resources.setSrcDirs(emptyList<File>())
    }
    kotlin.sourceSets.main { kotlin.setSrcDirs(emptyList<File>()) }
    // Only dependencies with coordinates can be remapped, so the jar gets a repository of its own.
    val source = file(jar)
    val version = source.lastModified().toString()
    val repository = file("build/jar-under-test")
    val published = repository.resolve("test/mcmcp/$version")
    published.mkdirs()
    source.copyTo(published.resolve("mcmcp-$version.jar"), overwrite = true)
    published.resolve("mcmcp-$version.pom").writeText("<project><modelVersion>4.0.0</modelVersion><groupId>test</groupId><artifactId>mcmcp</artifactId><version>$version</version></project>")
    repositories.maven(repository)
    dependencies { add("modRuntimeOnly", "test:mcmcp:$version") }
}
