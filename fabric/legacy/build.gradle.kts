// Fabric builds for the obfuscated versions of Minecraft (1.21.11 and older), from the same sources as the main build.
//
//   ./gradlew -p fabric/legacy build -Pmc=1.21.11
//
// The sources go through a small preprocessor first. Code for other versions is kept in comments:
//
//   //#if MC >= 12109
//   modernCall()
//   //#else
//   //$$ olderCall()
//   //#endif
//
// MC is the version as a number: 1.21.11 is 12111, 1.20 is 12000, 26.4 is 260400.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("net.fabricmc.fabric-loom-remap") version "1.20.2"
    kotlin("jvm") version "2.5.0"
}

val mc = (findProperty("mc") ?: "1.21.11").toString()
val mcNumber = mc.split(".").map(String::toInt).let { it[0].let { major -> if (major == 1) 0 else major * 10000 } + it[1] * 100 + it.getOrElse(2) { 0 } }
    .let { if (mc.startsWith("1.")) 10000 + it else it }
val fabricApis = file("fabric-api.properties").readLines()
    .filter { "=" in it }
    .associate { it.substringBefore("=") to it.substringAfter("=") }
val fabricApi = fabricApis[mc] ?: error("No Fabric API version for $mc in fabric-api.properties")
val javaVersion = when {
    mcNumber >= 12005 -> 21
    mcNumber >= 11800 -> 17
    mcNumber >= 11700 -> 16
    else -> 8
}

version = (findProperty("modVersion") ?: "0.1.0").toString()
group = "io.github.dnlblasco"
base.archivesName = "mcmcp-fabric-" + if (mc == "1.14.4") "1.14-1.14.4" else mc
layout.buildDirectory = file("build/$mc")

repositories {
    maven("https://repo.blueva.net/releases") { content { includeGroup("net.blueva") } }
}

dependencies {
    minecraft("com.mojang:minecraft:$mc")
    mappings(loom.officialMojangMappings())
    modImplementation("net.fabricmc:fabric-loader:0.20.1")
    modImplementation("net.fabricmc.fabric-api:fabric-api:$fabricApi")
    modImplementation("net.fabricmc:fabric-language-kotlin:1.14.4+kotlin.2.5.0")
    implementation("net.blueva:luak-core-jvm:26.14")
    include("net.blueva:luak-core-jvm:26.14")
}

