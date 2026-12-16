// Forge builds for 1.20.2 and newer, from the same sources as the Fabric ones.
//
//   ./gradlew -p forge/modern build -Pmc=26.4
//
// The sources go through the same preprocessor as fabric/legacy, see there.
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
    mcNumber >= 11700 -> 17
    else -> 8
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

// Older releases of the launcher call a JDK internal that changed in updates of every Java version.
if (mcNumber in 11502..11604) configurations.configureEach { resolutionStrategy.force("cpw.mods:modlauncher:8.1.3") }

dependencies {
    // Part of the game, but not of what its old Forge artifacts put on the compile classpath.
    if (mcNumber < 11700) compileOnly("org.lwjgl:lwjgl-glfw:3.2.2")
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
    11700 to ("import org.slf4j.LoggerFactory" to "import org.apache.logging.log4j.LogManager"),
    11700 to ("LoggerFactory.getLogger" to "LogManager.getLogger"),
    11700 to ("InputConstants.MOUSE_BUTTON_LEFT" to "0"),
    11700 to ("InputConstants.MOUSE_BUTTON_RIGHT" to "1"),
    11700 to ("InputConstants.MOUSE_BUTTON_MIDDLE" to "2"),
    11700 to ("InputConstants.KEY_RETURN" to "257"),
    11700 to ("InputConstants.KEY_F10" to "299"),
    11700 to ("level.minBuildHeight" to "0"),
    11700 to ("client.gameRenderer.setPanoramicMode(enabled)" to "setPanoramicFov(client, enabled)"),
    11700 to ("override fun updateWidgetNarration(output: net.minecraft.client.gui.narration.NarrationElementOutput) {}" to ""),
    11700 to (".eyePosition" to ".getEyePosition(1.0f)"),
    11700 to ("level.getSectionYFromSectionIndex(index)" to "index"),
    11700 to (".hasBlockEntity()" to ".block.isEntityBlock"),
    11700 to ("Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE or Block.UPDATE_SUPPRESS_DROPS" to "2 or 16 or 32"),
    11700 to ("level.isOutsideBuildHeight(y)" to "(y < 0 || y > 255)"),
    11700 to (" || state.`is`(Blocks.POWDER_SNOW)" to ""),
    11700 to ("renderer.setRenderBlockOutline(false)" to ""),
    11700 to ("renderer.setRenderBlockOutline(true)" to ""),
    11700 to ("element.isActive" to "element.active"),
    11700 to ("element.narration.string" to "\"\""),
    11700 to ("menu.carried" to "client.player!!.inventory.carried"),
    11700 to ("addRenderableWidget(" to "addButton("),
    11700 to ("net.minecraft.client.gui.components.CycleButton" to "io.github.dnlblasco.mcmcp.compat.CycleButton"),
    11700 to ("net.minecraft.client.multiplayer.resolver.ServerAddress" to "net.minecraft.client.multiplayer.ServerAddress"),
    11700 to ("ServerAddress.isValidAddress(address)" to "address.isNotBlank()"),
    11700 to ("ConnectScreen.startConnecting(title, client, ServerAddress.parseString(address), data)" to "Compat.setScreen(client, ConnectScreen(title, client, data))"),
    11700 to ("package io.github.dnlblasco.mcmcp.compat\n\nimport" to "package io.github.dnlblasco.mcmcp.compat\n\nimport"),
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
    11600 to ("import com.mojang.serialization.Codec\n" to ""),
    11600 to ("player.blockPosition()" to "net.minecraft.core.BlockPos(player)"),
    11600 to (" || !section.maybeHas { matches(it) }" to ""),
    11600 to ("it.`is`(block)" to "it.block == block"),
    11600 to ("state.`is`(Blocks.CACTUS)" to "state.block == Blocks.CACTUS"),
    11600 to ("state.`is`(Blocks.MAGMA_BLOCK)" to "state.block == Blocks.MAGMA_BLOCK"),
    11600 to ("state.`is`(Blocks.SWEET_BERRY_BUSH)" to "state.block == Blocks.SWEET_BERRY_BUSH"),
    11600 to ("state.`is`(BlockTags.FIRE)" to "state.block == Blocks.FIRE"),
    11600 to ("state.`is`(BlockTags.CAMPFIRES)" to "state.block == Blocks.CAMPFIRE"),
    11600 to ("state.`is`(BlockTags.FENCE_GATES)" to "state.block is net.minecraft.world.level.block.FenceGateBlock"),
    11600 to ("Vec3.atCenterOf(pos)" to "Vec3(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5)"),
    11600 to ("Vec3.atLowerCornerOf(" to "Vec3("),
    11600 to ("ClipContext.Block.VISUAL" to "ClipContext.Block.OUTLINE"),
    11600 to ("player.isOnGround" to "player.onGround"),
    11600 to ("FLAGS, 512)" to "FLAGS)"),
    11600 to ("import net.minecraft.resources.ResourceKey\n" to ""),
    11600 to ("import net.minecraft.world.level.storage.LevelResource\n" to ""),
    11600 to ("ResourceKey<Level>" to "net.minecraft.world.level.dimension.DimensionType"),
    11600 to ("player.level.dimension().location()" to "net.minecraft.world.level.dimension.DimensionType.getName(player.level.dimension.type)"),
    11600 to ("where.dimension.location()" to "net.minecraft.world.level.dimension.DimensionType.getName(where.dimension)"),
    11600 to ("level.dimension()" to "level.dimension.type"),
    11600 to ("it.dimension()" to "it.dimension.type"),
    11600 to ("where.server?.getWorldPath(LevelResource.ROOT)?.toAbsolutePath()?.normalize()?.toString()" to "where.server?.levelIdName"),
    11600 to ("element.message.string" to "element.message"),
    11600 to ("element.height / 2.0" to "Names.field(AbstractWidget::class.java, \"height\").getInt(element) / 2.0"),
    11600 to ("add(element.height)" to "add(Names.field(AbstractWidget::class.java, \"height\").getInt(element))"),
    11600 to ("net.minecraft.network.chat.TextComponent(\"Port\")" to "\"Port\""),
    11600 to ("font.width(component)" to "font.width(component.string)"),
    11600 to ("font.width(title)" to "font.width(title.coloredString)"),
    11600 to ("font.width(hint)" to "font.width(hint.coloredString)"),
    11600 to ("client.loadLevel(id)" to "client.selectLevel(id, id, null)"),
    11500 to ("renderer.renderLevel(1f, 0L, com.mojang.blaze3d.vertex.PoseStack())" to "renderer.renderLevel(1f, 0L)"),
    11500 to ("ClientLevel" to "MultiPlayerLevel"),
    11500 to ("options.keyShift" to "options.keySneak"),
    11500 to ("it.isDown = true" to "net.minecraft.client.KeyMapping.set(io.github.dnlblasco.mcmcp.platform.Platform.boundKey(it), true)"),
    11500 to ("it.isDown = false" to "net.minecraft.client.KeyMapping.set(io.github.dnlblasco.mcmcp.platform.Platform.boundKey(it), false)"),
    11500 to ("mapping.isDown = true" to "net.minecraft.client.KeyMapping.set(io.github.dnlblasco.mcmcp.platform.Platform.boundKey(mapping), true)"),
    11500 to ("mapping.isDown = false" to "net.minecraft.client.KeyMapping.set(io.github.dnlblasco.mcmcp.platform.Platform.boundKey(mapping), false)"),
    11500 to ("client.options.keyUp.isDown = false" to "net.minecraft.client.KeyMapping.set(io.github.dnlblasco.mcmcp.platform.Platform.boundKey(client.options.keyUp), false)"),
    11500 to ("client.options.keyJump.isDown = false" to "net.minecraft.client.KeyMapping.set(io.github.dnlblasco.mcmcp.platform.Platform.boundKey(client.options.keyJump), false)"),
    11500 to ("options.keyUp.isDown = !last || distance > 0.7 || ticks % 3 == 0" to "net.minecraft.client.KeyMapping.set(io.github.dnlblasco.mcmcp.platform.Platform.boundKey(options.keyUp), !last || distance > 0.7 || ticks % 3 == 0)"),
    11500 to ("options.keyJump.isDown = next.y > player.y + 0.5 && distance < 1.4" to "net.minecraft.client.KeyMapping.set(io.github.dnlblasco.mcmcp.platform.Platform.boundKey(options.keyJump), next.y > player.y + 0.5 && distance < 1.4)"),
    11500 to (" || screen is net.minecraft.client.gui.screens.OptionsSubScreen" to " || listOf(\"VideoSettingsScreen\", \"ControlsScreen\", \"LanguageSelectScreen\", \"ChatOptionsScreen\", \"SoundOptionsScreen\", \"AccessibilityOptionsScreen\", \"SkinCustomizationScreen\", \"MouseSettingsScreen\", \"ResourcePackSelectScreen\").any { name.endsWith(\".\$it\") }"),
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

// Before 1.17 Forge names classes the MCP way (ClientWorld for ClientLevel), with the same member names as
// everyone else. Kotlin sources keep the official names through import aliases, generated from the mappings.
fun mcpClassNames(): Map<String, String> {
    val cache = gradle.gradleUserHomeDir.resolve("caches/minecraftforge/forgegradle/mavenizer/caches")
    val official = cache.resolve("minecraft_tasks/$mc/client_mappings.txt")
    val joined = cache.resolve("mcp/de/oceanlabs/mcp/mcp_config").listFiles().orEmpty()
        .filter { it.name.startsWith("$mc-") }
        .firstNotNullOfOrNull { dir -> dir.resolve("client/data/mappings/joined.tsrg").takeIf { it.isFile } }
        ?: error("No MCP mappings for $mc under $cache")
    val obfToMcp = joined.readLines().filter { it.isNotEmpty() && !it[0].isWhitespace() }
        .map { it.split(" ") }.filter { it.size == 2 }.associate { it[0] to it[1].replace('/', '.') }
    val names = HashMap<String, String>()
    for (line in official.readLines()) {
        if (line.startsWith(" ") || line.startsWith("#") || " -> " !in line) continue
        val name = line.substringBefore(" -> ")
        val obf = line.substringAfter(" -> ").removeSuffix(":").replace('.', '/')
        obfToMcp[obf]?.let { names[name] = it }
    }
    return names
}

val classNames: Map<String, String> by lazy { if (mcNumber < 11700) mcpClassNames() else emptyMap() }

fun mapQualified(name: String): String {
    // Nested classes are written with dots in sources and with dollars in the mappings.
    val parts = name.split('.')
    for (end in parts.size downTo 1) {
        for (split in end downTo 1) {
            val candidate = parts.take(split).joinToString(".") + parts.subList(split, end).joinToString("") { "\$" + it }
            val mapped = classNames[candidate] ?: continue
            return (listOf(mapped.replace('$', '.')) + parts.drop(end)).joinToString(".")
        }
    }
    return name
}

fun useMcpNames(text: String, kotlin: Boolean): String {
    if (classNames.isEmpty()) return text
    val qualified = Regex("""\b(?:net\.minecraft|com\.mojang\.blaze3d)(?:\.\w+)+""")
    val importLine = Regex("""^import ((?:net\.minecraft|com\.mojang\.blaze3d)(?:\.\w+)+);?$""")
    val simpleRenames = ArrayList<Pair<String, String>>()
    val imported = HashMap<String, String>()
    var result = text.split("\n").joinToString("\n") { line ->
        val match = importLine.find(line)
        if (match != null) {
            val name = match.groupValues[1]
            imported[name.substringAfterLast('.')] = name
            val mapped = mapQualified(name)
            val before = name.substringAfterLast('.')
            val after = mapped.substringAfterLast('.')
            when {
                mapped == name -> line
                !kotlin -> "import $mapped;".also { if (before != after) simpleRenames += before to after }
                before == after -> "import $mapped"
                else -> "import $mapped as $before"
            }
        } else if (line.startsWith("package ")) {
            line
        } else {
            qualified.replace(line) { mapQualified(it.value) }
        }
    }
    // Nested classes reached through an import, like ClipContext.Block, can have another name as well.
    for ((simple, name) in imported) {
        result = Regex("""(?<![\w.])$simple\.([A-Z]\w*)""").replace(result) {
            val nested = it.groupValues[1]
            if ("$name\$$nested" in classNames) mapQualified("$name.$nested") else it.value
        }
    }
    // Method descriptors in mixin targets.
    result = Regex("""L((?:net/minecraft|com/mojang/blaze3d)/[\w/$]+);""").replace(result) {
        val mapped = classNames[it.groupValues[1].replace('/', '.')]
        if (mapped == null) it.value else "L" + mapped.replace('.', '/') + ";"
    }
    for ((before, after) in simpleRenames) result = result.replace(Regex("""(?<![\w."])$before\b"""), after)
    return result
}
val compatSources = if (mcNumber >= 260100) {
    root.resolve("common/compat/" + if (mc.startsWith("26.1")) "26.1" else mc)
} else {
    root.resolve("common/older/src")
}
val preprocessSources by tasks.registering {
    // Later directories replace files with the same path in earlier ones.
    val inputDirs = listOfNotNull(
        root.resolve("common/src/main"),
        compatSources,
        root.resolve("common/older/src-pre119").takeIf { mcNumber < 11900 },
        root.resolve("common/older/src-pre117").takeIf { mcNumber < 11700 },
        root.resolve("common/older/src-pre116").takeIf { mcNumber < 11600 },
        root.resolve("common/older/src-pre115").takeIf { mcNumber < 11500 },
        file("src"),
        file("src-pre117").takeIf { mcNumber < 11700 },
        file("src-pre116").takeIf { mcNumber < 11600 },
        file("src-pre115").takeIf { mcNumber < 11500 },
        file("src-nomixin").takeIf { mcNumber < 11502 },
    )
    val own = setOf(file("src"), file("src-pre117"), file("src-pre116"), file("src-pre115"), file("src-nomixin"))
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
                val fabricOnly = dir !in own && ("/mcmcp/platform/" in path || path.endsWith("/ScreenMixin.java") || path.endsWith("/ClientHooks.kt") || (mcNumber < 11502 && "/mcmcp/mixin/" in path) || path == "resources/fabric.mod.json")
                if (!fabricOnly) {
                    val target = out.resolve(path)
                    target.parentFile.mkdirs()
                    if (source.extension in setOf("kt", "java", "json")) {
                        val renamed = rename(preprocess(source.readText(), source.name))
                        target.writeText(if (source.extension == "json") renamed else useMcpNames(renamed, source.extension == "kt"))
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
    // The oldest versions are compiled for Java 8 and run on 17, so no Java 8 has to be installed.
    toolchain.languageVersion = JavaLanguageVersion.of(maxOf(javaVersion, 17))
}
kotlin {
    compilerOptions {
        jvmTarget = if (javaVersion == 8) JvmTarget.JVM_1_8 else JvmTarget.fromTarget(javaVersion.toString())
        freeCompilerArgs.add("-Xjdk-release=" + if (javaVersion == 8) "1.8" else javaVersion.toString())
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
    val format = when {
        mcNumber >= 12109 -> """"min_format": 65, "max_format": 9999"""
        mcNumber >= 11700 -> """"pack_format": 15"""
        mcNumber >= 11600 -> """"pack_format": 6"""
        mcNumber >= 11500 -> """"pack_format": 5"""
        else -> """"pack_format": 4"""
    }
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
            // Before 1.17 the mappings already use the MCP class names, which are also the runtime ones.
            fun runtimeName(name: String) = classNames[name.replace('/', '.')]?.replace('.', '/') ?: name
            val fieldOwners = setOf(
                "net/minecraft/client/gui/screens/DisconnectedScreen",
                "net/minecraft/client/gui/screens/ConnectScreen",
                "net/minecraft/client/gui/components/AbstractWidget",
            ).plus(
                if (mcNumber < 11502) listOf("net/minecraft/client/Camera", "net/minecraft/client/MouseHandler") else emptyList()
            ).map(::runtimeName).toSet()
            val optionsOwner = runtimeName("net/minecraft/client/Options")
            val file = srgFile.get()
            val stream = file.inputStream().let { if (file.name.endsWith(".gz")) GZIPInputStream(it) else it }
            val table = StringBuilder()
            // Screens and widgets are reported to clients of the mod by their official names.
            val officialNames = classNames.entries.associate { (official, mcp) -> mcp to official }
            classNames.forEach { (official, mcp) -> if (official != mcp) table.appendLine("c\t$mcp\t$official") }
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
                    parts.size >= 2 && (parts[1].startsWith("f_") || parts[1].startsWith("field_")) && owner in fieldOwners -> {
                        table.appendLine("f\t${owner.replace('/', '.').let { officialNames[it] ?: it }}\t${parts[0]}\t${parts[1]}")
                        fields++
                    }
                    parts.size >= 3 && (parts[2].startsWith("m_") || parts[2].startsWith("func_")) && owner == optionsOwner ->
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
        // Only the renamed jar works outside of development, so this one stays out of libs.
        destinationDirectory = layout.buildDirectory.dir("devlibs")
    }
    val renamed = renamer.classes("renameShadowJar", tasks.shadowJar) {
        archiveClassifier = ""
        output = layout.buildDirectory.file("libs/${base.archivesName.get()}-$version.jar")
    }
    tasks.assemble {
        dependsOn(renamed)
    }
} else {
    tasks.assemble {
        dependsOn(tasks.shadowJar)
    }
}

// Forge 36 finds a mod folder on the classpath but scans it as if it were a jar, so development runs get the jar.
if (mcNumber < 11700) {
    tasks.withType<JavaExec>().matching { it.name == "runClient" }.configureEach {
        val underTest = providers.gradleProperty("jar").orNull?.let { file(it) }
        if (underTest == null) dependsOn(tasks.shadowJar)
        val jar: Any = underTest ?: tasks.shadowJar.flatMap { it.archiveFile }
        systemProperty("mixin.env.disableRefMap", "true")
        // Before 1.16.5 the launcher and its coremods need internals of the JDK that are gone in Java 17.
        // Forge 28 cannot read the classes of Java 11 either.
        if (mcNumber < 11605) javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(if (mcNumber < 11500) 10 else 11) }
        doFirst {
            val output = sourceSets.main.get().output.files
            classpath = classpath.filter { it !in output } + files(jar)
        }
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

// -Pjar=<path> makes runClient load that jar from the mods directory, as a player would, instead of these sources.
// Only for the versions that run on the official names.
providers.gradleProperty("jar").orNull?.let { jar ->
    sourceSets.main {
        java.setSrcDirs(emptyList<File>())
        resources.setSrcDirs(emptyList<File>())
    }
    kotlin.sourceSets.main { kotlin.setSrcDirs(emptyList<File>()) }
    tasks.withType<JavaExec>().matching { it.name == "runClient" }.configureEach {
        doFirst {
            val mods = file("build/smoke/$mc/mods")
            mods.deleteRecursively()
            mods.mkdirs()
            file(jar).copyTo(mods.resolve(file(jar).name))
        }
    }
}