// Plain renames between versions, applied to every source file for versions older than the number.
val renames = listOf(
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
    11602 to ("import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents\n" to ""),
    11602 to ("import net.fabricmc.fabric.api.client.screen.v1.Screens\n" to ""),
    11602 to ("ScreenEvents.AFTER_INIT.register { client, screen, _, _ ->\n            action(client, screen) { Screens.getWidgets(screen).add(it) }\n        }" to "io.github.dnlblasco.mcmcp.compat.ScreenHooks.onInit(action)"),
    11602 to ("ScreenEvents.BEFORE_INIT.register { client, screen, _, _ ->\n            FabricEvents.onScreenKey(screen, mapping) { onPress(client) }\n        }" to "io.github.dnlblasco.mcmcp.compat.ScreenHooks.onKey(mapping, onPress)"),
    11602 to ("ScreenEvents.AFTER_INIT.register { _, screen, _, _ -> FabricEvents.onScreenDrawn(screen, draw) }" to "io.github.dnlblasco.mcmcp.compat.ScreenHooks.onDrawn(draw)"),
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
    260100 to ("client.keymapping.v1.KeyMappingHelper" to "client.keybinding.v1.KeyBindingHelper"),
    260100 to ("KeyMappingHelper.registerKeyMapping" to "KeyBindingHelper.registerKeyBinding"),
    260100 to ("KeyMappingHelper" to "KeyBindingHelper"),
    260100 to ("Screens.getWidgets" to "Screens.getButtons"),
    260100 to ("\"alignWithEntity\"" to "\"setup\""),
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
    // The last 1.14 release added a parameter here, and one jar serves all of them.
    11500 to ("client.pauseGame(false)" to "client.setScreen(net.minecraft.client.gui.screens.PauseScreen::class.java.constructors.first().let { (if (it.parameterTypes.isEmpty()) it.newInstance() else it.newInstance(true)) as net.minecraft.client.gui.screens.Screen })"),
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
val preprocessSources by tasks.registering {
    val inputDirs = listOf(root.resolve("common/src/main"), root.resolve("fabric/modern/src/main")) + listOfNotNull("src", "src-pre119".takeIf { mcNumber < 11900 }, "src-pre117".takeIf { mcNumber < 11700 }, "src-pre1162".takeIf { mcNumber < 11602 }, "src-pre116".takeIf { mcNumber < 11600 }, "src-pre115".takeIf { mcNumber < 11500 }).flatMap { listOf(root.resolve("common/older/$it"), file(it)) }.filter { it.isDirectory }
    val output = layout.buildDirectory.dir("preprocessed")
    val number = mcNumber
    inputDirs.forEach { inputs.dir(it) }
    inputs.property("mc", number)
    outputs.dir(output)
    doLast {
        val out = output.get().asFile
        out.deleteRecursively()
        // Files in this build's own src replace files with the same path in the main sources.
        for (dir in inputDirs) {
            dir.walkTopDown().filter { it.isFile }.forEach { source ->
                val target = out.resolve(source.relativeTo(dir))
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
    toolchain.languageVersion = JavaLanguageVersion.of(25)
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

// Production jars run against intermediary names. See Names.kt for what needs the real ones.
val generateNames by tasks.registering {
    val mappings = net.fabricmc.loom.LoomGradleExtension.get(project).mappingConfiguration.tinyMappings.toFile()
    val output = layout.buildDirectory.dir("names")
    inputs.file(mappings)
    outputs.dir(output)
    doLast {
        val fieldOwners = setOf(
            "net/minecraft/client/gui/screens/DisconnectedScreen",
            "net/minecraft/client/gui/screens/ConnectScreen",
            "net/minecraft/client/gui/components/AbstractWidget",
        )
        val lines = mappings.readLines()
        val namespaces = lines.first().split("\t").drop(3)
        val intermediary = namespaces.indexOf("intermediary")
        val named = namespaces.indexOf("named")
        check(intermediary >= 0 && named >= 0) { "Unexpected namespaces: $namespaces" }
        val table = StringBuilder()
        var owner = ""
        for (line in lines) {
            val parts = line.split("\t")
            when {
                parts[0] == "c" -> {
                    owner = parts[1 + named]
                    if (owner.startsWith("net/minecraft/client/")) {
                        table.appendLine("c\t${parts[1 + intermediary].replace('/', '.')}\t${owner.replace('/', '.')}")
                    }
                }
                parts.size > 3 && parts[0] == "" && parts[1] == "f" && owner in fieldOwners ->
                    table.appendLine("f\t${owner.replace('/', '.')}\t${parts[3 + named]}\t${parts[3 + intermediary]}")
                parts.size > 3 && parts[0] == "" && parts[1] == "m" && owner == "net/minecraft/client/Options" ->
                    table.appendLine("m\t${parts[3 + intermediary]}\t${parts[3 + named]}")
            }
        }
        output.get().asFile.resolve("mcmcp-names.tsv").writeText(table.toString())
    }
}

tasks.processResources {
    from(generateNames)
    // The 1.14.4 jar needs nothing that changed during 1.14, nor Fabric API.
    val values = mapOf("version" to project.version.toString(), "minecraft" to if (mc == "1.14.4") ">=1.14 <=1.14.4" else mc)
    val withoutFabricApi = mcNumber < 11500
    val java = javaVersion
    // Fabric API used to be called just "fabric", a name its newer versions still answer to.
    val fabricApiId = if (mcNumber < 11903) "fabric" else "fabric-api"
    inputs.property("fabricApiId", fabricApiId)
    val mixins = listOf("MinecraftMixin", "GameRendererMixin") + (if (mcNumber < 11903) listOf("ChatComponentMixin", "GuiMixin") else emptyList()) +
        (if (mcNumber < 11602) listOf("ScreenMixin", "KeyboardHandlerMixin") else emptyList()) +
        (if (mcNumber < 11500) listOf("HudMixin", "ClientTickMixin", "KeyMappingAccessor", "OptionsAccessor") else emptyList())
    inputs.property("mixins", mixins)
    inputs.properties(values)
    inputs.property("java", java)
    filesMatching("fabric.mod.json") {
        filter { line: String ->
            line.replace("\"java\": \">=25\"", "\"java\": \">=$java\"")
                .replace("\"fabricloader\": \">=0.20.1\"", "\"fabricloader\": \">=0.16.0\"")
                .let { if (withoutFabricApi && "\"fabric-api\":" in it) "" else it.replace("\"fabric-api\":", "\"$fabricApiId\":") }
        }
        expand(values)
    }
    filesMatching("mcmcp.mixins.json") {
        filter { line: String -> line.replace("JAVA_25", "JAVA_$java").replace("\"MinecraftMixin\"", mixins.joinToString { "\"$it\"" }) }
    }
}

tasks.jar {
    from(root.resolve("LICENSE"))
}

// -Psmoke runs the client in a throwaway directory of its own, one per Minecraft version.
if (hasProperty("smoke")) {
    loom.runs.named("client") {
        runDir = "build/smoke/$mc"
    }
}

// -Pprod adds prodClient, which runs the remapped jar against the obfuscated game, as a player would.
if (hasProperty("prod")) {
    dependencies {
        "productionRuntimeMods"("net.fabricmc.fabric-api:fabric-api:$fabricApi")
        "productionRuntimeMods"("net.fabricmc:fabric-language-kotlin:1.14.4+kotlin.2.5.0")
    }
    tasks.register<net.fabricmc.loom.task.prod.ClientProductionRunTask>("prodClient") {
        runDir = file("build/smoke/$mc")
        // -Pjar=<path> runs that jar instead of this build's own.
        providers.gradleProperty("jar").orNull?.let { mods.setFrom(file(it), configurations.named("productionRuntimeMods")) }
    }
}
